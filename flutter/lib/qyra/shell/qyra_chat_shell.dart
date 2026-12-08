// 对话页 —— QyraAI 2.1 的**唯一主界面**。
//
// 版式变化（2.1）：取消了底部 Tab 栏。手机与平板共用同一个「一体化容器」——
// 容器内自上而下是：模式段控 + 后端状态、输入框 + 发送键、四个功能入口。
// 工作台 / 终端 / 设置不再是平行 Tab，而是从容器内的入口打开的覆盖页（由宿主承载）。
//
// 双模式（本轮新增）：
//   · 内置 DeepSeek —— 不依赖任何容器，直接走内置引擎对话；
//   · AiQyll       —— 交给容器 / 终端 / 远程主机执行。
// 两种模式共用同一套版式与组件，只在**强调色、状态文案、空状态预设**三处体现差异，
// 保证「统一视觉 + 模式可辨」。
//
// 状态一律如实：两条链路都还没接后端，所以状态胶囊写「未接入 / 未接管」，不装绿灯。

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'package:dsh_app/ui/theme/glass.dart';
import 'package:dsh_app/ui/theme/motion.dart';
import 'package:dsh_app/ui/theme/shapes.dart';
import 'package:dsh_app/ui/theme/surfaces.dart';
import 'package:dsh_app/ui/theme/typography.dart';

import '../theme/qyra_brand.dart';
import '../widgets/qyra_mark.dart';

/// 运行模式。两种模式对应两条完全不同的执行链路。
enum QyraMode {
  /// 内置 DeepSeek：不落地容器，模型与推理都在应用内置引擎里。
  deepSeek(
    id: 'deepseek',
    label: '内置 DeepSeek',
    shortLabel: 'DeepSeek',
    caption: '内置引擎 · 无需容器',
    status: '未接入',
    statusDetail: '内置引擎尚未接入，当前为界面演示',
  ),

  /// AiQyll：沿用 AiCode 的容器 / 终端 / 远程主机链路。
  aiQyll(
    id: 'aiqyll',
    label: 'AiQyll',
    shortLabel: 'AiQyll',
    caption: '容器 / 终端 / 远程执行',
    status: '未接管',
    statusDetail: '容器与终端尚未接管，当前为界面演示',
  );

  const QyraMode({
    required this.id,
    required this.label,
    required this.shortLabel,
    required this.caption,
    required this.status,
    required this.statusDetail,
  });

  final String id;
  final String label;
  final String shortLabel;
  final String caption;
  final String status;
  final String statusDetail;

  /// 模式强调色：DeepSeek 走紫蓝，AiQyll 走青绿。几何与版式完全一致，只换色相。
  List<Color> get gradient => switch (this) {
        QyraMode.deepSeek => const [Color(0xFF7A5CFF), Color(0xFF4E6BFF)],
        QyraMode.aiQyll => const [Color(0xFF0FA98F), Color(0xFF22D3EE)],
      };

  /// 空状态里的起步动作：DeepSeek 偏「问与答」，AiQyll 偏「动手做」。
  List<(IconData, String, String)> get presets => switch (this) {
        QyraMode.deepSeek => const [
            (Icons.auto_awesome_rounded, '读一遍这个仓库', '先讲清目录结构与关键入口，再谈改动'),
            (Icons.psychology_alt_rounded, '解释这段报错', '给出根因与最小修复，不要泛泛而谈'),
            (Icons.checklist_rounded, '写一份实施方案', '拆成可验证的步骤，标注风险与回退'),
          ],
        QyraMode.aiQyll => const [
            (Icons.terminal_rounded, '在容器里跑一次构建', 'Alpine 容器内构建当前项目，报错定位到根因'),
            (Icons.hub_rounded, '接管一台远程主机', 'SSH 连上远端项目，手机只做终端与对话'),
            (Icons.difference_rounded, '审一遍最近的改动', '读 git diff，指出风险并给最小修复'),
          ],
      };
}

/// 与宿主（Kotlin/Compose）之间的最小通道。
///
/// 只做两件事：请求打开某个覆盖页、把模式变更同步给宿主（宿主据此给页面头部换色）。
/// 单测环境没有宿主，调用会抛 MissingPluginException，这里统一吞掉。
class QyraHost {
  const QyraHost();

  static const MethodChannel _channel = MethodChannel('qyra/host');

  Future<void> openPanel(String panel) async {
    try {
      await _channel.invokeMethod<void>('openPanel', {'panel': panel});
    } on MissingPluginException {
      // 单测 / 独立预览：没有宿主，忽略。
    } on PlatformException {
      // 宿主没实现该方法，同样是可忽略的降级。
    }
  }

  /// 启动时向宿主拉一次当前模式。
  /// 宿主可能带着 `-e mode aiqyll` 之类的启动参数起来，Flutter 侧必须跟它对齐，
  /// 否则会出现"宿主徽标是 AiQyll、对话页却是 DeepSeek"的割裂。
  Future<QyraMode?> fetchMode() async {
    try {
      final id = await _channel.invokeMethod<String>('getMode');
      if (id == null) return null;
      return QyraMode.values.firstWhere((m) => m.id == id, orElse: () => QyraMode.deepSeek);
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }

  Future<void> setMode(QyraMode mode) async {
    try {
      await _channel.invokeMethod<void>('setMode', {'mode': mode.id});
    } on MissingPluginException {
      // 同上。
    } on PlatformException {
      // 同上。
    }
  }
}

class QyraMessage {
  QyraMessage({required this.id, required this.fromUser, required this.text, this.mode});

  final int id;
  final bool fromUser;
  final String text;

  /// 该条消息属于哪个模式（切换模式后旧消息仍标原模式，避免混淆）。
  final QyraMode? mode;
}

class QyraChatShell extends StatefulWidget {
  const QyraChatShell({super.key, this.host = const QyraHost()});

  final QyraHost host;

  @override
  State<QyraChatShell> createState() => _QyraChatShellState();
}

class _QyraChatShellState extends State<QyraChatShell> {
  final _composer = TextEditingController();
  final _scroll = ScrollController();
  final _messages = <QyraMessage>[];
  var _nextId = 0;
  var _pending = false;
  var _mode = QyraMode.deepSeek;

  @override
  void initState() {
    super.initState();
    // 与宿主对齐初始模式（宿主可能由启动参数指定）。
    widget.host.fetchMode().then((mode) {
      if (!mounted || mode == null || mode == _mode) return;
      setState(() => _mode = mode);
    });
  }

  @override
  void dispose() {
    _composer.dispose();
    _scroll.dispose();
    super.dispose();
  }

  void _switchMode(QyraMode mode) {
    if (mode == _mode) return;
    setState(() => _mode = mode);
    widget.host.setMode(mode);
  }

  void _send([String? preset]) {
    final text = (preset ?? _composer.text).trim();
    if (text.isEmpty || _pending) return;
    _composer.clear();
    final mode = _mode;
    setState(() {
      _messages.add(QyraMessage(id: _nextId++, fromUser: true, text: text, mode: mode));
      _pending = true;
    });
    _scrollToEnd();
    Timer(AppMotion.slow, () {
      if (!mounted) return;
      setState(() {
        _messages.add(
          QyraMessage(
            id: _nextId++,
            fromUser: false,
            text: mode == QyraMode.deepSeek
                ? '内置 DeepSeek 引擎尚未接入，这条是界面演示回执。\n接入后这里会流式输出推理与答案。'
                : 'AiQyll 的容器与终端尚未接管，这条是界面演示回执。\n接入后这里会输出真实命令与文件改动。',
            mode: mode,
          ),
        );
        _pending = false;
      });
      _scrollToEnd();
    });
  }

  void _scrollToEnd() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scroll.hasClients) return;
      _scroll.animateTo(
        _scroll.position.maxScrollExtent,
        duration: AppMotion.standard,
        curve: AppMotion.enter,
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    // 嵌入模式下（宿主直接挂 FlutterView，没有 Scaffold），树上没有 Material 祖先，
    // TextField / InkWell 会直接抛断言，这里补一层透明 Material。
    return Material(
      color: Colors.transparent,
      child: _PageBackdrop(
        mode: _mode,
        child: SafeArea(
          // 顶部内边距由宿主（Compose）负责：嵌入场景下 FlutterView 拿到的
          // MediaQuery.padding.top 实测为 0，若再靠 SafeArea 顶栏会压到状态栏下。
          top: false,
          bottom: true,
          child: LayoutBuilder(
            builder: (context, constraints) {
              // 手机与平板共用同一容器，平板只是放宽并居中，不再有侧栏/Tab。
              final tablet = isTabletWidth(constraints.maxWidth);
              final maxWidth = tablet ? QyraBrand.maxContentWidth : double.infinity;
              return Column(
                children: [
                  const _TopBar(),
                  Expanded(
                    child: Center(
                      child: ConstrainedBox(
                        constraints: BoxConstraints(maxWidth: maxWidth),
                        child: _messages.isEmpty
                            ? _EmptyState(mode: _mode, onPreset: _send)
                            : ListView.builder(
                                controller: _scroll,
                                padding: const EdgeInsets.fromLTRB(
                                  QyraBrand.gapLg,
                                  QyraBrand.gapSm,
                                  QyraBrand.gapLg,
                                  QyraBrand.gapLg,
                                ),
                                itemCount: _messages.length + (_pending ? 1 : 0),
                                itemBuilder: (context, i) {
                                  if (i >= _messages.length) return _ThinkingBubble(mode: _mode);
                                  return _Bubble(message: _messages[i], index: i);
                                },
                              ),
                      ),
                    ),
                  ),
                  Center(
                    child: ConstrainedBox(
                      constraints: BoxConstraints(maxWidth: maxWidth),
                      child: _ControlDock(
                        mode: _mode,
                        onMode: _switchMode,
                        composer: _composer,
                        onSend: _send,
                        onOpenPanel: (p) => widget.host.openPanel(p),
                      ),
                    ),
                  ),
                ],
              );
            },
          ),
        ),
      ),
    );
  }
}

/// 页面底：模式相关的双色雾光 + 深色渐变。切模式时雾光颜色过渡，是主要的模式反馈之一。
class _PageBackdrop extends StatelessWidget {
  const _PageBackdrop({required this.mode, required this.child});

  final QyraMode mode;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final g = mode.gradient;
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: dark
            ? QyraBrand.pageDark
            : const LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: [Color(0xFFF6F7FB), Color(0xFFEFF2FA)],
              ),
      ),
      child: Stack(
        children: [
          Positioned(
            left: -140,
            bottom: -160,
            child: TweenAnimationBuilder<Color?>(
              tween: ColorTween(end: g.last),
              duration: AppMotion.emphasized,
              curve: AppMotion.std,
              builder: (context, color, _) => IgnorePointer(
                child: Container(
                  width: 420,
                  height: 420,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    gradient: RadialGradient(
                      colors: [
                        (color ?? g.last).withValues(alpha: dark ? 0.30 : 0.18),
                        (color ?? g.last).withValues(alpha: dark ? 0.08 : 0.05),
                        Colors.transparent,
                      ],
                      stops: const [0.0, 0.55, 1.0],
                    ),
                  ),
                ),
              ),
            ),
          ),
          Positioned.fill(child: child),
        ],
      ),
    );
  }
}

/// 顶栏：品牌标识 + 字标 + 会话入口。没有导航栏，也没有返回键——这是根页面。
class _TopBar extends StatelessWidget {
  const _TopBar();

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(
        QyraBrand.gapLg,
        QyraBrand.gapMd,
        QyraBrand.gapSm,
        QyraBrand.gapSm,
      ),
      child: Row(
        children: [
          const QyraMark(size: 32),
          const SizedBox(width: QyraBrand.gapMd),
          const QyraWordmark(size: 18),
          const Spacer(),
          _TopIconButton(
            icon: Icons.forum_outlined,
            tooltip: '会话',
            onTap: () => const QyraHost().openPanel('sessions'),
          ),
        ],
      ),
    );
  }
}

class _TopIconButton extends StatefulWidget {
  const _TopIconButton({required this.icon, required this.tooltip, required this.onTap});

  final IconData icon;
  final String tooltip;
  final VoidCallback onTap;

  @override
  State<_TopIconButton> createState() => _TopIconButtonState();
}

class _TopIconButtonState extends State<_TopIconButton> {
  var _pressed = false;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      label: widget.tooltip,
      child: AnimatedScale(
        scale: _pressed ? 0.92 : 1.0,
        duration: AppMotion.press,
        curve: AppMotion.glide,
        child: GestureDetector(
          onTapDown: (_) => setState(() => _pressed = true),
          onTapCancel: () => setState(() => _pressed = false),
          onTapUp: (_) => setState(() => _pressed = false),
          onTap: widget.onTap,
          child: SizedBox(
            // 44dp 触控区（设计规范下限），视觉图标仍是 20dp。
            width: 44,
            height: 44,
            child: Icon(
              widget.icon,
              size: 20,
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
        ),
      ),
    );
  }
}

/// 空状态：模式相关的插画 + 三个起步动作。插画比 2.0 收小，给控制坞让位。
class _EmptyState extends StatelessWidget {
  const _EmptyState({required this.mode, required this.onPreset});

  final QyraMode mode;
  final void Function([String? preset]) onPreset;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(
        QyraBrand.gapXl,
        QyraBrand.gapLg,
        QyraBrand.gapXl,
        QyraBrand.gapXl,
      ),
      child: Column(
        children: [
          QyraOrbitArt(size: 104, colors: mode.gradient),
          const SizedBox(height: QyraBrand.gapLg),
          AnimatedSwitcher(
            duration: AppMotion.standard,
            child: Column(
              key: ValueKey(mode),
              children: [
                Text(
                  mode == QyraMode.deepSeek ? '直接问，或让它读代码' : '让它动手，而不只是说说',
                  textAlign: TextAlign.center,
                  style: AppType.display(size: 21, color: scheme.onSurface),
                ),
                const SizedBox(height: QyraBrand.gapXs + 2),
                Text(
                  mode.caption,
                  textAlign: TextAlign.center,
                  style: TextStyle(fontSize: 12.5, color: scheme.onSurfaceVariant),
                ),
              ],
            ),
          ),
          const SizedBox(height: QyraBrand.gapLg),
          ...mode.presets.map(
            (p) => Padding(
              padding: const EdgeInsets.only(bottom: QyraBrand.gapSm),
              child: _PresetCard(
                icon: p.$1,
                title: p.$2,
                onTap: () => onPreset(p.$3),
                gradient: mode.gradient,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _PresetCard extends StatefulWidget {
  const _PresetCard({
    required this.icon,
    required this.title,
    required this.onTap,
    required this.gradient,
  });

  final IconData icon;
  final String title;
  final VoidCallback onTap;
  final List<Color> gradient;

  @override
  State<_PresetCard> createState() => _PresetCardState();
}

class _PresetCardState extends State<_PresetCard> {
  var _pressed = false;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return AnimatedScale(
      scale: _pressed ? AppMotion.pressScale : 1.0,
      duration: AppMotion.press,
      curve: AppMotion.glide,
      child: GestureDetector(
        onTapDown: (_) => setState(() => _pressed = true),
        onTapCancel: () => setState(() => _pressed = false),
        onTapUp: (_) => setState(() => _pressed = false),
        onTap: widget.onTap,
        child: GlassSurface(
          tier: GlassTier.card,
          padding: const EdgeInsets.symmetric(horizontal: QyraBrand.gapMd, vertical: 11),
          child: Row(
            children: [
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  borderRadius: AppShape.radiusSm,
                  gradient: LinearGradient(colors: widget.gradient),
                ),
                child: Icon(widget.icon, size: 17, color: Colors.white),
              ),
              const SizedBox(width: QyraBrand.gapMd),
              Expanded(
                child: Text(
                  widget.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 13.5,
                    fontWeight: FontWeight.w500,
                    color: scheme.onSurface,
                  ),
                ),
              ),
              Icon(Icons.north_east_rounded, size: 15, color: scheme.onSurfaceVariant),
            ],
          ),
        ),
      ),
    );
  }
}

/// 一体化控制坞：模式段控 + 状态 + 输入 + 功能入口，全部收在同一个玻璃容器里。
class _ControlDock extends StatelessWidget {
  const _ControlDock({
    required this.mode,
    required this.onMode,
    required this.composer,
    required this.onSend,
    required this.onOpenPanel,
  });

  final QyraMode mode;
  final ValueChanged<QyraMode> onMode;
  final TextEditingController composer;
  final void Function([String? preset]) onSend;
  final ValueChanged<String> onOpenPanel;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.fromLTRB(
        QyraBrand.gapMd,
        QyraBrand.gapSm,
        QyraBrand.gapMd,
        QyraBrand.gapMd,
      ),
      child: GlassSurface(
        tier: GlassTier.sheet,
        padding: const EdgeInsets.fromLTRB(12, 10, 10, 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Row(
              children: [
                _ModeSwitch(mode: mode, onMode: onMode),
                const SizedBox(width: QyraBrand.gapSm),
                // 必须可压缩：窄屏 + 等宽字体下 "模式名 · 状态" 会顶破一行。
                Flexible(child: _StatusPill(mode: mode)),
              ],
            ),
            const SizedBox(height: QyraBrand.gapSm),
            Row(
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                Expanded(
                  child: TextField(
                    controller: composer,
                    minLines: 1,
                    maxLines: 5,
                    textInputAction: TextInputAction.send,
                    onSubmitted: (_) => onSend(),
                    style: TextStyle(fontSize: 14.5, height: 1.5, color: scheme.onSurface),
                    decoration: InputDecoration(
                      isDense: true,
                      // 上游主题给 InputDecoration 设了填充底和描边，这里必须逐项关掉，
                      // 否则输入框会变成"胶囊里再套一个胶囊"。
                      filled: false,
                      isCollapsed: true,
                      border: InputBorder.none,
                      enabledBorder: InputBorder.none,
                      focusedBorder: InputBorder.none,
                      disabledBorder: InputBorder.none,
                      hintText: mode == QyraMode.deepSeek ? '问点什么，或贴一段代码' : '说清楚要做什么，我来执行',
                      hintStyle: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
                      contentPadding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
                    ),
                  ),
                ),
                const SizedBox(width: QyraBrand.gapSm),
                _SendButton(gradient: mode.gradient, onTap: onSend),
              ],
            ),
            const SizedBox(height: QyraBrand.gapXs + 2),
            Divider(
              height: 1,
              thickness: 0.8,
              color: scheme.outlineVariant.withValues(alpha: 0.5),
            ),
            const SizedBox(height: QyraBrand.gapXs + 2),
            Row(
              children: [
                _ActionChip(
                  icon: Icons.chat_bubble_outline_rounded,
                  label: '会话',
                  onTap: () => onOpenPanel('sessions'),
                ),
                _ActionChip(
                  icon: Icons.dashboard_outlined,
                  label: '工作台',
                  onTap: () => onOpenPanel('workspace'),
                ),
                _ActionChip(
                  icon: Icons.terminal_rounded,
                  label: '终端',
                  onTap: () => onOpenPanel('terminal'),
                ),
                _ActionChip(
                  icon: Icons.settings_outlined,
                  label: '设置',
                  onTap: () => onOpenPanel('settings'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// 模式段控：两段，选中段带模式渐变底，指示块用动画滑动。
class _ModeSwitch extends StatelessWidget {
  const _ModeSwitch({required this.mode, required this.onMode});

  final QyraMode mode;
  final ValueChanged<QyraMode> onMode;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final dark = Theme.of(context).brightness == Brightness.dark;
    const modes = QyraMode.values;

    // 必须给固定宽度：Row 里的子项是无限宽约束，LayoutBuilder 会拿到 Infinity，
    // 指示块的 width 也就成了无穷大（真机上直接断言失败）。
    return SizedBox(
      width: 156,
      child: Container(
      height: 34,
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(999),
        color: dark ? Colors.white.withValues(alpha: 0.06) : Colors.black.withValues(alpha: 0.04),
        border: Border.all(width: 0.8, color: scheme.outlineVariant.withValues(alpha: 0.7)),
      ),
      child: LayoutBuilder(
        builder: (context, c) {
          final segWidth = c.maxWidth / modes.length;
          return Stack(
            children: [
              AnimatedAlign(
                alignment: mode == modes.first ? Alignment.centerLeft : Alignment.centerRight,
                duration: AppMotion.emphasized,
                curve: AppMotion.std,
                child: AnimatedContainer(
                  duration: AppMotion.emphasized,
                  curve: AppMotion.std,
                  width: segWidth,
                  height: c.maxHeight,
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(999),
                    gradient: LinearGradient(colors: mode.gradient),
                  ),
                ),
              ),
              Row(
                children: [
                  for (final m in modes)
                    Expanded(
                      child: Semantics(
                        button: true,
                        selected: m == mode,
                        label: m.label,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () => onMode(m),
                          child: Center(
                            child: AnimatedDefaultTextStyle(
                              duration: AppMotion.quick,
                              style: TextStyle(
                                fontSize: 12.5,
                                fontWeight: m == mode ? FontWeight.w600 : FontWeight.w500,
                                color: m == mode ? Colors.white : scheme.onSurfaceVariant,
                              ),
                              child: Text(m.shortLabel),
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ],
          );
        },
      ),
      ),
    );
  }
}

/// 状态胶囊：模式名 + 真实状态。颜色只表达"是否可用"，不用绿点伪装。
class _StatusPill extends StatelessWidget {
  const _StatusPill({required this.mode});

  final QyraMode mode;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: mode.statusDetail,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 6,
            height: 6,
            decoration: const BoxDecoration(color: Color(0xFFF5A524), shape: BoxShape.circle),
          ),
          const SizedBox(width: 5),
          Flexible(
            child: AnimatedSwitcher(
              duration: AppMotion.quick,
              child: Text(
                '${mode.shortLabel} · ${mode.status}',
                key: ValueKey(mode),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                textAlign: TextAlign.end,
                style: AppType.monoSmall(color: Theme.of(context).colorScheme.onSurfaceVariant),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _SendButton extends StatefulWidget {
  const _SendButton({required this.gradient, required this.onTap});

  final List<Color> gradient;
  final VoidCallback onTap;

  @override
  State<_SendButton> createState() => _SendButtonState();
}

class _SendButtonState extends State<_SendButton> {
  var _pressed = false;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      label: '发送',
      child: AnimatedScale(
        scale: _pressed ? 0.92 : 1.0,
        duration: AppMotion.press,
        curve: AppMotion.glide,
        child: GestureDetector(
          onTapDown: (_) => setState(() => _pressed = true),
          onTapCancel: () => setState(() => _pressed = false),
          onTapUp: (_) => setState(() => _pressed = false),
          onTap: widget.onTap,
          child: AnimatedContainer(
            duration: AppMotion.emphasized,
            curve: AppMotion.std,
            width: 42,
            height: 42,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              gradient: LinearGradient(colors: widget.gradient),
            ),
            child: const Icon(Icons.arrow_upward_rounded, size: 20, color: Colors.white),
          ),
        ),
      ),
    );
  }
}

/// 功能入口：图标 + 文字，等分一行，触控高度 40。
class _ActionChip extends StatelessWidget {
  const _ActionChip({required this.icon, required this.label, required this.onTap});

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Expanded(
      child: InkWell(
        borderRadius: AppShape.radiusSm,
        onTap: onTap,
        child: SizedBox(
          height: 40,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(icon, size: 17, color: scheme.onSurfaceVariant),
              const SizedBox(height: 2),
              Text(
                label,
                style: TextStyle(fontSize: 10.5, height: 1.1, color: scheme.onSurfaceVariant),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// 消息气泡：首现上移 8dp + 淡入，前 8 条错峰 30ms。
class _Bubble extends StatelessWidget {
  const _Bubble({required this.message, required this.index});

  final QyraMessage message;
  final int index;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final mine = message.fromUser;
    final g = (message.mode ?? QyraMode.deepSeek).gradient;
    final delay = Duration(
      milliseconds: (index < AppMotion.staggerLimit ? index : AppMotion.staggerLimit) *
          AppMotion.stagger.inMilliseconds,
    );

    final bubble = Container(
      constraints: const BoxConstraints(maxWidth: 520),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 11),
      decoration: BoxDecoration(
        borderRadius: AppShape.radiusLg,
        color: mine
            ? g.first.withValues(alpha: 0.90)
            : (Theme.of(context).brightness == Brightness.dark
                ? Colors.white.withValues(alpha: 0.06)
                : Colors.white.withValues(alpha: 0.85)),
        border: Border.all(
          width: 0.8,
          color: mine ? g.last.withValues(alpha: 0.35) : scheme.outlineVariant.withValues(alpha: 0.5),
        ),
      ),
      child: Text(
        message.text,
        style: TextStyle(
          fontSize: 14,
          height: 1.62,
          color: mine ? Colors.white : scheme.onSurface,
        ),
      ),
    );

    return _RiseIn(
      delay: delay,
      child: Padding(
        padding: const EdgeInsets.only(bottom: QyraBrand.gapMd),
        child: Row(
          mainAxisAlignment: mine ? MainAxisAlignment.end : MainAxisAlignment.start,
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            if (!mine) ...[
              const QyraMark(size: 24),
              const SizedBox(width: QyraBrand.gapSm),
            ],
            Flexible(child: bubble),
          ],
        ),
      ),
    );
  }
}

class _RiseIn extends StatefulWidget {
  const _RiseIn({required this.child, required this.delay});

  final Widget child;
  final Duration delay;

  @override
  State<_RiseIn> createState() => _RiseInState();
}

class _RiseInState extends State<_RiseIn> with SingleTickerProviderStateMixin {
  late final AnimationController _c = AnimationController(
    vsync: this,
    duration: AppMotion.standard,
  );

  late final Animation<double> _t = CurvedAnimation(parent: _c, curve: AppMotion.enter);
  var _started = false;

  // MediaQuery 只能在 didChangeDependencies 之后读。
  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_started) return;
    _started = true;
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      _c.value = 1;
    } else {
      Timer(widget.delay, () {
        if (mounted) _c.forward();
      });
    }
  }

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: _t,
      builder: (context, child) => Opacity(
        opacity: _t.value.clamp(0.0, 1.0),
        child: Transform.translate(
          offset: Offset(0, AppMotion.rise * (1 - _t.value)),
          child: child,
        ),
      ),
      child: widget.child,
    );
  }
}

/// 思考中：三颗呼吸点，颜色取当前模式。
class _ThinkingBubble extends StatefulWidget {
  const _ThinkingBubble({required this.mode});

  final QyraMode mode;

  @override
  State<_ThinkingBubble> createState() => _ThinkingBubbleState();
}

class _ThinkingBubbleState extends State<_ThinkingBubble> with SingleTickerProviderStateMixin {
  late final AnimationController _c = AnimationController(
    vsync: this,
    duration: AppMotion.breath,
  )..repeat();

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final dot = widget.mode.gradient.last;
    return Padding(
      padding: const EdgeInsets.only(bottom: QyraBrand.gapMd),
      child: Row(
        children: [
          const QyraMark(size: 24),
          const SizedBox(width: QyraBrand.gapSm),
          AnimatedBuilder(
            animation: _c,
            builder: (context, _) => Row(
              children: List.generate(3, (i) {
                final phase = (_c.value + i * 0.18) % 1.0;
                final a = 0.25 + 0.55 * (0.5 + 0.5 * math.sin(phase * math.pi * 2));
                return Container(
                  margin: const EdgeInsets.only(right: 5),
                  width: 6,
                  height: 6,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    color: dot.withValues(alpha: a),
                  ),
                );
              }),
            ),
          ),
        ],
      ),
    );
  }
}
