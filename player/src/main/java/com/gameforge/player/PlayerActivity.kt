package com.gameforge.player

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

/** Template runner: serves assets/game/index.html (injected by the builder app). */
class PlayerActivity : Activity() {
    private lateinit var wv: WebView
    private val mimes = mapOf("wasm" to "application/wasm", "js" to "text/javascript", "mjs" to "text/javascript",
        "json" to "application/json", "css" to "text/css", "html" to "text/html", "svg" to "image/svg+xml",
        "mp3" to "audio/mpeg", "ogg" to "audio/ogg", "wav" to "audio/wav", "woff2" to "font/woff2")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        wv = WebView(this)
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val res = loader.shouldInterceptRequest(r.url) ?: return null
                mimes[r.url.path.orEmpty().substringAfterLast('.', "").lowercase()]?.let { res.mimeType = it }
                return res
            }
        }
        wv.webChromeClient = WebChromeClient()
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.mediaPlaybackRequiresUserGesture = false
        wv.settings.allowFileAccess = false
        wv.setBackgroundColor(0xFF000000.toInt())
        setContentView(wv)
        wv.loadUrl("https://appassets.androidplatform.net/assets/game/index.html")
    }
    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (f) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }
    override fun onBackPressed() { if (wv.canGoBack()) wv.goBack() else super.onBackPressed() }
    override fun onPause() { super.onPause(); wv.onPause() }
    override fun onResume() { super.onResume(); wv.onResume() }
}
