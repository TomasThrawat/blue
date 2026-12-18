package com.tomasthrawat.blue

import android.content.Context
import android.webkit.CookieManager

internal data class MusicSession(
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String,
    val authUser: String,
)

object MusicSessionStore {
    private const val PREFS = "blue_music_account"
    private const val COOKIE = "cookie"
    private const val VISITOR_DATA = "visitor_data"
    private const val DATA_SYNC_ID = "data_sync_id"
    private const val AUTH_USER = "auth_user"
    private val authCookieNames = setOf(
        "SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID",
        "__Secure-1PSID", "__Secure-3PSID",
    )

    fun hasAuthCookie(cookie: String): Boolean = cookie.split(';').any { part ->
        part.substringBefore('=').trim() in authCookieNames &&
            part.substringAfter('=', "").isNotBlank()
    }

    fun save(
        context: Context,
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String,
    ): Boolean {
        if (!hasAuthCookie(cookie) || visitorData.isBlank() || dataSyncId.isBlank()) return false
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(COOKIE, cookie)
            .putString(VISITOR_DATA, visitorData)
            .putString(DATA_SYNC_ID, dataSyncId)
            .putString(AUTH_USER, authUser.filter(Char::isDigit).ifBlank { "0" })
            .commit()
    }

    fun load(context: Context): MusicSession? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cookie = prefs.getString(COOKIE, null) ?: return null
        val visitorData = prefs.getString(VISITOR_DATA, null) ?: return null
        val dataSyncId = prefs.getString(DATA_SYNC_ID, null) ?: return null
        if (!hasAuthCookie(cookie) || visitorData.isBlank() || dataSyncId.isBlank()) return null
        return MusicSession(cookie, visitorData, dataSyncId, prefs.getString(AUTH_USER, "0") ?: "0")
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
