// QyraAI 2.2–2.5 的布局、导航与输入链路验证（无设备时的替代证据）。
//
// 硬约束：
//   1. 模式切换已从主界面移除，输入容器里只剩「+ / 输入框 / 发送」；
//   2. 状态胶囊在容器**外**（右上），点击会请求宿主打开「模型与参数」面板
//      （2.3 起 panel id = config）；
//   3. 宿主改模式后必须反向通知 Flutter（配色/预设跟着变）；
//   4. 手机与平板共用同一容器，只有一个输入框；
//   5. 2.4：附件菜单三项（相册 / 拍照 / 文件）、发送键空态不可点、选文件后
//      附件条出现卡片；
//   6. 2.5：容器单行 54、胶囊命中区 44、附件条在容器外上方、空态收到 400/480、
//      模型名只进胶囊的读屏标签（界面上不再占一行）。
// 真机渲染（玻璃模糊、字体度量、输入法、SAF 返回）仍需设备验证，本测试不替代它。

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:dsh_app/qyra/input/qyra_document_picker.dart';
import 'package:dsh_app/qyra/shell/qyra_chat_shell.dart';
import 'package:dsh_app/qyra/theme/qyra_brand.dart';
import 'package:dsh_app/qyra/widgets/qyra_attachment_strip.dart';
import 'package:dsh_app/qyra/widgets/qyra_mark.dart';

/// 记录通道调用的假宿主：不依赖平台侧，纯 Dart 断言。
class _FakeHost extends QyraHost {
  _FakeHost();

  final List<String> panels = <String>[];
  final List<QyraMode> pushedModes = <QyraMode>[];

  /// 每次 `notifySessionCleared` 报上来的条数。空列表 = 一条都没回传（宿主会
  /// 因此不弹回执）。
  final List<int> clearedCounts = <int>[];

  /// 每次 `notifySessions` 推上来的清单与活动 id（真实通道在测试里没有宿主）。
  final List<List<Map<String, Object?>>> pushedSessions = <List<Map<String, Object?>>>[];
  final List<String> pushedActiveIds = <String>[];

  void Function(QyraMode)? _onMode;
  void Function(QyraModelConfig)? _onConfig;
  void Function(QyraDropState)? _onDragState;
  void Function(QyraDroppedFiles)? _onFilesDropped;
  void Function()? _onClearSession;
  void Function(String id)? _onOpenSession;
  void Function()? _onNewSession;
  void Function(String id)? _onDeleteSession;
  void Function(String id, String title)? _onRenameSession;
  void Function(String id, bool pinned)? _onSetPinned;
  void Function(List<String> ids)? _onDeleteSessions;
  void Function(String text)? _onInsertText;

  @override
  Future<void> openPanel(String panel) async => panels.add(panel);

  @override
  Future<void> setMode(QyraMode mode) async => pushedModes.add(mode);

  @override
  Future<QyraMode?> fetchMode() async => null;

  @override
  Future<QyraModelConfig?> fetchConfig() async => null;

  @override
  Future<QyraDocumentPick> pickFiles({required int maxCount}) async => QyraDocumentPick.empty;

  /// 真通道 `qyra/session` 在测试里没有宿主，覆写成记录调用即可。
  @override
  Future<void> notifySessionCleared(int count) async => clearedCounts.add(count);

  @override
  Future<void> notifySessions({
    required List<Map<String, Object?>> items,
    required String activeId,
  }) async {
    pushedSessions.add(items);
    pushedActiveIds.add(activeId);
  }

  @override
  void bindHostListener({
    void Function(QyraMode mode)? onMode,
    void Function(QyraModelConfig config)? onConfig,
    void Function(QyraDropState state)? onDragState,
    void Function(QyraDroppedFiles dropped)? onFilesDropped,
    void Function()? onClearSession,
    void Function(String id)? onOpenSession,
    void Function()? onNewSession,
    void Function(String id)? onDeleteSession,
    // 2.8 新增的三条 + 技能插入：假宿主只登记，不驱动。
    void Function(String id, String title)? onRenameSession,
    void Function(String id, bool pinned)? onSetPinned,
    void Function(List<String> ids)? onDeleteSessions,
    void Function(String text)? onInsertText,
  }) {
    _onMode = onMode;
    _onConfig = onConfig;
    _onDragState = onDragState;
    _onFilesDropped = onFilesDropped;
    _onClearSession = onClearSession;
    _onOpenSession = onOpenSession;
    _onNewSession = onNewSession;
    _onDeleteSession = onDeleteSession;
    _onRenameSession = onRenameSession;
    _onSetPinned = onSetPinned;
    _onDeleteSessions = onDeleteSessions;
    _onInsertText = onInsertText;
  }

  /// 兼容旧调用点：只关心模式的注册仍然走这条。
  @override
  void bindModeListener(void Function(QyraMode mode) onMode) =>
      bindHostListener(onMode: onMode);

  /// 模拟宿主（设置页）切换模式后反向推送。
  void pushMode(QyraMode mode) => _onMode?.call(mode);

  /// 模拟宿主保存参数后推送。
  void pushConfig(String model) => _onConfig?.call(
        QyraModelConfig(
          model: model,
          temperature: 0.7,
          topP: 0.95,
          maxTokens: 4096,
          contextLength: 65536,
          apiKey: '',
          baseUrl: '',
        ),
      );

  /// 模拟宿主推送拖拽状态。
  void pushDrag({required bool entered, int count = 1}) =>
      _onDragState?.call(QyraDropState(entered: entered, count: count));

  /// 模拟宿主推送拖拽落地。
  void pushDropped(List<QyraAttachment> files, {List<String> rejected = const []}) =>
      _onFilesDropped?.call(QyraDroppedFiles(files: files, rejected: rejected));

  /// 模拟顶栏 ⊕ 发来的 `clearSession`。
  void pushClearSession() => _onClearSession?.call();

  /// 模拟抽屉点了某一条会话。
  void pushOpenSession(String id) => _onOpenSession?.call(id);

  /// 模拟抽屉的「新对话」。
  void pushNewSession() => _onNewSession?.call();

  /// 模拟旧版单条删除（2.8 起 UI 走批量接口，通道方法仍保留）。
  void pushDeleteSession(String id) => _onDeleteSession?.call(id);

  /// 模拟抽屉长按 → 重命名。
  void pushRenameSession(String id, String title) => _onRenameSession?.call(id, title);

  /// 模拟抽屉长按 → 置顶 / 取消置顶。
  void pushSetPinned(String id, bool pinned) => _onSetPinned?.call(id, pinned);

  /// 模拟多选批量删除。
  void pushDeleteSessions(List<String> ids) => _onDeleteSessions?.call(ids);

  /// 模拟设置页点「插入到输入框」。
  void pushInsertText(String text) => _onInsertText?.call(text);
}

/// 假文件选择器：不发通道、直接给一份固定结果。
class _FakePicker extends QyraAttachmentPicker {
  _FakePicker(this.result);

  final QyraDocumentPick result;
  int? lastMaxCount;

  @override
  Future<QyraDocumentPick> pickFiles({required int maxCount}) async {
    lastMaxCount = maxCount;
    return result;
  }
}

/// 内存版草稿存储。
///
/// 真实的 [QyraDraftStore] 走 SharedPreferences，在 flutter_test 里没有宿主；
/// 注入它既能验证「发完清空草稿」，也不用去 mock 平台通道。
class _MemoryDraftSink {
  String text = '';

  Future<void> save(String value) async => text = value;
}

Widget _app(
  QyraHost host, {
  QyraAttachmentPicker? picker,
  _MemoryDraftSink? sink,
  String initialDraft = '',
  // 这些用例测的是 DeepSeek 分支的文案与布局；显式钉住，默认值改成 AiQyll 也不受影响。
  QyraMode mode = QyraMode.deepSeek,
}) {
  return MaterialApp(
    debugShowCheckedModeBanner: false,
    theme: QyraBrand.dark(),
    locale: const Locale('zh', 'CN'),
    supportedLocales: const [Locale('zh', 'CN')],
    localizationsDelegates: const [
      GlobalMaterialLocalizations.delegate,
      GlobalWidgetsLocalizations.delegate,
      GlobalCupertinoLocalizations.delegate,
    ],
    home: QyraChatShell(
      host: host,
      picker: picker ?? const QyraAttachmentPicker(),
      initialDraft: initialDraft,
      saveDraft: (sink ?? _MemoryDraftSink()).save,
      initialMode: mode,
    ),
  );
}

/// 发送键那层的 GestureDetector：图标往上找最近的 GestureDetector 就是它。
GestureDetector _sendButton(WidgetTester tester) {
  final finder = find.ancestor(
    of: find.byIcon(Icons.arrow_upward_rounded),
    matching: find.byType(GestureDetector),
  );
  return tester.widgetList<GestureDetector>(finder).first;
}

void main() {
  testWidgets('手机档：胶囊在容器外，容器里只有输入，没有模式段控', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    // 状态胶囊：模式名 + 真实状态 + 去设置的暗示（2.5 起移到容器外、右上）
    expect(find.text('DeepSeek · 未配置'), findsOneWidget);
    // 模型名不再占界面的一行，只进读屏标签（见「模型名进胶囊的读屏标签」）
    expect(find.text('模式与设置'), findsNothing);
    // 模式切换已移出主界面：不应再有可点的段控标签
    expect(find.text('AiQyll'), findsNothing);
    // 输入框只有一个
    expect(find.byType(TextField), findsOneWidget);
    // 空状态预设（DeepSeek 口径）
    expect(find.text('读一遍这个仓库'), findsOneWidget);
    expect(find.text('在容器里跑一次构建'), findsNothing);

    // 几何：容器单行 54（上 9 + 控件 36 + 下 9）；胶囊命中区 44，
    // 下沿正贴容器顶 —— 视觉上只隔 6（那 6 在命中区内），所以这里比的是命中区。
    final dock = find.byKey(const ValueKey<String>('qyra-composer-dock'));
    final pill = find.byKey(const ValueKey<String>('qyra-status-pill'));
    expect(tester.getSize(dock).height, 54);
    expect(tester.getSize(pill).height, 44);
    expect(tester.getBottomLeft(pill).dy, tester.getTopLeft(dock).dy);
    // 胶囊右缘比容器右缘内缩 4（外层 12 + 4 = 离屏幕 16）
    expect(tester.getTopRight(dock).dx - tester.getBottomRight(pill).dx, 4);
  });

  // 2.3：状态点击从「设置」改成「模型与参数」（panel id = config）。
  // 模式与采样参数都在那个面板里，状态胶囊是它的第三个入口。
  testWidgets('点状态胶囊会请求宿主打开模型与参数面板', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.text('DeepSeek · 未配置'));
    await tester.pump(const Duration(milliseconds: 200));
    expect(host.panels, ['config']);
  });

  testWidgets('宿主推送 AiQyll：状态、标题、预设都要跟着变', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    host.pushMode(QyraMode.aiQyll);
    await tester.pump(const Duration(milliseconds: 500));

    expect(find.text('AiQyll · 就绪'), findsOneWidget);
    // 2.8：AiQyll 的预设改成三件本机真能做的事（原先写的是容器与远程主机，
    // 那两条链路都还没接，挂在空态里等于承诺做不到的事）。
    expect(find.text('看看工作目录里有什么'), findsOneWidget);
    expect(find.text('读一遍这个仓库'), findsNothing);
  });

  testWidgets('平板档：同一容器，只有一个输入框', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.byType(QyraChatShell), findsOneWidget);
    expect(find.byType(TextField), findsOneWidget);
    expect(find.text('DeepSeek · 未配置'), findsOneWidget);
    // 平板档的容器同样是 54 单行（只是更宽），不存在第二套结构
    expect(tester.getSize(find.byKey(const ValueKey<String>('qyra-composer-dock'))).height, 54);
  });

  testWidgets('发送消息：气泡出现，未配密钥时如实报错', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final sink = _MemoryDraftSink();

    await tester.pumpWidget(_app(_FakeHost(), sink: sink));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.enterText(find.byType(TextField), '你好 Qyra');
    await tester.testTextInput.receiveAction(TextInputAction.send);
    await tester.pump(const Duration(milliseconds: 100));

    expect(find.text('你好 Qyra'), findsOneWidget);
    // 发送后草稿必须立刻被清空，否则下次冷启动会「复活」已发出的内容。
    expect(sink.text, '');

    // 演示回执有 480ms 延时（AppMotion.slow），跑完定时器再断言。
    await tester.pump(const Duration(milliseconds: 600));
    expect(find.textContaining('还没有配置 API Key'), findsOneWidget);

    // 气泡逐项错开（AppMotion.stagger = 30ms）残留的短定时器。
    await tester.pump(const Duration(milliseconds: 400));
  });

  // 2.4：菜单从两项变三项，第三项是「文件」（文档 / 代码 / 压缩包）。
  testWidgets('附件菜单有 3 项，第三项是「文件」', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.text('相册 / 图片'), findsOneWidget);
    expect(find.text('拍照'), findsOneWidget);
    expect(find.text('文件'), findsOneWidget);
    // 顺序：文件必须排在拍照下面（分隔线之后的那一项）。
    expect(
      tester.getTopLeft(find.text('文件')).dy,
      greaterThan(tester.getTopLeft(find.text('拍照')).dy),
    );

    // 收起菜单，别把动画定时器留到测试结束。
    await tester.tapAt(const Offset(200, 200));
    await tester.pump(const Duration(milliseconds: 400));
  });

  // 2.4：空输入时发送键的 onTap 真的被摘掉，不是只改颜色。
  testWidgets('输入为空时发送键不可点，有文字后可点', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    expect(_sendButton(tester).onTap, isNull);

    await tester.enterText(find.byType(TextField), '写个测试');
    // 草稿防抖 400ms，跑完再断言，避免测试结束时还有挂起的 Timer。
    await tester.pump(const Duration(milliseconds: 500));

    expect(_sendButton(tester).onTap, isNotNull);
  });

  // 2.4：选文件 → 附件条出现卡片。这条覆盖「宿主通道 → 过滤 → 列表 → 视图」整链。
  testWidgets('选文件后附件条出现一张图片卡', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    final picker = _FakePicker(
      const QyraDocumentPick(
        accepted: <QyraAttachment>[
          QyraAttachment(path: '/tmp/qyra_att/mock.png', name: 'mock.png', isImage: true),
        ],
        notices: <String>[],
        cancelled: false,
      ),
    );
    await tester.pumpWidget(_app(_FakeHost(), picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.byType(QyraAttachmentStrip), findsNothing);

    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump(const Duration(milliseconds: 400));
    await tester.tap(find.text('文件'));
    await tester.pump(const Duration(milliseconds: 100));
    await tester.pump(const Duration(milliseconds: 400));

    expect(picker.lastMaxCount, 9);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);
    // 2.5：附件条搬到容器**外**、容器上方（卡片带横向滚动，塞进 28 圆角会被裁角）
    expect(
      tester.getBottomLeft(find.byType(QyraAttachmentStrip)).dy,
      lessThanOrEqualTo(tester.getTopLeft(find.byKey(const ValueKey<String>('qyra-composer-dock'))).dy),
    );
    expect(find.byType(Image), findsOneWidget);
    // 图片附件进来后发送键要立刻变可点（附件也是内容）。
    expect(_sendButton(tester).onTap, isNotNull);

    // 删除键热区 ≥ 550dp²（结构上是 24×24=576；WCAG 2.5.8 的下限是 24dp）。
    // 这条专门守「有人为了对齐设计把热区高度改小」—— 改了这里会红。
    final dot = find.byIcon(Icons.close_rounded).first;
    final boxes = tester.widgetList<SizedBox>(
      find.ancestor(of: dot, matching: find.byType(SizedBox)),
    );
    final hit = boxes.firstWhere((box) => box.width == 24 && box.height == 24);
    expect(hit.width! * hit.height!, greaterThanOrEqualTo(550));
  });

  // 2.5：宿主推参数后，模型名**不进界面**（顶栏与抽屉的快捷卡承担展示），
  // 只拼进状态胶囊的读屏标签 —— 读屏用户照样知道当前用的是哪个模型。
  testWidgets('宿主推送参数后模型名进胶囊的读屏标签，界面上不占位', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    final pillFinder = find.byKey(const ValueKey<String>('qyra-status-pill'));
    Semantics pill() => tester.widget<Semantics>(pillFinder);

    expect(pill().properties.button, isTrue);
    expect(
      pill().properties.label,
      'DeepSeek · 未配置；模型与参数，双击打开',
    );

    host.pushConfig('deepseek-chat');
    await tester.pump(const Duration(milliseconds: 200));

    expect(pill().properties.label, 'DeepSeek · 未配置；当前模型 deepseek-chat，模型与参数，双击打开');
    // 视觉上不占位置：界面上找不到这串字（它只活在语义树里）。
    expect(find.text('deepseek-chat'), findsNothing);
    expect(find.textContaining('deepseek-chat'), findsNothing);
  });

  // 2.5：空态居中并收窄，标题 26sp 渐变、副标题必须带状态。
  testWidgets('空态：插画 88、标题存在、副标题带状态', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    expect(tester.widget<QyraOrbitArt>(find.byType(QyraOrbitArt)).size, 88);
    expect(find.text('直接问，或让它读代码'), findsOneWidget);
    // 副标题少了状态就等于把「未接入」这条坏消息藏起来
    expect(find.text('内置 DeepSeek · 未配置密钥'), findsOneWidget);
  });

  // 2.5：空态与预设卡的宽度跟着 400/480 的约束走，不再是无约束全宽。
  //
  // 注意 480 是**内容**的上限，两侧 16 的滚动内边距在它之外（滚动区自己持有），
  // 所以平板上整组占 512、预设卡正好 480；手机上 390 − 32 = 358 够不到 400。
  testWidgets('平板空态：整组收窄到 480，预设卡跟着约束走', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    // 2.5：卡片不再是 GlassSurface，用 Key 定位卡片本体。
    final card = find.byKey(const ValueKey<String>('qyra-preset-读一遍这个仓库'));
    expect(tester.getSize(card).width, 480);
    // 预设卡高 58 = 上下各 12 + 图标块 32 + 1dp 描边×2（Container 的
    // decoration 边框会算进尺寸）。
    expect(tester.getSize(card).height, 58);
  });

  // 2.5：手机档够不到 400 的上限，两侧 16 的滚动内边距才是实际约束。
  testWidgets('手机空态：预设卡宽度 = 屏宽 − 两侧 16', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    final card = find.byKey(const ValueKey<String>('qyra-preset-读一遍这个仓库'));
    expect(tester.getSize(card).width, 358);
  });

  // 2.4：草稿从 initialDraft 恢复，输入框第一帧就有字。
  testWidgets('冷启动恢复草稿，发送键直接是激活态', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost(), initialDraft: '没写完的一段话'));
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.text('没写完的一段话'), findsOneWidget);
    expect(_sendButton(tester).onTap, isNotNull);
  });

  // 2.4：平板上的跨 App 拖拽提示由宿主推送驱动，超上限要变红。
  testWidgets('平板：宿主推送拖拽状态后出现提示，超上限变红', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.textContaining('松手加入附件'), findsNothing);

    host.pushDrag(entered: true, count: 2);
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.text('松手加入附件（还可添加 9 个）'), findsOneWidget);

    host.pushDrag(entered: true, count: 12);
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.text('已达 9 个上限，先删掉几个'), findsOneWidget);

    host.pushDrag(entered: false);
    // 退出有 120ms 防抖，跑完定时器再断言。
    await tester.pump(const Duration(milliseconds: 500));
    expect(find.text('已达 9 个上限，先删掉几个'), findsNothing);
  });

  // 2.4：手机档不显示任何拖拽痕迹（宿主推送被忽略）。
  testWidgets('手机：拖拽推送不产生任何提示', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    host.pushDrag(entered: true, count: 2);
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.textContaining('松手加入附件'), findsNothing);
  });

  // 2.4：拖拽落地直接进附件条，按名字去重、按剩余额度截断。
  testWidgets('平板：拖拽落地后附件条出现两张卡', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    host.pushDropped(const <QyraAttachment>[
      QyraAttachment(path: '/tmp/qyra_att/a.md', name: 'a.md', isImage: false),
      QyraAttachment(path: '/tmp/qyra_att/a.md', name: 'a.md', isImage: false),
      QyraAttachment(path: '/tmp/qyra_att/b.zip', name: 'b.zip', isImage: false),
    ]);
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.byType(QyraAttachmentStrip), findsOneWidget);
    expect(find.textContaining('a.md'), findsWidgets);
    expect(find.textContaining('b.zip'), findsWidgets);
  });

  // 2.5：菜单锚点 = 附件条顶（空则容器顶）。有附件时菜单不许盖住附件卡 ——
  // 附件卡本身可点（进预览）、右上有删除键，被玻璃盖住等于点不到。
  testWidgets('有附件时菜单从附件条顶向上弹，不盖住附件卡', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    final picker = _FakePicker(
      const QyraDocumentPick(
        accepted: <QyraAttachment>[
          QyraAttachment(path: '/tmp/qyra_att/mock.png', name: 'mock.png', isImage: true),
        ],
        notices: <String>[],
        cancelled: false,
      ),
    );
    await tester.pumpWidget(_app(_FakeHost(), picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    // 先加一张卡
    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump(const Duration(milliseconds: 400));
    await tester.tap(find.text('文件'));
    await tester.pump(const Duration(milliseconds: 100));
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);

    // 再开一次菜单
    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump(const Duration(milliseconds: 400));

    final menuItemBottom = tester.getRect(find.text('相册 / 图片')).bottom;
    final stripTop = tester.getTopLeft(find.byType(QyraAttachmentStrip)).dy;
    expect(menuItemBottom, lessThanOrEqualTo(stripTop));

    await tester.tapAt(const Offset(200, 200));
    await tester.pump(const Duration(milliseconds: 400));
  });

  // 2.5：顶栏 ⊕ 的契约 —— 清消息 + 清附件、不碰草稿、空会话不回执。
  // 这条链断在中间时，用户点 ⊕ 只看到按压缩放、没有任何结果。
  testWidgets('宿主 clearSession：清消息、不碰草稿、按条数回传', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();
    final sink = _MemoryDraftSink();

    await tester.pumpWidget(_app(host, sink: sink));
    await tester.pump(const Duration(milliseconds: 400));

    // ① 空会话点 ⊕：什么都不做，也不回传任何条数（否则宿主会弹「0 条未保存」）。
    host.pushClearSession();
    await tester.pump(const Duration(milliseconds: 100));
    expect(host.clearedCounts, isEmpty);

    // ② 发一条，等演示回执落地（480ms），此时共 2 条消息。
    await tester.enterText(find.byType(TextField), '第一句');
    await tester.testTextInput.receiveAction(TextInputAction.send);
    await tester.pump(const Duration(milliseconds: 100));
    await tester.pump(const Duration(milliseconds: 600));
    expect(find.text('第一句'), findsOneWidget);

    // ③ 再打一半不发的草稿：⊕ 是"开新对话"，不是"清输入框"。
    await tester.enterText(find.byType(TextField), '没写完的一半');
    await tester.pump(const Duration(milliseconds: 100));

    host.pushClearSession();
    await tester.pump(const Duration(milliseconds: 300));

    expect(find.text('第一句'), findsNothing);
    expect(find.textContaining('界面演示回执'), findsNothing);
    // 清空后回到空态
    expect(find.text('直接问，或让它读代码'), findsOneWidget);
    expect(host.clearedCounts, <int>[2]);
    // 草稿原样留着，并且照常落盘（没被清空、也没被额外 flush 打断）
    expect(find.text('没写完的一半'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 500));
    expect(sink.text, '没写完的一半');
  });

  // 2.5：空态滚动链路 —— 矮屏（平板横屏）必须真的能滚，且内容不贴顶。
  testWidgets('平板横屏：空态可滚动、不贴顶', (tester) async {
    // 1024×420 的可用高只有 420 - 安全区，装不下约 354dp 的整组 + 输入坞。
    tester.view.physicalSize = const Size(1024, 420);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    final title = find.text('直接问，或让它读代码');
    expect(title, findsOneWidget);
    // 能滚：内容比视口高，滚到底能看到最后一张预设卡
    final before = tester.getTopLeft(title).dy;
    await tester.drag(find.byType(SingleChildScrollView).first, const Offset(0, -220));
    await tester.pump(const Duration(milliseconds: 300));
    expect(tester.getTopLeft(title).dy, lessThan(before));
  });

  // 2.8：会话管理的三个通道方法 —— 名字、置顶、批量删，都要真的改到会话上，
  // 并且立刻回推给宿主（宿主据此重画抽屉，两处不能各记一份）。
  testWidgets('宿主 renameSession / setSessionPinned / deleteSessions 都落到会话上', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    // 会话落盘要走 SharedPreferences：测试里不给 mock，`getInstance()` 会一直
    // 挂着（假时钟里连 timeout 都不触发），`_sessionsReady` 永远是 false，
    // 于是「推送」这条链路一条都跑不到 —— 这条用例会静默失败在 `isNotEmpty` 上。
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.enterText(find.byType(TextField), '第一句');
    await tester.testTextInput.receiveAction(TextInputAction.send);
    await tester.pump(const Duration(milliseconds: 100));
    // 会话落盘是 600ms 防抖（_sessionDebounce），推送在防抖之后才发生。
    await tester.pump(const Duration(milliseconds: 1200));
    expect(host.pushedSessions, isNotEmpty, reason: '发完消息应把会话清单推给宿主');
    final id = host.pushedSessions.last.first['id']! as String;

    // ① 重命名：列表标题跟上，推送里带 customTitle。
    host.pushRenameSession(id, '改过的名字');
    await tester.pump(const Duration(milliseconds: 200));
    final renamed = host.pushedSessions.last.firstWhere((e) => e['id'] == id);
    expect(renamed['title'], '改过的名字');

    // ② 置顶：pinned 落进推送，且排在第一位（置顶优先）。
    host.pushSetPinned(id, true);
    await tester.pump(const Duration(milliseconds: 200));
    final pinned = host.pushedSessions.last.first;
    expect(pinned['id'], id);
    expect(pinned['pinned'], isTrue);

    // ③ 批量删除：推上来的清单里不再有这条。
    host.pushDeleteSessions(<String>[id]);
    await tester.pump(const Duration(milliseconds: 200));
    expect(
      host.pushedSessions.last.where((e) => e['id'] == id),
      isEmpty,
      reason: '删掉的会话不能还留在推送里',
    );
  });

  // 2.8：技能「插入到输入框」是**追加**，不是替换 —— 用户可能已经写了一半。
  testWidgets('宿主 insertText：追加到已有草稿，光标落末尾', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.enterText(find.byType(TextField), '帮我');
    await tester.pump(const Duration(milliseconds: 100));

    host.pushInsertText('审一遍这段代码');
    await tester.pump(const Duration(milliseconds: 200));

    final field = tester.widget<TextField>(find.byType(TextField));
    // 段落之间空一行：技能正文是一整块提示词，紧贴上文会读成一句话。
    const expected = '帮我\n\n审一遍这段代码';
    expect(field.controller?.text, expected);
    expect(field.controller?.selection.baseOffset, expected.length);
  });
}
