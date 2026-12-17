package com.tomasthrawat.blue

import android.content.Context
import android.webkit.CookieManager
import java.security.MessageDigest

/** Keeps the signed-in YouTube Music web session (cookies) in private app storage. */
object YouTubeMusicSession {
    const val ORIGIN = "https://music.youtube.com"
    private const val PREFS = "ytm_session"
    private const val KEY_COOKIE = "cookie"

    fun save(context: Context, cookie: String) {
        prefs(context).edit().putString(KEY_COOKIE, cookie).apply()
    }

    fun cookie(context: Context): String? =
        prefs(context).getString(KEY_COOKIE, null)?.takeIf { it.isNotBlank() }

    fun isLoggedIn(context: Context): Boolean = cookie(context) != null

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_COOKIE).apply()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    fun hasAuthCookie(cookie: String): Boolean = sapisid(cookie) != null

    fun authorizationHeader(cookie: String): String? {
        val sid = sapisid(cookie) ?: return null
        val timestamp = System.currentTimeMillis() / 1000
        return "SAPISIDHASH ${timestamp}_${sha1("$timestamp $sid $ORIGIN")}"
    }

    private fun sapisid(cookie: String): String? =
        cookieValue(cookie, "SAPISID") ?: cookieValue(cookie, "__Secure-3PAPISID")

    private fun cookieValue(cookie: String, name: String): String? =
        cookie.split(";").map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            ?.takeIf { it.isNotBlank() }

    private fun sha1(value: String): String =
        MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
