@file:OptIn(ExperimentalMaterial3Api::class)

package com.qyra.ai.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraModeOption
import com.qyra.ai.ui.components.rememberWindowBlur
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraModelOptions
import com.qyra.ai.ui.config.modelLabel
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 「模型与参数」面板（2.3 新增）。
 *
 * 形态按设备分两档，不是简单缩放：
 * · **手机**：从底部升起的半屏玻璃抽屉（88% 屏高，顶部 [QyraTokens.RadiusXl] 圆角）。
 *   参数是"改一改就关掉"的动作，不值得占满整屏、也不值得一个 Tab；
 * · **平板**：从右侧滑入的 480dp 侧栏，占满高度、左缘 0.8dp 分隔线。
 *   平板本来就有常驻侧边栏，右侧出现一个同宽度的"对侧栏"符合空间直觉。
 *
 * 材质：**两层材质，按能力单点切换**（不做数值插值 —— 两档的前提不同，中间值等于两边都不到）。
 * · 真模糊档（档 A，API 31+ 且窗口快照抓成功）：窗口快照降采样 + `RenderEffect` 模糊一次，
 *   面板填充降到 0.15，顶部压暗降到 0.22，头部/底部各加一层 120dp 的垫层兜住文字，
 *   遮罩**保持** 0.72(手机)/0.60(平板) —— 可读性红线靠它，不跟着模糊一起降；
 * · 降档（档 B，API 26–30，或快照抓失败/抓到空图）：填充 0.78 + 顶部压暗 0.35、遮罩 0.80。
 *   没有模糊底时，0.15 的玻璃会让背后文字**穿过**面板和面板文字叠字（实机截图确认过），
 *   所以这一档不可能做成"透明玻璃"。
 * 两档共用同一条 1dp 渐变高光描边；档 A 额外补一道 0.8dp 白色内描边。
 */
@Composable
fun ConfigPanelOverlay(
    visible: Boolean,
    tablet: Boolean,
    mode: QyraMode,
    config: QyraConfig,
    onModeChange: (QyraMode) -> Unit,
    onSave: (QyraConfig) -> Unit,
    onClose: () -> Unit,
) {
    // 面板打开时抓一次窗口快照当模糊底。抓图期间返回值是 null，面板按降档样式显示，
    // 抓完自动切到真模糊档 —— 顺序上先"厚"后"薄"，不会出现"先白一下"的闪。
    val blur = rememberWindowBlur(visible = visible)
    // 遮罩强度跟着材质档走（同一个单点判定，不插值）：
    // · 档 A：保持 0.72(手机)/0.60(平板) **不能降**。可读性红线（面板区最亮 1% 像素的
    //   相对亮度上限 0.045）是按"0.72 遮罩 + 0.15 填充"算出来的账：遮罩降到 0.45 会让
    //   背景最亮处从 ≈#414245 抬到 ≈#6A6E77，再叠 0.15 填充 L 就过 0.08，破的方式是
    //   "面板里的 10.5–12.5sp 小字重新看不清"（那是面板 80% 的文字）。真模糊解决的是
    //   "看得到背后的形状"，不是"能隔着玻璃读字"，压暗不能省。
    // · 档 B：0.80。背后是**清晰**的页面文字，必须压到看不清，否则会和面板文字叠字；
    //   平板从 0.68 提到 0.80 是往安全的方向走。
    val blurred = Build.VERSION.SDK_INT >= 31 && blur != null
    val scrimAlpha = if (blurred) {
        if (tablet) 0.60f else 0.72f
    } else {
        0.80f
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩：点它关闭。比"只能点右上角 ×"更符合手势习惯。
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(QyraTokens.QuickMs)),
            exit = fadeOut(tween(QyraTokens.QuickMs)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable { onClose() },
            )
        }

        if (tablet) {
            AnimatedVisibility(
                visible = visible,
                modifier = Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally(tween(QyraTokens.EmphasizedMs)) { it } +
                    fadeIn(tween(QyraTokens.StandardMs)),
                exit = slideOutHorizontally(tween(QyraTokens.StandardMs)) { it } +
                    fadeOut(tween(QyraTokens.PressMs)),
            ) {
                Row(modifier = Modifier.width(480.dp).fillMaxHeight()) {
                    // 与内容区的分隔线：面板贴满高度时，圆角会浪费两端的可读面积，
                    // 一条 0.8dp 的线更像"侧栏"而不是"浮起来的卡片"。
                    Box(
                        modifier = Modifier
                            .width(0.8.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    )
                    ConfigPanel(
                        mode = mode,
                        config = config,
                        onModeChange = onModeChange,
                        onSave = onSave,
                        onClose = onClose,
                        blur = blur,
                        shape = RectangleShape,
                        sheet = false,
                        insets = WindowInsets.systemBars,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        } else {
            AnimatedVisibility(
                visible = visible,
                modifier = Modifier.fillMaxSize(),
                enter = slideInVertically(tween(QyraTokens.EmphasizedMs)) { it } +
                    fadeIn(tween(QyraTokens.StandardMs)),
                exit = slideOutVertically(tween(QyraTokens.StandardMs)) { it } +
                    fadeOut(tween(QyraTokens.PressMs)),
            ) {
                // 抽屉必须贴到屏幕最底：底部内边距交给面板内部的 insets 处理，
                // 不能在外面撑开，否则抽屉下面会露出一条页面（实机截图确认过）。
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    ConfigPanel(
                        mode = mode,
                        config = config,
                        onModeChange = onModeChange,
                        onSave = onSave,
                        onClose = onClose,
                        blur = blur,
                        shape = RoundedCornerShape(
                            topStart = QyraTokens.RadiusXl,
                            topEnd = QyraTokens.RadiusXl,
                        ),
                        sheet = true,
                        // 导航栏 + 键盘取并集：键盘弹起时内容让位，收起时让开手势条。
                        insets = WindowInsets.navigationBars.union(WindowInsets.ime),
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.88f),
                    )
                }
            }
        }
    }
}

/**
 * 面板本体：材质 + 头部 + 三个分区 + 底部保存。
 *
 * 保存后的三个反馈都在这里，因为它们需要共享同一组动画对象：
 * 面板下沉 6dp 再弹回（[sink]）、一道高光从左扫到右（[sweep]）、底部两秒的「已保存」。
 */
@Composable
private fun ConfigPanel(
    mode: QyraMode,
    config: QyraConfig,
    onModeChange: (QyraMode) -> Unit,
    onSave: (QyraConfig) -> Unit,
    onClose: () -> Unit,
    blur: ImageBitmap?,
    shape: Shape,
    sheet: Boolean,
    insets: WindowInsets,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 刻意**不带 key**：草稿只在"面板这次被打开"时初始化一次。
    // 一旦按 config 做 key，面板开着时切模式（宿主会回写 config）就会把用户刚敲的
    // 密钥、刚拖的温度全部重置回已保存值。要刷新草稿，关掉面板再打开即可。
    val draft = remember { ConfigDraft(config) }
    val sink = remember { Animatable(0f) }
    val sweep = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(false) }
    var keyVisible by remember { mutableStateOf(false) }

    // 「已保存」只停留两秒：一直在的话，第二次保存就分不清是新结果还是旧残留。
    LaunchedEffect(saved) {
        if (saved) {
            delay(2000)
            saved = false
        }
    }

    fun submit() {
        onSave(draft.toConfig(config, mode))
        saved = true
        scope.launch {
            // 先下沉再弹回：像按实了一下的实体按键，比单纯变色更能确认"已按下"。
            sink.snapTo(0f)
            sink.animateTo(1f, tween(QyraTokens.QuickMs))
            sink.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 320f))
        }
        scope.launch {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(300))
        }
    }

    // 材质两档：单点判定、不做插值（理由见 ConfigPanelOverlay 的注释）。
    // blurred 的三个前提缺一不可：系统支持 RenderEffect、快照抓成功、且不是"抓图中"的 null。
    val blurred = Build.VERSION.SDK_INT >= 31 && blur != null
    val darkSurface = scheme.surface.luminance() < 0.5f
    val fillColor = when {
        !blurred -> scheme.surface.copy(alpha = 0.78f)
        darkSurface -> scheme.surface.copy(alpha = 0.15f)
        // 浅色主题的 surface 就是纯白，同样 0.15 会薄到没有"玻璃"只有"脏"，
        // 用 0.55 的白纱压住彩色页面，比 0.15 的灰更容易读。
        else -> Color.White.copy(alpha = 0.55f)
    }
    // 顶部压暗：模糊档可以弱一点（背后已经被真实模糊过），降档必须保持原来的重压暗。
    val depthStops = when {
        !blurred && darkSurface -> listOf(0.35f, 0.35f / 3f, 0f)
        !blurred -> listOf(0.12f, 0.12f / 3f, 0f)
        darkSurface -> listOf(0.22f, 0.08f, 0f)
        // 浅色 + 真模糊：再压黑会把这块白玻璃压成脏灰，直接不压。
        else -> listOf(0f, 0f, 0f)
    }.map { Color.Black.copy(alpha = it) }

    Box(
        modifier = modifier.offset {
            // 下沉量以像素算，避免每帧做 dp→px 换算引起的抖动。
            IntOffset(0, (sink.value * SINK_DP.toPx()).roundToInt())
        },
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            // 模糊档下这层填充其实被下面的快照图盖住了（真正压住细节的是图**之上**那一层），
            // 留着是为了两档共用同一套 Surface 参数、以及降档时不改任何东西。
            color = fillColor,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.25f),
                        Color.White.copy(alpha = 0.06f),
                        Color.Transparent,
                    ),
                ),
            ),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 最底层：真模糊。降采样图放大 + API31 的 RenderEffect 模糊，
                // 只在打开面板时算一次（静态快照），滚动参数时不会每帧重算。
                if (blurred) {
                    Image(
                        bitmap = blur,
                        contentDescription = null,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                // Compose 的 BlurEffect（内部就是 RenderEffect.createBlurEffect）。
                                // 只有 API 31+ 才构造：低版本这行会直接 NoSuchMethod。
                                renderEffect = BlurEffect(48f, 48f, TileMode.Clamp)
                            },
                        // 快照是整个窗口，面板只盖住一部分：用 Crop 铺满，模糊层的空间错位
                        // 肉眼不可辨（48px 半径已经把方向信息磨掉了）。
                        contentScale = ContentScale.Crop,
                        // 图已经降采样 1/10 再放大，低质量采样够了，省一次高质量插值。
                        filterQuality = FilterQuality.Low,
                    )
                    // 填充必须画在快照**之上**：不然不透明的快照会把 Surface 的填充完全盖掉，
                    // 15% 就没有任何可读性贡献了。
                    Box(Modifier.matchParentSize().background(fillColor))
                }

                // 「深度渐进」：顶部压暗 → 底部放开，替代真实的背景模糊（理由见文件头）。
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Brush.verticalGradient(depthStops)),
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(insets),
                ) {
                    PanelHeader(sheet = sheet, scrim = blurred, onClose = onClose)
                    // 滚动区 + 压在它底部的渐隐。
                    //
                    // 渐隐必须是**叠在滚动区上**的一层，不能是它下面的兄弟：滑块头是
                    // 44dp 高的白竖条，被视口切一半时会留一个白点；只有把渐隐盖在
                    // 视口边缘上才挡得住（OBS-05）。
                    Box(modifier = Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = QyraTokens.GapLg)
                                // 内容底部留出渐隐的高度 + 20dp 安全区：
                                // 只留渐隐高度时，滚到底最后一项刚好停在渐隐里，
                                // 滑块两端看着还是被裁掉。多出的 20dp 让人能把它拖出渐隐带。
                                .padding(bottom = FadeHeight + 20.dp),
                            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
                        ) {
                            RunModeSection(mode = mode, onModeChange = onModeChange)
                            ModelSection(mode = mode, draft = draft)
                            ConnectionSection(
                                draft = draft,
                                mode = mode,
                                keyVisible = keyVisible,
                                onToggleKeyVisible = { keyVisible = !keyVisible },
                            )
                            Spacer(Modifier.height(QyraTokens.GapXs))
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(FadeHeight)
                                .clipToBounds()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            // 渐隐的终点必须跟着材质档走：模糊档的面板只有 15%，
                                            // 原来的 0.92 会在玻璃上留下一条几乎不透明的横带，
                                            // 看上去像布局出错。0.60 刚好盖住被切一半的滑块头。
                                            scheme.surface.copy(
                                                alpha = if (blurred) 0.60f else 0.92f,
                                            ),
                                        ),
                                    ),
                                ),
                        )
                    }
                    PanelFooter(
                        mode = mode,
                        saved = saved,
                        scrim = blurred,
                        onSave = { submit() },
                    )
                }

                // 高光扫过：画在内容之上，但不吃触摸事件（Canvas 不参与命中测试）。
                Canvas(modifier = Modifier.matchParentSize()) {
                    val progress = sweep.value
                    if (progress <= 0f || progress >= 1f) return@Canvas
                    val band = size.width * 0.4f
                    val startX = -band + (size.width + band) * progress
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                            startX = startX,
                            endX = startX + band,
                        ),
                        size = Size(size.width, size.height),
                    )
                }

                // 模糊档补一道 0.8dp 的白色内描边：15% 的玻璃与外页底色太接近，
                // 只靠外面那条 1dp 渐变高光时，面板的边界在深色页面会"化"进背景里。
                // 画在最后（最上层），不参与命中测试。
                if (blurred) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .border(0.8.dp, Color.White.copy(alpha = 0.10f), shape),
                    )
                }
            }
        }
    }
}

/**
 * 面板头部：手机上多一根拖拽条，两档都有标题与关闭键。
 *
 * [scrim] 为真时在头部垫一层 120dp 的纵向渐变（边缘 0.42 → 120dp 处 0.06）：
 * 模糊档的面板只有 15% 填充，标题字直接压在"被模糊的图像细节"上，
 * 空白处没东西可读、有东西的地方又会跟字抢注意力。垫层把标题区定住，
 * 又不至于把整块面板压回不透明的降档观感。
 */
@Composable
private fun PanelHeader(sheet: Boolean, scrim: Boolean, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (scrim) {
                    Modifier.drawBehind { drawEdgeScrim(scheme.surface, fromBottom = false) }
                } else {
                    Modifier
                },
            ),
    ) {
        if (sheet) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = QyraTokens.GapSm),
                contentAlignment = Alignment.Center,
            ) {
                // 只是"这是可下拉的抽屉"的暗示；真正收起靠点遮罩 / 关闭键 / 返回键。
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.35f), CircleShape),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = QyraTokens.GapLg,
                    end = QyraTokens.GapSm,
                    top = if (sheet) QyraTokens.GapSm else QyraTokens.GapMd,
                    bottom = QyraTokens.GapSm,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "模型与参数",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "参数与密钥只存在本机；内置 DeepSeek 走真实接口",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 【运行模式】：两张单选卡。切换立刻生效（配色、状态、预设跟着变）。 */
@Composable
private fun RunModeSection(mode: QyraMode, onModeChange: (QyraMode) -> Unit) {
    QyraCard {
        Text(
            text = "运行模式",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "两种模式共用同一套版式与动效，只切换执行链路、配色与起步预设。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        QyraMode.entries.forEach { m ->
            QyraModeOption(mode = m, selected = m == mode, onSelect = { onModeChange(m) })
            if (m != QyraMode.entries.last()) Spacer(Modifier.height(QyraTokens.GapSm))
        }
    }
}

/**
 * 【模型与参数】。
 *
 * [ConfigDraft] 承接全部可编辑值：面板里改到一半就关掉时，改动只存在于草稿里，
 * 不会污染已保存的配置。
 */
@Composable
private fun ModelSection(mode: QyraMode, draft: ConfigDraft) {
    val scheme = MaterialTheme.colorScheme
    val accent = mode.colors.last()
    QyraCard {
        Text(
            text = "模型与参数",
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        ModelDropdown(mode = mode, draft = draft)
        Spacer(Modifier.height(QyraTokens.GapMd))
        ParamSlider(
            label = "Temperature",
            value = draft.temperature,
            onValueChange = { draft.temperature = it },
            valueRange = 0f..2f,
            steps = 19,
            display = String.format("%.2f", draft.temperature),
            accent = accent,
            minHint = "精确",
            maxHint = "创造",
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        ParamSlider(
            label = "Top-P",
            value = draft.topP,
            onValueChange = { draft.topP = it },
            valueRange = 0f..1f,
            steps = 19,
            display = String.format("%.2f", draft.topP),
            accent = accent,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            NumberField(
                label = "上下文长度",
                value = draft.contextLength,
                onValueChange = { draft.contextLength = it },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "最大 Token",
                value = draft.maxTokens,
                onValueChange = { draft.maxTokens = it },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            // 2.5 起这些参数是真的会进请求体（temperature / top_p / max_tokens 三项），
            // 但「上下文长度」只是记录，接口不接受这个字段 —— 所以分开说，不一起打包成"都会生效"。
            text = "Temperature / Top-P / 最大 Token 会随每次请求发出去；"
                + "上下文长度只作本机记录，接口没有对应字段。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

/** 模型下拉：触发框显示「彩色小圆 + 当前模型」，点开是 [QyraModelOptions]。 */
@Composable
private fun ModelDropdown(mode: QyraMode, draft: ConfigDraft) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    // Box 同时承载触发框与 DropdownMenu：menu 以它作为锚点定位。
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            color = scheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(0.8.dp, scheme.outline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 没有真实厂商 logo：用模式渐变画一个 8dp 的小圆，不冒充品牌图标。
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(Brush.linearGradient(mode.colors), CircleShape),
                )
                Spacer(Modifier.width(QyraTokens.GapSm))
                Text(
                    // 下拉框显示**显示名**，请求里发的是 id（deepseek-chat）。
                    // 两者不同名是接口的现实，界面上不展示 id，免得用户以为要自己填。
                    text = modelLabel(draft.model),
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    color = scheme.onSurface,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = "展开模型列表",
                    modifier = Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            QyraModelOptions.forEach { option ->
                DropdownMenuItem(
                    text = { Text(text = option.label, fontSize = 13.sp) },
                    onClick = {
                        draft.model = option.id
                        expanded = false
                    },
                    trailingIcon = {
                        if (option.id == draft.model) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "当前模型",
                                modifier = Modifier.size(16.dp),
                                tint = mode.colors.last(),
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * 参数滑块：带「液态粘滞」手感的 Material3 Slider。
 *
 * 两个动画各管一件事，混在一起会互相打架：
 * · [follow] 让**滑块位置**用弹簧追手指（dampingRatio 0.55 会轻微过冲，这就是"液态"）；
 * · [thumbScale] 让**滑块头部**在拖动时放大 1.15 倍。
 * follow 必须夹回 valueRange：弹簧过冲会短暂超出 0..2，直接喂给 Slider 会越界。
 */
@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: String,
    accent: Color,
    minHint: String? = null,
    maxHint: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val follow by animateFloatAsState(
        targetValue = value,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 300f),
        label = "slider-follow",
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.15f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "slider-thumb",
    )
    val colors = SliderDefaults.colors(
        // 2.5：thumb 颜色不再由 Material 决定 —— 这一项保留是为了
        // 「无障碍焦点环」与默认状态下的兜底，真正的图形在下面的 `thumb` 槽里自绘。
        thumbColor = Color.Transparent,
        activeTrackColor = accent,
        inactiveTrackColor = scheme.onSurfaceVariant.copy(alpha = 0.28f),
        // 刻度点关掉：20 个点会把短轨道画成一串，信息量还不如"这是离散档位"的文案。
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
            )
            Text(
                text = display,
                fontFamily = MonoFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = accent,
            )
        }
        Slider(
            value = follow.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = true,
            colors = colors,
            interactionSource = interaction,
            steps = steps,
            // Material3 默认 thumb 是 4×44dp 的白色竖条 —— 在深色板上像一根插进去的白棍，
            // 既不像"可以拖的把手"，也在 20 档的滑轨上过分抢眼。
            // 换成 20dp 圆点（模式色填充 + 2dp 近白描边），外面套 44dp 的命中盒：
            // 视觉是圆点，可点范围仍是 44（`hitTest` 先判 size，必须靠盒子撑开）。
            thumb = {
                Box(
                    modifier = Modifier.size(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = thumbScale
                                scaleY = thumbScale
                            }
                            .size(20.dp)
                            .background(accent, CircleShape)
                            // 描边用 #E8ECF6 而不是纯白：纯白对深底 19:1，
                            // 这一圈会硬到像发光，反而看不出圆点本身是模式色。
                            .border(2.dp, QyraTokens.OnDark, CircleShape),
                    )
                }
            },
            valueRange = valueRange,
        )
        if (minHint != null || maxHint != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = minHint.orEmpty(),
                    fontSize = 10.5.sp,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = maxHint.orEmpty(),
                    fontSize = 10.5.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 数字输入：只收数字、最多 9 位（足够表达 1–10,000,000 这类量级）。 */
@Composable
private fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            if (input.length <= 9 && input.all { it.isDigit() }) onValueChange(input)
        },
        modifier = modifier,
        label = { Text(text = label, fontSize = 11.5.sp) },
        singleLine = true,
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        textStyle = LocalTextStyle.current.copy(fontFamily = MonoFont, fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/** 【连接与密钥】：API Key（可切换明文）+ Base URL + 一句"未加密"的实话。 */
@Composable
private fun ConnectionSection(
    draft: ConfigDraft,
    mode: QyraMode,
    keyVisible: Boolean,
    onToggleKeyVisible: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    QyraCard {
        Text(
            text = "连接与密钥",
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        OutlinedTextField(
            value = draft.apiKey,
            onValueChange = { draft.apiKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "API Key", fontSize = 11.5.sp) },
            placeholder = { Text(text = "sk-…", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            textStyle = LocalTextStyle.current.copy(fontFamily = MonoFont, fontSize = 13.sp),
            visualTransformation = if (keyVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = onToggleKeyVisible) {
                    Icon(
                        imageVector = if (keyVisible) {
                            Icons.Rounded.VisibilityOff
                        } else {
                            Icons.Rounded.Visibility
                        },
                        contentDescription = if (keyVisible) "隐藏密钥" else "显示密钥",
                        modifier = Modifier.size(18.dp),
                        tint = mode.colors.last(),
                    )
                }
            },
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        OutlinedTextField(
            value = draft.baseUrl,
            onValueChange = { draft.baseUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "Base URL", fontSize = 11.5.sp) },
            placeholder = { Text(text = "https://api.deepseek.com", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            textStyle = LocalTextStyle.current.copy(fontFamily = MonoFont, fontSize = 13.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        // 这句话不许软化：密钥就是明文躺在本机 XML 里。
        Text(
            text = "保存到本机 SharedPreferences，「未加密」。"
                + "设备被 root、或被完整备份导出时，密钥可被直接读取。",
            style = MaterialTheme.typography.bodySmall,
            color = QyraTokens.Warn,
        )
    }
}

/** 底部：两秒的「已保存」+ 渐变保存键。上方一道 1dp 实线把按钮区和滚动区分开。 */
@Composable
private fun PanelFooter(mode: QyraMode, saved: Boolean, scrim: Boolean, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (scrim) {
                    Modifier.drawBehind { drawEdgeScrim(scheme.surface, fromBottom = true) }
                } else {
                    Modifier
                },
            )
            // 2.5：按钮区与滚动区之间补一道 1dp 实线。
            // 原来只靠滚动区底部那层渐隐收尾，最后一项（Top-P）被渐隐压掉半个轨道，
            // 看起来像"保存键盖住了控件"。一条线 + 20dp 安全区，比继续加渐隐清楚。
            .drawBehind {
                drawLine(
                    color = scheme.outline,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(
                start = QyraTokens.GapLg,
                end = QyraTokens.GapLg,
                top = QyraTokens.GapMd,
                bottom = QyraTokens.GapLg,
            ),
    ) {
        // 滚动内容会直接切在保存键上方（半张卡片被斩断，观感像布局出错）。
        // 渐隐不在这里 —— 它已上移成压在滚动区底部的一层（见 ConfigPanel 的 Box），
        // 只有盖在视口边缘上才挡得住被切一半的滑块头（OBS-05）。
        AnimatedVisibility(
            visible = saved,
            enter = fadeIn(tween(QyraTokens.QuickMs)) +
                slideInVertically(tween(QyraTokens.QuickMs)) { it / 2 },
            exit = fadeOut(tween(QyraTokens.StandardMs)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = QyraTokens.GapSm),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = QyraTokens.Ok,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "已保存到本机",
                    fontSize = 11.5.sp,
                    color = QyraTokens.Ok,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(QyraTokens.RadiusMd))
                .background(Brush.linearGradient(mode.colors))
                .clickable(onClick = onSave),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "保存",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = "保存只写入本机，不会上传到任何服务器。",
            modifier = Modifier.fillMaxWidth(),
            fontSize = 10.5.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

/** 面板下沉的位移量。6dp 足够被感知，又不至于让面板像掉下去。 */
private val SINK_DP = 6.dp

/**
 * 头部 / 底部的边缘垫层（只在模糊档画）。
 *
 * 只铺 120dp 这一条，而不是"整个面板 + 渐变"：后者那 0.06 的尾巴会一路延伸进面板中部，
 * 把玻璃感又抹平了。渐变终点固定在 120dp，不随头部实际高度变 —— 头部高度会因
 * 手机/平板（有无拖拽条）和文案换行而不同，垫层不该跟着抖。
 */
private fun DrawScope.drawEdgeScrim(color: Color, fromBottom: Boolean) {
    val span = 120.dp.toPx().coerceAtMost(size.height)
    if (span <= 0f) return
    val strong = color.copy(alpha = 0.42f)
    val weak = color.copy(alpha = 0.06f)
    val brush = if (fromBottom) {
        Brush.verticalGradient(0f to weak, 1f to strong, startY = 0f, endY = span)
    } else {
        Brush.verticalGradient(0f to strong, 1f to weak, startY = 0f, endY = span)
    }
    drawRect(
        brush = brush,
        topLeft = Offset(0f, if (fromBottom) size.height - span else 0f),
        size = Size(size.width, span),
    )
}

/** 滚动区底部渐隐的高度。20dp 够盖住被切一半的滑块头，又不至于吃掉可见内容。 */
private val FadeHeight = 20.dp

/**
 * 面板内的可变草稿。
 *
 * 用普通类 + `mutableStateOf` 而不是把十几个 `var` 摆在 Composable 里：
 * 分区函数只接收一个 [draft]，签名不会膨胀，字段也不会漏 `remember` 而丢状态。
 * 数字项按字符串保存，才能区分「清空输入框」与「输入 0」。
 */
private class ConfigDraft(initial: QyraConfig) {
    var model by mutableStateOf(initial.model)
    var temperature by mutableStateOf(initial.temperature)
    var topP by mutableStateOf(initial.topP)
    var maxTokens by mutableStateOf(initial.maxTokens.toString())
    var contextLength by mutableStateOf(initial.contextLength.toString())
    var apiKey by mutableStateOf(initial.apiKey)
    var baseUrl by mutableStateOf(initial.baseUrl)

    /** 落地成可持久化的配置；空输入回落到上一个已保存的值，不要写 0 进去。 */
    fun toConfig(base: QyraConfig, mode: QyraMode): QyraConfig = base.copy(
        mode = mode,
        model = model,
        temperature = temperature,
        topP = topP,
        maxTokens = maxTokens.toIntOrNull() ?: base.maxTokens,
        contextLength = contextLength.toIntOrNull() ?: base.contextLength,
        apiKey = apiKey.trim(),
        baseUrl = baseUrl.trim().ifEmpty { base.baseUrl },
    )
}
