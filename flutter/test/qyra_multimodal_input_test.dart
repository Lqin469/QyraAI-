// 多模态输入的验证（无设备时的替代证据）。
//
// 覆盖四件事：
//   1. 「+」按钮能开合毛玻璃菜单，点内容区外部能收起；
//   2. 空态发送键真的点不动（不产生任何气泡）；
//   3. 选中附件后缩略卡片出现、附件可单个移除；
//   4. 发送后附件被清空，回执如实写「已附带 N 个附件」。
//
// 假选择器注入后完全不碰平台通道；图片解码路径（Image.file）不在覆盖范围内，
// 真机渲染仍需设备验证。

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:dsh_app/qyra/shell/qyra_chat_shell.dart';
import 'package:dsh_app/qyra/theme/qyra_brand.dart';
import 'package:dsh_app/qyra/widgets/qyra_attachment_strip.dart';

/// 记录通道调用的假宿主：不依赖平台侧，纯 Dart 断言。
class _FakeHost extends QyraHost {
  _FakeHost();

  final List<String> panels = <String>[];

  @override
  Future<void> openPanel(String panel) async => panels.add(panel);

  @override
  Future<void> setMode(QyraMode mode) async {}

  @override
  Future<QyraMode?> fetchMode() async => null;

  @override
  void bindModeListener(void Function(QyraMode mode) onMode) {
    // 本文件不验证宿主反向推送（那条在 qyra_shell_layout_test 里覆盖）。
  }
}

/// 假选择器：直接返回预置附件，不经过 image_picker 的平台通道。
class _FakePicker extends QyraAttachmentPicker {
  _FakePicker({this.gallery = const <QyraAttachment>[], this.camera});

  final List<QyraAttachment> gallery;
  final QyraAttachment? camera;

  var galleryCalls = 0;
  var cameraCalls = 0;

  @override
  Future<List<QyraAttachment>> pickImages() async {
    galleryCalls += 1;
    return gallery;
  }

  @override
  Future<QyraAttachment?> pickCamera() async {
    cameraCalls += 1;
    return camera;
  }
}

Widget _app({QyraHost? host, QyraAttachmentPicker? picker, bool disableAnimations = false}) {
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
    // 系统「移除动画」开关：循环动画要停帧、过渡要直接落位。
    builder: disableAnimations
        ? (context, child) => MediaQuery(
              data: MediaQuery.of(context).copyWith(disableAnimations: true),
              child: child ?? const SizedBox.shrink(),
            )
        : null,
    home: QyraChatShell(
      host: host ?? _FakeHost(),
      picker: picker ?? const QyraAttachmentPicker(),
      // 这些用例测的是 DeepSeek 分支；钉住模式，默认值改成 AiQyll 也不受影响。
      initialMode: QyraMode.deepSeek,
    ),
  );
}

/// 手机档画布，与 qyra_shell_layout_test 保持一致。
void _phone(WidgetTester tester) {
  tester.view.physicalSize = const Size(390, 844);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.resetPhysicalSize);
}

/// 走完「开菜单 → 选项 → 选择器返回 → 附件条展开」的公共路径。
Future<void> _pickThroughGallery(WidgetTester tester) async {
  await tester.tap(find.byIcon(Icons.add_rounded));
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 320));
  await tester.tap(find.text('相册 / 图片'));
  // 让 picker 的 Future 落地，再等 AnimatedSize 展开。
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 320));
}

/// 等菜单真正移出树。
///
/// 需要三帧：手势回调本身不推进帧，所以「状态改成收起」发生在下一帧的 build 里；
/// 收起动画（AppMotion.quick）再下一帧才跑完；动画结束后还要一帧把菜单卸载。
Future<void> _drainMenu(WidgetTester tester) async {
  for (var i = 0; i < 4; i++) {
    await tester.pump(const Duration(milliseconds: 120));
  }
}

void main() {
  testWidgets('「+」开合菜单：点内容区外部收起', (tester) async {
    _phone(tester);
    await tester.pumpWidget(_app());
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.text('相册 / 图片'), findsNothing);
    expect(find.text('拍照'), findsNothing);

    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));
    expect(find.text('相册 / 图片'), findsOneWidget);
    expect(find.text('拍照'), findsOneWidget);

    // 几何：菜单浮在输入容器**上方**，且靠左（不是屏幕居中）。
    final menuTitle = tester.getRect(find.text('相册 / 图片'));
    final plusIcon = tester.getRect(find.byIcon(Icons.add_rounded));
    final sendIcon = tester.getRect(find.byIcon(Icons.arrow_upward_rounded));
    expect(menuTitle.bottom, lessThan(plusIcon.top), reason: '菜单底边应在输入行之上');
    expect(menuTitle.left, lessThan(200), reason: '菜单应与容器左边缘对齐，而不是居中');
    // 「+」与发送键同为 36dp，且同一水平线：左右对称。
    expect(plusIcon.center.dy, closeTo(sendIcon.center.dy, 0.5));

    // 菜单浮在输入容器上方，点上面的消息区（空状态）应当收起它。
    await tester.tapAt(const Offset(195, 200));
    await _drainMenu(tester);
    expect(find.text('相册 / 图片'), findsNothing);
  });

  // 2.5：两键从 42 收到 36 —— 容器单行总高 54 = 36 + 上下各 9。
  testWidgets('「+」与发送键尺寸一致（36dp 圆形对称）', (tester) async {
    _phone(tester);
    await tester.pumpWidget(_app());
    await tester.pump(const Duration(milliseconds: 400));

    final plus = tester.getSize(
      find.ancestor(of: find.byIcon(Icons.add_rounded), matching: find.byType(Container)).first,
    );
    final send = tester.getSize(
      find.ancestor(of: find.byIcon(Icons.arrow_upward_rounded), matching: find.byType(Container)).first,
    );
    expect(plus, const Size(36, 36));
    expect(send, const Size(36, 36));
  });

  testWidgets('菜单项能各自触发对应的选择器', (tester) async {
    _phone(tester);
    // 相机路径用非图片附件：Image.file 的解码不在本文件的覆盖范围内。
    final picker = _FakePicker(
      camera: const QyraAttachment(path: '/tmp/shot.png', name: 'shot.png', isImage: false),
    );
    await tester.pumpWidget(_app(picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));
    await tester.tap(find.text('拍照'));
    await tester.pump();
    expect(picker.cameraCalls, 1);

    // 选完即收起菜单，拍到的附件直接进入附件条。
    await _drainMenu(tester);
    expect(find.text('相册 / 图片'), findsNothing);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);
  });

  testWidgets('空态：发送键禁用，空白输入也发不出去', (tester) async {
    _phone(tester);
    await tester.pumpWidget(_app());
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.byIcon(Icons.arrow_upward_rounded));
    await tester.pump(const Duration(milliseconds: 300));
    // 还停在空状态：没有多出任何对话气泡。
    expect(find.text('读一遍这个仓库'), findsOneWidget);

    await tester.enterText(find.byType(TextField), '   ');
    await tester.pump(const Duration(milliseconds: 300));
    await tester.tap(find.byIcon(Icons.arrow_upward_rounded));
    await tester.pump(const Duration(milliseconds: 600));
    expect(find.text('读一遍这个仓库'), findsOneWidget);
    expect(find.textContaining('界面演示回执'), findsNothing);
  });

  testWidgets('选图后出现附件卡片，发送清空并回报附件数', (tester) async {
    _phone(tester);
    final picker = _FakePicker(
      gallery: const [
        QyraAttachment(path: '/tmp/report.pdf', name: 'report.pdf', isImage: false),
      ],
    );
    await tester.pumpWidget(_app(picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    await _pickThroughGallery(tester);
    expect(picker.galleryCalls, 1);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);
    // 非图片走「类型图标 + 文件名尾部（含省略号最多 6 字符）」。
    expect(find.byIcon(Icons.picture_as_pdf_rounded), findsOneWidget);
    expect(find.text('…t.pdf'), findsOneWidget);

    // 有附件即激活：空文字也能发。
    await tester.tap(find.byIcon(Icons.arrow_upward_rounded));
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('〔1 个附件〕'), findsOneWidget);

    // 演示回执有 480ms 延时（AppMotion.slow）。
    await tester.pump(const Duration(milliseconds: 600));
    // 2.5 起 DeepSeek 走真实接口，测试环境没有密钥：气泡里要如实报未配置，
    // 不能假装发出去过。
    expect(find.textContaining('还没有配置 API Key'), findsOneWidget);

    // 附件发完即清空：卡片不该还留在输入框上方。
    expect(find.byType(QyraAttachmentStrip), findsNothing);
    expect(find.byIcon(Icons.picture_as_pdf_rounded), findsNothing);

    // 气泡错峰残留的短定时器。
    await tester.pump(const Duration(milliseconds: 400));
  });

  testWidgets('附件卡片右上角的 × 能单独移除该附件', (tester) async {
    _phone(tester);
    final picker = _FakePicker(
      gallery: const [
        QyraAttachment(path: '/tmp/a.md', name: 'notes.md', isImage: false),
        QyraAttachment(path: '/tmp/b.json', name: 'conf.json', isImage: false),
      ],
    );
    await tester.pumpWidget(_app(picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    await _pickThroughGallery(tester);
    expect(find.byIcon(Icons.description_rounded), findsOneWidget);
    expect(find.byIcon(Icons.data_object_rounded), findsOneWidget);

    // 移除第一张（md），留下的应当是 json 那张。
    await tester.tap(find.byIcon(Icons.close_rounded).first);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));

    expect(find.byIcon(Icons.description_rounded), findsNothing);
    expect(find.byIcon(Icons.data_object_rounded), findsOneWidget);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);

    // 移除最后一张：整条附件带收起，发送键回到空态。
    await tester.tap(find.byIcon(Icons.close_rounded).first);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));
    expect(find.byType(QyraAttachmentStrip), findsNothing);

    await tester.tap(find.byIcon(Icons.arrow_upward_rounded));
    await tester.pump(const Duration(milliseconds: 300));
    expect(find.text('读一遍这个仓库'), findsOneWidget);
  });

  testWidgets('系统移除动画：菜单与附件条直接落位，不卡住整屏', (tester) async {
    _phone(tester);
    final picker = _FakePicker(
      gallery: const [QyraAttachment(path: '/tmp/a.md', name: 'notes.md', isImage: false)],
    );
    await tester.pumpWidget(_app(picker: picker, disableAnimations: true));
    await tester.pump(const Duration(milliseconds: 400));

    await tester.tap(find.byIcon(Icons.add_rounded));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 60));
    expect(find.text('相册 / 图片'), findsOneWidget);

    // 收起同样要一次落位：这一路用的是「直接赋值 + 帧尾通知」，
    // 不能在 build 期间 setState，否则会抛框架断言。
    await tester.tapAt(const Offset(195, 200));
    await tester.pump(const Duration(milliseconds: 60));
    await tester.pump(const Duration(milliseconds: 60));
    expect(find.text('相册 / 图片'), findsNothing);

    // 菜单关掉后遮罩必须一起失效，否则整屏点不动。
    await _pickThroughGallery(tester);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);
  });

  testWidgets('平板档：输入容器收窄到 720 并居中，附件条仍横排', (tester) async {
    tester.view.physicalSize = const Size(1024, 768);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);

    final picker = _FakePicker(
      gallery: const [
        QyraAttachment(path: '/tmp/a.md', name: 'notes.md', isImage: false),
        QyraAttachment(path: '/tmp/b.md', name: 'notes2.md', isImage: false),
      ],
    );
    await tester.pumpWidget(_app(picker: picker));
    await tester.pump(const Duration(milliseconds: 400));

    await _pickThroughGallery(tester);

    final strip = tester.getSize(find.byType(QyraAttachmentStrip));
    final dock = tester.getRect(find.byType(QyraAttachmentStrip));
    // 两张 64dp 卡片横排，高度只有一行：平板不换行、也不拉满整屏宽度。
    expect(strip.height, QyraAttachmentStrip.cardSize);
    expect(strip.width, lessThan(720));
    expect(dock.center.dx, closeTo(1024 / 2, 1.0));
  });
}
