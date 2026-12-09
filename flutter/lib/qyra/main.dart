// QyraAI 嵌入 Flutter 引擎的入口。
//
// 与 dsh-Go 的 lib/main.dart 并存：上游 main 仍是完整 DSH 客户端（依赖 904 个
// Kotlin 原生类与 PRoot 运行时），里程碑 1 不启动它；本入口只拉起"新 UI 骨架"，
// 保证 APK 能装能启动、动效与材质真实可用。后续里程碑逐页接回引擎与原生能力。

import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:path_provider/path_provider.dart';

import 'package:dsh_app/ui/theme/app_theme.dart';
import 'package:dsh_app/ui/theme/motion.dart';

import 'input/qyra_draft_store.dart';
import 'shell/qyra_chat_shell.dart';
import 'theme/qyra_brand.dart';

/// 附件临时目录名。宿主把从 SAF / 相册取到的文件**拷**到这里再用，
/// 所以这里面的东西可以放心删；外面的路径一律不碰。
const String _attachmentDirName = 'qyra_att';

/// 外观通道（宿主 → Dart）。
///
/// 单独开一条而不是复用 `qyra/host`：那边只能挂一个 handler，已经被对话页的
/// 五条推送占满了；同名 channel 会互相顶掉，最后注册的那个生效。
/// 这条只传一件事：当前应该是深色还是浅色。
const MethodChannel _appearanceChannel = MethodChannel('qyra/appearance');

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  // 草稿在 runApp 之前读：让输入框第一帧就有字，而不是先空着再"啪"地补上。
  final draft = await QyraDraftStore.load();
  // 冷启动清掉上次残留的附件临时文件。放在 runApp 之前是为了不和首帧抢时间。
  await _clearAttachmentCache();
  runApp(QyraApp(initialDraft: draft));
}

/// 清空 `cacheDir/qyra_att/`。
///
/// 只删这一个子目录：`getTemporaryDirectory()` 根目录下还可能有插件自己的缓存，
/// 整个删掉会连别人的东西一起清空。任何异常都吞掉 —— 清理失败不影响启动。
Future<void> _clearAttachmentCache() async {
  try {
    final root = await getTemporaryDirectory();
    final dir = Directory('${root.path}/$_attachmentDirName');
    if (await dir.exists()) await dir.delete(recursive: true);
  } catch (error, stack) {
    debugPrint('[qyra] attachment cache clear failed: $error\n$stack');
  }
}

/// 应用根。
///
/// 2.5 之前这里的 `themeMode` 写死 `ThemeMode.dark`，于是设置页选「浅色」只会把
/// Compose 外壳变白、对话页仍然是深色 —— 一屏里两种底色，这就是最刺眼的"配色不一致"。
/// 现在外观由宿主推送（`qyra/appearance` 的 `theme`），冷启动时先 `getDark` 对齐一次。
class QyraApp extends StatefulWidget {
  const QyraApp({super.key, this.initialDraft = ''});

  /// 冷启动时恢复的草稿，原样透传给对话页。
  final String initialDraft;

  @override
  State<QyraApp> createState() => _QyraAppState();
}

class _QyraAppState extends State<QyraApp> {
  /// 默认深色：玻璃材质在深底上层次最清楚。宿主推来之前先按这个画，不会闪白。
  ThemeMode _themeMode = ThemeMode.dark;

  @override
  void initState() {
    super.initState();
    _appearanceChannel.setMethodCallHandler(_onAppearanceCall);
    // 启动对齐：宿主可能在启动参数里就把主题定成了浅色，等它推太被动。
    // 单测 / 独立预览没有宿主，MissingPluginException 直接吞掉。
    _appearanceChannel.invokeMethod<bool>('getDark').then((dark) {
      if (!mounted || dark == null) return;
      _applyDark(dark);
    }).catchError((Object _) => null);
  }

  @override
  void dispose() {
    _appearanceChannel.setMethodCallHandler(null);
    super.dispose();
  }

  Future<void> _onAppearanceCall(MethodCall call) async {
    if (call.method != 'theme') return;
    final arguments = call.arguments;
    if (arguments is bool) _applyDark(arguments);
  }

  void _applyDark(bool dark) {
    final next = dark ? ThemeMode.dark : ThemeMode.light;
    if (next == _themeMode) return;
    setState(() => _themeMode = next);
  }

  @override
  Widget build(BuildContext context) {
    return AnnotatedRegion<SystemUiOverlayStyle>(
      // 状态栏图标色跟着外观走：浅色页上仍用浅色图标会直接看不见。
      value: dshSystemOverlay(
        _themeMode == ThemeMode.light ? Brightness.light : Brightness.dark,
      ),
      child: MaterialApp(
        title: 'QyraAI',
        debugShowCheckedModeBanner: false,
        theme: QyraBrand.light(),
        darkTheme: QyraBrand.dark(),
        themeMode: _themeMode,
        locale: const Locale('zh', 'CN'),
        supportedLocales: const [Locale('zh', 'CN'), Locale('en')],
        localizationsDelegates: const [
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        // 灵动档：按压光晕/回弹只在用户没关动画时生效（AppMotion.fluid 自己再判一次）。
        builder: (context, child) => AppMotionScope(fluid: true, child: child ?? const SizedBox.shrink()),
        home: QyraChatShell(initialDraft: widget.initialDraft),
      ),
    );
  }
}
