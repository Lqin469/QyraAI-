// 品牌标识与插画：全部为 QyraAI 新画的矢量/Canvas 素材，
// 不使用 dsh-Go 的 assets/tiles、assets/pets、assets/star 等成品图。

import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../theme/qyra_brand.dart';

/// 品牌标识：圆角玻璃底板 + 环形 Q + 终端插入符。
///
/// [showPlate] 为 false 时只画笔画本体（用于深色顶栏、加载动画里的最小形态）。
class QyraMark extends StatelessWidget {
  const QyraMark({super.key, this.size = 40, this.showPlate = true, this.glow = false});

  final double size;
  final bool showPlate;

  /// 外发光：只在启动页、主标题这类"焦点位"打开，列表里关掉省一次离屏合成。
  final bool glow;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: size,
      height: size,
      child: CustomPaint(
        painter: _QyraMarkPainter(showPlate: showPlate, glow: glow),
      ),
    );
  }
}

class _QyraMarkPainter extends CustomPainter {
  _QyraMarkPainter({required this.showPlate, required this.glow});

  final bool showPlate;
  final bool glow;

  @override
  void paint(Canvas canvas, Size size) {
    final s = size.shortestSide;
    final center = Offset(size.width / 2, size.height / 2);

    if (showPlate) {
      final plate = RRect.fromRectAndRadius(
        Rect.fromLTWH(0, 0, s, s),
        Radius.circular(s * 0.29),
      );
      if (glow) {
        canvas.drawRRect(
          plate.inflate(s * 0.06),
          Paint()
            ..color = QyraBrand.seed.withValues(alpha: 0.35)
            ..maskFilter = MaskFilter.blur(BlurStyle.normal, s * 0.13),
        );
      }
      canvas.drawRRect(
        plate,
        Paint()
          ..shader = QyraBrand.gradient.createShader(Rect.fromLTWH(0, 0, s, s)),
      );
    }

    // 环：留出一个 24° 的缺口给尾钩，避免笔画交叉发脏。
    final ringRadius = s * 0.225;
    final stroke = s * 0.075;
    final ring = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = stroke
      ..strokeCap = StrokeCap.round
      ..color = Colors.white;

    const gap = 24 * math.pi / 180;
    canvas.drawArc(
      Rect.fromCircle(center: center, radius: ringRadius),
      -math.pi / 2 + gap / 2,
      math.pi * 2 - gap,
      false,
      ring,
    );

    // 尾钩：从缺口方向往右下伸出，长度约环半径的 0.75。
    final tailStart = center +
        Offset(
          math.cos(-math.pi / 2 - gap / 2) * ringRadius,
          math.sin(-math.pi / 2 - gap / 2) * ringRadius,
        );
    final tailEnd = center +
        Offset(
          math.cos(-math.pi / 2 - gap / 2) * ringRadius * 1.95,
          math.sin(-math.pi / 2 - gap / 2) * ringRadius * 1.95,
        );
    canvas.drawLine(tailStart, tailEnd, ring);

    // 插入符：环内的小折线，座落在视觉中心偏下一点。
    final caret = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = s * 0.052
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round
      ..color = const Color(0xFF9FF6FF);
    final c = center + Offset(-s * 0.012, s * 0.01);
    final path = Path()
      ..moveTo(c.dx - s * 0.045, c.dy - s * 0.05)
      ..lineTo(c.dx + s * 0.03, c.dy)
      ..lineTo(c.dx - s * 0.045, c.dy + s * 0.05);
    canvas.drawPath(path, caret);
  }

  @override
  bool shouldRepaint(_QyraMarkPainter old) => old.showPlate != showPlate || old.glow != glow;
}

/// 空状态插画：三层同心轨道 + 呼吸光核。
///
/// 与 dsh-Go 的鲸鱼尾 / 星尘两套插画完全不同 —— 这里用「轨道」表达
/// 「本地引擎 + 远程主机 + 手机本体」三个执行后端，动效取 AppMotion 的节奏。
class QyraOrbitArt extends StatefulWidget {
  const QyraOrbitArt({super.key, this.size = 148, this.colors});

  final double size;

  /// 模式色：由调用方传入（DeepSeek 紫蓝 / AiQyll 青绿）。为空则用品牌渐变。
  final List<Color>? colors;

  @override
  State<QyraOrbitArt> createState() => _QyraOrbitArtState();
}

class _QyraOrbitArtState extends State<QyraOrbitArt> with SingleTickerProviderStateMixin {
  late final AnimationController _c = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 2400),
  );

  @override
  void initState() {
    super.initState();
    _c.repeat();
  }

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    if (reduced) {
      return SizedBox(
        width: widget.size,
        height: widget.size,
        child: CustomPaint(
          painter: _OrbitPainter(progress: 0.5, colors: widget.colors ?? const [QyraBrand.seed, QyraBrand.accentCyan]),
        ),
      );
    }
    return SizedBox(
      width: widget.size,
      height: widget.size,
      child: AnimatedBuilder(
        animation: _c,
        builder: (context, _) => CustomPaint(
          painter: _OrbitPainter(
            progress: _c.value,
            colors: widget.colors ?? const [QyraBrand.seed, QyraBrand.accentCyan],
          ),
        ),
      ),
    );
  }
}

class _OrbitPainter extends CustomPainter {
  _OrbitPainter({required this.progress, required this.colors});

  /// 0→1 的循环进度（2.4s 一轮的呼吸）。
  final double progress;

  /// [起色, 止色]：由模式决定，几何不变。
  final List<Color> colors;

  @override
  void paint(Canvas canvas, Size size) {
    final s = size.shortestSide;
    final center = Offset(size.width / 2, size.height / 2);
    // 呼吸：0.5 为中心的正弦，幅度很小，避免抢注意力。
    final breath = 0.5 + 0.5 * math.sin(progress * math.pi * 2);

    for (var i = 0; i < 3; i++) {
      final t = i / 2;
      final radius = s * (0.22 + 0.16 * t);
      final ring = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = s * 0.008
        ..color = Color.lerp(
          colors.first.withValues(alpha: 0.55),
          colors.last.withValues(alpha: 0.22),
          t,
        )!;
      canvas.drawCircle(center, radius, ring);

      // 每层放一个小星点，沿轨道缓慢公转（错相）。
      final angle = progress * math.pi * 2 + i * math.pi * 0.72;
      final dot = center + Offset(math.cos(angle), math.sin(angle)) * radius;
      canvas.drawCircle(
        dot,
        s * (0.016 + 0.006 * (1 - t)),
        Paint()..color = Color.lerp(colors.last, Colors.white, 0.35)!,
      );
    }

    // 光核
    canvas.drawCircle(
      center,
      s * (0.085 + 0.012 * breath),
      Paint()
        ..shader = LinearGradient(colors: colors).createShader(
          Rect.fromCircle(center: center, radius: s * 0.12),
        )
        ..maskFilter = MaskFilter.blur(BlurStyle.normal, s * (0.01 + 0.012 * breath)),
    );
  }

  @override
  bool shouldRepaint(_OrbitPainter old) => old.progress != progress || old.colors != colors;
}

/// 品牌字标：Qyra + 细分隔 + AI。
class QyraWordmark extends StatelessWidget {
  const QyraWordmark({super.key, this.size = 20});

  final double size;

  @override
  Widget build(BuildContext context) {
    return Text.rich(
      TextSpan(
        children: [
          TextSpan(
            text: 'Qyra',
            style: TextStyle(
              fontSize: size,
              fontWeight: FontWeight.w700,
              letterSpacing: 0.4,
              color: Theme.of(context).colorScheme.onSurface,
            ),
          ),
          TextSpan(
            text: 'AI',
            style: TextStyle(
              fontSize: size,
              fontWeight: FontWeight.w700,
              letterSpacing: 0.4,
              foreground: Paint()
                ..shader = QyraBrand.gradient.createShader(
                  Rect.fromLTWH(0, 0, size * 2, size),
                ),
            ),
          ),
        ],
      ),
    );
  }
}
