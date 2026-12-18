package com.tomasthrawat.blue

import android.content.Context
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal object MusicSessionValidator {
    suspend fun validateAndSave(
        context: Context,
        cookie: String,
        visitorData: String,
        rawDataSyncId: String,
        rawAuthUser: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val normalizedVisitor = MusicSessionStore.sanitizeVisitorData(visitorData)
        val dataSyncId = MusicSessionStore.sanitizeDataSyncId(rawDataSyncId)
        val authUser = MusicSessionStore.sanitizeAuthUser(rawAuthUser)
        if (!MusicSessionStore.hasAuthCookie(cookie) || normalizedVisitor.isBlank()) return@withContext false

        val client = HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false })
            }
        }
        try {
            val candidate = InnerTube(httpClient = client).apply {
                locale = BlueYouTubeLocale.current()
            }
            val normalizedCookie = cookie.trim().trimEnd(';')
            candidate.replaceSession(
                cookie = normalizedCookie,
                visitorData = normalizedVisitor,
                dataSyncId = dataSyncId.takeIf(String::isNotBlank),
                authUser = authUser,
                useLoginForBrowse = false,
            )

            val accounts = runCatching {
                val accountsResponse = candidate.accountsList(YouTubeClient.WEB)
                if (accountsResponse.status.value in 200..299) parseAccountsListResponse(accountsResponse.bodyAsText()) else emptyList()
            }.getOrDefault(emptyList())
            val resolvedDataSyncId = MusicSessionStore.sanitizeDataSyncId(activeAccountDataSyncId(dataSyncId, accounts))
            val delegatedSessionId = delegatedSessionIdFor(resolvedDataSyncId, accounts)
            candidate.replaceSession(
                cookie = normalizedCookie,
                visitorData = normalizedVisitor,
                dataSyncId = resolvedDataSyncId.takeIf(String::isNotBlank),
                authUser = authUser,
                useLoginForBrowse = true,
                delegatedSessionId = delegatedSessionId,
            )

            val response = candidate.accountMenu(YouTubeClient.WEB_REMIX)
            val body = response.bodyAsText()
            if (response.status.value !in 200..299) {
                val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IOException("Account validation failed: HTTP ${response.status.value}${message?.takeIf(String::isNotBlank)?.let { " · ${it.take(180)}" } ?: ""}")
            }
            if (!hasActiveAccount(body)) throw IOException("YouTube did not confirm an active signed-in account.")
            MusicSessionStore.save(context, cookie, normalizedVisitor, resolvedDataSyncId, authUser, delegatedSessionId)
        } finally {
            client.close()
        }
    }

    private fun hasActiveAccount(body: String): Boolean = runCatching {
        val root = JSONObject(body)
        findObject(root, "activeAccountHeaderRenderer")?.let { header ->
            firstText(header.opt("accountName")).isNotBlank()
        } ?: false
    }.getOrDefault(false)

    private fun findObject(node: Any?, key: String): JSONObject? = when (node) {
        is JSONObject -> {
            node.optJSONObject(key) ?: run {
                val keys = node.keys()
                var found: JSONObject? = null
                while (keys.hasNext() && found == null) found = findObject(node.opt(keys.next()), key)
                found
            }
        }
        is JSONArray -> {
            var found: JSONObject? = null
            for (i in 0 until node.length()) if (found == null) found = findObject(node.opt(i), key)
            found
        }
        else -> null
    }

    private fun firstText(node: Any?): String = when (node) {
        is JSONObject -> node.optJSONArray("runs")?.let { runs ->
            buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
        } ?: node.optString("simpleText")
        is JSONArray -> buildString { for (i in 0 until node.length()) append(firstText(node.opt(i))) }
        else -> ""
    }
}
