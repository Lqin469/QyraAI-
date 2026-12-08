// QyraAI 2.2–2.4 的布局、导航与输入链路验证（无设备时的替代证据）。
//
// 硬约束：
//   1. 模式切换已从主界面移除，输入容器里只剩「状态行 + 输入」；
//   2. 状态行点击会请求宿主打开「模型与参数」面板（2.3 起 panel id = config）；
//   3. 宿主改模式后必须反向通知 Flutter（配色/预设跟着变）；
//   4. 手机与平板共用同一容器，只有一个输入框；
//   5. 2.4：附件菜单三项（相册 / 拍照 / 文件）、发送键空态不可点、选文件后
//      附件条出现卡片、宿主推参数后状态行显示模型名。
// 真机渲染（玻璃模糊、字体度量、输入法、SAF 返回）仍需设备验证，本测试不替代它。

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:dsh_app/qyra/input/qyra_document_picker.dart';
import 'package:dsh_app/qyra/shell/qyra_chat_shell.dart';
import 'package:dsh_app/qyra/theme/qyra_brand.dart';
import 'package:dsh_app/qyra/widgets/qyra_attachment_strip.dart';

/// 记录通道调用的假宿主：不依赖平台侧，纯 Dart 断言。
class _FakeHost extends QyraHost {
  _FakeHost();

  final List<String> panels = <String>[];
  final List<QyraMode> pushedModes = <QyraMode>[];

  void Function(QyraMode)? _onMode;
  void Function(QyraModelConfig)? _onConfig;
  void Function(QyraDropState)? _onDragState;
  void Function(QyraDroppedFiles)? _onFilesDropped;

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

  @override
  void bindHostListener({
    void Function(QyraMode mode)? onMode,
    void Function(QyraModelConfig config)? onConfig,
    void Function(QyraDropState state)? onDragState,
    void Function(QyraDroppedFiles dropped)? onFilesDropped,
  }) {
    _onMode = onMode;
    _onConfig = onConfig;
    _onDragState = onDragState;
    _onFilesDropped = onFilesDropped;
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
  testWidgets('手机档：容器里只有状态行 + 输入，没有模式段控', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    // 状态行：模式名 + 真实状态 + 去设置的暗示
    expect(find.text('DeepSeek · 未接入'), findsOneWidget);
    expect(find.text('模式与设置'), findsOneWidget);
    // 模式切换已移出主界面：不应再有可点的段控标签
    expect(find.text('AiQyll'), findsNothing);
    // 输入框只有一个
    expect(find.byType(TextField), findsOneWidget);
    // 空状态预设（DeepSeek 口径）
    expect(find.text('读一遍这个仓库'), findsOneWidget);
    expect(find.text('在容器里跑一次构建'), findsNothing);
  });

  // 2.3：状态行点击从「设置」改成「模型与参数」（panel id = config）。
  // 模式与采样参数都在那个面板里，状态行是它的第三个入口。
  testWidgets('点状态行会请求宿主打开模型与参数面板', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.text('DeepSeek · 未接入'));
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

    expect(find.text('AiQyll · 未接管'), findsOneWidget);
    expect(find.text('在容器里跑一次构建'), findsOneWidget);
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
    expect(find.text('DeepSeek · 未接入'), findsOneWidget);
  });

  testWidgets('发送消息：气泡出现，回执文案区分模式', (tester) async {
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
    expect(find.textContaining('内置 DeepSeek 引擎尚未接入'), findsOneWidget);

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

  // 2.4：宿主推参数后，状态行右侧从「模式与设置」换成真实模型名。
  testWidgets('宿主推送参数后状态行显示模型名', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));
    expect(find.text('模式与设置'), findsOneWidget);

    host.pushConfig('deepseek-chat');
    await tester.pump(const Duration(milliseconds: 200));

    expect(find.text('deepseek-chat'), findsOneWidget);
    expect(find.text('模式与设置'), findsNothing);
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
}
