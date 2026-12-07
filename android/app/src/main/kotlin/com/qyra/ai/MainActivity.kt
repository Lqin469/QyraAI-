package com.qyra.ai

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.qyra.ai.kernel.AssetSource
import com.qyra.ai.kernel.HttpServer
import com.qyra.ai.kernel.Kernel
import com.qyra.ai.kernel.Rpc
import java.io.File

/**
 * 单 Activity 壳：进程内起内核 HTTP 服务，WebView 指向 127.0.0.1 上的控制台。
 * 内核与 UI 的唯一边界是 HTTP/SSE —— 与桌面版 qyra-fusion 是同一套契约。
 */
class MainActivity : Activity() {

    private var web: WebView? = null
    private var server: HttpServer? = null
    private var kernel: Kernel? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dataRoot = File(filesDir, "qyra").apply { mkdirs() }
        val k = Kernel(dataRoot)
        k.seedDemo()
        kernel = k

        val assets = AssetSource { path -> readAsset(path) }
        val srv = HttpServer(k, Rpc(k), assets, "127.0.0.1", 0)
        val port = srv.start()
        server = srv

        val w = WebView(this)
        w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return !url.startsWith("http://127.0.0.1")
            }
        }
        setContentView(w)
        web = w
        w.loadUrl("http://127.0.0.1:$port/")
    }

    private fun readAsset(path: String): ByteArray? = try {
        assets.open(path).use { it.readBytes() }
    } catch (e: Exception) {
        null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val w = web
            if (w != null && w.canGoBack()) {
                w.goBack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        try {
            server?.stop()
        } catch (e: Exception) {
        }
        try {
            web?.destroy()
        } catch (e: Exception) {
        }
        super.onDestroy()
    }
}
