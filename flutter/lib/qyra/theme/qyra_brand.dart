// QyraAI 品牌层 —— 本轮全部重新设计，不复用 dsh-Go / AiCode 的既有成品素材。
//
// 复用上游的是「引擎」，不是「画面」：
//   · 配色推导  AppAccent.derive（OKLCH，对比度可预测）
//   · 主题构建  buildDarkTheme / buildLightTheme（玻璃材质、连续圆角、页面过场）
//   · 动效令牌  AppMotion（按压 90ms / 快速 160ms / 结构 240ms / 强调 340ms）
//   · 玻璃材质  GlassSurface（BackdropFilter 分档 + 降级磨砂纸）
// 品牌标识、启动图、空状态插画一律在 QyraAI 侧用 Canvas/矢量新画。

import 'package:flutter/material.dart';

import 'package:dsh_app/themes/accent.dart';
import 'package:dsh_app/ui/theme/app_theme.dart';
import 'package:dsh_app/ui/theme/shapes.dart';

/// QyraAI 的品牌基色与派生令牌。
abstract final class QyraBrand {
  /// 品牌主色：紫（与 dsh-Go 的雾蓝 mist、AiCode 的默认蓝都不同，是新的识别色）。
  static const Color seed = Color(0xFF6D5BFF);

  /// 品牌副色：青。只用于渐变、状态点和高光，不做大面积填充。
  static const Color accentCyan = Color(0xFF35D6E8);

  /// 派生强调色（OKLCH 一键生成浅/深两套色阶 + 中性色染色）。
  static final AppAccent accent = AppAccent.derive(seed, id: 'qyra', label: 'Qyra');

  /// 深色主题（主推：玻璃材质在深色底上层次最清楚）。
  static ThemeData dark() => buildDarkTheme(accent: accent, fluid: true);

  /// 浅色主题。
  static ThemeData light() => buildLightTheme(accent: accent);

  /// 品牌渐变：紫 → 青。用于标识底板、进度光晕、强调描边。
  static const LinearGradient gradient = LinearGradient(
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
    colors: [Color(0xFF7A5CFF), Color(0xFF4E6BFF), Color(0xFF22D3EE)],
    stops: [0.0, 0.55, 1.0],
  );

  /// 页面底色渐变（深色）。比纯色底更适合衬托玻璃。
  static const LinearGradient pageDark = LinearGradient(
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
    colors: [Color(0xFF0B0E14), Color(0xFF111726), Color(0xFF0A1018)],
  );

  /// 版式栅格：手机 / 平板的分档断点。只做这两档，不做桌面档。
  static const double tabletBreakpoint = 720;

  /// 内容最大宽度：平板上不拉满整屏，读数才不累。
  static const double maxContentWidth = 860;

  /// 间距阶梯（4 的倍数），避免各页面各写一套 magic number。
  static const double gapXs = 4;
  static const double gapSm = 8;
  static const double gapMd = 12;
  static const double gapLg = 16;
  static const double gapXl = 24;
  static const double gapXxl = 32;

  /// 圆角统一走上游 AppShape 五档，禁止手写半径。
  static const BorderRadius radiusCard = AppShape.radiusMd;
  static const BorderRadius radiusPanel = AppShape.radiusLg;
  static const BorderRadius radiusSheet = AppShape.radiusXl;
}

/// 是否平板档（逻辑宽度 ≥ [QyraBrand.tabletBreakpoint]）。
bool isTabletWidth(double width) => width >= QyraBrand.tabletBreakpoint;
