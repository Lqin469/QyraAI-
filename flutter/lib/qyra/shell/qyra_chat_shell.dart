// 对话页 —— QyraAI 2.1 的**唯一主界面**。
//
// 版式变化（2.1）：取消了底部 Tab 栏。手机与平板共用同一个「一体化容器」——
// 容器内自上而下是：模式段控 + 后端状态、输入框 + 发送键、四个功能入口。
// 工作台 / 终端 / 设置不再是平行 Tab，而是从容器内的入口打开的覆盖页（由宿主承载）。
//
// 双模式：
//   · 内置 DeepSeek —— 走内置引擎对话；
//   · AiQyll       —— 同一套引擎，另外多一条本机终端与执行（终端在原生页）。
// 2.8 起两者**共用同一把密钥与同一个模型**，差别只在"要不要动手"。
// 两种模式共用同一套版式与组件，只在**强调色、状态文案、空状态预设**三处体现差异，
// 保证「统一视觉 + 模式可辨」。
//
// 状态一律如实：内置引擎是真接口（真 SSE、真错误码），本机终端是真 shell，
// 所以状态写「已接入 / 就绪」；没做的事（Alpine 容器、远程 SSH）不再写进界面文案。
//
// 多模态输入（本轮新增）：
//   · 输入框左侧「+」玻璃按钮 → 向上弹出毛玻璃菜单（相册多选 / 拍照 / 选文件）；
//   · 选中的附件以 64dp 缩略卡横向排在输入容器正上方（容器外），可单个移除，
//     图片可全屏预览；
//   · 发送键分空态（禁用、灰底）与激活态（渐变 + 呼吸光晕）；
//   · 附件只活在内存里：发送后清空，回执只如实写「已附带 N 个附件（未上传）」。
//
// 2.4 输入链路（本轮新增）：
//   · 第三项「文件」走宿主 SAF，白名单 / 20 MB 单文件 / 60 MB 单批三道闸门在
//     `input/qyra_document_picker.dart`；
//   · 草稿：输入 400ms 防抖落盘、失焦与销毁立即 flush、发送即清空；
//   · 平板支持宿主推送的跨 App 拖拽（`dragState` / `filesDropped`），
//     手机档完全不出现拖拽痕迹；
//   · 菜单展开前先量上方空间，放不下就压成可滚动，连一项都放不下就只提示。
//
// 2.5 版式（本轮）—— 输入坞拆成三段，只留容器一个实体：
//   · 状态胶囊（24dp，容器右上）→ 附件条（64dp 卡，与容器左缘对齐）→ 容器；
//   · 容器里只剩「+ / 输入框 / 发送」，单行 54dp，且**不做背景模糊**：
//     TextField + imePadding 下每帧重采样整块玻璃会把这页压进 30fps 区间；
//   · 胶囊只有 Warn 点、不装绿灯；模型名只进 `Semantics` label，视觉上交给
//     顶栏与抽屉的快捷卡，不再在界面里占一行；
//   · 空态居中并收窄到 400 / 480，标题 26sp w600 + 品牌渐变刷，副标题补上状态；
//   · 用户气泡改用模式双色渐变，与发送键、顶栏同一支笔。

import 'dart:async';
import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';

import 'package:dsh_app/ui/theme/glass.dart';
import 'package:dsh_app/ui/theme/motion.dart';
import 'package:dsh_app/ui/theme/shapes.dart';
import 'package:dsh_app/ui/theme/surfaces.dart';
import 'package:dsh_app/ui/theme/typography.dart';

import '../engine/qyra_deepseek.dart';
import '../input/qyra_document_picker.dart';
import '../input/qyra_draft_store.dart';
import '../theme/qyra_brand.dart';
import '../widgets/qyra_attachment_strip.dart';
import '../widgets/qyra_mark.dart';
import '../widgets/qyra_picture_viewer.dart';
import 'qyra_session_store.dart';

/// 输入容器的最大宽度。
///
/// 内容区沿用 [QyraBrand.maxContentWidth]（860，读气泡更舒展）；输入容器收窄到
/// 720，让「打字」这一动作的视线跨度不超过一行 40 个等宽字符。数值与平板断点
/// 同档只是巧合，语义上它不是断点，所以不复用 [QyraBrand.tabletBreakpoint]。
const double _composerMaxWidth = 720;

/// 空态的最大宽度。预设卡的宽度跟着它走（不再是无约束全宽）。
///
/// 400 / 480 不是断点：手机档的 400 是「26sp 标题两行放得下、预设卡又不显得空」
/// 的实测值；平板手更远，放宽到 480，让三张卡的点击面积不至于太小。
const double _emptyPhoneWidth = 400;
const double _emptyTabletWidth = 480;

/// `AnimatedSize` 专用时长。
///
/// 不能直接传 [AppMotion.of]：系统「移除动画」时它会归零，而零时长会让
/// `RenderAnimatedSize` 在自己的 `performLayout` 里同步 `markNeedsLayout`，
/// 框架直接断言 "A RenderAnimatedSize was mutated in its own performLayout"。
/// 1ms 在观感上同样是瞬变，但要走一帧，不会自伤。
Duration _sizeDuration(BuildContext context, Duration token) =>
    AppMotion.reduced(context) ? const Duration(milliseconds: 1) : token;

/// 运行模式。两种模式对应两条完全不同的执行链路。
enum QyraMode {
  /// 内置 DeepSeek：不落地容器，模型与推理都在应用内置引擎里。
  deepSeek(
    id: 'deepseek',
    label: '内置 DeepSeek',
    shortLabel: 'DeepSeek',
    caption: '内置引擎 · 无需容器',
    // 2.5 起内置引擎就是真接口了（SSE 流式、真实错误码），宿主顶栏也写着
    // 「已接入」。这里继续挂「未接入」会让同一屏上出现两种说法。
    status: '已接入',
    statusDetail: '内置引擎走真实接口，需在「设置 → 连接与密钥」填 API Key',
  ),

  /// AiQyll：多了本机终端与执行，模型链路与 DeepSeek 共用同一套。
  aiQyll(
    id: 'aiqyll',
    label: 'AiQyll',
    shortLabel: 'AiQyll',
    // 2.8：删掉「容器 / 远程执行」这两个词 —— 它们描述的是一台还没跑的 Alpine
    // 与还没接的 SSH。caption 是空态里最显眼的一行，写没做的事等于骗人。
    caption: '本机终端 · 文件操作',
    // 默认模式。它的定位是"动手执行"，状态只描述现在能干什么。
    status: '就绪',
    statusDetail: '本机终端与文件操作',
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
            (Icons.terminal_rounded, '看看工作目录里有什么', 'ls / df / id 一条命令看清环境'),
            (Icons.folder_open_rounded, '读一遍项目文件', 'cat 与 grep 直接看源码和日志'),
            (Icons.difference_rounded, '审一遍最近的改动', '读 git diff，指出风险并给最小修复'),
          ],
      };
}

/// 与宿主（Kotlin/Compose）之间的最小通道。
///
/// 只做六件事：请求打开某个覆盖页、把模式变更同步给宿主（宿主据此给页面头部换色）、
/// 请宿主拉起系统文件选择器、拉一次模型参数、回报「真的清空了 N 条」、把会话清单
/// 推给宿主。宿主 → Dart 的八条推送（模式、参数、拖拽状态、拖拽落地、清空会话、
/// 打开会话、新建会话、删除会话）都收敛在 [bindHostListener] 里 —— **同一个 channel
/// 只能挂一个 `setMethodCallHandler`**，分成几个 bind 方法会互相顶掉，只剩最后一个生效。
/// 单测环境没有宿主，调用会抛 MissingPluginException，这里统一吞掉。
///
/// 两个方向走两条 channel，别混：接收用的是老的 `qyra/host`（宿主已经在那里发），
/// 回传用 `qyra/session`（宿主在那边等 `cleared` 与 `sessions`）。改错方向等于这条链
/// 断在中间，用户点 ⊕ 只会看到一次按压缩放、没有任何结果。
class QyraHost {
  const QyraHost();

  static const MethodChannel _channel = MethodChannel('qyra/host');

  /// 回传通道（Dart → 宿主）。两条消息：`cleared`（清了 N 条）与 `sessions`（会话清单）。
  static const MethodChannel _sessionChannel = MethodChannel('qyra/session');

  Future<void> openPanel(String panel) async {
    try {
      await _channel.invokeMethod<void>('openPanel', {'panel': panel});
    } on MissingPluginException {
      // 单测 / 独立预览：没有宿主，忽略。
    } on PlatformException {
      // 宿主没实现该方法，同样是可忽略的降级。
    }
  }

  /// 请宿主拉起系统文件选择器（SAF），最多带回 [maxCount] 个文件。
  ///
  /// 过滤与文案在 [QyraDocumentPicker] 里，这里只负责转发，方便页面层通过
  /// 一个注入点（[QyraChatShell.picker]）替换掉整条链路做单测。
  Future<QyraDocumentPick> pickFiles({required int maxCount}) =>
      const QyraDocumentPicker().pick(maxCount: maxCount);

  /// 告诉宿主「确实清掉了 N 条消息」，回执胶囊由宿主画在顶栏下沿。
  ///
  /// **count <= 0 一律不发**：宿主靠这条消息决定弹不弹回执，回一条 0 会让它弹
  /// 一句「0 条未保存」，比不弹更像出事了。Dart 侧也不自己弹 toast —— 两边各弹
  /// 一次就是重复，而且顶栏下沿那个位置本页画不到。
  Future<void> notifySessionCleared(int count) async {
    if (count <= 0) return;
    try {
      await _sessionChannel.invokeMethod<void>('cleared', {'count': count});
    } on MissingPluginException {
      // 单测 / 独立预览：没有宿主，忽略。
    } on PlatformException {
      // 宿主没实现该方法，同样是可忽略的降级。
    }
  }

  /// 把整份会话清单推给宿主（侧边抽屉据此画列表）。
  ///
  /// 每个 item 的键名与类型是两边约好的契约：`id` / `title` / `updatedAt`（ms）/
  /// `count`（消息条数）/ `modeId`。宿主按名字取，多一个少一个都只是它少显示一行，
  /// 但**顺序**按 updatedAt 倒序由这里保证 —— 让 Kotlin 再排一次就会出现两套时间源。
  ///
  /// 单测环境没有宿主，与 [notifySessionCleared] 同一套吞法。
  Future<void> notifySessions({
    required List<Map<String, Object?>> items,
    required String activeId,
  }) async {
    try {
      await _sessionChannel.invokeMethod<void>('sessions', {'items': items, 'activeId': activeId});
    } on MissingPluginException {
      // 单测 / 独立预览：没有宿主，忽略。
    } on PlatformException {
      // 宿主没实现该方法，同样是可忽略的降级。
    }
  }

  /// 宿主 → Dart 的全部推送。**合并成一个 handler**，见类注释。
  ///
  /// 回调都可空：页面只关心其中几条时不必写空函数。
  void bindHostListener({
    void Function(QyraMode mode)? onMode,
    void Function(QyraModelConfig config)? onConfig,
    void Function(QyraDropState state)? onDragState,
    void Function(QyraDroppedFiles dropped)? onFilesDropped,
    void Function()? onClearSession,
    void Function(String id)? onOpenSession,
    void Function()? onNewSession,
    void Function(String id)? onDeleteSession,
    void Function(String id, String title)? onRenameSession,
    void Function(String id, bool pinned)? onSetPinned,
    void Function(List<String> ids)? onDeleteSessions,
    /// 2.8：宿主「技能」页把一段提示词送进输入框。
    void Function(String text)? onInsertText,
  }) {
    _channel.setMethodCallHandler((call) async {
      switch (call.method) {
        case 'mode':
          final id = call.arguments;
          if (id is String && onMode != null) {
            onMode(QyraMode.values.firstWhere(
              (m) => m.id == id,
              orElse: () => QyraMode.aiQyll,
            ));
          }
        case 'config':
          final config = QyraModelConfig.from(call.arguments);
          if (config != null) onConfig?.call(config);
        case 'dragState':
          final map = _asStringMap(call.arguments);
          if (map != null && onDragState != null) {
            onDragState(
              QyraDropState(
                entered: map['state'] == 'entered',
                count: _asInt(map['count']),
              ),
            );
          }
        case 'filesDropped':
          final map = _asStringMap(call.arguments);
          if (map != null && onFilesDropped != null) {
            onFilesDropped(QyraDroppedFiles.from(map));
          }
        // 顶栏 ⊕ → 「开新会话」。无参数：宿主并不知道有没有消息，判断在 Dart 侧。
        case 'clearSession':
          onClearSession?.call();
        // 抽屉点某一条 → 切过去。arguments 是会话 id。
        case 'openSession':
          final id = call.arguments;
          if (id is String && id.isNotEmpty) onOpenSession?.call(id);
        // 抽屉的「新对话」→ 与 ⊕ 不同：这里要**真的**建一条新会话留档。
        case 'newSession':
          onNewSession?.call();
        // 抽屉长按删除。arguments 是会话 id。
        case 'deleteSession':
          final id = call.arguments;
          if (id is String && id.isNotEmpty) onDeleteSession?.call(id);
        // 2.8：重命名。arguments 是 `{id, title}` —— 两个值，裸 String 传不了。
        case 'renameSession':
          final map = _asStringMap(call.arguments);
          if (map != null) {
            final id = map['id'];
            final title = map['title'];
            if (id is String && id.isNotEmpty && title is String) {
              onRenameSession?.call(id, title);
            }
          }
        // 2.8：置顶。arguments 是 `{id, pinned}`。
        case 'setSessionPinned':
          final map = _asStringMap(call.arguments);
          if (map != null) {
            final id = map['id'];
            if (id is String && id.isNotEmpty) {
              onSetPinned?.call(id, map['pinned'] == true);
            }
          }
        // 2.8：批量删除。arguments 是 id 数组。
        case 'deleteSessions':
          final raw = call.arguments;
          if (raw is List) {
            final ids = <String>[
              for (final entry in raw)
                if (entry is String && entry.isNotEmpty) entry,
            ];
            // 空数组不往下传：一次"什么都没删"的调用会让宿主以为批量成功了。
            if (ids.isNotEmpty) onDeleteSessions?.call(ids);
          }
        // 2.8：技能包 → 输入框。arguments 是提示词正文（裸 String）。
        case 'insertText':
          final text = call.arguments;
          if (text is String && text.isNotEmpty) onInsertText?.call(text);
        default:
          break;
      }
      return null;
    });
  }

  /// 只关心模式变更时的薄封装。
  ///
  /// 保留它是因为调用点曾经只有这一个；转发到 [bindHostListener] 而不是自己再
  /// 挂一次 handler，否则第二次调用会把第一次的注册顶掉。
  void bindModeListener(void Function(QyraMode mode) onMode) =>
      bindHostListener(onMode: onMode);

  /// 启动时向宿主拉一次当前模式。
  /// 宿主可能带着 `-e mode aiqyll` 之类的启动参数起来，Flutter 侧必须跟它对齐，
  /// 否则会出现"宿主徽标是 AiQyll、对话页却是 DeepSeek"的割裂。
  Future<QyraMode?> fetchMode() async {
    try {
      final id = await _channel.invokeMethod<String>('getMode');
      if (id == null) return null;
      return QyraMode.values.firstWhere((m) => m.id == id, orElse: () => QyraMode.aiQyll);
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

  /// 启动时拉一次模型参数。2.5 起模型名不再画在界面上（顶栏与抽屉的快捷卡
  /// 承担了展示），它只进状态胶囊的读屏标签 —— 所以「拿到就给读屏用，
  /// 拿不到就什么都不说」，不会出现界面里凭空多一句 `deepseek-chat`。
  Future<QyraModelConfig?> fetchConfig() async {
    try {
      final raw = await _channel.invokeMethod<Object?>('getConfig');
      return QyraModelConfig.from(raw);
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }

  static Map<Object?, Object?>? _asStringMap(Object? raw) {
    if (raw is Map) return raw.cast<Object?, Object?>();
    return null;
  }

  static int _asInt(Object? raw) {
    if (raw is int) return raw;
    if (raw is num) return raw.toInt();
    return 0;
  }
}

/// 模型与采样参数（宿主 `getConfig` / `config` 推送的同一套结构）。
///
/// 页面只用 [model] 拼状态胶囊的读屏标签；其余字段一并解析出来，是因为宿主推送时总会带上，
/// 丢掉反而让人误以为参数没同步。
@immutable
class QyraModelConfig {
  const QyraModelConfig({
    required this.model,
    required this.temperature,
    required this.topP,
    required this.maxTokens,
    required this.contextLength,
    required this.apiKey,
    required this.baseUrl,
  });

  final String model;
  final double temperature;
  final double topP;
  final int maxTokens;
  final int contextLength;
  final String apiKey;
  final String baseUrl;

  /// 解析宿主的 Map。字段缺失就用中性默认值 —— 参数面板还没保存过时宿主可能
  /// 只回一个空 Map，这种情况不该被当成「没有模型」而整块不显示。
  static QyraModelConfig? from(Object? raw) {
    if (raw is! Map) return null;
    final map = raw.cast<Object?, Object?>();
    return QyraModelConfig(
      model: map['model'] is String ? map['model'] as String : '',
      temperature: _toDouble(map['temperature'], 0.7),
      topP: _toDouble(map['topP'], 0.95),
      maxTokens: _toInt(map['maxTokens'], 0),
      contextLength: _toInt(map['contextLength'], 0),
      apiKey: map['apiKey'] is String ? map['apiKey'] as String : '',
      baseUrl: map['baseUrl'] is String ? map['baseUrl'] as String : '',
    );
  }

  static double _toDouble(Object? raw, double fallback) {
    if (raw is num) return raw.toDouble();
    return fallback;
  }

  static int _toInt(Object? raw, int fallback) {
    if (raw is int) return raw;
    if (raw is num) return raw.toInt();
    return fallback;
  }
}

/// 宿主推送的拖拽状态（`dragState`）。
@immutable
class QyraDropState {
  const QyraDropState({required this.entered, required this.count});

  /// 拖拽是否在窗口内。`exited` 时 [count] 无意义。
  final bool entered;

  /// 当前拖着的文件个数。用来判断「放下去会不会超 9 个」。
  final int count;
}

/// 宿主推送的拖拽落地（`filesDropped`）。
@immutable
class QyraDroppedFiles {
  const QyraDroppedFiles({required this.files, required this.rejected});

  final List<QyraAttachment> files;

  /// 宿主侧就拒掉的（太大、读不到、类型不支持），只带文件名用于提示。
  final List<String> rejected;

  static QyraDroppedFiles from(Map<Object?, Object?> map) {
    final files = <QyraAttachment>[];
    final raw = map['files'];
    if (raw is List) {
      for (final entry in raw) {
        final item = QyraDocumentPicker.attachmentFrom(entry);
        if (item != null) files.add(item);
      }
    }
    final rejected = <String>[];
    final rawRejected = map['rejected'];
    if (rawRejected is List) {
      for (final entry in rawRejected) {
        if (entry is Map) {
          final name = entry['name'];
          if (name is String && name.isNotEmpty) rejected.add(name);
        } else if (entry is String && entry.isNotEmpty) {
          rejected.add(entry);
        }
      }
    }
    return QyraDroppedFiles(files: files, rejected: rejected);
  }
}

/// 多模态输入的选择器。
///
/// 抽成一层薄封装的三个理由：
///   1. 单测可以注入假实现，完全绕开平台通道（image_picker 在 flutter_test 里
///      没有宿主，一调就 MissingPluginException）；
///   2. 把「用户取消 / 系统拒绝 / 文件被回收」这些异常统一收敛成空结果，
///      页面层不必到处 try，也不会为了取消弹一句错；
///   3. 将来加 file_picker（任意文件）或自研相机时，只改这里，不动对话页。
class QyraAttachmentPicker {
  const QyraAttachmentPicker();

  /// 任意文件（文档 / 代码 / 压缩包）多选，走宿主通道。
  ///
  /// 与相册、相机走同一个注入点，是为了让页面层只有一个可替换的依赖：单测里
  /// 覆写这一个方法，就能同时验证「图片附件条」和「文件附件条」。
  Future<QyraDocumentPick> pickFiles({required int maxCount}) =>
      const QyraDocumentPicker().pick(maxCount: maxCount);

  /// 相册多选。用户取消或读取失败一律返回空列表。
  Future<List<QyraAttachment>> pickImages() async {
    try {
      // Android 13+ 走系统 Photo Picker，13 以下走 ACTION_GET_CONTENT：
      // 两条路都不需要读存储权限。
      final files = await ImagePicker().pickMultiImage();
      return [for (final file in files) _toAttachment(file)];
    } catch (error, stack) {
      // 相册被系统回收 / 权限被拒 / 通道异常：对用户静默退化，但必须留日志 ——
      // 这里曾经把「拿不到 activity result」（BUG-01）吞得一点痕迹都没有。
      debugPrint('[qyra] pickMultiImage failed: $error\n$stack');
      return const <QyraAttachment>[];
    }
  }

  /// 拍照。取消或失败返回 null。
  Future<QyraAttachment?> pickCamera() async {
    try {
      final file = await ImagePicker().pickImage(
        source: ImageSource.camera,
        // 手机直出 4000px 的图对「看清一段报错截图」毫无帮助，只会拖慢解码与发送。
        maxWidth: 2048,
        imageQuality: 86,
      );
      return file == null ? null : _toAttachment(file);
    } catch (error, stack) {
      // 没有相机 / 用户拒绝授权 / 通道异常：同样静默，同样留日志。
      debugPrint('[qyra] pickImage(camera) failed: $error\n$stack');
      return null;
    }
  }

  static const Set<String> _imageExtensions = {
    '.jpg',
    '.jpeg',
    '.png',
    '.heic',
    '.heif',
    '.webp',
    '.gif',
    '.bmp',
  };

  QyraAttachment _toAttachment(XFile file) {
    return QyraAttachment(
      path: file.path,
      name: _baseName(file),
      isImage: _looksLikeImage(file.path),
    );
  }

  static String _baseName(XFile file) {
    if (file.name.isNotEmpty) return file.name;
    final parts = file.path.split(RegExp(r'[\\/]'));
    return parts.isEmpty ? file.path : parts.last;
  }

  /// 靠扩展名判图：image_picker 拿不到 MIME，而相机产物永远是图片，
  /// 相册多选在 Android 上也只会返回图片，所以扩展名足够。
  static bool _looksLikeImage(String path) {
    final lower = path.toLowerCase();
    return _imageExtensions.any(lower.endsWith);
  }
}

/// 消息气泡。
class QyraMessage {
  QyraMessage({required this.id, required this.fromUser, required this.text, this.mode});

  final int id;
  final bool fromUser;
  final String text;

  /// 该条消息属于哪个模式（切换模式后旧消息仍标原模式，避免混淆）。
  final QyraMode? mode;

  /// 流式输出用：同一条消息每来一段就换一次正文。
  ///
  /// 不可变 + copyWith 而不是把 text 改成可变字段：列表项重建时 Flutter 靠
  /// 引用比较判断"要不要重绘这一行"，就地改字段会让新正文在旧引用上，
  /// 上层根本收不到变化 —— 表现是"流完了但气泡还是空的"。
  QyraMessage copyWith({String? text}) =>
      QyraMessage(id: id, fromUser: fromUser, text: text ?? this.text, mode: mode);
}

class QyraChatShell extends StatefulWidget {
  const QyraChatShell({
    super.key,
    this.host = const QyraHost(),
    this.picker = const QyraAttachmentPicker(),
    this.initialDraft = '',
    this.saveDraft = QyraDraftStore.save,
    this.initialMode = QyraMode.aiQyll,
  });

  final QyraHost host;

  /// 多模态输入的选择器。默认走 image_picker + 宿主文件通道，单测注入假实现。
  final QyraAttachmentPicker picker;

  /// 冷启动时恢复的草稿。由 `main()` 在 `runApp` 之前读好传进来 —— 页面自己
  /// 异步读会让输入框先空着再"啪"地出现一段文字，很像 bug。
  final String initialDraft;

  /// 草稿落盘函数。抽成函数而不是直接调静态方法，是为了单测能塞一个内存实现，
  /// 不必去 mock 平台通道（SharedPreferences 在 flutter_test 里没有宿主）。
  final Future<void> Function(String text) saveDraft;

  /// 首帧的模式。默认 AiQyll；测试用它把页面钉在某个模式上，
  /// 免得以后调默认值把一堆断言全打翻。
  final QyraMode initialMode;

  @override
  State<QyraChatShell> createState() => _QyraChatShellState();
}

class _QyraChatShellState extends State<QyraChatShell>
    with WidgetsBindingObserver, SingleTickerProviderStateMixin {
  final _composer = TextEditingController();
  final _composerFocus = FocusNode();
  final _scroll = ScrollController();
  final _messages = <QyraMessage>[];

  /// 待发送附件，只在内存里活一次（本轮不做持久化与上传）。
  final _attachments = <QyraAttachment>[];

  /// 「+」按钮与弹出菜单之间的锚点。用 LayerLink 而不是测量 RenderBox：
  /// 菜单挂在页面级 Stack 上，靠 follower 跟着容器左上角走，容器高度变化
  /// （输入框换行、附件条展开）时菜单自动跟随，不需要任何 post-frame 测量。
  final _dockLink = LayerLink();

  /// 只为了量一次「坞顶离屏幕顶有多远」—— 菜单要向上弹，得先知道上面还有
  /// 多少空间，否则键盘弹起 + 横屏时菜单会被顶出屏幕。LayerLink 拿不到坐标，
  /// 所以这里额外挂一个 GlobalKey。
  final _dockKey = GlobalKey();

  var _nextId = 0;
  var _pending = false;
  late var _mode = widget.initialMode;

  /// 宿主当前的模型名。空串表示还没拿到（或宿主没配）；此时胶囊的读屏标签
  /// 只读「模式 + 状态 + 模型与参数」，不编一个模型名出来。
  var _model = '';

  /// 宿主推来的完整配置：模型 id / 温度 / Top-P / 最大 Token / 密钥 / Base URL。
  ///
  /// 2.5 之前这里只留了 `_model` 一个字符串，因为页面不发请求，模型名只用来拼读屏标签。
  /// 现在内置 DeepSeek 是真发请求的，密钥与采样参数都得在 Dart 侧拿得到 ——
  /// 但**仍然只有宿主持久化**：Dart 不写盘、不上传，进程结束就丢。
  QyraModelConfig _config = const QyraModelConfig(
    model: '',
    temperature: 0.7,
    topP: 0.95,
    maxTokens: 0,
    contextLength: 0,
    apiKey: '',
    baseUrl: '',
  );

  /// 内置 DeepSeek 引擎。页面级单例：切模式/清空会话时 [QyraDeepSeekEngine.abort] 要真掐断。
  final _engine = QyraDeepSeekEngine();

  /// 当前这一条流。清空会话、切模式、退出页面都要取消它，否则旧回复会继续往
  /// 新会话的气泡里塞字。
  StreamSubscription<String>? _replyStream;

  /// 正在流式输出的那条消息在 [_messages] 里的下标；null = 当前没有流。
  int? _streamingIndex;

  /// 密钥与模型都填了才算"发得出去"。只在 deepSeek 链路下有意义。
  bool get _engineReady =>
      _config.apiKey.trim().isNotEmpty && _config.model.trim().isNotEmpty;

  /// 空态副标题的一句话状态。
  ///
  /// 绝不写"已接入"这种完成时：密钥配好只代表**参数齐了**，能不能通要真发一次才知道。
  /// 所以这里写「已配置密钥」，把"是否真的通"留给发送后的错误提示去回答。
  String get _statusLine => switch (_mode) {
        QyraMode.deepSeek =>
          _engineReady ? '内置 DeepSeek · 已配置密钥' : '内置 DeepSeek · 未配置密钥',
        QyraMode.aiQyll => '${_mode.caption} · ${_mode.status}',
      };

  /// 状态胶囊里的短状态（24dp 高只放得下四五个字）。
  String get _statusShort => switch (_mode) {
        QyraMode.deepSeek => _engineReady ? '已配置' : '未配置',
        QyraMode.aiQyll => _mode.status,
      };

  /// 菜单逻辑开关（用于遮罩与动画目标）。
  var _menuOpen = false;

  /// 菜单是否还在树上。收起动画要走完才卸载，所以与 [_menuOpen] 分开。
  var _menuMounted = false;

  /// 菜单可用高度（向上弹出时的天花板）。null = 没算过，按内容自然高度。
  double? _menuAvailable;

  /// 挂在菜单卡片上，用来实测它的真实高度。
  ///
  /// 为什么不用常量：菜单高度会随字号（textScale 1.5 能到 230dp）和字体 fallback
  /// 漂移，写死 173 会把新加的第三项裁掉。只在「从未量到」时才用 173 兜底。
  final _menuCardKey = GlobalKey();
  var _menuHeight = 0.0;
  var _menuHeightStale = true;
  TextScaler? _menuTextScaler;

  /// 发送键是否处于激活态（有文字或有附件）。由 [_refreshHasContent] 维护，
  /// 只在真假切换时 setState，避免每敲一个字都重建整棵树。
  var _hasContent = false;

  /// 宿主推来的拖拽状态（仅平板）。null = 没有拖拽在进行。
  QyraDropState? _dropState;
  Timer? _dropExitTimer;

  /// 草稿防抖。每敲一个字都写一次盘既没必要也会在低端机上掉帧。
  Timer? _draftTimer;
  static const Duration _draftDebounce = Duration(milliseconds: 400);

  /// 会话清单（含**当前**这一条的镜像）。
  ///
  /// 内存里这份是唯一的真身，磁盘与宿主抽屉都从它派生 —— 「当前会话」不是特例：
  /// 每次落盘前先用 [_messages] 重建活动条目，就不会出现「列表里的标题是旧的、
  /// 对话页里的气泡是新的」这种双份真相。
  var _sessions = <QyraSessionEntry>[];

  /// 当前活动会话 id。空串 = 还没恢复完（冷启动最初的几百毫秒）。
  var _activeId = '';

  /// 会话落盘防抖。与草稿同一档写法：流式输出时每来一段都落一次盘会把主线程写爆。
  Timer? _sessionTimer;
  static const Duration _sessionDebounce = Duration(milliseconds: 600);

  /// 冷启动恢复是否已完成。未完成时任何落盘都要放弃 —— 否则空列表会把历史覆盖掉。
  var _sessionsReady = false;

  /// 会话 id 的自增计数，见 [_newSessionId]。
  var _sessionSeq = 0;

  /// 「本版不支持预览」只提示一次：连续点五个文件弹五遍同一句话很烦。
  var _previewNoticeShown = false;

  /// 状态胶囊的透明度。加号菜单是**向上**弹的，正好盖住胶囊那一带；
  /// 不淡出的话菜单的半透明玻璃下会透出一层胶囊文字，看着像重影。
  ///
  /// 用 FadeTransition 而不是 AnimatedOpacity：胶囊位置在键盘弹起时每帧都在变，
  /// 交给图层做透明度，不必让它每次沉到 Widget 树里再判一遍。
  late final AnimationController _pillFade = AnimationController(
    vsync: this,
    duration: AppMotion.quick,
    value: 1,
  );

  /// 单条消息最多带 9 个附件：再多也看不清，且与菜单副标题的承诺保持一致。
  static const int _maxAttachments = 9;

  /// 演示回执的延时句柄。要留着引用：宿主点 ⊕ 清空时如果这条定时器还在飞，
  /// 480ms 后它会往**已经清空**的新会话里塞一条回执，用户看到"清了又冒出来"。
  Timer? _replyTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    // 先把草稿塞进去再挂监听：否则「赋值」本身会被当成一次用户输入，把刚读出来
    // 的草稿原样再存一遍。
    _composer.text = widget.initialDraft;
    _composer.addListener(_onComposerChanged);
    _composerFocus.addListener(_onComposerFocus);
    _refreshHasContent();

    // 宿主 → Dart 的五条推送合并注册（同一个 channel 只能有一个 handler）。
    widget.host.bindHostListener(
      onMode: (mode) {
        if (!mounted || mode == _mode) return;
        // 切模式等于换执行链路：正在跑的流必须停，否则 DeepSeek 的回复会继续
        // 写进切换后的 AiQyll 会话里，两条链路的文案混在一条气泡上。
        _cancelReplyStream();
        setState(() {
          _mode = mode;
          _pending = false;
        });
      },
      onConfig: (config) {
        if (!mounted) return;
        final before = _config;
        _config = config;
        // 只在"会影响界面/可发性"的字段变化时重建：温度滑块拖一次会推一整包，
        // 每次都 setState 会让整页跟着重绘。
        if (before.model != config.model ||
            before.apiKey != config.apiKey ||
            before.baseUrl != config.baseUrl) {
          setState(() => _model = config.model);
        }
      },
      onDragState: _onDragState,
      onFilesDropped: _onFilesDropped,
      onClearSession: _clearSession,
      onOpenSession: _openSession,
      onNewSession: _newSession,
      onDeleteSession: _deleteSession,
      // 2.8：宿主的长按动作面板新增三条。
      onRenameSession: _renameSession,
      onSetPinned: _setPinned,
      onDeleteSessions: _deleteSessions,
      onInsertText: _insertText,
    );
    // 先恢复历史会话，再谈别的：它只碰 `_messages` 与 `_mode`，不与上面几条推送
    // 争同一份状态（极端时序下 `_messages` 已非空就整段放弃，见 _loadSessions）。
    unawaited(_loadSessions());
    // 与宿主对齐初始模式（宿主可能由启动参数指定）。
    widget.host.fetchMode().then((mode) {
      if (!mounted || mode == null || mode == _mode) return;
      setState(() => _mode = mode);
    });
    // 配置要拉一次：模型名进读屏标签，密钥/Base URL/采样参数给内置引擎用。
    widget.host.fetchConfig().then((config) {
      if (!mounted || config == null) return;
      final before = _config;
      _config = config;
      if (before.model != config.model ||
          before.apiKey != config.apiKey ||
          before.baseUrl != config.baseUrl) {
        setState(() => _model = config.model);
      }
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _composer.removeListener(_onComposerChanged);
    _composerFocus.removeListener(_onComposerFocus);
    _composerFocus.dispose();
    _dropExitTimer?.cancel();
    _pickWatchdog?.cancel();
    _replyTimer?.cancel();
    _sessionTimer?.cancel();
    // 先掐流再 dispose 控制器：流的回调里会 setState 并读 `_scroll`。
    _cancelReplyStream();
    // 关覆盖页 / 进程回收前把这一轮对话补落盘。必须在 `_cancelReplyStream` 之后：
    // 先落盘的话，还没停的流会继续往 `_messages` 里写，存下来的是一份半截正文。
    _persistSessions(immediate: true);
    _engine.dispose();
    _pillFade.dispose();
    // 页面被销毁（宿主关掉覆盖页 / 进程回收）时把最后一段文字落盘。
    // 先 flush 再 dispose controller，否则读不到 text。
    _flushDraft();
    _composer.dispose();
    _scroll.dispose();
    super.dispose();
  }

  /// 输入变化时只关心「空 → 非空」这一条边界，用来切发送键状态。
  void _onComposerChanged() {
    final next = _composer.text.trim().isNotEmpty || _attachments.isNotEmpty;
    if (next != _hasContent) setState(() => _hasContent = next);
    _scheduleDraftSave();
  }

  /// 失焦立即落盘：用户切走 / 收键盘时那一刻的文字才是最想留住的。
  void _onComposerFocus() {
    if (!_composerFocus.hasFocus) _flushDraft();
  }

  void _scheduleDraftSave() {
    _draftTimer?.cancel();
    _draftTimer = Timer(_draftDebounce, _flushDraft);
  }

  void _flushDraft() {
    _draftTimer?.cancel();
    _draftTimer = null;
    unawaited(widget.saveDraft(_composer.text));
  }

  /// 不 setState 的版本：给已经在 setState 里的地方复用。
  void _refreshHasContent() {
    _hasContent = _composer.text.trim().isNotEmpty || _attachments.isNotEmpty;
  }

  /// 收起菜单。只在真的展开时 setState，避免每帧都重建。
  void _closeMenu() {
    if (!_menuOpen) return;
    // 与菜单的收起同步把胶囊淡回来：两者用同一档时长，看起来是一次动作。
    _pillFade.forward();
    setState(() => _menuOpen = false);
  }

  void _toggleMenu() {
    if (_menuOpen) {
      _closeMenu();
    } else {
      _openMenu();
    }
  }

  /// 展开菜单前先量一下上方空间。
  ///
  /// 菜单是向上弹出的，高度约 165–230dp（三项 + 分隔线 + 字号）。键盘弹起后手机上
  /// 常常只剩一百多 dp，此时必须把菜单压成可滚动，而不是让它顶出屏幕 —— 顶出屏幕
  /// 的部分用户点不到，还会盖住输入框。
  void _openMenu() {
    final box = _dockKey.currentContext?.findRenderObject() as RenderBox?;
    final topInset = MediaQuery.maybePaddingOf(context)?.top ?? 0;
    double? available;
    if (box != null && box.hasSize) {
      available = box.localToGlobal(Offset.zero).dy - topInset - 8;
    }
    if (available != null && available < 96) {
      // 连一个菜单项都放不下：不弹，直接说清楚为什么。
      _notify('窗口太矮，先收起键盘');
      return;
    }
    setState(() {
      _menuOpen = true;
      _menuMounted = true;
      _menuAvailable = available;
    });
    // 菜单向上展开时会盖住胶囊：先把它淡出，避免玻璃下透出一层字。
    _pillFade.reverse();
    // 首帧之后才有 RenderBox 可量。false→true 这一次必须重测：中间可能旋转过、
    // 也可能调过字号，旧值已经不可信。
    _scheduleMenuMeasure();
  }

  /// 安排一次「帧后测量菜单高度」。
  void _scheduleMenuMeasure() {
    _menuHeightStale = true;
    if (!_menuMounted) return;
    WidgetsBinding.instance.addPostFrameCallback((_) => _measureMenuHeight());
  }

  /// 量菜单真实高度并缓存。
  ///
  /// 量到 0（还没布局 / 被压成 0 高）一律视为「未测量」，保留上一次的有效值：
  /// 拿 0 去参与判定会让 `available < 0+8` 恒假，等于永远不压缩。
  void _measureMenuHeight() {
    if (!mounted || !_menuHeightStale) return;
    final box = _menuCardKey.currentContext?.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize) return;
    final height = box.size.height;
    _menuHeightStale = false;
    if (height <= 0) return;
    if ((height - _menuHeight).abs() < 0.5) return;
    setState(() => _menuHeight = height);
  }

  /// 旋转：视口尺寸变了，菜单的自然高度与可用高度都要重算。
  @override
  void didChangeMetrics() {
    super.didChangeMetrics();
    _scheduleMenuMeasure();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // 胶囊淡出跟随系统的「移除动画」设置：归零时长时 AnimationController 会
    // 直接落位（它内部对 zero duration 有短路），不会像 AnimatedSize 那样自伤。
    _pillFade.duration = AppMotion.of(context, AppMotion.quick);
    // 字号变化**不会**触发 didChangeMetrics，只清那一处等于没修。
    final scaler = MediaQuery.textScalerOf(context);
    if (_menuTextScaler != scaler) {
      _menuTextScaler = scaler;
      _scheduleMenuMeasure();
    }
  }

  /// 菜单收起动画走完后由菜单自己回调，此时才能把它移出树。
  ///
  /// 双重护栏：如果用户在这中间又把菜单点开了（`_menuOpen` 已回到 true），
  /// 就不能卸载，否则会留下「看不见但吃掉全屏点击」的遮罩。
  void _unmountMenu() {
    if (!mounted || !_menuMounted || _menuOpen) return;
    setState(() => _menuMounted = false);
  }

  /// 正在等系统选择器的那一次调用。
  ///
  /// **绝不用于拦截，也不用于置灰菜单**：它曾经是 `if (_picking) return;` 的再入
  /// 闸门，结果把"宿主没回传 activity result"（BUG-01）从「一次可重试的卡顿」
  /// 放大成「界面永久点不动」。2.4 又把「等待期间置灰」试了一遍，同一个坑：
  /// 宿主不回调时用户点了没反应，菜单还停在展开态。
  ///
  /// 现在的分工：它只驱动**一句回执**（再点时提示「正在等待选择器返回…」，
  /// 不重复发请求），外加一个看门狗自己复位。菜单项的 enabled 与它无关。
  var _picking = false;

  /// 选择器看门狗。
  ///
  /// **90s，不是 12s/45s**：`pickFiles` 的 round-trip 天然包含「用户在系统选择器里
  /// 翻目录」的时间 —— 宿主必须等用户选完（或按返回）拿到 Activity result 才开始
  /// 拷贝、才回结果。阈值定短了会在每次正常挑选时误触发：解锁后用户再点，宿主那边
  /// 的 in-flight 还没落，回 `busy`，现场表现正好是我们要消灭的「点了没反应」。
  /// 90s 覆盖绝大多数真实挑选时长，真失联时用户本来也在等系统选择器。
  ///
  /// 三个入口（相册 / 拍照 / 文件）共用这一个值。
  Timer? _pickWatchdog;
  static const Duration _pickWatchdogDelay = Duration(seconds: 90);

  void _armPickWatchdog() {
    _pickWatchdog?.cancel();
    _pickWatchdog = Timer(_pickWatchdogDelay, () {
      if (!mounted || !_picking) return;
      debugPrint('[qyra] picker idle > ${_pickWatchdogDelay.inSeconds}s; unlocking');
      // 必须 setState：裸字段改动不会触发重建。
      setState(() => _picking = false);
    });
  }

  void _setPicking(bool value) {
    if (_picking == value) return;
    _pickWatchdog?.cancel();
    _pickWatchdog = null;
    if (value) _armPickWatchdog();
    if (!mounted) {
      _picking = value;
      return;
    }
    setState(() => _picking = value);
  }

  /// 宿主回 `busy`：它那边还在飞，不是真的空闲。
  ///
  /// 此时不能按「本次选择结束」处理（否则 `_picking` 归 false，用户再点又会撞
  /// `busy`），要把它当成仍在等待 —— 重置看门狗、保持 `_picking`，只给一句回执。
  void _holdForHostBusy() {
    _armPickWatchdog();
    if (_picking) return;
    if (!mounted) {
      _picking = true;
      return;
    }
    setState(() => _picking = true);
  }

  /// 已经有一次选择在飞：收菜单 + 给回执，不发第二次请求。
  ///
  /// 返回 true 表示本次点击到此为止。这是「点了必须有反应」与「不能同时起两个
  /// activity」的折中 —— 灰态看起来更像坏了。
  bool _guardReentry() {
    if (!_picking) return false;
    _notify('正在等待选择器返回…');
    return true;
  }

  Future<void> _pickFromGallery() async {
    // 先收菜单：不管后面成功、失败还是永远不返回，菜单都不该停在展开态。
    _closeMenu();
    if (_guardReentry()) return;
    _setPicking(true);
    try {
      final picked = await widget.picker.pickImages();
      // 一行成功日志：这条链路一旦断了（宿主不转发 activity result），
      // 有它就能一眼区分"用户取消了"和"结果根本没回来"。
      debugPrint('[qyra] gallery pick returned ${picked.length} item(s)');
      if (!mounted || picked.isEmpty) return;
      _addAttachments(picked);
    } catch (error, stack) {
      // 不弹错打扰用户，但要能在 logcat 里查到，别无声无息。
      debugPrint('[qyra] pickImages failed: $error\n$stack');
    } finally {
      _setPicking(false);
    }
  }

  Future<void> _pickFromCamera() async {
    _closeMenu();
    if (_guardReentry()) return;
    _setPicking(true);
    try {
      final shot = await widget.picker.pickCamera();
      debugPrint('[qyra] camera pick returned ${shot == null ? 'null (cancelled)' : shot.name}');
      if (!mounted || shot == null) return;
      _addAttachments([shot]);
    } catch (error, stack) {
      debugPrint('[qyra] pickCamera failed: $error\n$stack');
    } finally {
      _setPicking(false);
    }
  }

  /// 文档 / 代码 / 压缩包：请宿主拉起系统文件选择器。
  Future<void> _pickFiles() async {
    _closeMenu();
    if (_guardReentry()) return;
    final remaining = _maxAttachments - _attachments.length;
    if (remaining <= 0) {
      _notify(_MenuCard.fullHint);
      return;
    }
    _setPicking(true);
    // 宿主回 busy 时把「仍在等待」的状态交还给看门狗，不能让 finally 把它清掉。
    var handOffToHost = false;
    try {
      final result = await widget.picker.pickFiles(maxCount: remaining);
      debugPrint(
        '[qyra] pickFiles returned ${result.accepted.length} item(s), '
        'cancelled=${result.cancelled}, busy=${result.busy}',
      );
      if (!mounted) return;
      if (result.busy) {
        // 宿主上一次还在飞（它的 in-flight 闸门没落）。这不是空闲，也不是失败：
        // 保持 _picking、重置计时，并明确告诉用户为什么没动静。
        handOffToHost = true;
        _holdForHostBusy();
        _notify('上一次选择还没返回，稍后再试');
        return;
      }
      final notices = <String>[...result.notices];
      if (result.accepted.isNotEmpty) notices.addAll(_addAttachments(result.accepted));
      // 取消一条都不弹：用户主动退出不是错误。
      if (result.cancelled) return;
      _notifyAll(notices);
    } catch (error, stack) {
      debugPrint('[qyra] pickFiles failed: $error\n$stack');
    } finally {
      if (!handOffToHost) _setPicking(false);
    }
  }

  /// 加入附件，返回「因为重名被跳过」的提示。
  ///
  /// 判重键是**文件名**不是路径：同一张图被相册和文件选择器各选一次时，宿主会把
  /// 它们拷成两个不同的临时路径，但用户看到的是同一张图，加两遍纯属添乱。
  List<String> _addAttachments(List<QyraAttachment> items) {
    final duplicates = <String>[];
    setState(() {
      for (final item in items) {
        if (_attachments.length >= _maxAttachments) break;
        if (_attachments.any((existing) => existing.name == item.name)) {
          duplicates.add(item.name);
          continue;
        }
        _attachments.add(item);
      }
      _refreshHasContent();
    });
    return [for (final name in duplicates) '$name 已在附件中'];
  }

  void _removeAttachment(QyraAttachment target) {
    setState(() {
      _attachments.removeWhere((item) => item.path == target.path);
      _refreshHasContent();
    });
    unawaited(_purgeTempFiles([target]));
  }

  /// 点附件卡片：图片进全屏预览，非图片给一句「只能预览图片」。
  void _openAttachment(QyraAttachment target) {
    if (!target.isImage) {
      if (_previewNoticeShown) return;
      _previewNoticeShown = true;
      // 不带文件名：`$name` 在字符串里会被读成占位符，而且长名字会顶破 SnackBar。
      _notify('本版只能预览图片');
      return;
    }
    // 预览只看图片，所以下标必须相对**图片子列表**算。用 _attachments 的下标会
    // 在「前面有非图片附件」时错位，点第 3 个附件打开第 1 张图。
    final paths = [
      for (final item in _attachments)
        if (item.isImage) item.path,
    ];
    final index = paths.indexOf(target.path);
    if (index < 0) return;
    unawaited(openQyraPictureViewer(context, paths: paths, initialIndex: index));
  }

  /// 删掉我们自己拷进 `qyra_att` 的临时文件。
  ///
  /// 只认路径里含 `qyra_att` 的：相册和文件选择器给的原始路径属于用户数据，
  /// 删了就是事故。异常一律吞掉 —— 清理失败不影响任何功能。
  Future<void> _purgeTempFiles(Iterable<QyraAttachment> items) async {
    for (final item in items) {
      if (!item.path.contains('qyra_att')) continue;
      try {
        await File(item.path).delete();
      } catch (error) {
        debugPrint('[qyra] temp cleanup skipped: ${item.path} ($error)');
      }
    }
  }

  void _notify(String message) => _notifyAll([message]);

  /// 多条提示合成一条 SnackBar。
  ///
  /// 一次选 9 个文件可能同时踩中「不支持 .exe」「超过 20 MB」「已在上限」三条，
  /// 连弹三个 SnackBar 会把前面两条挤掉，用户只看到最后一句。合成一条反而完整。
  void _notifyAll(Iterable<String> messages) {
    final text = messages.join('\n');
    if (text.isEmpty || !mounted) return;
    final messenger = ScaffoldMessenger.maybeOf(context);
    if (messenger == null) return;
    messenger
      // 用 removeCurrentSnackBar 而不是 hideCurrentSnackBar：后者先播 250ms 退场，
      // 中间会出现「上一条已消失、下一条未进场」的空窗，连着选文件时看着像丢了提示。
      ..removeCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          // 不加 maxLines/ellipsis：短句本来就单行，长名字折两行可以接受，
          // 截断反而正好吃掉句尾「N 个未加入」。
          content: Text(text, style: const TextStyle(fontSize: 12.5, height: 1.45)),
          behavior: SnackBarBehavior.floating,
          margin: EdgeInsets.fromLTRB(
            QyraBrand.gapMd,
            0,
            QyraBrand.gapMd,
            _snackBarBottomInset(),
          ),
          shape: const RoundedRectangleBorder(borderRadius: AppShape.radiusSm),
          duration: const Duration(seconds: 3),
        ),
      );
  }

  /// SnackBar 该浮在多高。
  ///
  /// 优先键盘（键盘弹起时输入坞已经被顶上去，SnackBar 再按坞顶算会压在键盘下面）；
  /// 其次输入坞实测坞顶 —— `_dockKey` 挂在**整块底部三段**上，所以量到的已经是
  /// 「胶囊上沿」，有附件时自然把那 72dp 也算进去了；
  /// 都没有才退回写死值（三段块：8 + 胶囊 44 + 容器 54 + 12 = 118；多一条附件带 +72）。
  double _snackBarBottomInset() {
    final media = MediaQuery.maybeOf(context);
    final viewInsets = media?.viewInsets.bottom ?? 0;
    if (viewInsets > 0) return viewInsets + 8;
    final box = _dockKey.currentContext?.findRenderObject() as RenderBox?;
    final screenHeight = media?.size.height ?? 0;
    if (box != null && box.hasSize && screenHeight > 0) {
      final dockTop = box.localToGlobal(Offset.zero).dy;
      if (dockTop > 0 && dockTop < screenHeight) {
        return screenHeight - dockTop + 8;
      }
    }
    return _attachments.isEmpty ? 118 : 190;
  }

  /// 宿主推来的拖拽状态（仅平板）。
  void _onDragState(QyraDropState state) {
    if (!mounted) return;
    // 手机档不留任何拖拽痕迹：手机上根本没有「从别的窗口拖进来」这回事，
    // 万一路由到一条过期的推送，也不该在手机界面上凭空跳出一条提示。
    if (!isTabletWidth(MediaQuery.sizeOf(context).width)) return;
    if (!state.entered) {
      // 退出延迟 120ms：跨 App 拖拽贴着窗口边缘时 entered/exited 会来回抖，
      // 立刻收起会让高亮边框闪个不停。
      _dropExitTimer?.cancel();
      _dropExitTimer = Timer(const Duration(milliseconds: 120), () {
        if (!mounted || _dropState == null) return;
        setState(() => _dropState = null);
      });
      return;
    }
    _dropExitTimer?.cancel();
    setState(() => _dropState = state);
  }

  /// 宿主推来的拖拽落地。
  ///
  /// 不做乐观 UI：文件是宿主拷好之后才推过来的，界面上「先假装加上、失败再删」
  /// 只会让人以为文件已经在附件里了。
  void _onFilesDropped(QyraDroppedFiles dropped) {
    if (!mounted) return;
    _dropExitTimer?.cancel();
    setState(() => _dropState = null);

    final remaining = _maxAttachments - _attachments.length;
    final accepted = <QyraAttachment>[];
    for (final item in dropped.files) {
      if (accepted.length >= remaining) break;
      if (_attachments.any((existing) => existing.name == item.name)) continue;
      if (accepted.any((existing) => existing.name == item.name)) continue;
      accepted.add(item);
    }
    final duplicateNotices = accepted.isEmpty ? const <String>[] : _addAttachments(accepted);

    final overflow = dropped.files.length + dropped.rejected.length - accepted.length;
    if (overflow <= 0) {
      _notifyAll(duplicateNotices);
      return;
    }
    final notices = <String>[...duplicateNotices];
    if (accepted.length >= remaining) {
      // 与 `_MenuCard.fullHint` 同一句式（`已达 9 个上限，N 个未加入`）：
      // SnackBar 是整行宽，放得下计数；不写「已加入 N 个」因为附件条上数得出。
      notices.add('已达 9 个上限，$overflow 个未加入');
    } else {
      notices.add('$overflow 个文件未能加入');
    }
    _notifyAll(notices);
  }

  /// 宿主（顶栏 ⊕）要求开新会话。
  ///
  /// 三件必须做对的事：
  ///   · **不碰草稿**：`_composer` 一个字都不动，也不 flush —— ⊕ 是"开新对话"，
  ///     不是"清输入框"，用户正打一半的话还留着；
  ///   · **会话本来就空就什么都不做**，连 `cleared` 都不发。宿主靠 count 决定
  ///     弹不弹「已开始新对话 · N 条未保存」，回一条 0 会让它弹「0 条未保存」；
  ///   · **回执不在这里画**：顶栏下沿那个位置本页画不到，两边各弹一次就是重复。
  ///
  /// 还要掐掉演示回执的定时器：它 480ms 后才会往 `_messages` 里补一条，不取消
  /// 就会在清空之后往**新会话**里塞一条回执，用户看到的是"清了又冒出来"。
  void _clearSession() {
    if (!mounted) return;
    if (_messages.isEmpty && _attachments.isEmpty) return;
    final count = _messages.length;
    // 先留一份再清：删临时文件需要它（和 _send 同一套时序）。
    final dropped = List<QyraAttachment>.of(_attachments);
    _replyTimer?.cancel();
    _replyTimer = null;
    // 真请求也要掐：不掐的话 socket 还在吐字，setState 会把它们写进**已经清空**的
    // 新会话，看起来就是"清了又冒出来"。
    _cancelReplyStream();
    setState(() {
      _messages.clear();
      _attachments.clear();
      _pending = false;
      _menuOpen = false;
      _menuMounted = false;
      // 附件清空后发送键要回到空态；文字还在的话它自己仍判为激活态。
      _refreshHasContent();
    });
    _pillFade.forward();
    unawaited(_purgeTempFiles(dropped));
    unawaited(widget.host.notifySessionCleared(count));
    // 清空也要落一次：不落的话磁盘里还留着这几十条，下次冷启动它们会原地复活 ——
    // 现场表现就是「点了 ⊕，重启后又冒出来」。
    _persistSessions();
  }

  // ── 会话：恢复 / 落盘 / 新建 / 切换 / 删除 ───────────────────────────────
  //
  // 一条约定贯穿整节：**`_sessions` 是清单的真身，`_messages` 是活动会话的展开**
  // （气泡 id 只在内存里有意义，落盘时丢掉）。所以每次落盘都要先由 `_messages`
  // 重建活动条目，永远不出现两份互相独立的数据。

  /// 冷启动恢复。
  ///
  /// 只在 `initState` 里跑一次。失败/空清单都要落在一个「有会话」的稳态上 ——
  /// 否则活动 id 是空串，之后的 `openSession` / 删除全会因为找不到目标而静默失效。
  Future<void> _loadSessions() async {
    final bundle = await QyraSessionStore.load();
    if (!mounted) return;

    if (bundle.items.isEmpty) {
      // 首次启动 / 上次存的是空清单：造一个空会话，让抽屉与「当前会话」对齐。
      final id = _newSessionId();
      setState(() {
        _sessions = [
          QyraSessionEntry(
            id: id,
            title: QyraSessionStore.titleFor(const []),
            updatedAt: DateTime.now().millisecondsSinceEpoch,
            messages: const <QyraStoredMessage>[],
            modeId: _mode.id,
          ),
        ];
        _activeId = id;
        _sessionsReady = true;
      });
      _pushSessions();
      return;
    }

    // 极端时序：恢复还没回来用户就已经发过消息（宿主推送与磁盘读谁先到不定）。
    // 那时候 `_messages` 是**新的**，拿历史覆盖它等于把用户刚打的字吞掉。
    final adoptMessages = _messages.isEmpty;
    setState(() {
      _sessions = bundle.items;
      _activeId = bundle.activeId;
      _sessionsReady = true;
      if (adoptMessages) {
        final active = bundle.items.firstWhere((entry) => entry.id == bundle.activeId);
        _messages
          ..clear()
          ..addAll(active.messages.map(_messageFromStored));
      }
    });
    if (adoptMessages) _scrollToEnd();
    _pushSessions();
  }

  /// 把 `_messages` 重建进 `_sessions`，落盘并推给宿主。
  ///
  /// 默认 600ms 防抖（流式输出每段都落盘会把主线程写满）；[immediate] 用于
  /// 「切走 / 销毁 / 删除」这些一旦错过就会丢消息的时刻。
  void _persistSessions({bool immediate = false}) {
    if (!_sessionsReady) return;
    _sessionTimer?.cancel();
    _sessionTimer = null;
    if (immediate) {
      unawaited(_commitSessions());
      return;
    }
    _sessionTimer = Timer(_sessionDebounce, () {
      _sessionTimer = null;
      unawaited(_commitSessions());
    });
  }

  Future<void> _commitSessions() async {
    if (!_sessionsReady) return;
    final stored = _storedMessages();
    // 2.8：置顶与重命名是**用户的决定**，不能被"落盘"这件事抹掉。
    // 旧实现每次都用新构造的 entry 整个替换，于是用户重命名完、下一句话一落盘，
    // 名字又变回自动摘要 —— 这种"改了又自己变回去"的 bug 最难被当成 bug 报上来。
    final existing = _entryOf(_activeId);
    final entry = QyraSessionEntry(
      id: _activeId,
      title: QyraSessionStore.titleFor(stored),
      updatedAt: DateTime.now().millisecondsSinceEpoch,
      messages: stored,
      modeId: _mode.id,
      pinned: existing?.pinned ?? false,
      customTitle: existing?.customTitle,
    );
    // 用「替换同 id + 重排」而不是 push：活动条目每落一次盘都是一次更新，
    // 重复 append 会让同一个会话在抽屉里出现好几行。
    //
    // 排序：**置顶优先，其次 updatedAt 倒序**。置顶项也参与 updatedAt 排序的话，
    // 一个一周前置顶的会话会被今天聊过十次的新会话挤到后面，"置顶"就名存实亡。
    // 顺带一个副作用是好的：截断到 maxSessions 时被丢掉的永远是最旧的非置顶项。
    final merged = [entry, ..._sessions.where((item) => item.id != entry.id)]
      ..sort((a, b) {
        if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
        return b.updatedAt.compareTo(a.updatedAt);
      });
    _sessions = merged;
    if (_sessions.length > QyraSessionStore.maxSessions) {
      _sessions = _sessions.sublist(0, QyraSessionStore.maxSessions);
    }

    // 空会话不写盘：每次点「新对话」都会留一条 `新对话`，攒几天抽屉里全是垃圾。
    // 但内存与推送里都保留它 —— 用户点了新对话，列表必须立刻有反应。
    //
    // 2.8 例外：**重命名过或置顶过的空会话要写**。用户手动起了名字/钉上去，
    // 就说明这条会话对他是"东西"了；不写的话重启后它会变回一条匿名的新对话，
    // 现场表现就是"改名白改了"（这条在 emu 上实测复现过）。
    final writable = [
      for (final item in _sessions)
        if (item.messages.isNotEmpty || item.customTitle != null || item.pinned) item,
    ];
    await QyraSessionStore.save(QyraSessionBundle(items: writable, activeId: _activeId));
    _pushSessions();
  }

  /// 推清单给宿主。**推之前不做任何状态依赖的假设**：它读的是当下的 `_sessions`，
  /// 这样即便有几次推送乱序到达，最后一条也一定是当前状态。
  void _pushSessions() {
    if (!_sessionsReady) return;
    unawaited(
      widget.host.notifySessions(
        items: [
          for (final entry in _sessions)
            <String, Object?>{
              'id': entry.id,
              // 2.8 起推的是 displayTitle：用户重命名过之后，抽屉与会话页
              // 必须显示他起的名字，而不是自动摘要出来的那句首问。
              'title': entry.displayTitle,
              'updatedAt': entry.updatedAt,
              'count': entry.messages.length,
              'modeId': entry.modeId ?? QyraMode.deepSeek.id,
              // 置顶与正文摘要（2.8）：宿主靠 pinned 分组、靠 excerpt 做内容搜索。
              // 摘要不落盘，每次推送时现算 —— 它是 messages 的派生物。
              'pinned': entry.pinned,
              'excerpt': entry.excerpt,
            },
        ],
        activeId: _activeId,
      ),
    );
  }

  /// 宿主抽屉的「新对话」：留档旧的，另起一条空的。
  ///
  /// 与 [_clearSession] 的区别是**语义**：⊕ 是「把当前这条清掉」（会话还在，
  /// 只是空了），这里是「再多一条」，所以旧的那份必须先落盘保住。
  void _newSession() {
    if (!mounted) return;
    final previousCount = _messages.length;
    final dropped = List<QyraAttachment>.of(_attachments);
    _replyTimer?.cancel();
    _replyTimer = null;
    _cancelReplyStream();
    // 先保住旧的：下面 setState 一清，内存里就再也拼不回它的正文了。
    _persistSessions(immediate: true);

    final id = _newSessionId();
    setState(() {
      _messages.clear();
      _attachments.clear();
      _pending = false;
      _menuOpen = false;
      _menuMounted = false;
      _activeId = id;
      _sessions = [
        QyraSessionEntry(
          id: id,
          title: QyraSessionStore.titleFor(const []),
          updatedAt: DateTime.now().millisecondsSinceEpoch,
          messages: const <QyraStoredMessage>[],
          modeId: _mode.id,
        ),
        ..._sessions,
      ];
      _refreshHasContent();
    });
    _pillFade.forward();
    unawaited(_purgeTempFiles(dropped));
    // 空会话不写盘，但必须推：用户点了「新对话」，抽屉里得当场多一行。
    _pushSessions();
    // 复用「确实清了 N 条」的回执：宿主据此弹「已开始新对话 · N 条未保存」。
    unawaited(widget.host.notifySessionCleared(previousCount));
  }

  /// 抽屉点某一条 → 切过去。
  ///
  /// 同 id 直接返回：重新还原一遍会让 `_nextId` 空涨、也会把用户正在读的滚动位置
  /// 重置到末尾，全是副作用没有收益。
  void _openSession(String id) {
    if (!mounted || id.isEmpty || id == _activeId) return;
    // 不用 `firstOrNull`：它来自 package:collection 的扩展，本文件没有这层依赖。
    QyraSessionEntry? found;
    for (final entry in _sessions) {
      if (entry.id == id) {
        found = entry;
        break;
      }
    }
    if (found == null) return;
    // 提升成 final 局部：非 final 局部变量在闭包里不会被提升，直接写
    // `target.messages` 会被分析器判成「可能为 null」。
    final target = found;

    _replyTimer?.cancel();
    _replyTimer = null;
    _cancelReplyStream();
    // 切走前的正文先落盘，否则在抽屉里点回来看不到刚才那几句。
    _persistSessions(immediate: true);

    setState(() {
      _activeId = id;
      _messages
        ..clear()
        ..addAll(target.messages.map(_messageFromStored));
      _pending = false;
    });
    // 只推不落盘：打开一条旧会话不该改它的 updatedAt，否则列表会被「看一眼」
    // 就打乱成最近打开顺序。
    _pushSessions();
    _scrollToEnd();
  }

  /// 抽屉长按删除。
  ///
  /// 删的是活动会话时先把流掐掉：否则正在吐字的回调会往刚清空的 `_messages` 里写，
  /// 用户删掉的那条又「活」了。
  void _deleteSession(String id) {
    if (!mounted || id.isEmpty) return;
    final wasActive = id == _activeId;
    if (wasActive) {
      _replyTimer?.cancel();
      _replyTimer = null;
      _cancelReplyStream();
      _sessionTimer?.cancel();
      _sessionTimer = null;
    }

    setState(() {
      _sessions = [
        for (final entry in _sessions)
          if (entry.id != id) entry,
      ];
      if (!wasActive) return;

      // 活动会话被删：落到剩下最新的一条；一条都不剩就新建一条空的。
      if (_sessions.isEmpty) {
        final nextId = _newSessionId();
        _sessions = [
          QyraSessionEntry(
            id: nextId,
            title: QyraSessionStore.titleFor(const []),
            updatedAt: DateTime.now().millisecondsSinceEpoch,
            messages: const <QyraStoredMessage>[],
            modeId: _mode.id,
          ),
        ];
        _activeId = nextId;
      } else {
        _activeId = _sessions.first.id;
      }
      _messages.clear();
      _pending = false;
      if (_sessions.first.messages.isNotEmpty) {
        _messages.addAll(_sessions.first.messages.map(_messageFromStored));
      }
    });

    // 删除一定要立刻落盘：拖到防抖窗口之外被杀进程，删掉的会话下次会复活。
    _persistSessions(immediate: true);
  }

  /// 会话 id：时间戳（36 进制）+ 自增序号。
  ///
  /// 只用时间戳不够 —— 连点两次「新对话」可能落在同一微秒里，两条会话同 id 时
  /// 后一条会把前一条覆盖掉（抽屉里看起来是「点了没反应」）。
  String _newSessionId() {
    final stamp = DateTime.now().microsecondsSinceEpoch.toRadixString(36);
    return '$stamp-${_sessionSeq++}';
  }

  /// 按 id 找一条会话。找不到返回 null。
  ///
  /// 不用 `firstOrNull`：它来自 package:collection 的扩展，本文件没有这层依赖。
  QyraSessionEntry? _entryOf(String id) {
    for (final entry in _sessions) {
      if (entry.id == id) return entry;
    }
    return null;
  }

  /// 把宿主「技能」页送来的一段提示词拼进输入框（2.8）。
  ///
  /// **追加而不是覆盖**：用户往往已经打了一半（"帮我看看这段"），点技能是为了补上
  /// 更具体的要求；覆盖掉等于把他刚敲的字扔了。两段之间空一行，
  /// 让"自己写的"和"模板带的"在输入框里看得出分界。
  void _insertText(String text) {
    if (!mounted || text.trim().isEmpty) return;
    final current = _composer.text.trimRight();
    final next = current.isEmpty ? text : '$current\n\n$text';
    _composer.text = next;
    // 光标落到末尾，否则插进去之后用户要自己再点一下才能接着打字。
    _composer.selection = TextSelection.collapsed(offset: next.length);
    _composerFocus.requestFocus();
    _refreshHasContent();
  }

  /// 重命名（2.8）。只改 `customTitle`，不动自动标题。
  ///
  /// 落盘要 immediate：重命名是"改完就关"的动作，拖进 600ms 防抖窗口里
  /// 用户按返回键或切走，名字就白改了。
  void _renameSession(String id, String title) {
    if (!mounted || id.isEmpty) return;
    final trimmed = title.trim();
    if (trimmed.isEmpty) return;
    setState(() {
      _sessions = [
        for (final entry in _sessions)
          if (entry.id == id) entry.copyWith(customTitle: trimmed) else entry,
      ];
    });
    _persistSessions(immediate: true);
  }

  /// 置顶 / 取消置顶（2.8）。
  ///
  /// 只推不落盘是不够的：换台设备/重启后置顶会消失。所以同样走 immediate 落盘。
  void _setPinned(String id, bool pinned) {
    if (!mounted || id.isEmpty) return;
    setState(() {
      _sessions = [
        for (final entry in _sessions)
          if (entry.id == id) entry.copyWith(pinned: pinned) else entry,
      ];
      // 置顶要和落盘时的排序一致：只改字段不重排，界面上的顺序会等到下一次
      // 落盘才变，用户点完"置顶"看不到任何反应。
      _sessions = ([..._sessions]..sort((a, b) {
          if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
          return b.updatedAt.compareTo(a.updatedAt);
        }));
    });
    _persistSessions(immediate: true);
  }

  /// 批量删除（2.8）。与单条删除同一套"活动会话被删后往哪落"的规则。
  ///
  /// 一次调用删多条，而不是循环调 _deleteSession：循环会在第一条就把
  /// `_activeId` 改成别的会话，后面的 id 可能已经被"自动新建的空会话"顶掉，
  /// 结果是"删了 3 条，实际只删了 1 条"。
  void _deleteSessions(List<String> ids) {
    if (!mounted || ids.isEmpty) return;
    final doomed = ids.toSet();
    final removingActive = doomed.contains(_activeId);
    if (removingActive) {
      _replyTimer?.cancel();
      _replyTimer = null;
      _cancelReplyStream();
      _sessionTimer?.cancel();
      _sessionTimer = null;
    }

    final remaining = [
      for (final entry in _sessions)
        if (!doomed.contains(entry.id)) entry,
    ];

    setState(() {
      if (!removingActive) {
        _sessions = remaining;
        return;
      }
      if (remaining.isEmpty) {
        final nextId = _newSessionId();
        _sessions = [
          QyraSessionEntry(
            id: nextId,
            title: QyraSessionStore.titleFor(const []),
            updatedAt: DateTime.now().millisecondsSinceEpoch,
            messages: const <QyraStoredMessage>[],
            modeId: _mode.id,
          ),
        ];
        _activeId = nextId;
        _messages.clear();
      } else {
        _sessions = remaining;
        _activeId = remaining.first.id;
        _messages
          ..clear()
          ..addAll(remaining.first.messages.map(_messageFromStored));
      }
      _pending = false;
    });
    _persistSessions(immediate: true);
  }

  List<QyraStoredMessage> _storedMessages() => [
        for (final message in _messages)
          QyraStoredMessage(
            fromUser: message.fromUser,
            text: message.text,
            modeId: message.mode?.id,
          ),
      ];

  /// 落盘的是消息本体，气泡 id 重建时重新发号（见 [_messageFromStored]）。
  QyraMessage _messageFromStored(QyraStoredMessage stored) => QyraMessage(
        id: _nextId++,
        fromUser: stored.fromUser,
        text: stored.text,
        // 解析不出来就 null：老数据里可能存着已删掉的模式，别猜。
        mode: _modeFromId(stored.modeId),
      );

  static QyraMode? _modeFromId(String? id) {
    if (id == null) return null;
    for (final mode in QyraMode.values) {
      if (mode.id == id) return mode;
    }
    return null;
  }

  void _send([String? preset]) {
    final text = (preset ?? _composer.text).trim();
    // 数量在发送的这一刻定格：下面会清空附件列表。
    final count = _attachments.length;
    // 空态发送键本身就是禁用的；这里再拦一次，因为键盘回车与空状态预设卡片
    // 走的是同一条 _send，不能靠按钮的 onTap: null 兜住。
    if ((text.isEmpty && count == 0) || _pending) return;

    final mode = _mode;
    final label = count == 0
        ? text
        : (text.isEmpty ? '〔$count 个附件〕' : '$text\n〔附 $count 个附件〕');
    // 先把要清掉的附件留下来，setState 之后列表就空了，删临时文件需要它。
    final sent = List<QyraAttachment>.of(_attachments);
    // 历史在 add 之前拍快照：这一轮的用户话单独作为最后一条 turn 拼进去，
    // 从 `_messages` 里再取一次会把刚 add 的这条重复带进请求体。
    final history = <QyraChatTurn>[
      for (final m in _messages)
        QyraChatTurn(m.fromUser ? 'user' : 'assistant', m.text),
    ];

    _composer.clear();
    // 发出去的正文不再是草稿：立刻落空串，别等防抖那 400ms（中途被杀进程会复活）。
    _draftTimer?.cancel();
    _draftTimer = null;
    unawaited(widget.saveDraft(''));
    setState(() {
      _messages.add(QyraMessage(id: _nextId++, fromUser: true, text: label, mode: mode));
      _pending = true;
      // 真链路先占一条空的助手消息：流每来一段就换它的正文，
      // 而不是等全部收完再"啪"地出现一整段。
      //
      // 2.8：**两种模式都走这条**。AiQyll 与 DeepSeek 共用同一套模型与密钥，
      // 差别只在 AiQyll 额外提供本机终端与执行（那是原生页，与本页无关）。
      _messages.add(QyraMessage(id: _nextId++, fromUser: false, text: '', mode: mode));
      _streamingIndex = _messages.length - 1;
      // 附件发完即弃：本轮没有上传链路，留着只会让人以为「已经传上去了」。
      _attachments.clear();
      _hasContent = false;
      _menuOpen = false;
      _menuMounted = false;
    });
    // 发送会顺手把菜单收掉（见上），胶囊得跟着淡回来，否则它永远看不见。
    _pillFade.forward();
    unawaited(_purgeTempFiles(sent));
    _scrollToEnd();
    // 用户这句话一进列表就要落一次：紧接着的流可能几十秒才结束，中途切走
    // （宿主关覆盖页 / 进程被杀）时，没有这一行就等于整句提问丢了。
    _persistSessions();

    _startStream(history, label, count);
  }

  /// 起一条真实的流式请求。
  ///
  /// 三条约定：
  ///   · **先占位再流**：助手消息在 [send] 里已经 add 好了，这里只负责往里写正文；
  ///   · **下标校验**：清空会话 / 切模式后 `_streamingIndex` 会变，回调里先比对下标，
  ///     对不上就整段丢弃 —— 不做这个校验，旧流会写进新会话的某条消息；
  ///   · **错误即正文**：失败信息直接写进气泡（而不是弹 SnackBar），用户翻回去还看得见。
  void _startStream(List<QyraChatTurn> history, String prompt, int attachmentCount) {
    // 先取下标再取消旧流：`_cancelReplyStream` 会把 `_streamingIndex` 置空
    // （它默认是"这一轮不要了"），顺序反了就会拿到 null 直接 return ——
    // 表现是气泡永远空白、连错误都不出现。
    final index = _streamingIndex;
    if (index == null) return;
    _cancelReplyStream();
    _streamingIndex = index;

    final buffer = StringBuffer();
    final request = QyraChatRequest(
      apiKey: _config.apiKey,
      baseUrl: _config.baseUrl,
      model: _config.model,
      temperature: _config.temperature,
      topP: _config.topP,
      maxTokens: _config.maxTokens,
      turns: [...history, QyraChatTurn('user', prompt)],
    );

    _replyStream = _engine.stream(request).listen(
      (delta) {
        if (!mounted || _streamingIndex != index) return;
        buffer.write(delta);
        setState(() {
          _messages[index] = _messages[index].copyWith(text: buffer.toString());
        });
        _scrollWhileStreaming();
      },
      onError: (Object error) {
        if (!mounted || _streamingIndex != index) return;
        final message = error is QyraEngineException ? error.message : '请求失败：$error';
        setState(() {
          _messages[index] = _messages[index].copyWith(text: '⚠ $message');
          _pending = false;
          _streamingIndex = null;
        });
        _replyStream = null;
        _scrollToEnd();
        // 错误文案本身也是这一轮的结论（"⚠ 请求失败"），落盘后翻回来才知道
        // 当时是失败而不是没回答。
        _persistSessions();
      },
      onDone: () {
        if (!mounted) return;
        if (_streamingIndex != index) return;
        setState(() {
          if (buffer.isEmpty) {
            _messages[index] = _messages[index].copyWith(text: '（接口返回了空回复）');
          } else if (attachmentCount > 0) {
            // 附件仍没有上传链路：回复末尾如实补一句，不然用户以为模型看过图。
            _messages[index] = _messages[index].copyWith(
              text: '${buffer.toString()}\n\n〔已附 $attachmentCount 个附件，本轮未上传，模型看不到内容〕',
            );
          }
          _pending = false;
          _streamingIndex = null;
        });
        _replyStream = null;
        _scrollToEnd();
        // 真回复到齐才落盘：中途每段都写会把主线程写满，收尾这一次就够。
        _persistSessions();
      },
      cancelOnError: true,
    );
  }

  /// 取消当前流。清空会话、切模式、页面销毁都走这里。
  void _cancelReplyStream() {
    final stream = _replyStream;
    _replyStream = null;
    _streamingIndex = null;
    _engine.abort();
    unawaited(stream?.cancel());
  }

  /// 流式输出时的跟随滚动：直接跳，不做动画。
  ///
  /// 增量每几十毫秒来一次，用 `animateTo` 会让滚动动画永远追不上新的 maxScrollExtent，
  /// 表现是"内容是长了但看不清最后一行"。跳到底反而稳。
  void _scrollWhileStreaming() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scroll.hasClients) return;
      _scroll.jumpTo(_scroll.position.maxScrollExtent);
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
    // 键盘高度只能在 build 里读（initState 阶段还没有 MediaQuery）。
    // 嵌入场景下宿主是 edge-to-edge + adjustResize，键盘不会替我们缩小窗口，
    // 必须自己让位，否则输入容器整块落在键盘下面（OBS-04）。
    final imeBottom = MediaQuery.viewInsetsOf(context).bottom;
    // 嵌入模式下（宿主直接挂 FlutterView），树上没有 Material 祖先，
    // TextField / InkWell 会直接抛断言，这里补一层透明 Material。
    //
    // 里面还要再套一层透明 Scaffold：`ScaffoldMessenger.showSnackBar` 在没有
    // 任何 Scaffold 时会直接断言（"no descendant Scaffolds to present to"），
    // 而附件过滤的提示全靠 SnackBar。Scaffold 只做「挂载点」：
    //   · backgroundColor 透明，页面底色仍由 _PageBackdrop 画；
    //   · resizeToAvoidBottomInset 关掉，键盘让位由下面的 AnimatedPadding 负责，
    //     否则两套让位叠加，输入框会被顶高一倍。
    return Material(
      color: Colors.transparent,
      child: Scaffold(
        backgroundColor: Colors.transparent,
        resizeToAvoidBottomInset: false,
        body: _PageBackdrop(
          mode: _mode,
          child: SafeArea(
            // 顶部内边距由宿主（Compose）负责：嵌入场景下 FlutterView 拿到的
            // MediaQuery.padding.top 实测为 0，若再靠 SafeArea 顶栏会压到状态栏下。
            top: false,
            // 键盘弹起时底部系统留白由键盘本身占掉，再叠一层 SafeArea 会多出一条空隙。
            bottom: imeBottom == 0,
            child: LayoutBuilder(
              builder: (context, constraints) {
                // 手机与平板共用同一容器，平板只是放宽并居中，不再有侧栏/Tab。
                final tablet = isTabletWidth(constraints.maxWidth);
                final contentWidth = tablet ? QyraBrand.maxContentWidth : double.infinity;
                // 输入容器比内容区更窄：打字的横向视线跨度不该跟读气泡一样宽。
                final dockWidth = tablet ? _composerMaxWidth : double.infinity;
                // 顶栏由宿主（Compose 顶部导航栏）承担，这里不再重复品牌行。
                return Stack(
                  children: [
                    Column(
                      children: [
                        Expanded(
                          child: Center(
                            child: ConstrainedBox(
                              constraints: BoxConstraints(maxWidth: contentWidth),
                              child: _messages.isEmpty
                                  // 滚动链路由 _EmptyState 自己拥有（LayoutBuilder →
                                  // SingleChildScrollView → ConstrainedBox(minHeight)
                                  // → Center），这里**不能再包一层 Center** ——
                                  // 那会把"内容比屏幕高"这一支变成贴顶且滚不动。
                                  ? _EmptyState(
                                      mode: _mode,
                                      subtitle: _statusLine,
                                      maxWidth: tablet ? _emptyTabletWidth : _emptyPhoneWidth,
                                      onPreset: _send,
                                    )
                                  : ListView.builder(
                                      controller: _scroll,
                                      // 左右 16、底部 16。**不留 dock 高度**：
                                      // 输入坞在 Column 里占的是自己的位置，与列表
                                      // 不重叠；再按浮层那样预留一截，底部会挂一条
                                      // 永远滚不到内容的空白。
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
                        // 输入容器整体抬到键盘之上：外面的 Expanded 会自动少掉这段高度，
                        // 消息区跟着缩短，不会出现"容器盖住最后一条消息"。
                        AnimatedPadding(
                          duration: AppMotion.of(context, AppMotion.standard),
                          curve: AppMotion.std,
                          padding: EdgeInsets.only(bottom: imeBottom),
                          child: Center(
                            child: ConstrainedBox(
                              constraints: BoxConstraints(maxWidth: dockWidth),
                              child: _buildDock(tablet),
                            ),
                          ),
                        ),
                      ],
                    ),
                    // 点内容区任意位置收起菜单。铺在内容之上、菜单之下：
                    // 遮罩只吃掉「外部点击」，菜单本身仍然可点。
                    //
                    // 关键：这一层**常驻**，靠 IgnorePointer 开关，而不是按需插入。
                    // 一旦按需插入，Stack 的子节点下标就会整体前移，菜单会被当成
                    // 新元素重建（而不是 didUpdateWidget），收起动画就再也不会被
                    // 通知完成，菜单会永远挂在树上。
                    Positioned.fill(
                      child: IgnorePointer(
                        ignoring: !_menuOpen,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: _closeMenu,
                          child: const SizedBox.expand(),
                        ),
                      ),
                    ),
                    // 菜单浮在输入容器正上方、与容器左边缘对齐（不是屏幕居中）。
                    // follower 的锚点在 _ControlDock 的 CompositedTransformTarget 上。
                    if (_menuMounted)
                      CompositedTransformFollower(
                        link: _dockLink,
                        // 首帧还没连上锚点时不要画在 (0,0) 闪一下。
                        showWhenUnlinked: false,
                        targetAnchor: Alignment.topLeft,
                        followerAnchor: Alignment.bottomLeft,
                        offset: const Offset(0, -8),
                        child: _AttachmentMenu(
                          open: _menuOpen,
                          mode: _mode,
                          available: _menuAvailable,
                          menuHeight: _menuHeight,
                          cardKey: _menuCardKey,
                          filesFull: _attachments.length >= _maxAttachments,
                          onPickGallery: _pickFromGallery,
                          onPickCamera: _pickFromCamera,
                          onPickFiles: _pickFiles,
                          onDismissed: _unmountMenu,
                        ),
                      ),
                  ],
                );
              },
            ),
          ),
        ),
      ),
    );
  }

  /// 输入容器。平板档额外包一层 [DragTarget]，见下。
  Widget _buildDock(bool tablet) {
    final dock = _ControlDock(
      key: _dockKey,
      mode: _mode,
      model: _model,
      status: _statusShort,
      composer: _composer,
      composerFocus: _composerFocus,
      attachments: _attachments,
      hasContent: _hasContent,
      menuOpen: _menuOpen,
      link: _dockLink,
      dropState: _dropState,
      remaining: _maxAttachments - _attachments.length,
      pillFade: _pillFade,
      onToggleMenu: _toggleMenu,
      onRemoveAttachment: _removeAttachment,
      onTapAttachment: _openAttachment,
      onSend: _send,
      onOpenPanel: (p) => widget.host.openPanel(p),
    );
    if (!tablet) return dock;
    // 跨 App 拖拽真正落地走的是宿主推送（`dragState` / `filesDropped`）——
    // Flutter 侧看不到别的 App 的拖拽会话，收不到 DragTarget 事件。
    // 这里留一个**不接收**的 DragTarget 只是占位：让「拖到输入区」这块区域的
    // 命中语义明确，也避免将来接入 Flutter 内部拖拽时又得改一遍结构。
    return DragTarget<Object>(
      onWillAcceptWithDetails: (_) => false,
      builder: (context, candidate, rejected) => dock,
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
            // 2.5：雾光从「左下角一大团圆」收成「远处一抹」。
            // 原来 420dp / alpha 0.30 且圆心就在屏幕内左下，正好压在空态副标题和三张
            // 预设卡底下 —— 深色底上那一片被抬到 #1E3A3A 一档，13sp 的灰字掉到 4:1 出头。
            // 现在：直径 360、alpha 深色 0.14 / 浅色 0.10，圆心再往外推 40dp，
            // 只留一层"这页有主色"的暗示，不再和任何文字抢地盘。
            left: -180,
            bottom: -200,
            child: TweenAnimationBuilder<Color?>(
              tween: ColorTween(end: g.last),
              duration: AppMotion.emphasized,
              curve: AppMotion.std,
              builder: (context, color, _) => IgnorePointer(
                child: Container(
                  width: 360,
                  height: 360,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    gradient: RadialGradient(
                      colors: [
                        (color ?? g.last).withValues(alpha: dark ? 0.14 : 0.10),
                        (color ?? g.last).withValues(alpha: dark ? 0.04 : 0.02),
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

/// 空状态：模式相关的插画 + 标题 + 三个起步动作，整组居中。
///
/// 2.5 的四处调整：
///   · 宽度上限由页面给（手机 400 / 平板 480），所以预设卡不再是"无约束全宽"；
///   · 插画 104 → 88，把高度让给标题与预设卡，小屏上三张卡不用滚动就能看全；
///   · 标题换成品牌渐变的刷色。原来用 `AppType.display` 的 300 字重，浅色字在
///     深色底上本来就偏灰，再想靠字重拉开层级只会更糊 —— 现在用 w600 + 渐变，
///     字重与颜色一起承担层级；
///   · 滚动链路写成 LayoutBuilder → SingleChildScrollView →
///     ConstrainedBox(minHeight) → Center。**这个顺序不能反**：写成
///     `Center(child: SingleChildScrollView(...))` 时，内容一高于可用高度，
///     Center 就按无界高度去摆，结果是「贴顶且滚不动」（"看着没居中"）。
///     现在的写法：矮屏（平板横屏可用高不到 400）撑满高度照常滚动，高屏
///     靠 minHeight 把整组顶到中间。
class _EmptyState extends StatelessWidget {
  const _EmptyState({
    required this.mode,
    required this.subtitle,
    required this.maxWidth,
    required this.onPreset,
  });

  final QyraMode mode;

  /// 状态行。由页面算好传进来 —— "未配置密钥 / 已配置密钥"取决于宿主推来的配置，
  /// 空态自己拿不到，也不该去猜。
  final String subtitle;

  /// 整组的宽度上限。
  final double maxWidth;
  final void Function([String? preset]) onPreset;

  /// 插画边长。
  static const double artSize = 88;

  /// 滚动区内边距。单独提出来是因为 minHeight 必须减掉它的上下两段，
  /// 否则「撑满可用高度」会多撑 40dp，Center 把整组顶出视口一点点。
  static const EdgeInsets padding = EdgeInsets.fromLTRB(
    QyraBrand.gapLg,
    QyraBrand.gapLg,
    QyraBrand.gapLg,
    QyraBrand.gapXl,
  );

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    // 整组实测约 354dp（88 + 16 + 标题 33 + 4 + 副标题 20 + 16 + 卡 54×3 + 8×2
    // + 上下内边距），手机竖屏够，平板横屏不够 —— 所以滚动必须真的可用。
    return LayoutBuilder(
      builder: (context, constraints) => SingleChildScrollView(
        padding: padding,
        child: ConstrainedBox(
          // 内容比可用高度矮时撑到可用高度，Center 才有地方居中；
          // 比可用高度高时这条不生效，滚动照常 —— 矮屏（平板横屏可用高
          // 不到 400）靠的就是这一支。
          constraints: BoxConstraints(
            minHeight: math.max(0, constraints.maxHeight - padding.vertical),
          ),
          child: Center(
            child: ConstrainedBox(
              constraints: BoxConstraints(maxWidth: maxWidth),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  QyraOrbitArt(size: artSize, colors: mode.gradient),
                  const SizedBox(height: 20),
                  AnimatedSwitcher(
                    duration: AppMotion.standard,
                    child: Column(
                      key: ValueKey(mode),
                      children: [
                        // 2.5：渐变刷从标题上**撤掉**。
                        //
                        // 「让它动手，而不只是说说」是 11 个字，紫→蓝→青三段铺在这么长的
                        // 一行上，右半句会走到高亮青、左半句停在深紫，同一句话看起来像
                        // 两个不同层级的字拼起来的 —— 用户说的"文字不清晰"有一半出在这。
                        // 现在的做法：标题恒定一级文字色（16.4:1，双模式通用），
                        // 模式感交给上方的插画光晕与顶栏分段，不在文字上再做文章。
                        Text(
                          mode == QyraMode.deepSeek ? '直接问，或让它读代码' : '让它动手，而不只是说说',
                          textAlign: TextAlign.center,
                          style: AppType.display(size: 22, color: scheme.onSurface).copyWith(
                            fontWeight: FontWeight.w600,
                            height: 1.28,
                            letterSpacing: -0.2,
                          ),
                        ),
                        const SizedBox(height: 8),
                        // 副标题必须带状态：只写 caption 等于把"未接入 / 未接管"
                        // 这条坏消息藏起来，用户会以为发出去就有人接。
                        Text(
                          subtitle,
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: 13, height: 1.5, color: scheme.onSurfaceVariant),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 24),
                  // 预设卡**竖排**，不排三列：480 宽下每列只有 154.7dp，而
                  // 「读一遍这个仓库」一行要给 177dp，排三列必截断。
                  ...mode.presets.map(
                    (p) => Padding(
                      padding: const EdgeInsets.only(bottom: 14),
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
            ),
          ),
        ),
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
    final dark = Theme.of(context).brightness == Brightness.dark;
    return AnimatedScale(
      scale: _pressed ? AppMotion.pressScale : 1.0,
      duration: AppMotion.press,
      curve: AppMotion.glide,
      child: GestureDetector(
        onTapDown: (_) => setState(() => _pressed = true),
        onTapCancel: () => setState(() => _pressed = false),
        onTapUp: (_) => setState(() => _pressed = false),
        onTap: widget.onTap,
        // 2.5：不再用 GlassSurface。
        //
        // 原因有两个：
        //   1. 深色卡的填充只有 white 5%，叠在页面渐变上约 1.10:1 —— 三张卡和背景
        //      几乎糊在一起，这是用户说的"排版不美观"里最直接的一条；
        //   2. 图标底原来是模式渐变实底，三张卡就是三块高饱和色，一屏里出现
        //      三次模式色，跟顶栏、⊕ 抢注意力。
        // 现在：实底卡（深色 #141A26 / 浅色纯白）+ 1dp 收边线，图标退成
        // 「白色 10% 内容器 + 模式色图标」—— 模式感保留，但只是一笔线条。
        child: Container(
          // 单测断言预设卡的宽度与高度，用 Key 定位（卡片本体已不再是 GlassSurface，
          // 按类型找会连图标内层容器一起命中）。
          key: ValueKey<String>('qyra-preset-${widget.title}'),
          padding: const EdgeInsets.symmetric(horizontal: QyraBrand.gapMd, vertical: 12),
          decoration: BoxDecoration(
            color: dark ? const Color(0xFF141A26) : Colors.white,
            borderRadius: AppShape.radiusMd,
            border: Border.all(
              width: 1,
              color: dark
                  ? Colors.white.withValues(alpha: 0.08)
                  : Colors.black.withValues(alpha: 0.06),
            ),
          ),
          child: Row(
            children: [
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  borderRadius: AppShape.radiusSm,
                  color: dark
                      ? Colors.white.withValues(alpha: 0.10)
                      : Colors.black.withValues(alpha: 0.05),
                ),
                child: Icon(widget.icon, size: 17, color: widget.gradient.first),
              ),
              const SizedBox(width: QyraBrand.gapMd),
              Expanded(
                child: Text(
                  widget.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    height: 1.35,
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

/// 底部输入坞：**三段**，自上而下 —— 状态胶囊 → 附件条 → 输入容器。
///
/// 2.5 把这三段拆开，是为了让容器压成恒定的一行：
///   · 状态从容器里搬出去，贴在容器右上。它是「扫一眼」的信息，不该和输入框
///     抢同一块视觉重量；模型名只进读屏标签，视觉上交给顶栏与抽屉的快捷卡；
///   · 附件条也搬出容器，左缘与容器对齐 —— 卡片带横向滚动，塞在 28dp 圆角的
///     容器里会在弧线处被裁掉一角；
///   · 容器里只剩「+ / 输入框 / 发送」，单行高恒定 54，键盘弹起时不再变高。
class _ControlDock extends StatelessWidget {
  const _ControlDock({
    super.key,
    required this.mode,
    required this.model,
    required this.status,
    required this.composer,
    required this.composerFocus,
    required this.attachments,
    required this.hasContent,
    required this.menuOpen,
    required this.link,
    required this.dropState,
    required this.remaining,
    required this.pillFade,
    required this.onToggleMenu,
    required this.onRemoveAttachment,
    required this.onTapAttachment,
    required this.onSend,
    required this.onOpenPanel,
  });

  final QyraMode mode;

  /// 宿主当前的模型名。**只进状态胶囊的读屏标签**，界面上不再占位置
  /// （顶栏与抽屉的快捷卡已经承担了模型展示）。空串 = 还没拉到 / 没配。
  final String model;

  /// 胶囊上的状态短句（未配置 / 已配置 / 未接管）。
  final String status;
  final TextEditingController composer;
  final FocusNode composerFocus;
  final List<QyraAttachment> attachments;

  /// 有文字或有附件：决定发送键是激活态还是禁用态。
  final bool hasContent;
  final bool menuOpen;

  /// 「+」按钮的锚点，页面级 Stack 里的菜单跟着它走。
  final LayerLink link;

  /// 宿主推来的拖拽状态。手机档永远是 null，所以手机上没有一丝拖拽痕迹。
  final QyraDropState? dropState;

  /// 还能再加几个附件。用来判断「拖进来的数量会不会超上限」。
  final int remaining;

  /// 加号菜单展开时胶囊的透明度（1 → 0）。控制器由页面持有，见
  /// [_QyraChatShellState._pillFade]。
  final Animation<double> pillFade;
  final VoidCallback onToggleMenu;
  final ValueChanged<QyraAttachment> onRemoveAttachment;
  final ValueChanged<QyraAttachment> onTapAttachment;
  final void Function([String? preset]) onSend;
  final ValueChanged<String> onOpenPanel;

  /// 「+」与「发送」共用的控件边长。两键必须等大：一左一右夹着输入框，
  /// 差 2dp 就会让输入框看起来是歪的。
  ///
  /// **36 是故意的，不是漏了 44 热区**：容器恒高 = 36 + 上下内距 9×2 = 54，
  /// 把热区补到 44 会把行高撑到 44 + 18 = 62，54 这条硬约束当场破。
  /// 而且 `RenderBox.hitTest` 第一句就是 `if (!_size.contains(position)) return false`，
  /// 想靠负外扩做"溢出热区"是白费：盒子外的部分永远接不到事件（同附件删除键那段）。
  /// 真要放大热区就**连容器一起放大**（54 → 60 且内距 9 → 12，热区随盒子到 48），
  /// 别只改热区。
  static const double controlSize = 36;

  /// 容器内边距。上下各 9 + 控件带 36 = **单行总高 54**。
  static const double padV = 9;
  static const double padH = 8;

  /// 输入框自己的上下内边距。
  ///
  /// 定稿是 9，但 14.5/1.5 的单行实际高 22（`RenderEditable` 会把 21.75 向上取整），
  /// 9+9 会把行高顶到 40，容器就是 58 而不是 54 —— 与「单行 54」这条硬约束直接
  /// 冲突。取 7 让文字回到 36 的控件带里（22 + 7 + 7），文字离容器边缘仍是
  /// 9 + 7 = 16，观感与 9+9 的意图一致，而 54 保住了。
  static const double textPadV = 7;
  static const double textPadH = 4;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final drop = dropState;
    final dropping = drop != null && drop.entered;
    final over = dropping && drop.count > remaining;

    // 材质：容器里有 TextField + imePadding，键盘弹起时每帧重采样整块玻璃会把
    // 这一页压进 30fps 区间，所以这里**不用 BackdropFilter** —— 只留 8% 填充 +
    // 10% 发丝线，深色底上读作一块与顶栏同族的磨砂。
    //
    // 浅色主题下"8% 白"叠在 #F6F7FB 上等于没画，等比换成墨色；深浅两套的
    // 对比关系一致，版式不变。
    final dark = Theme.of(context).brightness == Brightness.dark;
    final fill = dark ? Colors.white.withValues(alpha: 0.08) : Colors.black.withValues(alpha: 0.04);
    final hairline = dark ? Colors.white.withValues(alpha: 0.10) : Colors.black.withValues(alpha: 0.06);

    Widget surface = Container(
      // 测试与目视校对用：容器本体（断言 54 高、胶囊在它上方）。
      key: const ValueKey<String>(dockKeyName),
      padding: const EdgeInsets.symmetric(horizontal: padH, vertical: padV),
      decoration: BoxDecoration(borderRadius: AppShape.radiusXl, color: fill),
      // 发丝线用 foregroundDecoration 画：`Container` 会把 `decoration` 的边框
      // 宽度算进内边距（`_paddingIncludingDecoration`），0.8 的线会把 54 顶成
      // 55.6。画在前景就只是画，不占布局。
      foregroundDecoration: BoxDecoration(
        borderRadius: AppShape.radiusXl,
        border: Border.all(width: 0.8, color: hairline),
      ),
      child: Row(
        // 底对齐而不是居中：输入框换到第 5 行时两键要贴着底边，跟着文字往上漂
        // 会让整个容器看起来在呼吸。
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          _PlusButton(open: menuOpen, onTap: onToggleMenu),
          const SizedBox(width: QyraBrand.gapSm),
          Expanded(
            child: TextField(
              controller: composer,
              focusNode: composerFocus,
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
                // 行高必须与实文字一致：hint 与内容的高度不同会让 54 在
                // 「打第一个字」的瞬间跳一下。
                hintStyle: TextStyle(fontSize: 14.5, height: 1.5, color: scheme.onSurfaceVariant),
                contentPadding: const EdgeInsets.symmetric(vertical: textPadV, horizontal: textPadH),
              ),
            ),
          ),
          const SizedBox(width: QyraBrand.gapSm),
          _SendButton(gradient: mode.gradient, active: hasContent, onTap: onSend),
        ],
      ),
    );

    if (dropping) {
      // 描边用前景画笔而不是 Border：Border 会挤占内容宽度，拖拽状态一变
      // 整块输入区就会左右抖 1dp。
      surface = CustomPaint(
        foregroundPainter: _DropRingPainter(
          accent: mode.gradient.last,
          alarmColor: scheme.error,
          alarm: over,
        ),
        child: surface,
      );
    }

    return Padding(
      padding: const EdgeInsets.fromLTRB(
        QyraBrand.gapMd,
        QyraBrand.gapSm,
        QyraBrand.gapMd,
        QyraBrand.gapMd,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // ① 状态胶囊。右对齐、与容器右缘内缩 4dp（外层已有 12 的边距，
          //    合计离屏幕右缘 16）。菜单展开时淡出：菜单是向上弹的，正好盖在
          //    胶囊这一带上，不淡出会在玻璃底下透出一层字，像重影。
          Padding(
            padding: const EdgeInsets.only(right: QyraBrand.gapXs),
            child: Align(
              alignment: Alignment.centerRight,
              child: IgnorePointer(
                ignoring: menuOpen,
                child: FadeTransition(
                  opacity: pillFade,
                  child: _StatusPill(
                    mode: mode,
                    model: model,
                    status: status,
                    onTap: () => onOpenPanel('config'),
                  ),
                ),
              ),
            ),
          ),
          // ②③④ 三段里除胶囊以外的整组。菜单锚点挂在**这一组的顶**上：
          //    有附件时从附件条顶向上弹（不盖住附件卡），没附件时就是容器顶。
          //    菜单会盖住胶囊那一带，所以胶囊要淡出（见 ①）。
          CompositedTransformTarget(
            link: link,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                // ② 拖拽提示：只在平板、只在真的拖着东西进窗口时出现。用
                //    AnimatedSize 让它挤进来而不是盖住输入行 —— 盖住会让人
                //    以为输入框消失了。
                AnimatedSize(
                  duration: _sizeDuration(context, AppMotion.standard),
                  reverseDuration: _sizeDuration(context, AppMotion.quick),
                  curve: AppMotion.std,
                  alignment: Alignment.topCenter,
                  child: dropping
                      ? Padding(
                          padding: const EdgeInsets.only(bottom: QyraBrand.gapSm),
                          child: _DropHint(over: over, remaining: remaining, gradient: mode.gradient),
                        )
                      : const SizedBox(width: double.infinity, height: 0),
                ),
                // ③ 附件条：左缘与容器对齐（外层 12 的内边距就是容器的左缘），
                //    不在时高度收到 0，出现/移除都走 AnimatedSize，不"啪"地跳。
                AnimatedSize(
                  duration: _sizeDuration(context, AppMotion.standard),
                  reverseDuration: _sizeDuration(context, AppMotion.quick),
                  curve: AppMotion.std,
                  alignment: Alignment.topCenter,
                  child: attachments.isEmpty
                      ? const SizedBox(width: double.infinity, height: 0)
                      : Padding(
                          padding: const EdgeInsets.only(bottom: QyraBrand.gapSm),
                          child: QyraAttachmentStrip(
                            attachments: attachments,
                            onRemove: onRemoveAttachment,
                            onTap: onTapAttachment,
                          ),
                        ),
                ),
                // ④ 容器本体。
                surface,
              ],
            ),
          ),
        ],
      ),
    );
  }

  /// 容器本体的 Key 值。放在这里是因为它同时被单测用，而 `_ControlDock`
  /// 是私有类型，测试拿不到它的类。
  static const String dockKeyName = 'qyra-composer-dock';
}


/// 拖拽提示条：一行图标 + 一句「松手会怎样」。
class _DropHint extends StatelessWidget {
  const _DropHint({required this.over, required this.remaining, required this.gradient});

  final bool over;
  final int remaining;
  final List<Color> gradient;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final tint = over ? scheme.error : gradient.last;
    final text = over ? _MenuCard.fullHint : '松手加入附件（还可添加 $remaining 个）';
    return Semantics(
      liveRegion: true,
      label: text,
      child: Row(
        children: [
          Icon(
            over ? Icons.error_outline_rounded : Icons.file_download_outlined,
            size: 15,
            color: tint,
          ),
          const SizedBox(width: 6),
          Expanded(
            child: Text(
              text,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(fontSize: 11.5, color: over ? scheme.error : scheme.onSurfaceVariant),
            ),
          ),
        ],
      ),
    );
  }
}

/// 拖拽时贴在输入容器外沿的一圈描边。
///
/// 两态都用现成令牌，不用自选色：
/// - 不可放置：`scheme.error`（Danger）@0.72、1dp、不填充；
/// - 可放置：`gradient.last` @0.65 描边 + 内部 @0.10 淡填充。
///
/// 为什么不加粗到 1.5dp、也不用更亮的红：比 Danger 更亮会被读成「高亮 = 可以放」，
/// 而 1.5dp 打在玻璃 0.86 的实底上会糊出灰边。
class _DropRingPainter extends CustomPainter {
  const _DropRingPainter({required this.accent, required this.alarmColor, required this.alarm});

  final Color accent;
  final Color alarmColor;
  final bool alarm;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    // 内缩半个描边宽度，线才不会被裁在盒子外面。
    final rect = (Offset.zero & size).deflate(0.5);
    final rrect = RRect.fromRectAndRadius(rect, const Radius.circular(AppShape.xl));
    final stroke = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    if (alarm) {
      stroke.color = alarmColor.withValues(alpha: 0.72);
    } else {
      canvas.drawRRect(rrect, Paint()..color = accent.withValues(alpha: 0.10));
      stroke.color = accent.withValues(alpha: 0.65);
    }
    canvas.drawRRect(rrect, stroke);
  }

  @override
  bool shouldRepaint(_DropRingPainter oldDelegate) =>
      oldDelegate.alarm != alarm || oldDelegate.accent != accent || oldDelegate.alarmColor != alarmColor;
}

/// 「+」按钮：与右侧发送键同尺寸（36dp）的圆形按钮。
///
/// 材质与顶栏胶囊同族（6% 白底 + 8% 白描边），不再走 `GlassSurface`：
/// 它不模糊、没有投影，一层 `BoxDecoration` 就够，省下一个 `CustomPaint` 与
/// 一次形状求交 —— 这个键在键盘弹起时每帧都在重绘。
///
/// 展开时自身从 `+` 转 45° 变成 `×`，用同一个手势承担「开」与「关」，
/// 不额外加关闭键 —— 少一个需要辨认的控件。按压回缩与发送键同一档
/// （[AppMotion.press] + `0.92`），两键手感才一致。
class _PlusButton extends StatefulWidget {
  const _PlusButton({required this.open, required this.onTap});

  final bool open;
  final VoidCallback onTap;

  @override
  State<_PlusButton> createState() => _PlusButtonState();
}

class _PlusButtonState extends State<_PlusButton> {
  var _pressed = false;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Semantics(
      button: true,
      label: widget.open ? '收起附件菜单' : '添加附件',
      child: AnimatedScale(
        scale: _pressed ? 0.92 : 1.0,
        duration: AppMotion.press,
        curve: AppMotion.glide,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapDown: (_) => setState(() => _pressed = true),
          onTapCancel: () => setState(() => _pressed = false),
          onTapUp: (_) => setState(() => _pressed = false),
          onTap: widget.onTap,
          child: Container(
            width: _ControlDock.controlSize,
            height: _ControlDock.controlSize,
            // 描边走前景：写在 decoration 里会被 Container 算成内边距，
            // 36 的圆内部就只剩 34.4，图标再居中也会小一圈。
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: Colors.white.withValues(alpha: 0.06),
            ),
            foregroundDecoration: BoxDecoration(
              shape: BoxShape.circle,
              border: Border.all(width: 0.8, color: Colors.white.withValues(alpha: 0.08)),
            ),
            child: AnimatedRotation(
              // 0.125 圈 = 45°：`+` 的十字正好转成 `×`。
              turns: widget.open ? 0.125 : 0,
              duration: AppMotion.of(context, AppMotion.emphasized),
              curve: AppMotion.std,
              child: Icon(Icons.add_rounded, size: 19, color: scheme.onSurfaceVariant),
            ),
          ),
        ),
      ),
    );
  }
}

/// 状态胶囊：`● DeepSeek · 未接入 ›`。
///
/// 三条写死在代码里的取舍：
///   · **不用绿色**：两条链路都还没接后端，绿灯会被读成"已连通"。点只用 Warn；
///   · **不写模型名**：24dp 的胶囊装不下 `deepseek/deepseek-chat-v3.2-exp`，
///     顶栏与抽屉的快捷卡已经承担了模型展示。模型名放进 `Semantics` label，
///     读屏照样听得到，视觉上不占位置；
///   · **用 shortLabel 而不是 label**：`内置 DeepSeek · 未接入` 比
///     `DeepSeek · 未接入` 宽出一倍，24dp 高、单行的胶囊在 320dp 屏上会被挤爆。
class _StatusPill extends StatelessWidget {
  const _StatusPill({
    required this.mode,
    required this.model,
    required this.status,
    required this.onTap,
  });

  final QyraMode mode;

  /// 状态短句。由页面按「链路 + 配置是否齐全」算出，不写死在 mode 上 ——
  /// 同一个 DeepSeek 模式，配了密钥和没配密钥是两件事。
  final String status;

  /// 宿主当前的模型名。只进读屏标签，不画在界面上。空串 = 还没拉到 / 没配。
  final String model;

  /// 整行可点 → 打开「模型与参数」面板。
  final VoidCallback onTap;

  /// 视觉高度。
  static const double height = 24;

  /// 命中区高度：视觉 24 太窄，手指点不准，补到 44（WCAG 2.5.5 的建议值）。
  ///
  /// 上 14 / 下 6 并不平均 —— 胶囊与下方容器只隔 6dp，多出来的 4dp 让给上方
  /// （那是消息区的空白）。这样视觉间距仍是定稿的 6，命中区照样满 44。
  static const double hitHeight = 44;

  /// 视觉下沿与下方元素的间距。
  static const double bottomGap = 6;

  /// 未就绪时的状态点（Warn）。就绪时的绿点见 [_StatusPill.build] ——
  /// 点色必须跟着 status 走，写死一种颜色就会出现「就绪 + 橙色警告点」。
  static const Color dotColor = Color(0xFFF5A524);

  /// 就绪态的点色。深色用亮绿，浅色压深（亮绿在白底只有 1.6:1）。
  static const Color okDotColor = Color(0xFF3DD68C);
  static const Color okDotColorOnLight = Color(0xFF0E8A5F);

  /// 命中区／视觉体的 Key 值。同 [_ControlDock.dockKeyName]：`_StatusPill`
  /// 是私有类型，单测只能靠 Key 找它。
  static const String keyName = 'qyra-status-pill';

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final text = '${mode.shortLabel} · $status';
    // 材质与状态点都分深浅两档：2.5 之前这里写死"白 6% + 白 8% 线 + 橙色点"，
    // 浅色主题下三样全废（白线白底看不见、橙点 1.9:1）。
    final fill = dark ? Colors.white.withValues(alpha: 0.06) : Colors.black.withValues(alpha: 0.04);
    final line = dark ? Colors.white.withValues(alpha: 0.10) : Colors.black.withValues(alpha: 0.08);
    // 点色跟状态走：「就绪 / 已配置」配绿点，其余配金点。
    // 浅色下两种颜色都要压深：亮绿与亮金在白底都不到 2:1，等于"看不见但看起来有"。
    final ready = status == '就绪' || status == '已配置';
    final dot = ready
        ? (dark ? okDotColor : okDotColorOnLight)
        : (dark ? dotColor : const Color(0xFFB26A00));
    // 模型名拼进标签的后半段：读屏用户听到的是「DeepSeek · 未配置；当前模型
    // deepseek-chat，模型与参数，双击打开」，视觉上仍然只有 24dp 的三个元素。
    final label = model.isEmpty
        ? '$text；模型与参数，双击打开'
        : '$text；当前模型 $model，模型与参数，双击打开';
    return Semantics(
      key: const ValueKey<String>(keyName),
      button: true,
      // 整行读成一句：三个子元素（点 / 文字 / 箭头）各自成节点会被读成三段噪音。
      excludeSemantics: true,
      label: label,
      // `excludeSemantics` 会把下层 GestureDetector 的语义点击一并摘掉，读屏
      // 「双击」就没了落脚点。动作在这里补回来 —— 手指点击仍走 GestureDetector，
      // 两条路径不会互相触发。
      onTap: onTap,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: onTap,
        child: SizedBox(
          height: hitHeight,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.end,
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              Padding(
                padding: const EdgeInsets.only(bottom: bottomGap),
                child: Container(
                  height: height,
                  padding: const EdgeInsets.symmetric(horizontal: QyraBrand.gapSm),
                  decoration: ShapeDecoration(
                    shape: const StadiumBorder(),
                    color: fill,
                  ),
                  // 发丝线挂在前景的 StadiumBorder 上：与胶囊同源，两端半圆处
                  // 线宽不会被拉伸，也不会像 decoration 那样吃掉 0.8 的内宽。
                  foregroundDecoration: ShapeDecoration(
                    shape: StadiumBorder(
                      side: BorderSide(color: line, width: 0.8),
                    ),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Container(
                        width: 6,
                        height: 6,
                        decoration: BoxDecoration(color: dot, shape: BoxShape.circle),
                      ),
                      const SizedBox(width: 6),
                      // 必须 Flexible：textScale 2.0 时 `DeepSeek · 未接入` 一行要
                      // 323dp，胶囊只有 316 可用，不给 flex 就会溢出 7.5dp 画出
                      // 黄黑条。省略号比截断更诚实 —— 用户看得出来这里还有字。
                      Flexible(
                        child: Text(
                          text,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          // height 1.1 而不是 mono 默认的 1.55：24dp 高、字 10.5，
                          // 1.55 的行高在 textScale 1.5 时会顶破胶囊
                          // （10.5 × 1.5 × 1.55 ≈ 24.4）。
                          style: AppType.mono(size: 10.5, color: scheme.onSurfaceVariant, height: 1.1),
                        ),
                      ),
                      const SizedBox(width: 2),
                      Icon(Icons.chevron_right_rounded, size: 12, color: scheme.onSurfaceVariant),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// 发送键。两个状态：
///
/// - **空态**（无文字且无附件）：灰底半透明、图标减淡、点不动。空容器上有东西
///   可点却没有反馈，比根本没有按钮更让人怀疑「是不是没点中」。
/// - **激活态**：模式渐变 + 呼吸外发光。发光只做「有内容待发」的暗示，节奏取
///   [AppMotion.breath]（2.4s 一个周期），慢到不抢注意力；系统要求减少动画时
///   停在 alpha 0.28 的静止帧。
///
/// 2.5 把光晕从 `0.15→0.35 / blur 12 / spread 2` 收到 `0.24→0.32 / blur 10 /
/// spread 1`：36dp 的圆配 12dp 的光晕，在深色底上不再像"光晕"，而像一块发亮的
/// 方块。收窄后仍是「有东西在轻轻呼吸」，但边界还是圆的。
class _SendButton extends StatefulWidget {
  const _SendButton({required this.gradient, required this.active, required this.onTap});

  final List<Color> gradient;
  final bool active;
  final VoidCallback onTap;

  @override
  State<_SendButton> createState() => _SendButtonState();
}

class _SendButtonState extends State<_SendButton> with SingleTickerProviderStateMixin {
  late final AnimationController _breath = AnimationController(
    vsync: this,
    duration: AppMotion.breath,
  );

  var _pressed = false;

  /// 呼吸是否真的在跑。停止时用静止帧 alpha 0.28（= 0.24 + 0.08 * 0.5）。
  var _breathing = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _syncBreathing();
  }

  @override
  void didUpdateWidget(_SendButton oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.active != widget.active) _syncBreathing();
  }

  @override
  void dispose() {
    _breath.dispose();
    super.dispose();
  }

  void _syncBreathing() {
    // 只在激活态且系统没要求减少动画时循环；循环动画必须停帧，否则
    // 「移除动画」设置下这圈光晕会一直亮着闪。
    final wanted = widget.active && !AppMotion.reduced(context);
    if (wanted == _breathing) return;
    _breathing = wanted;
    if (wanted) {
      _breath.repeat();
    } else {
      _breath.stop();
    }
  }

  /// 0..1 的正弦呼吸相位；不在跑时固定 0.5（对应 alpha 0.28）。
  double get _breathPhase =>
      _breathing ? 0.5 + 0.5 * math.sin(_breath.value * 2 * math.pi) : 0.5;

  double get _glowAlpha => 0.24 + 0.08 * _breathPhase; // 0.24 → 0.32

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final active = widget.active;
    final iconColor = active ? Colors.white : scheme.onSurfaceVariant.withValues(alpha: 0.5);
    return Semantics(
      button: true,
      enabled: active,
      label: '发送',
      child: AnimatedScale(
        scale: _pressed && active ? 0.92 : 1.0,
        duration: AppMotion.press,
        curve: AppMotion.glide,
        child: GestureDetector(
          // 空态直接把回调摘掉：点下去连按压动画都不会有，语义上是真的禁用。
          onTapDown: active ? (_) => setState(() => _pressed = true) : null,
          onTapCancel: active ? () => setState(() => _pressed = false) : null,
          onTapUp: active ? (_) => setState(() => _pressed = false) : null,
          onTap: active ? widget.onTap : null,
          child: AnimatedBuilder(
            animation: _breath,
            builder: (context, child) => Container(
              width: _ControlDock.controlSize,
              height: _ControlDock.controlSize,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                // 外发光单独画在外层：内层的填充走隐式动画，不能让它每帧被重建。
                boxShadow: active
                    ? [
                        BoxShadow(
                          color: widget.gradient.last.withValues(alpha: _glowAlpha),
                          blurRadius: 10,
                          spreadRadius: 1,
                        ),
                      ]
                    : null,
              ),
              child: child,
            ),
            child: AnimatedContainer(
              duration: AppMotion.of(context, AppMotion.emphasized),
              curve: AppMotion.std,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                gradient: active ? LinearGradient(colors: widget.gradient) : null,
                color: active ? null : scheme.onSurface.withValues(alpha: 0.12),
              ),
              child: Icon(Icons.arrow_upward_rounded, size: 18, color: iconColor),
            ),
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
        // 用户气泡用与发送键、顶栏同一支笔的双色渐变：整页只有「我这侧」是有色的，
        // 渐变越统一，越一眼看出哪些话是我说的。
        gradient: mine
            ? LinearGradient(begin: Alignment.topLeft, end: Alignment.bottomRight, colors: g)
            : null,
        color: mine
            ? null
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

/// 附件菜单的「液态弹出」外壳。
///
/// 为什么自己拿一个 AnimationController 而不是 AnimatedSwitcher：
/// 进场要 [AppMotion.standard]、退场要 [AppMotion.quick]，两者的时长不同，
/// 而卸载时机必须等退场动画真的走完 —— 这个状态只有控制器能准确告诉我们。
class _AttachmentMenu extends StatefulWidget {
  const _AttachmentMenu({
    required this.open,
    required this.mode,
    required this.available,
    required this.menuHeight,
    required this.cardKey,
    required this.filesFull,
    required this.onPickGallery,
    required this.onPickCamera,
    required this.onPickFiles,
    required this.onDismissed,
  });

  /// 目标状态。false 时反向播放，播完回调 [onDismissed]。
  final bool open;
  final QyraMode mode;

  /// 坞顶到屏幕顶的可用高度。null = 还没量到（首帧），此时不压高度。
  final double? available;

  /// 菜单上一轮实测高度。0 = 从未量到，用 [_menuHeightFallback]。
  final double menuHeight;

  /// 挂在 [_MenuCard] 上，用来实测菜单真实高度（随字号/字体 fallback 漂移）。
  final GlobalKey cardKey;

  /// 附件已达 9 个上限：只有「文件」这一项禁用。
  final bool filesFull;
  final VoidCallback onPickGallery;
  final VoidCallback onPickCamera;
  final VoidCallback onPickFiles;

  /// 收起动画播完（或系统关闭动画、直接落位）时通知父级把菜单移出树。
  final VoidCallback onDismissed;

  /// 从未量到过高度时的保守上限。
  ///
  /// 173 = 12(卡片内边距 6×2) + 3×48(三项) + 9(分隔线 1 + 上下各 4) + 8(余量)。
  /// 兜底宁大勿小：偏大只多出一次滚动，偏小是第三项被安全区吃掉。
  static const double menuHeightFallback = 173;

  @override
  State<_AttachmentMenu> createState() => _AttachmentMenuState();
}

class _AttachmentMenuState extends State<_AttachmentMenu> with SingleTickerProviderStateMixin {
  late final AnimationController _c = AnimationController(
    vsync: this,
    duration: AppMotion.standard,
    reverseDuration: AppMotion.quick,
  );

  /// 进场快出慢停、退场慢起快走；透明度与缩放共用同一条曲线。
  late final Animation<double> _curve = CurvedAnimation(
    parent: _c,
    curve: AppMotion.enter,
    reverseCurve: AppMotion.exit,
  );

  /// 0.90 → 1.0 的缩放，锚在左下角：视觉上从「+」按钮那里长出来。
  ///
  /// 2.4 把起点从 0.85 收到 0.90：菜单项从两项变三项，整块变高了，同样的
  /// 13% 收缩在视觉上就是「从很小长到很大」，过了。
  late final Animation<double> _scale = Tween<double>(begin: 0.90, end: 1.0).animate(_curve);

  var _notified = false;

  @override
  void initState() {
    super.initState();
    _c.addStatusListener(_onStatus);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _sync();
  }

  @override
  void didUpdateWidget(_AttachmentMenu oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.open != widget.open) _sync();
  }

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  void _onStatus(AnimationStatus status) {
    if (status == AnimationStatus.dismissed && !widget.open) _notifyDismissed();
  }

  void _sync() {
    if (AppMotion.reduced(context)) {
      // 系统要求减少动画：不做过渡，直接落位。
      _c.value = widget.open ? 1 : 0;
      if (!widget.open) _notifyDismissed();
      return;
    }
    if (widget.open) {
      // 重新打开时把「已通知卸载」的闩复位，否则第二次收起不会再回调。
      _notified = false;
      _c.forward();
    } else if (_c.value == 0) {
      // 已经在 0：reverse() 是空操作，不会派发 dismissed（例如菜单被重建后
      // 首帧就是收起状态），这里补一次通知，否则它会永远挂在树上。
      _notifyDismissed();
    } else {
      _c.reverse();
    }
  }

  /// 通知父级把菜单移出树。
  ///
  /// 时机很关键，`setState` 安不安全取决于当前处在帧的哪一段：
  /// · 动画 status 回调发生在 `transientCallbacks`（帧首），此时通知父级，它的
  ///   `setState` 会在**同一帧**的 build 里生效，菜单当场就没了，不少一帧；
  /// · 而系统「移除动画」的路径是直接给 `controller.value` 赋值，会同步触发 status，
  ///   那时正处在 build/布局阶段（`persistentCallbacks`），同步 setState 会抛
  ///   "setState() called during build"，只能推迟到帧尾。
  void _notifyDismissed() {
    if (_notified) return;
    _notified = true;
    if (SchedulerBinding.instance.schedulerPhase == SchedulerPhase.persistentCallbacks) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) widget.onDismissed();
      });
    } else {
      widget.onDismissed();
    }
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: _curve,
      builder: (context, child) => Transform.translate(
        // 轻微上移 8dp，和气泡进场同一个距离，读起来才像同一套语言。
        offset: Offset(0, AppMotion.rise * (1 - _curve.value)),
        child: FadeTransition(
          opacity: _curve,
          child: ScaleTransition(
            scale: _scale,
            alignment: Alignment.bottomLeft,
            child: child,
          ),
        ),
      ),
      child: _clamped(
        _MenuCard(
          key: widget.cardKey,
          mode: widget.mode,
          filesFull: widget.filesFull,
          onPickGallery: widget.onPickGallery,
          onPickCamera: widget.onPickCamera,
          onPickFiles: widget.onPickFiles,
        ),
      ),
    );
  }

  /// 上方空间不够时把菜单压成可滚动。
  ///
  /// 判定用**实测高度 + 8**，不写死常量：字号 1.5 时菜单能到 230dp，写死 173
  /// 会把第三项裁掉。从未量到过（`menuHeight == 0`）才退到保守的 173。
  Widget _clamped(Widget child) {
    final available = widget.available;
    // 量到 0 视为「没测到」，不要拿它去比 —— 否则 `available < 0 + 8` 恒假。
    final needed = (widget.menuHeight > 0 ? widget.menuHeight : _AttachmentMenu.menuHeightFallback) + 8;
    if (available == null || available >= needed) return child;
    return ConstrainedBox(
      constraints: BoxConstraints(maxHeight: math.max(available, 96)),
      child: SingleChildScrollView(child: child),
    );
  }
}

/// 毛玻璃菜单卡片。
///
/// 描边由 `GlassSurface` 自己的发丝线（0.8–1px，画在形状内侧）承担，不再额外套一层
/// `Border.all` —— 两层细线叠在一起会出现「双环」，玻璃味立刻就没了。
class _MenuCard extends StatelessWidget {
  const _MenuCard({
    super.key,
    required this.mode,
    required this.filesFull,
    required this.onPickGallery,
    required this.onPickCamera,
    required this.onPickFiles,
  });

  final QyraMode mode;

  /// 附件已达 9 个上限：只有「文件」这一项禁用。
  ///
  /// **注意这里没有 `picking`**：等待选择器返回时菜单项必须仍然可点（点了会给一句
  /// 「正在等待选择器返回…」的回执）。把 `_picking` 写成禁入门，等于在宿主不回传
  /// activity result（BUG-01）时把菜单锁死 —— 点了没反应比多点一次难受得多。
  final bool filesFull;
  final VoidCallback onPickGallery;
  final VoidCallback onPickCamera;
  final VoidCallback onPickFiles;

  /// 基准宽度：够放下两行副标题不折行，又不至于在 320dp 窄屏上贴到右边缘。
  static const double baseWidth = 240;

  /// 上限文案。菜单禁用副标题与拖拽回执共用同一句，避免两处说法不一致。
  static const String fullHint = '已达 9 个上限，先删掉几个';

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    // 大字号下 240dp 放不下一整行副标题，跟着 textScale 放宽；上限再被屏宽兜住，
    // 免得在 320dp 窄屏 + 1.5 字号时把菜单顶出屏幕两侧。
    final scale = MediaQuery.textScalerOf(context).scale(1).clamp(1.0, 1.5).toDouble();
    final screenWidth = MediaQuery.sizeOf(context).width;
    final width = math.min(baseWidth * scale, math.max(screenWidth - 32, 160.0));
    return SizedBox(
      width: width,
      child: GlassSurface(
        tier: GlassTier.card,
        borderRadius: AppShape.radiusLg,
        padding: const EdgeInsets.all(6),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _MenuTile(
              icon: Icons.photo_library_rounded,
              title: '相册 / 图片',
              // 如实写「图片」：image_picker 选不了任意文件，文案不能承诺做不到的事。
              subtitle: '从系统相册多选图片',
              gradient: mode.gradient,
              onTap: onPickGallery,
            ),
            _MenuTile(
              icon: Icons.photo_camera_rounded,
              title: '拍照',
              subtitle: '调起相机，拍完加入附件',
              gradient: mode.gradient,
              onTap: onPickCamera,
            ),
            // 1dp 细分隔线：前两项是「拍 / 取图片」，第三项是「取任意文件」，
            // 语义上换了一类，需要一道缝把它们分开。h8/v4 的外边距也计进了
            // 菜单高度（12 + 3×48 + 分隔线 9 + 间距 8 = 173），别随手改。
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
              child: Container(height: 1, color: scheme.outline.withValues(alpha: 0.9)),
            ),
            _MenuTile(
              icon: Icons.folder_open_rounded,
              // 标题仍写「文件」：原因放副标题。标题变成「文件（已达 9 个上限）」
              // 会在 170dp 里折行，把 tile 从 48 顶到 60 以上。
              title: '文件',
              subtitle: filesFull ? fullHint : '文档 / 代码 / 压缩包，最多 9 个',
              gradient: mode.gradient,
              enabled: !filesFull,
              onTap: onPickFiles,
            ),
          ],
        ),
      ),
    );
  }
}

/// 菜单项：图标块 + 标题 + 副标题。
///
/// 不用 InkWell：水波纹画在最近的 Material 上，而那一层在玻璃下面，被模糊和
/// 半透明填充挡住，等于没有反馈。这里用手写的按压底色，跟玻璃材质对得上。
class _MenuTile extends StatefulWidget {
  const _MenuTile({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.gradient,
    required this.onTap,
    this.enabled = true,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final List<Color> gradient;
  final VoidCallback onTap;

  /// 禁用态：整项 0.45 透明、`onTap` 摘掉、读屏标 `enabled: false`。
  ///
  /// 只降透明度而不是换一套配色：菜单项本来就是「图标块 + 两行字」，换色会让
  /// 禁用项看起来像另一个控件，而它只是暂时不可用。
  final bool enabled;

  @override
  State<_MenuTile> createState() => _MenuTileState();
}

class _MenuTileState extends State<_MenuTile> {
  var _pressed = false;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final enabled = widget.enabled;
    // 禁用态四值（不是整体降 alpha）：标题 0.45 保住 4.5:1，副标题保持 100%
    // 才读得出「为什么不能点」，图标块去渐变改实底 —— 渐变只降 alpha 会变成
    // 一块半亮的紫，看着仍然像可以点。
    final titleColor = enabled ? scheme.onSurface : scheme.onSurface.withValues(alpha: 0.45);
    final subtitleColor = scheme.onSurfaceVariant;
    final blockColor = enabled ? null : scheme.onSurface.withValues(alpha: 0.10);
    final iconColor = enabled ? Colors.white : scheme.onSurfaceVariant.withValues(alpha: 0.55);
    return Semantics(
      button: true,
      enabled: enabled,
      label: widget.title,
      hint: widget.subtitle,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTapDown: enabled ? (_) => setState(() => _pressed = true) : null,
        onTapCancel: enabled ? () => setState(() => _pressed = false) : null,
        onTapUp: enabled ? (_) => setState(() => _pressed = false) : null,
        // 禁用时摘掉回调：点下去连按压动画都不该有，语义上才是真的不可用。
        onTap: enabled ? widget.onTap : null,
        child: AnimatedContainer(
          duration: AppMotion.press,
          curve: AppMotion.glide,
          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
          decoration: BoxDecoration(
            borderRadius: AppShape.radiusSm,
            color: _pressed ? scheme.onSurface.withValues(alpha: 0.07) : Colors.transparent,
          ),
          child: Row(
            children: [
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  borderRadius: AppShape.radiusSm,
                  color: blockColor,
                  gradient: blockColor == null ? LinearGradient(colors: widget.gradient) : null,
                ),
                child: Icon(widget.icon, size: 17, color: iconColor),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      widget.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      // 必须锁行高：不设 height 时 SkParagraph 取各 run 字体度量的
                      // 最大值，`相册 / 图片` 这类中英混排会走 CJK fallback
                      // （ascent+descent ≈ 1.4em），两行从 29.1dp 涨到 34.6dp，
                      // 超过图标块的 32dp → tile 从 48 变 51、菜单从 165 变 177，
                      // 溢出兜底阈值 173 当场失效，第三项被安全区裁掉。
                      style: TextStyle(
                        fontSize: 13.5,
                        height: 1.15,
                        fontWeight: FontWeight.w500,
                        color: titleColor,
                      ),
                    ),
                    const SizedBox(height: 1),
                    Text(
                      widget.subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(fontSize: 10.5, height: 1.15, color: subtitleColor),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

