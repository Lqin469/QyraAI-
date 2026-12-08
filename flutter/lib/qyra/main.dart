// QyraAI 嵌入 Flutter 引擎的入口。
//
// 与 dsh-Go 的 lib/main.dart 并存：上游 main 仍是完整 DSH 客户端（依赖 904 个
// Kotlin 原生类与 PRoot 运行时），里程碑 1 不启动它；本入口只拉起"新 UI 骨架"，
// 保证 APK 能装能启动、动效与材质真实可用。后续里程碑逐页接回引擎与原生能力。

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:dsh_app/ui/theme/app_theme.dart';
import 'package:dsh_app/ui/theme/motion.dart';

import 'shell/qyra_chat_shell.dart';
import 'theme/qyra_brand.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  runApp(const QyraApp());
}

class QyraApp extends StatelessWidget {
  const QyraApp({super.key});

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
        home: const QyraChatShell(),
      ),
    );
  }
}
