package com.qyra.ai.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 「窗口快照模糊」：给覆盖面板当背景用的一层真模糊。
 *
 * 为什么不是 `Modifier.blur`：那是**逐帧**对一个 Composable 重新做模糊，整个屏幕大小
 * 的模糊层每帧都要重算，中低端机直接掉到个位数帧率，而且它只能模糊"自己画的内容"，
 * 不能模糊"面板背后的页面"。
 *
 * 这里的做法是**抓一次静态快照**，然后：
 * 1. 立刻降采样（默认 1/10）—— 模糊本来就要丢高频细节，1/10 的图再放大回去肉眼看不出，
 *    但显存与绘制开销差两个数量级；
 * 2. 交给调用方在 API 31+ 用 `RenderEffect` 做一次 GPU 模糊（只算一次，不是每帧）。
 *
 * 已知边界（如实说明，不假装效果更好）：
 * · 快照是**静态**的：面板背后的页面在面板打开期间滚动/播放动画时，模糊底不会跟着变；
 *   这个面板是"调参数然后关掉"的模态层，打开期间背后本来就该是静止的。
 * · 抓的是 Window 的缓冲区，所以 SurfaceView 里的内容抓不到（独立 surface、不在窗口
 *   缓冲里）。当前对话页用的是 Flutter 的 **texture** 渲染模式（TextureView），
 *   内容会被画进窗口缓冲，能被抓到；如果哪天改成 `RenderMode.surface`，对话页那块
 *   会变成黑块 —— 那时要么回退本文件返回 null，要么改渲染模式。
 * · 抓图失败（PixelCopy 返回错误 / 窗口还没画 / 无 Activity）时返回 null，
 *   调用方必须按"没有模糊"降档（更不透明的填充 + 更重的顶部压暗）。
 */
@Composable
fun rememberWindowBlur(visible: Boolean, downscale: Int = 10): ImageBitmap? {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(visible, activity) {
        if (!visible || activity == null) {
            // 面板关掉就把引用放掉：一张 1/10 的全屏 ARGB 位图也有几 MB，
            // 留着没有任何用处，交给 GC 回收即可（不 recycle，避免 ImageBitmap 悬空）。
            snapshot = null
            return@LaunchedEffect
        }
        if (Build.VERSION.SDK_INT < 31) {
            // 没有 RenderEffect 的话，这张**未模糊**的快照毫无用处（放大了就是一张
            // 清晰缩略图，比不透明的填充更糟），所以干脆不抓：省一次全屏位图分配。
            snapshot = null
            return@LaunchedEffect
        }
        // 等一帧再抓。理由：这个 effect 在"面板刚被插入组合树"的那一帧里就开始跑，
        // 而 overlay 的入场是 160ms 淡入 —— 抢在淡入刚开始、面板 alpha 还接近 0 的
        // 那一帧抓，拿到的就是**页面**而不是"页面 + 半透明的面板自己"。
        // 不等这一帧就抓，PixelCopy 可能直接抓到上一帧里已经画了一半的遮罩。
        withFrameNanos { }
        snapshot = captureWindow(activity, downscale)
    }

    return snapshot
}

/**
 * 抓一次窗口快照并降采样。
 *
 * PixelCopy 是**异步**的（结果在下一两个 vsync 之后回来），所以包成 suspend：
 * 调用方在拿到结果前用降档样式显示，拿到后再切真模糊档 —— 这个顺序保证
 * "先白一下再变玻璃"不会发生（先看到的是 0.78 的不透明底，模糊图到了再变透明）。
 */
private suspend fun captureWindow(activity: Activity, downscale: Int): ImageBitmap? =
    suspendCancellableCoroutine { cont ->
        val decor = activity.window.decorView
        val width = decor.width
        val height = decor.height
        if (width <= 0 || height <= 0) {
            Log.w(TAG, "窗口尺寸还没确定（${width}x$height），跳过抓图")
            cont.resume(null)
            return@suspendCancellableCoroutine
        }

        val shot = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            // OutOfMemory 也走这里：一张全屏 ARGB_8888 在某些设备上是几 MB 起步，
            // 宁可没有模糊，也不能因为面板而 OOM。
            Log.w(TAG, "分配快照位图失败（${width}x$height）", e)
            cont.resume(null)
            return@suspendCancellableCoroutine
        }

        val step = downscale.coerceAtLeast(1)
        try {
            PixelCopy.request(
                activity.window,
                shot,
                { result ->
                    if (result != PixelCopy.SUCCESS) {
                        Log.w(TAG, "window blur snapshot failed: code=$result")
                        shot.recycle()
                        if (cont.isActive) cont.resume(null)
                        return@request
                    }
                    val scaled = try {
                        Bitmap.createScaledBitmap(
                            shot,
                            (width / step).coerceAtLeast(1),
                            (height / step).coerceAtLeast(1),
                            true,
                        )
                    } catch (e: Throwable) {
                        Log.w(TAG, "降采样失败", e)
                        null
                    }
                    // 缩放产生的是新位图，原图可以放掉；缩放结果不能 recycle ——
                    // 它被 ImageBitmap 包着，会在绘制时被读取。
                    if (scaled != null && scaled !== shot) shot.recycle()

                    // 抓到的可能是一张**全黑 / 全透明**的图（窗口还没出帧、或被 secure 标志挡住）。
                    // 这种图拿来当模糊底只会把面板压成一块死色，所以按失败处理、走档 B，
                    // 而不是拿"加大填充"去救 —— 那会同时破掉 0.15 的定稿和可读性红线。
                    if (scaled == null || scaled.isBlank()) {
                        if (scaled == null) {
                            Log.w(TAG, "window blur snapshot failed: downscale returned null")
                        } else {
                            Log.w(
                                TAG,
                                "window blur snapshot failed: blank bitmap ${scaled.width}x${scaled.height}",
                            )
                            scaled.recycle()
                        }
                        if (cont.isActive) cont.resume(null)
                        return@request
                    }
                    // 成功也留一行：真机上排查"模糊没生效"时，先看这行的尺寸与中心像素
                    // 对不对（中心像素是纯黑 = 没抓到窗口内容）。
                    Log.i(
                        TAG,
                        "window blur snapshot ok: ${scaled.width}x${scaled.height} " +
                            "src=${width}x$height center=${
                                Integer.toHexString(scaled.getPixel(scaled.width / 2, scaled.height / 2))
                            }",
                    )
                    if (cont.isActive) cont.resume(scaled.asImageBitmap())
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (e: Throwable) {
            // 窗口不处于可抓状态（正在转场 / 被停止）时 PixelCopy 会抛 IllegalArgumentException。
            Log.w(TAG, "PixelCopy 抛异常", e)
            shot.recycle()
            cont.resume(null)
        }
    }

/** 从任意 Context 往上找 Activity（Compose 里拿不到 Activity 时的标准做法）。 */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 判断这张图是不是"什么都没抓到"。
 *
 * 窗口还没出帧、被 FLAG_SECURE 挡住、或走的是独立 surface 时，PixelCopy 会"成功"返回
 * 一张全黑/全透明的图。这种图拿去当模糊底只会把面板压成一块死色，所以按失败处理。
 *
 * 采样而不是全量扫：1/10 降采样后也就几万个像素，全扫也不慢，但这里按 12×12 网格采样就够
 * —— 只要出现第二个颜色就说明确实抓到了界面内容。
 */
private fun Bitmap.isBlank(): Boolean {
    val stepX = (width / 12).coerceAtLeast(1)
    val stepY = (height / 12).coerceAtLeast(1)
    var first = 0
    var seen = false
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = getPixel(x, y)
            if (!seen) {
                first = pixel
                seen = true
            } else if (pixel != first) {
                return false
            }
            x += stepX
        }
        y += stepY
    }
    return true
}

private const val TAG = "qyra"
