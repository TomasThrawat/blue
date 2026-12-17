package com.tomasthrawat.blue

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity

/** Google sign-in inside a WebView; stores the YouTube Music session once it is established. */
class YouTubeMusicLoginActivity : ComponentActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)

        val web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = USER_AGENT
            webChromeClient = WebChromeClient()
        }
        cookies.setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (url == null || !url.startsWith(YouTubeMusicSession.ORIGIN)) return
                val cookie = cookies.getCookie(YouTubeMusicSession.ORIGIN).orEmpty()
                if (YouTubeMusicSession.hasAuthCookie(cookie)) {
                    YouTubeMusicSession.save(this@YouTubeMusicLoginActivity, cookie)
                    cookies.flush()
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            }
        }

        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(web)
        })
        web.loadUrl(LOGIN_URL)
    }

    private companion object {
        const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; CPH2095) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}
