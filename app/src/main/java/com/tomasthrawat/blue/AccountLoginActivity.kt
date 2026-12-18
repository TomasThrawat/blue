package com.tomasthrawat.blue

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import org.json.JSONObject
import org.json.JSONTokener

class AccountLoginActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var finished = false
    private var validating = false

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            webChromeClient = WebChromeClient()
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        }
        webView = web
        root.addView(web, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ))
        setContentView(root)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return uri.scheme != "https" && uri.scheme != "http"
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
                if (uri.scheme != "https" || uri.host != "music.youtube.com") return
                captureSession(view)
            }
        }
        web.loadUrl(LOGIN_URL)
    }

    private fun captureSession(view: WebView) {
        val cookie = CookieManager.getInstance().getCookie(MUSIC_ORIGIN).orEmpty()
        if (finished || validating || !MusicSessionStore.hasAuthCookie(cookie)) return
        view.evaluateJavascript(SESSION_CONFIG_SCRIPT) { encoded ->
            if (finished || encoded.isNullOrBlank() || encoded == "null") return@evaluateJavascript
            val payload = runCatching {
                JSONTokener(encoded).nextValue() as? String
            }.getOrNull() ?: return@evaluateJavascript
            val config = runCatching { JSONObject(payload) }.getOrNull() ?: return@evaluateJavascript
            val visitorData = config.optString("visitorData")
            val dataSyncId = config.optString("dataSyncId")
            val authUser = config.optString("authUser", "0")
            if (visitorData.isBlank() || dataSyncId == "undefined" || dataSyncId == "null") return@evaluateJavascript
            validating = true
            lifecycleScope.launch {
                val saved = runCatching {
                    withContext(Dispatchers.IO) {
                        MusicSessionValidator.validateAndSave(this@AccountLoginActivity, cookie, visitorData, dataSyncId, authUser)
                    }
                }.getOrElse { error ->
                    android.widget.Toast.makeText(this@AccountLoginActivity, error.message ?: "Account validation failed.", android.widget.Toast.LENGTH_LONG).show()
                    false
                }
                validating = false
                if (saved && !finished) {
                    finished = true
                    CookieManager.getInstance().flush()
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        webView?.apply {
            stopLoading()
            webChromeClient = null
            webViewClient = WebViewClient()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        private const val MUSIC_ORIGIN = "https://music.youtube.com"
        private const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
        private const val SESSION_CONFIG_SCRIPT = """
            (function() {
              var config = window.yt && window.yt.config_ ? window.yt.config_ : {};
              var ytcfg = window.ytcfg;
              function read(key, fallback) {
                try {
                  var value = ytcfg && typeof ytcfg.get === "function" ? ytcfg.get(key) : null;
                  if (value !== null && value !== undefined && value !== "") return value;
                } catch (_) {}
                return config[key] || fallback;
              }
              return JSON.stringify({
                visitorData: String(read("VISITOR_DATA", "")),
                dataSyncId: String(read("DATASYNC_ID", "")),
                authUser: String(read("SESSION_INDEX", "0"))
              });
            })();
        """
    }
}
