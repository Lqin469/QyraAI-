// QyraAI 2.1 的布局与模式切换验证（无设备时的替代证据）。
//
// 锁住四条硬约束：
//   1. 手机与平板共用同一个一体化容器，且都没有底部 Tab（容器里就是模式+输入+入口）；
//   2. 双模式切换会同时改变状态文案与空状态预设（模式反馈必须可见）；
//   3. 发送消息后气泡落地，且回执文案能区分两种模式；
//   4. 功能入口点击会向宿主发 openPanel 请求（通道契约不回归）。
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
  final List<QyraMode> modes = <QyraMode>[];

  @override
  Future<void> openPanel(String panel) async => panels.add(panel);

  @override
  Future<void> setMode(QyraMode mode) async => modes.add(mode);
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
  testWidgets('手机档：一体化容器含模式段控、输入框、四个入口', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    // 模式段控
    expect(find.text('DeepSeek'), findsOneWidget);
    expect(find.text('AiQyll'), findsOneWidget);
    // 状态反馈（默认 DeepSeek）
    expect(find.text('DeepSeek · 未接入'), findsOneWidget);
    // 四个功能入口
    for (final label in ['会话', '工作台', '终端', '设置']) {
      expect(find.text(label), findsOneWidget, reason: '缺少入口：$label');
    }
    // 输入框
    expect(find.byType(TextField), findsOneWidget);
    // 空状态预设（DeepSeek 口径）
    expect(find.text('读一遍这个仓库'), findsOneWidget);
    expect(find.text('在容器里跑一次构建'), findsNothing);
  });

  testWidgets('切到 AiQyll：状态、预设、宿主同步三处都要变', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.text('AiQyll'));
    await tester.pump(const Duration(milliseconds: 500));

    expect(find.text('AiQyll · 未接管'), findsOneWidget);
    expect(find.text('在容器里跑一次构建'), findsOneWidget);
    expect(find.text('读一遍这个仓库'), findsNothing);
    expect(host.modes, [QyraMode.aiQyll], reason: '模式变更必须同步给宿主');
  });

  testWidgets('功能入口向宿主请求打开覆盖页', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    final host = _FakeHost();

    await tester.pumpWidget(_app(host));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.text('终端'));
    await tester.pump(const Duration(milliseconds: 200));
    expect(host.panels, ['terminal']);
  });

  testWidgets('平板档：同一容器，不出现额外导航列', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_app(_FakeHost()));
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.byType(QyraChatShell), findsOneWidget);
    // 只有一个输入框（说明没有第二套栏位）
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
