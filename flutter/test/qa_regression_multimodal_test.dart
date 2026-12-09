// QA 补充回归测试（2.3.0 验收）。
//
// 上游用例（qyra_multimodal_input_test.dart / qyra_shell_layout_test.dart）覆盖的是
// 「选择器**正常返回**」这条主路径。本文件补两个在真机验证时暴露出来的边界：
//
//   1. 单条消息的附件上限 9 —— 上游没测，真机上又因为选择器不可用无法手工验证；
//   2. 选择器的 Future **永不完成** 时，菜单项是否还能用。
//
// 第 2 条在真机（emulator-5554）上可稳定复现：image_picker 的 activity result 拿不到，
// pickImages() 的 Future 挂着不返回，_picking 一直是 true，之后点「相册 / 图片」/「拍照」
// 全部静默无响应。根因在宿主侧（MainActivity 未把 onActivityResult 转发给
// engine.activityControlSurface），Dart 侧要保证「挂起不能变成永久锁死」。
//
// 2.4 起菜单会在等待期间置灰（避免同一时刻发两次 activity 请求），所以这条用例
// 改成两段式：先确认「等待期间点击给回执、不重复拉起」，再确认「90s 看门狗到点后
// 必须能再试」。后者才是真正的缺陷护栏 —— 只测前者等于默许界面被禁死。
// （看门狗定 90s 而不是十几秒：pickFiles 的往返包含用户在系统选择器里翻目录的时间。）

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:dsh_app/qyra/shell/qyra_chat_shell.dart';
import 'package:dsh_app/qyra/theme/qyra_brand.dart';
import 'package:dsh_app/qyra/widgets/qyra_attachment_strip.dart';

/// 假宿主：只吞掉平台通道。
class _FakeHost extends QyraHost {
  @override
  Future<void> openPanel(String panel) async {}

  @override
  Future<QyraMode?> fetchMode() async => null;

  @override
  void bindModeListener(void Function(QyraMode mode) onMode) {}
}

/// 一次返回 12 个附件：用来验证 9 个的上限。
class _ManyPicker extends QyraAttachmentPicker {
  var galleryCalls = 0;

  static final List<QyraAttachment> _items = List<QyraAttachment>.generate(
    12,
    (i) => QyraAttachment(path: '/tmp/file_$i.md', name: 'file_$i.md', isImage: false),
  );

  @override
  Future<List<QyraAttachment>> pickImages() async {
    galleryCalls += 1;
    return _items;
  }
}

/// Future 永不完成的选择器：模拟宿主没回传 activity result 的真机现象。
class _HangingPicker extends QyraAttachmentPicker {
  var galleryCalls = 0;
  var cameraCalls = 0;

  @override
  Future<List<QyraAttachment>> pickImages() {
    galleryCalls += 1;
    return Completer<List<QyraAttachment>>().future; // 故意不 complete
  }

  @override
  Future<QyraAttachment?> pickCamera() {
    cameraCalls += 1;
    return Completer<QyraAttachment?>().future;
  }
}

Widget _app(QyraAttachmentPicker picker) {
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
    home: QyraChatShell(host: _FakeHost(), picker: picker, initialMode: QyraMode.deepSeek),
  );
}

void _phone(WidgetTester tester) {
  tester.view.physicalSize = const Size(390, 844);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.resetPhysicalSize);
}

Future<void> _openMenu(WidgetTester tester) async {
  await tester.tap(find.byIcon(Icons.add_rounded));
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 320));
}

void main() {
  testWidgets('一次选 12 张，只收前 9 个（_maxAttachments 上限）', (tester) async {
    _phone(tester);
    final picker = _ManyPicker();
    await tester.pumpWidget(_app(picker));
    await tester.pump(const Duration(milliseconds: 400));

    await _openMenu(tester);
    await tester.tap(find.text('相册 / 图片'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));

    expect(picker.galleryCalls, 1);
    expect(find.byType(QyraAttachmentStrip), findsOneWidget);

    // 附件数只在发送时冻结成文案，这里用它反推真实列表长度（横向 ListView
    // 只构建可见卡片，直接数 × 图标会漏）。
    await tester.tap(find.byIcon(Icons.arrow_upward_rounded));
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('〔9 个附件〕'), findsOneWidget);

    // 演示回执（480ms）+ 10 条气泡的错峰与进场动画都要走完，否则测试收尾会报
    // "Pending timers"（_RiseIn 的 Timer）。
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 160));
    }
  });

  testWidgets('选择器挂起：点击给回执不重复拉起，看门狗到点后必须能再试（BUG-01）', (tester) async {
    _phone(tester);
    final picker = _HangingPicker();
    await tester.pumpWidget(_app(picker));
    await tester.pump(const Duration(milliseconds: 400));

    // 第一次：进选择器，Future 挂住不返回。
    await _openMenu(tester);
    await tester.tap(find.text('相册 / 图片'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));
    expect(picker.galleryCalls, 1);

    // 第二次：用户发现没反应，再点一次 + 和「相册 / 图片」。
    // 2.4 的契约：**不发第二次请求**（避免同时起两个 activity），
    // 但**必须给一句看得见的回执** —— 静默无反应正是 BUG-01 的用户体感。
    await _openMenu(tester);
    await tester.tap(find.text('相册 / 图片'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));

    expect(picker.galleryCalls, 1, reason: '等待返回期间不应重复拉起选择器');
    expect(find.text('正在等待选择器返回…'), findsOneWidget, reason: '点了必须有可见回执');
    expect(find.text('相册 / 图片'), findsNothing, reason: '点了菜单项之后菜单应当收起');

    // 真正要守的不变式：挂起的 Future 不能让界面**永久**动不了。
    // 看门狗 90s（往返包含用户在系统选择器里翻目录的时间，定短了会误触发），
    // 到点后必须能再发起一次请求。
    await tester.pump(const Duration(seconds: 91));
    await _openMenu(tester);
    await tester.tap(find.text('相册 / 图片'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 320));

    expect(picker.galleryCalls, 2, reason: '看门狗到点后必须能再调一次选择器，不能被禁死');
  });
}
