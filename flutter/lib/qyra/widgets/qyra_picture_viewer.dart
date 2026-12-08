// 全屏图片预览 —— 自建，不复用 `lib/ui/chat/media/media_viewer.dart`。
//
// 为什么不用上游那个：它把缩放状态塞在 Riverpod Provider 里，还引了本工程没有
// 声明的依赖，直接 import 编不过。为了一个「全屏看图」去搬一整套 Provider 与
// 依赖，代价远大于自己写 300 行。
//
// 交互取舍：
//   · 缩放中（scale > 1.02）必须**锁死翻页**。否则在放大的图上左右拖，一半的
//     手势归 InteractiveViewer 平移、一半归 PageView 翻页，两张图会同时动。
//   · 关闭走三条路：右上角按钮、系统返回、下拉。下拉只在没放大时生效 ——
//     放大后下拉是「看图的上半部分」，不是关闭。
//   · 遮罩用路由的 barrierColor 而不是页面里的 ColoredBox：进场时页面整体从
//     0.92 放大到 1，若遮罩跟着缩，四周会露出对话页，闪一下很难看。

import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';

import 'package:dsh_app/ui/theme/motion.dart';
import 'package:dsh_app/ui/theme/shapes.dart';
import 'package:dsh_app/ui/theme/typography.dart';

import '../theme/qyra_brand.dart';

/// 打开全屏预览。
///
/// [paths] 是**图片子列表**（不是全部附件）的本地路径，[initialIndex] 是点击的
/// 那张在这个子列表里的下标。传错成附件总表的下标会导致「点第 3 个附件却打开
/// 第 1 张图」这种错位，调用方务必用 `paths.indexOf(clicked.path)`。
Future<void> openQyraPictureViewer(
  BuildContext context, {
  required List<String> paths,
  required int initialIndex,
  String? heroTagPrefix,
}) {
  if (paths.isEmpty) return Future<void>.value();
  final index = initialIndex.clamp(0, paths.length - 1);
  final reduced = AppMotion.reduced(context);
  final tablet = isTabletWidth(MediaQuery.sizeOf(context).width);

  return Navigator.of(context, rootNavigator: true).push<void>(
    PageRouteBuilder<void>(
      opaque: false,
      // 平板屏幕大、图本身占的面积更大，遮罩压到 0.88，四周不至于死黑一片。
      barrierColor: Colors.black.withValues(alpha: tablet ? 0.88 : 0.92),
      transitionDuration: reduced ? Duration.zero : AppMotion.standard,
      reverseTransitionDuration: reduced ? Duration.zero : AppMotion.quick,
      pageBuilder: (context, animation, secondaryAnimation) => QyraPictureViewer(
        paths: paths,
        initialIndex: index,
        heroTagPrefix: heroTagPrefix,
      ),
      transitionsBuilder: (context, animation, secondaryAnimation, child) {
        final curved = CurvedAnimation(
          parent: animation,
          curve: AppMotion.enter,
          reverseCurve: AppMotion.exit,
        );
        final faded = FadeTransition(opacity: curved, child: child);
        if (reduced) return faded;
        return FadeTransition(
          opacity: curved,
          child: ScaleTransition(
            scale: Tween<double>(begin: 0.92, end: 1.0).animate(curved),
            child: child,
          ),
        );
      },
    ),
  );
}

/// 全屏预览页本体。
class QyraPictureViewer extends StatefulWidget {
  const QyraPictureViewer({
    super.key,
    required this.paths,
    required this.initialIndex,
    this.heroTagPrefix,
  });

  final List<String> paths;
  final int initialIndex;

  /// 有值时每张图包一层 `Hero(tag: '$prefix$index')`，与来源卡片做共享元素过渡。
  final String? heroTagPrefix;

  @override
  State<QyraPictureViewer> createState() => _QyraPictureViewerState();
}

class _QyraPictureViewerState extends State<QyraPictureViewer> {
  late final PageController _page = PageController(initialPage: widget.initialIndex);
  late int _index = widget.initialIndex;

  /// 每张图各自一份变换矩阵：翻回来时还停在原来的缩放位置，比每次都重置更符合
  /// 「我在看这张图」的心智。懒建 + 统一销毁，翻过 50 张也只留 50 个 4x4 矩阵。
  final _transforms = <int, TransformationController>{};

  var _zoomed = false;
  var _dragDy = 0.0;
  Offset? _lastDoubleTap;

  /// 每张图的原始像素尺寸，只用来判断「这一下点在图上还是点在遮罩上」。
  ///
  /// 不解码就拿不到 `BoxFit.contain` 实际画到哪里，而「点图片本体不该关闭」
  /// 又必须在不解码时也安全 —— 拿不到尺寸时一律当作「点在图上」，宁可让用户
  /// 用关闭键，也不要在看图时被误关。
  final _intrinsic = <int, Size>{};

  @override
  void dispose() {
    for (final controller in _transforms.values) {
      controller.dispose();
    }
    _page.dispose();
    super.dispose();
  }

  TransformationController _transformFor(int index) {
    return _transforms.putIfAbsent(index, () {
      final controller = TransformationController();
      controller.addListener(_syncZoom);
      return controller;
    });
  }

  /// 只在「放大 / 回到原尺寸」这条边界上 setState，捏合过程中不重建整棵树。
  void _syncZoom() {
    if (!mounted) return;
    final zoomed = _transformFor(_index).value.getMaxScaleOnAxis() > 1.02;
    if (zoomed == _zoomed) return;
    setState(() => _zoomed = zoomed);
  }

  void _close() {
    if (!mounted) return;
    Navigator.of(context).maybePop();
  }

  void _onIntrinsic(int index, Size size) {
    // 故意不 setState：它只影响点击判定，不参与绘制，为它重建整页不值得。
    if (size.width <= 0 || size.height <= 0) return;
    _intrinsic[index] = size;
  }

  /// 这一下是不是点在图片本体上（而不是四周的遮罩）。
  ///
  /// 按 `BoxFit.contain` 自己算一遍：缩放比取两边的较小值，画出来的矩形居中。
  bool _hitsImage(Offset local) {
    final intrinsic = _intrinsic[_index];
    if (intrinsic == null) return true;
    final viewport = MediaQuery.sizeOf(context);
    final scale = math.min(
      viewport.width / intrinsic.width,
      viewport.height / intrinsic.height,
    );
    final rect = Rect.fromCenter(
      center: viewport.center(Offset.zero),
      width: intrinsic.width * scale,
      height: intrinsic.height * scale,
    );
    return rect.contains(local - Offset(0, _dragDy));
  }

  void _onTapUp(TapUpDetails details) {
    if (_zoomed) return;
    // 点图片本体不做任何事（看图时误触的概率远高于想关闭）。
    if (_hitsImage(details.localPosition)) return;
    _close();
  }

  void _onDragUpdate(DragUpdateDetails details) {
    // 只累计向下：向上拖不该把图甩出屏幕上半部分。
    final next = math.max(0.0, _dragDy + details.delta.dy);
    if (next == _dragDy) return;
    setState(() => _dragDy = next);
  }

  void _onDragEnd(DragEndDetails details) {
    final velocity = details.velocity.pixelsPerSecond.dy;
    if (_dragDy > 96 || velocity > 700) {
      _close();
      return;
    }
    setState(() => _dragDy = 0);
  }

  /// 双击：已放大就复位，没放大就按双击点放大到 2.4 倍。
  ///
  /// 不做补间动画是刻意的 —— 双击本身是「立刻看到细节」的诉求，240ms 的过渡
  /// 反而挡路；顺带也让「系统要求减少动画」自动满足，不需要额外分支。
  void _toggleZoom() {
    final controller = _transformFor(_index);
    if (controller.value.getMaxScaleOnAxis() > 1.02) {
      controller.value = Matrix4.identity();
      return;
    }
    const scale = 2.4;
    final viewport = MediaQuery.sizeOf(context);
    final pivot = _lastDoubleTap ?? viewport.center(Offset.zero);
    // 绕双击点缩放：先平移到该点、放大、再平移回去。手写 setEntry 而不是
    // Matrix4.translate/scale，避免跟着 vector_math 的方法改名漂移。
    final matrix = Matrix4.identity();
    matrix.setEntry(0, 0, scale);
    matrix.setEntry(1, 1, scale);
    matrix.setEntry(0, 3, pivot.dx * (1 - scale));
    matrix.setEntry(1, 3, pivot.dy * (1 - scale));
    controller.value = matrix;
  }

  @override
  Widget build(BuildContext context) {
    final padding = MediaQuery.paddingOf(context);
    final total = widget.paths.length;
    final zoomed = _zoomed;

    return Semantics(
      // TalkBack 下捏合与双击都不可达，只留「放大 / 还原」会把关闭也堵掉 ——
      // 三个动作必须齐，否则读屏用户进得来出不去。
      customSemanticsActions: <CustomSemanticsAction, VoidCallback>{
        const CustomSemanticsAction(label: '放大'): _zoomInForSemantics,
        const CustomSemanticsAction(label: '还原'): _resetZoomForSemantics,
        const CustomSemanticsAction(label: '关闭'): _close,
      },
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        // 放大后把所有单指手势让给 InteractiveViewer：这时候点一下是「继续看」，
        // 不是「关掉」。
        onTapUp: zoomed ? null : _onTapUp,
        onDoubleTapDown: (details) => _lastDoubleTap = details.localPosition,
        onDoubleTap: _toggleZoom,
        onVerticalDragUpdate: zoomed ? null : _onDragUpdate,
        onVerticalDragEnd: zoomed ? null : _onDragEnd,
        child: Stack(
          children: [
            Transform.translate(
              offset: Offset(0, _dragDy),
              child: PageView.builder(
                controller: _page,
                // 缩放中锁死翻页，见文件头注释。
                physics: zoomed ? const NeverScrollableScrollPhysics() : const PageScrollPhysics(),
                itemCount: total,
                onPageChanged: (next) => setState(() {
                  _index = next;
                  _zoomed = _transformFor(next).value.getMaxScaleOnAxis() > 1.02;
                }),
                itemBuilder: (context, i) => _ZoomPage(
                  path: widget.paths[i],
                  index: i,
                  total: total,
                  controller: _transformFor(i),
                  panEnabled: i == _index && zoomed,
                  heroTag: widget.heroTagPrefix == null ? null : '${widget.heroTagPrefix}$i',
                  onIntrinsic: (size) => _onIntrinsic(i, size),
                ),
              ),
            ),
            Positioned(
              top: padding.top + QyraBrand.gapSm,
              right: QyraBrand.gapMd,
              child: _CloseButton(onTap: _close),
            ),
            if (total > 1)
              Positioned(
                left: 0,
                right: 0,
                bottom: padding.bottom + QyraBrand.gapXl,
                child: Center(child: _PageIndicator(index: _index, total: total)),
              ),
          ],
        ),
      ),
    );
  }

  void _zoomInForSemantics() {
    final controller = _transformFor(_index);
    const scale = 2.4;
    final viewport = MediaQuery.sizeOf(context);
    final pivot = viewport.center(Offset.zero);
    final matrix = Matrix4.identity();
    matrix.setEntry(0, 0, scale);
    matrix.setEntry(1, 1, scale);
    matrix.setEntry(0, 3, pivot.dx * (1 - scale));
    matrix.setEntry(1, 3, pivot.dy * (1 - scale));
    controller.value = matrix;
  }

  void _resetZoomForSemantics() => _transformFor(_index).value = Matrix4.identity();
}

/// 单张图：捏合 1–4 倍、双击由父级接管（父级才知道当前是第几张）。
class _ZoomPage extends StatefulWidget {
  const _ZoomPage({
    required this.path,
    required this.index,
    required this.total,
    required this.controller,
    required this.panEnabled,
    required this.onIntrinsic,
    this.heroTag,
  });

  final String path;
  final int index;
  final int total;
  final TransformationController controller;

  /// 未放大时关掉单指平移，把下拉手势完整让给外层「下拉关闭」。
  final bool panEnabled;
  final String? heroTag;

  /// 解码后回报原始像素尺寸，父级据此判断「点的是图还是遮罩」。
  final ValueChanged<Size> onIntrinsic;

  @override
  State<_ZoomPage> createState() => _ZoomPageState();
}

class _ZoomPageState extends State<_ZoomPage> {
  ImageStream? _stream;
  ImageStreamListener? _listener;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _attach();
  }

  @override
  void didUpdateWidget(_ZoomPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.path != widget.path) {
      _detach();
      _attach();
    }
  }

  @override
  void dispose() {
    _detach();
    super.dispose();
  }

  /// 只解一次。`FileImage` 与下面 `Image.file` 用的是同一个 provider key，
  /// 图片缓存会复用同一份解码结果，不会真的多解一次。
  void _attach() {
    if (_stream != null) return;
    final stream = FileImage(File(widget.path)).resolve(ImageConfiguration.empty);
    final listener = ImageStreamListener(
      (info, synchronousCall) => widget.onIntrinsic(
        Size(info.image.width.toDouble(), info.image.height.toDouble()),
      ),
      // 坏图：不报错也不回报尺寸，父级于是把「点哪都算点在图外」关掉，只留关闭键。
      onError: (error, stack) => debugPrint('[qyra] preview decode failed: $error'),
    );
    stream.addListener(listener);
    _stream = stream;
    _listener = listener;
  }

  void _detach() {
    final stream = _stream;
    final listener = _listener;
    if (stream != null && listener != null) stream.removeListener(listener);
    _stream = null;
    _listener = null;
  }

  @override
  Widget build(BuildContext context) {
    final name = _baseName(widget.path);
    Widget image = Image.file(
      File(widget.path),
      fit: BoxFit.contain,
      // 临时文件可能已被系统清理（`qyra_att` 目录每次冷启动都会清）：坏图
      // 退化成一块占位，不要让整页红屏。
      errorBuilder: (context, error, stack) => const _BrokenImage(),
    );
    if (widget.heroTag != null) image = Hero(tag: widget.heroTag!, child: image);

    return Semantics(
      image: true,
      label: '图片，第 ${widget.index + 1} 张，共 ${widget.total} 张，文件名 $name',
      child: InteractiveViewer(
        transformationController: widget.controller,
        minScale: 1,
        maxScale: 4,
        panEnabled: widget.panEnabled,
        child: ClipRRect(borderRadius: AppShape.radiusXs, child: image),
      ),
    );
  }

  static String _baseName(String path) {
    final parts = path.split(RegExp(r'[\\/]'));
    return parts.isEmpty ? path : parts.last;
  }
}

class _BrokenImage extends StatelessWidget {
  const _BrokenImage();

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(
            Icons.broken_image_rounded,
            size: 40,
            color: Colors.white.withValues(alpha: 0.72),
          ),
          const SizedBox(height: QyraBrand.gapSm),
          Text(
            '图片已失效',
            style: TextStyle(fontSize: 12.5, color: Colors.white.withValues(alpha: 0.72)),
          ),
        ],
      ),
    );
  }
}

/// 右上角关闭键：视觉 40dp、热区 44dp（指尖比眼睛大一圈）。
class _CloseButton extends StatelessWidget {
  const _CloseButton({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      label: '关闭预览',
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: onTap,
        child: SizedBox(
          width: 44,
          height: 44,
          child: Center(
            child: Container(
              width: 40,
              height: 40,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: Colors.black.withValues(alpha: 0.45),
                border: Border.all(
                  width: 0.8,
                  color: Colors.white.withValues(alpha: 0.18),
                ),
              ),
              child: Icon(
                Icons.close_rounded,
                size: 20,
                color: Colors.white.withValues(alpha: 0.92),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 页码：2–6 张用点，≥7 张用文字胶囊。1 张根本不渲染（由调用方保证）。
///
/// 为什么分档：点最多撑到 6 个，再多在 320dp 窄屏上会挤成一坨；而文字胶囊在
/// 2 张时又显得啰嗦 —— 「1 / 2」这种信息量不如两个点。
class _PageIndicator extends StatelessWidget {
  const _PageIndicator({required this.index, required this.total});

  final int index;
  final int total;

  @override
  Widget build(BuildContext context) {
    final Widget child = total <= 6 ? _dots(context) : _counter();
    return Semantics(
      container: true,
      liveRegion: true,
      // 下面的点和「2 / 12」都只是同一个意思的视觉表达，让读屏只念一遍。
      excludeSemantics: true,
      label: '第 ${index + 1} 张，共 $total 张',
      child: child,
    );
  }

  Widget _dots(BuildContext context) {
    final duration = AppMotion.of(context, AppMotion.quick);
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        for (var i = 0; i < total; i++)
          AnimatedContainer(
            duration: duration,
            curve: AppMotion.std,
            margin: const EdgeInsets.symmetric(horizontal: 3),
            width: i == index ? 16 : 5,
            height: 5,
            decoration: BoxDecoration(
              borderRadius: const BorderRadius.all(Radius.circular(999)),
              color: Colors.white.withValues(alpha: i == index ? 0.92 : 0.35),
            ),
          ),
      ],
    );
  }

  Widget _counter() {
    return Container(
      height: 24,
      padding: const EdgeInsets.symmetric(horizontal: 10),
      alignment: Alignment.center,
      decoration: BoxDecoration(
        borderRadius: AppShape.radiusXs,
        color: Colors.black.withValues(alpha: 0.55),
      ),
      child: Text(
        '${index + 1} / $total',
        style: AppType.mono(
          size: 11.5,
          height: 1,
          color: Colors.white.withValues(alpha: 0.92),
        ),
      ),
    );
  }
}
