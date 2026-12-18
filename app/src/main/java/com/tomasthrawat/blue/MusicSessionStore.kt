package com.tomasthrawat.blue

import android.content.Context
import android.webkit.CookieManager

internal data class MusicSession(
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String,
    val authUser: String,
    val delegatedSessionId: String? = null,
)

internal object MusicSessionStore {
    private const val PREFS = "blue_music_account"
    private const val COOKIE = "cookie"
    private const val VISITOR_DATA = "visitor_data"
    private const val DATA_SYNC_ID = "data_sync_id"
    private const val AUTH_USER = "auth_user"
    private const val DELEGATED_SESSION_ID = "delegated_session_id"
    private val authCookieNames = setOf(
        "SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID",
    )

    fun sanitizeDataSyncId(value: String): String = value.trim().substringBefore("||").ifBlank {
        value.trim().substringAfter("||", "").trim()
    }

    fun sanitizeVisitorData(value: String): String = value.filterNot(Char::isWhitespace).removePrefix("=")

    fun sanitizeAuthUser(value: String): String = value.filter(Char::isDigit).ifBlank { "0" }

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
        delegatedSessionId: String? = null,
    ): Boolean {
        val normalizedVisitor = sanitizeVisitorData(visitorData)
        val normalizedDataSyncId = sanitizeDataSyncId(dataSyncId)
        if (!hasAuthCookie(cookie) || normalizedVisitor.isBlank()) return false
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(COOKIE, cookie.trim().trimEnd(';'))
            .putString(VISITOR_DATA, normalizedVisitor)
            .putString(DATA_SYNC_ID, normalizedDataSyncId)
            .putString(AUTH_USER, sanitizeAuthUser(authUser))
            .putString(DELEGATED_SESSION_ID, delegatedSessionId?.takeIf(String::isNotBlank))
            .commit()
    }

    fun load(context: Context): MusicSession? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cookie = prefs.getString(COOKIE, null) ?: return null
        val visitorData = prefs.getString(VISITOR_DATA, null) ?: return null
        val dataSyncId = prefs.getString(DATA_SYNC_ID, "") ?: ""
        val normalizedVisitor = sanitizeVisitorData(visitorData)
        if (!hasAuthCookie(cookie) || normalizedVisitor.isBlank()) return null
        return MusicSession(
            cookie = cookie,
            visitorData = normalizedVisitor,
            dataSyncId = sanitizeDataSyncId(dataSyncId),
            authUser = sanitizeAuthUser(prefs.getString(AUTH_USER, "0") ?: "0"),
            delegatedSessionId = prefs.getString(DELEGATED_SESSION_ID, null)?.takeIf(String::isNotBlank),
        )
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
