// 附件缩略条 —— 输入容器内部、输入框正上方的一条横向滚动卡片带。
//
// 为什么单独成文件：
//   · 它只关心「怎么把一组附件画成一行拇指大小的卡片」，与对话页的会话逻辑无关；
//   · 卡片里的图片解码、文件类型图标推断都是纯展示逻辑，抽出来才好单测与复用
//     （将来工作台/终端页贴文件也要同一套外观）。
//
// 数据模型 [QyraAttachment] 放在这里而不是对话页，避免 widgets ↔ shell 互相 import
// 形成环；调用方 import 本文件即可同时拿到模型与视图。
//
// 本轮（2.4）的两处调整：
//   · 图片卡原来压一层 black26 让白 × 看得清；现在删除键自带深色底 + 发丝描边，
//     不再需要压暗整张图，改成 12% 白的薄雾，与玻璃材质同一套语言；
//   · 卡片本身加了 0.8dp 内描边、删除键热区放大到 26dp、整卡可点（图片进预览）。

import 'dart:io';

import 'package:flutter/material.dart';

import 'package:dsh_app/ui/theme/shapes.dart';

import '../theme/qyra_brand.dart';

/// 一个待发送的附件。
///
/// 只描述「界面上要显示什么」，不描述「怎么上传」：本轮附件只活在内存里，
/// 发送后即清空，不做持久化、不做上传。
@immutable
class QyraAttachment {
  const QyraAttachment({required this.path, required this.name, required this.isImage});

  /// 本地绝对路径（image_picker 的临时文件，或宿主拷进 `qyra_att` 的临时文件）。
  final String path;

  /// 文件名。既是非图片卡片的尾部文字，也是**判重键** —— 同一张图可能被相册和
  /// 文件选择器各选一次（路径不同、名字相同），按 path 判重会漏。
  final String name;

  /// 是否图片。图片走缩略图，其余走「类型图标 + 文件名尾部」。
  final bool isImage;

  @override
  bool operator ==(Object other) =>
      other is QyraAttachment && other.path == path && other.name == name && other.isImage == isImage;

  @override
  int get hashCode => Object.hash(path, name, isImage);

  @override
  String toString() => 'QyraAttachment($name, image: $isImage)';
}

/// 横向滚动的附件预览条。
///
/// 平板也不换行：横向排列在窄屏上省高度，在宽屏上与输入框的左边缘对齐更整齐。
class QyraAttachmentStrip extends StatelessWidget {
  const QyraAttachmentStrip({
    super.key,
    required this.attachments,
    required this.onRemove,
    this.onTap,
  });

  final List<QyraAttachment> attachments;

  /// 点右上角 × 时回调，由调用方负责真正从列表里移除。
  final ValueChanged<QyraAttachment> onRemove;

  /// 点卡片本体（× 之外）时回调。图片进全屏预览，非图片给一句「暂不支持」。
  final ValueChanged<QyraAttachment>? onTap;

  /// 卡片边长。64 是「缩略图看得清 + 右上角删除键点得中」的折中。
  static const double cardSize = 64;

  @override
  Widget build(BuildContext context) {
    final total = attachments.length;
    return Semantics(
      container: true,
      // 附件增减是异步发生的（选完文件才回来），读屏用户需要被主动告知。
      liveRegion: true,
      label: '共 $total 个附件',
      child: SizedBox(
        height: cardSize,
        child: ListView.separated(
          scrollDirection: Axis.horizontal,
          // 横向只有一行，用 clamping 更稳：bouncing 在部分 ROM 上会与内层手势抢事件。
          physics: const ClampingScrollPhysics(),
          padding: const EdgeInsets.only(right: 2),
          itemCount: total,
          separatorBuilder: (context, index) => const SizedBox(width: QyraBrand.gapSm),
          itemBuilder: (context, index) {
            final attachment = attachments[index];
            return _AttachmentCard(
              // 必须按 path 建 key，不能用 index：列表中间删掉一张后，index 会让
              // 新卡复用旧卡槽位的 Element，`AnimatedSize` 把新卡当旧卡直接顶出来
              // （不走进场），`Image.file` 还可能短暂显示上一张。
              key: ValueKey<String>(attachment.path),
              attachment: attachment,
              index: index,
              total: total,
              onRemove: () => onRemove(attachment),
              onTap: onTap == null ? null : () => onTap!(attachment),
            );
          },
        ),
      ),
    );
  }
}

class _AttachmentCard extends StatelessWidget {
  const _AttachmentCard({
    super.key,
    required this.attachment,
    required this.index,
    required this.total,
    required this.onRemove,
    required this.onTap,
  });

  final QyraAttachment attachment;
  final int index;
  final int total;
  final VoidCallback onRemove;
  final VoidCallback? onTap;

  /// 删除键热区边长。**24 是 WCAG 2.5.8 的下限**，不能再小。
  ///
  /// 位置 (0,0) 而不是 (-2,-2)：`RenderBox.hitTest` 第一句就是
  /// `if (!_size.contains(position)) return false`，卡片只有 64×64，落在卡外的
  /// 那部分热区一辈子接不到事件 —— 负偏移看着「更大」，实际有效区反而只有 22×22。
  /// 卡内 24×24 才是满格。
  static const double hitSize = 24;

  /// 视觉圆 16dp，相对卡片固定内缩 (2,2)，与规格一致。
  ///
  /// 在热区里用「右上对齐 + 2dp 内边距」摆，不用 Center：24 的盒子居中 16 的圆会
  /// 落到 (4,4)，与设计差 2dp，而且将来一改热区尺寸就会把圆连带挪走。
  static const double dotInset = 2;
  static const double dotSize = 16;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final ordinal = '第 ${index + 1} 个，共 $total 个';
    final label = attachment.isImage
        ? '图片附件 ${attachment.name}，$ordinal'
        : '文件附件 ${attachment.name}，$ordinal';

    return SizedBox(
      width: QyraAttachmentStrip.cardSize,
      height: QyraAttachmentStrip.cardSize,
      child: Stack(
        children: [
          // ① 卡片本体（图 / 文件图标 + 描边）。不接手势。
          Positioned.fill(
            child: Container(
              // 描边用 foregroundDecoration：画在图片之上，图片再亮也不会把它吃掉。
              // 两种卡走同一个常量、同一种画法，3× 屏 0.8dp=2.4px 的舍入才一致。
              foregroundDecoration: BoxDecoration(
                borderRadius: AppShape.radiusSm,
                border: Border.all(
                  width: 0.8,
                  color: Colors.white.withValues(alpha: 0.18),
                ),
              ),
              child: ClipRRect(
                borderRadius: AppShape.radiusSm,
                child: attachment.isImage
                    ? Stack(
                        fit: StackFit.expand,
                        children: [
                          Image.file(
                            File(attachment.path),
                            fit: BoxFit.cover,
                            // 临时文件可能已被系统回收：坏图退化成占位块，不要抛红屏。
                            errorBuilder: (context, error, stack) => _placeholder(scheme),
                          ),
                          // 薄雾而不是压暗：删除键自己带深底，不需要再牺牲图片亮度。
                          ColoredBox(color: Colors.white.withValues(alpha: 0.12)),
                        ],
                      )
                    : _FileTile(name: attachment.name, scheme: scheme),
              ),
            ),
          ),
          // ② 预览手势。只铺图片区域，且排在删除热区**之下**。
          Positioned.fill(
            child: Semantics(
              container: true,
              button: onTap != null,
              label: label,
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: onTap,
              ),
            ),
          ),
          // ③ 删除键：24×24 热区（透明层 + opaque 显式吃掉落在右上角的事件），
          //    视觉圆包在里面、按 2dp 内缩摆放。
          //
          // 层级是硬约束：它必须盖在 ② 之上，否则「想看图却把图删了」。
          // Stack 的命中顺序由子节点顺序确定（后面的先测），比手势竞技场
          // 「内层先胜」的隐式行为可靠。
          //
          // 视觉圆放在热区**内部**而不是另起一层透明兄弟：否则 `find.byIcon`
          // 这类按图标定位的点击会全部落到上层透明热区上，视觉与命中错位。
          Positioned(
            top: 0,
            right: 0,
            child: Semantics(
              container: true,
              button: true,
              label: '移除附件 ${attachment.name}',
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: onRemove,
                child: SizedBox(
                  width: hitSize,
                  height: hitSize,
                  child: Align(
                    alignment: Alignment.topRight,
                    // 热区右边缘与卡片右边缘齐平，所以「离右边 2dp」在这里
                    // 等价于卡片的 top:2 / right:2。
                    child: Padding(
                      padding: const EdgeInsets.only(top: dotInset, right: dotInset),
                      child: _removeDot(),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _removeDot() {
    return Container(
      width: dotSize,
      height: dotSize,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        color: const Color(0xFF0B0E14).withValues(alpha: 0.72),
        border: Border.all(
          width: 0.8,
          color: Colors.white.withValues(alpha: 0.32),
        ),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.45),
            blurRadius: 4,
            offset: const Offset(0, 1),
          ),
        ],
      ),
      child: const Icon(Icons.close_rounded, size: 12, color: Colors.white),
    );
  }

  Widget _placeholder(ColorScheme scheme) => ColoredBox(
        color: scheme.surfaceContainerHighest,
        child: Icon(Icons.broken_image_rounded, size: 18, color: scheme.onSurfaceVariant),
      );
}

/// 非图片附件：类型图标 + 文件名尾部。没有真缩略图，就不假装有预览。
class _FileTile extends StatelessWidget {
  const _FileTile({required this.name, required this.scheme});

  final String name;
  final ColorScheme scheme;

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: scheme.surfaceContainerHighest,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 6),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(_iconFor(name), size: 20, color: scheme.onSurfaceVariant),
            const SizedBox(height: 4),
            // 两道保险：先按 6 字符截尾（保留扩展名那一小段更认得出来），再交给
            // FittedBox 兜住极端字号 / 超长名字。宿主可能给超长或全角名字，只靠
            // 截断在 textScale 1.5 时仍会溢出，只靠缩放又会缩成看不清的一行。
            FittedBox(
              fit: BoxFit.scaleDown,
              child: Text(
                _tail(name),
                maxLines: 1,
                textAlign: TextAlign.center,
                style: TextStyle(fontSize: 9, height: 1.1, color: scheme.onSurfaceVariant),
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// 文件名最多显示 6 个字符（含省略号）。卡片只有 64dp 宽，再长就糊成一条。
  static String _tail(String name) {
    if (name.length <= 6) return name;
    return '…${name.substring(name.length - 5)}';
  }

  static IconData _iconFor(String name) {
    final dot = name.lastIndexOf('.');
    final ext = dot < 0 ? '' : name.substring(dot + 1).toLowerCase();
    return switch (ext) {
      'md' || 'markdown' || 'txt' || 'doc' || 'docx' => Icons.description_rounded,
      'pdf' => Icons.picture_as_pdf_rounded,
      'json' || 'yaml' || 'yml' || 'xml' => Icons.data_object_rounded,
      'dart' || 'kt' || 'java' || 'py' || 'js' || 'ts' || 'go' || 'c' || 'cpp' || 'h' => Icons.code_rounded,
      'zip' || 'tar' || 'gz' || '7z' => Icons.folder_zip_rounded,
      _ => Icons.insert_drive_file_rounded,
    };
  }
}
