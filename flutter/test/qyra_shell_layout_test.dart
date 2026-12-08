// QyraAI 2.2 的布局与导航验证（无设备时的替代证据）。
//
// 2.2 的硬约束：
//   1. 模式切换已从主界面移除，输入容器里只剩「状态行 + 输入」；
//   2. 状态行点击会请求宿主打开设置（模式在那里切换）；
//   3. 宿主改模式后必须反向通知 Flutter（配色/预设跟着变）；
//   4. 手机与平板共用同一容器，只有一个输入框。
// 真机渲染（玻璃模糊、字体度量、输入法）仍需设备验证，本测试不替代它。

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:dsh_app/qyra/shell/qyra_chat_shell.dart';
import 'package:dsh_app/qyra/theme/qyra_brand.dart';

/// 记录通道调用的假宿主：不依赖平台侧，纯 Dart 断言。
class _FakeHost extends QyraHost {
  _FakeHost();

  final List<String> panels = <String>[];
  final List<QyraMode> pushedModes = <QyraMode>[];
  void Function(QyraMode)? _onMode;

  @override
  Future<void> openPanel(String panel) async => panels.add(panel);

  @override
  Future<void> setMode(QyraMode mode) async => pushedModes.add(mode);

  @override
  Future<QyraMode?> fetchMode() async => null;

  @override
  void bindModeListener(void Function(QyraMode mode) onMode) {
    _onMode = onMode;
  }

  /// 模拟宿主（设置页）切换模式后反向推送。
  void pushMode(QyraMode mode) => _onMode?.call(mode);
}

Widget _app(QyraHost host) {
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
    home: QyraChatShell(host: host),
  );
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

  testWidgets('点状态行会请求宿主打开设置', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.text('DeepSeek · 未接入'));
    await tester.pump(const Duration(milliseconds: 200));
    expect(host.panels, ['settings']);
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

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.enterText(find.byType(TextField), '你好 Qyra');
    await tester.testTextInput.receiveAction(TextInputAction.send);
    await tester.pump(const Duration(milliseconds: 100));

    expect(find.text('你好 Qyra'), findsOneWidget);

    // 演示回执有 480ms 延时（AppMotion.slow），跑完定时器再断言。
    await tester.pump(const Duration(milliseconds: 600));
    expect(find.textContaining('内置 DeepSeek 引擎尚未接入'), findsOneWidget);

    // 气泡逐项错开（AppMotion.stagger = 30ms）残留的短定时器。
    await tester.pump(const Duration(milliseconds: 400));
  });
}
