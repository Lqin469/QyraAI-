// 全屏图片预览的冒烟测试。
//
// 只验证「能打开、能关掉、页码分档正确、坏图不红屏」这几条不会在运行时炸的路径。
// 缩放与下拉关闭依赖真实手势与真实解码，留给设备验证 —— 这里不假装覆盖了。

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:dsh_app/qyra/widgets/qyra_picture_viewer.dart';

Widget _host({required List<String> paths, required int index, String? heroTagPrefix}) {
  return MaterialApp(
    home: Scaffold(
      body: Builder(
        builder: (context) => Center(
          child: TextButton(
            onPressed: () => openQyraPictureViewer(
              context,
              paths: paths,
              initialIndex: index,
              heroTagPrefix: heroTagPrefix,
            ),
            child: const Text('打开'),
          ),
        ),
      ),
    ),
  );
}

void main() {
  testWidgets('单张图：打开后有关闭键与坏图占位，没有页码', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(_host(paths: const ['/no/such/one.png'], index: 0));
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.byIcon(Icons.close_rounded), findsOneWidget);
    expect(find.byType(PageView), findsOneWidget);
    expect(find.byType(InteractiveViewer), findsOneWidget);
    // 坏图占位由 errorBuilder 兜底（真机验证：测试里 Image.file 的 IO 不会在
    // fake-async 下跑完，所以这里只断言「没有红屏、结构在」）。
    expect(find.text('1 / 1'), findsNothing);
  });

  testWidgets('2–6 张用点，不出现文字页码', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(
      _host(paths: const ['/a.png', '/b.png', '/c.png'], index: 1),
    );
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.byType(PageView), findsOneWidget);
    expect(find.text('2 / 3'), findsNothing);
  });

  testWidgets('≥7 张用文字胶囊页码', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    final paths = [for (var i = 0; i < 12; i++) '/img$i.png'];
    await tester.pumpWidget(_host(paths: paths, index: 1));
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.text('2 / 12'), findsOneWidget);
  });

  testWidgets('点关闭键退出预览，带 heroTagPrefix 也不炸', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(
      _host(paths: const ['/a.png', '/b.png'], index: 0, heroTagPrefix: 'att-'),
    );
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();
    expect(find.byType(PageView), findsOneWidget);

    await tester.tap(find.byIcon(Icons.close_rounded));
    // 单击要等双击判定窗口（kDoubleTapTimeout = 300ms）过去才会派发 ——
    // 这是「单击关闭 + 双击放大」共存的必然代价，测试必须把这段时间走完。
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pumpAndSettle();

    expect(find.byType(PageView), findsNothing);
    expect(find.text('打开'), findsOneWidget);
  });
}
