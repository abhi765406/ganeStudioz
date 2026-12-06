package com.gameforge.editor

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var wv: WebView
    private var last: File? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try { start() } catch (t: Throwable) {
            val e = TextView(this).apply { text = "Startup error - please send a screenshot:\n\n" + Log.getStackTraceString(t); textSize = 11f; setTextIsSelectable(true); setPadding(32, 32, 32, 32) }
            setContentView(ScrollView(this).apply { addView(e) })
        }
    }

    private fun start() {
        wv = WebView(this)
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
        }
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.addJavascriptInterface(Bridge(), "Native")
        setContentView(wv)
        wv.loadUrl("https://appassets.androidplatform.net/assets/studio/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!::wv.isInitialized) { super.onBackPressed(); return }
        wv.evaluateJavascript("(window.back&&window.back())||false") { r -> if (r != "true") super@MainActivity.onBackPressed() }
    }

    private fun emit(ev: String, v: Any) {
        val j = if (v is String) JSONObject.quote(v) else v.toString()
        runOnUiThread { wv.evaluateJavascript("window.onNative(${JSONObject.quote(ev)},$j)", null) }
    }

    private fun saveToDownloads(f: File, name: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
            contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            return "Downloads/$name"
        }
        val d = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
        f.copyTo(File(d, name), true); return File(d, name).path
    }

    inner class Bridge {
        private fun f(k: String) = File(filesDir, "store/" + k.replace(Regex("[^A-Za-z0-9_.-]"), "_"))

        @JavascriptInterface fun put(k: String, v: String) { val x = f(k); x.parentFile?.mkdirs(); x.writeText(v) }
        @JavascriptInterface fun get(k: String): String { val x = f(k); return if (x.exists()) x.readText() else "" }
        @JavascriptInterface fun del(k: String) { f(k).delete() }

        @JavascriptInterface fun ai(id: String, kind: String, base: String, key: String, model: String, system: String, messages: String, maxTokens: Int) {
            thread {
                try {
                    val t = Net.call(kind, base, key, model, system, JSONArray(messages), maxTokens)
                    put("ai_$id", t)
                    emit("ai", JSONObject().put("id", id).put("ok", true))
                } catch (e: Exception) {
                    emit("ai", JSONObject().put("id", id).put("ok", false).put("error", e.message ?: "Network error. Check your internet connection."))
                }
            }
        }

        @JavascriptInterface fun build(html: String, name: String, pkg: String) {
            if (!Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$").matches(pkg)) return emit("error", "Invalid package name. Use lowercase like com.studio.mygame")
            val label = name.trim().ifEmpty { "My Game" }
            thread {
                try {
                    emit("status", "Building APK…")
                    val tpl = File(cacheDir, "player.apk")
                    assets.open("player.apk").use { i -> tpl.outputStream().use { i.copyTo(it) } }
                    val g = File(cacheDir, "game.html"); g.writeText(html)
                    val un = File(cacheDir, "unsigned.apk")
                    ApkTool.buildGame(tpl, un, { ApkTool.patchManifest(it, pkg, label) }, g, false, "")
                    val safe = label.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val out = File(cacheDir, "out/$safe.apk")
                    assets.open("sign.p12").use { ApkTool.sign(un, out, it) }
                    last = out
                    emit("built", JSONObject().put("name", "$safe.apk").put("path", saveToDownloads(out, "$safe.apk")))
                } catch (e: Exception) { emit("error", "Build failed: " + e.message) }
            }
        }

        @JavascriptInterface fun install() {
            runOnUiThread {
                val f = last ?: return@runOnUiThread
                if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return@runOnUiThread
                }
                val u = FileProvider.getUriForFile(this@MainActivity, "$packageName.fp", f)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
