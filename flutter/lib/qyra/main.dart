// QyraAI 嵌入 Flutter 引擎的入口。
//
// 与 dsh-Go 的 lib/main.dart 并存：上游 main 仍是完整 DSH 客户端（依赖 904 个
// Kotlin 原生类与 PRoot 运行时），里程碑 1 不启动它；本入口只拉起"新 UI 骨架"，
// 保证 APK 能装能启动、动效与材质真实可用。后续里程碑逐页接回引擎与原生能力。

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

class QyraApp extends StatelessWidget {
  const QyraApp({super.key, this.initialDraft = ''});

  /// 冷启动时恢复的草稿，原样透传给对话页。
  final String initialDraft;

  @override
  Widget build(BuildContext context) {
    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: dshSystemOverlay(Brightness.dark),
      child: MaterialApp(
        title: 'QyraAI',
        debugShowCheckedModeBanner: false,
        theme: QyraBrand.light(),
        darkTheme: QyraBrand.dark(),
        themeMode: ThemeMode.dark,
        locale: const Locale('zh', 'CN'),
        supportedLocales: const [Locale('zh', 'CN'), Locale('en')],
        localizationsDelegates: const [
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        // 灵动档：按压光晕/回弹只在用户没关动画时生效（AppMotion.fluid 自己再判一次）。
        builder: (context, child) => AppMotionScope(fluid: true, child: child ?? const SizedBox.shrink()),
        home: QyraChatShell(initialDraft: initialDraft),
      ),
    );
  }
}
