# Flutter 嵌入相关：引擎通过反射装载，不能被裁剪（本轮 isMinifyEnabled=false，仅作保险）。
-keep class io.flutter.** { *; }
-dontwarn io.flutter.**
