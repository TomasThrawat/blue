package com.tomasthrawat.blue

import android.content.Context
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.PoTokenResult as InnerTubePoTokenResult
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import io.ktor.client.statement.bodyAsText
import com.zemer.cipher.ZemerCipher
import com.zemer.cipher.potoken.PoTokenGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal data class MusicTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val duration: String,
    val thumbnailUrl: String?,
)

internal data class ResolvedMusicStream(
    val url: String,
    val headers: Map<String, String>,
)

internal class MusicRepository(context: Context) {
    private val appContext = context.applicationContext
    private val httpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
                explicitNulls = false
            })
        }
    }
    private val innerTube = InnerTube(httpClient = httpClient)
    private val playerConfigStore = RemotePlayerConfigStore(
        httpClient = httpClient,
        repository = PlayerConfigRepository.disabled(),
    )
    private val cipherService = YouTubeCipherService(httpClient, playerConfigStore)
    private val tokenProvider = BluePoTokenRuntime.tokenProvider
    private val streamExtractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(
            httpClient = httpClient,
            innerTube = innerTube,
            remotePlayerConfigStore = playerConfigStore,
            cipherService = cipherService,
        ),
        cipherService = cipherService,
        innerTube = innerTube,
        tokenProvider = tokenProvider,
    )

    init {
        BluePoTokenRuntime.initialize(appContext)
    }

    internal fun restoreSession() {
        val session = MusicSessionStore.load(appContext)
        innerTube.replaceSession(
            cookie = session?.cookie,
            visitorData = session?.visitorData,
            dataSyncId = session?.dataSyncId,
            authUser = session?.authUser ?: "0",
            useLoginForBrowse = session != null,
        )
    }

    internal fun hasSession(): Boolean = MusicSessionStore.load(appContext) != null

    internal fun disconnect() {
        MusicSessionStore.clear(appContext)
        restoreSession()
    }

    internal suspend fun loadLikedMusic(): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!hasSession()) throw IOException("Connect your account first.")
        val songs = LinkedHashMap<String, MusicTrack>()
        val seenTokens = HashSet<String>()
        var response = innerTube.browse(
            client = YouTubeClient.WEB_REMIX,
            browseId = "VLLM",
            setLogin = true,
        )
        var pages = 0
        while (true) {
            val payload = response.bodyAsText()
            if (response.status.value !in 200..299) {
                if (response.status.value == 401 || response.status.value == 403) {
                    disconnect()
                    throw IOException("Your account session expired. Connect again.")
                }
                throw IOException("Liked music request failed: HTTP ${response.status.value}")
            }
            val root = JSONObject(payload)
            collectTracks(root, songs)
            val token = findContinuation(root) ?: break
            if (!seenTokens.add(token) || ++pages >= MAX_PLAYLIST_PAGES) break
            response = innerTube.browse(
                client = YouTubeClient.WEB_REMIX,
                continuation = token,
                setLogin = true,
            )
        }
        songs.values.toList()
    }

    internal suspend fun searchSongs(query: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val response = innerTube.search(
            client = YouTubeClient.WEB_REMIX,
            query = query.trim(),
            setLogin = hasSession(),
        )
        val payload = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw IOException("Music search failed: HTTP ${response.status.value}")
        }
        val songs = LinkedHashMap<String, MusicTrack>()
        collectTracks(JSONObject(payload), songs)
        songs.values.take(MAX_SEARCH_RESULTS)
    }

    internal suspend fun resolveAudio(videoId: String): ResolvedMusicStream {
        if (!VIDEO_ID.matches(videoId)) throw IOException("Invalid video ID.")
        val stream = streamExtractor.extract(
            videoId = videoId,
            hints = ContentHints(wantVideo = false),
            audioQuality = AudioQuality.HIGH,
        ) ?: throw IOException("No playable audio stream was returned for this song.")
        return ResolvedMusicStream(stream.audioUrl, stream.headers)
    }

    internal fun close() {
        innerTube.close()
        httpClient.close()
    }

    private fun collectTracks(node: Any?, output: MutableMap<String, MusicTrack>) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = node.opt(key)
                    if (key == "musicResponsiveListItemRenderer" || key == "musicTwoRowItemRenderer") {
                        if (child is JSONObject) parseTrack(child)?.let { output.putIfAbsent(it.videoId, it) }
                    } else {
                        collectTracks(child, output)
                    }
                }
            }
            is JSONArray -> for (index in 0 until node.length()) collectTracks(node.opt(index), output)
        }
    }

    private fun parseTrack(item: JSONObject): MusicTrack? {
        val columns = item.optJSONArray("flexColumns")
        val title = columns?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText)
            ?: item.optJSONObject("title")?.let(::runsText)
            ?: return null
        if (title.isBlank()) return null
        val videoId = findObject(item, "watchEndpoint")?.optString("videoId")
            ?.takeIf(String::isNotBlank)
            ?: findObject(item, "playlistItemData")?.optString("videoId")?.takeIf(String::isNotBlank)
            ?: return null
        val subtitle = columns?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText).orEmpty()
        val artist = subtitle.substringBefore(" · ").trim().ifBlank { "Unknown artist" }
        val duration = item.optJSONArray("fixedColumns")?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText).orEmpty()
        return MusicTrack(videoId, title, artist, duration, findThumbnail(item))
    }

    private fun runsText(value: JSONObject): String {
        val runs = value.optJSONArray("runs") ?: return value.optString("simpleText")
        return buildString {
            for (index in 0 until runs.length()) append(runs.optJSONObject(index)?.optString("text").orEmpty())
        }
    }

    private fun findObject(value: Any?, wanted: String): JSONObject? = when (value) {
        is JSONObject -> {
            value.optJSONObject(wanted) ?: run {
                val keys = value.keys()
                var found: JSONObject? = null
                while (keys.hasNext() && found == null) found = findObject(value.opt(keys.next()), wanted)
                found
            }
        }
        is JSONArray -> {
            var found: JSONObject? = null
            for (index in 0 until value.length()) {
                if (found == null) found = findObject(value.opt(index), wanted)
            }
            found
        }
        else -> null
    }

    private fun findThumbnail(node: Any?): String? = when (node) {
        is JSONObject -> {
            val thumbnails = node.optJSONArray("thumbnails")
            val fromArray = thumbnails?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("url") }
                    .lastOrNull { it.startsWith("https://") }
            }
            fromArray ?: run {
                val keys = node.keys()
                var found: String? = null
                while (keys.hasNext() && found == null) {
                    val key = keys.next()
                    if (key.contains("thumbnail", ignoreCase = true)) found = findThumbnail(node.opt(key))
                }
                found
            }
        }
        is JSONArray -> {
            var found: String? = null
            for (index in 0 until node.length()) if (found == null) found = findThumbnail(node.opt(index))
            found
        }
        else -> null
    }

    private fun findContinuation(node: Any?): String? = when (node) {
        is JSONObject -> node.optJSONObject("continuationCommand")?.optString("token")
            ?.takeIf(String::isNotBlank)
            ?: node.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf(String::isNotBlank)
            ?: run {
                val keys = node.keys()
                var token: String? = null
                while (keys.hasNext() && token == null) token = findContinuation(node.opt(keys.next()))
                token
            }
        is JSONArray -> {
            var token: String? = null
            for (index in 0 until node.length()) if (token == null) token = findContinuation(node.opt(index))
            token
        }
        else -> null
    }

    private companion object {
        const val MAX_PLAYLIST_PAGES = 200
        const val MAX_SEARCH_RESULTS = 50
        val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    }
}


/** Process-scoped because the upstream generator owns a WebView and exposes no public close API. */
private object BluePoTokenRuntime {
    private val initializationLock = Any()
    @Volatile private var initialized = false
    private val generator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { PoTokenGenerator() }

    val tokenProvider: TokenProvider = object : TokenProvider {
        override val capabilities = TokenProviderCapabilities(
            providers = setOf(PoTokenProviderKind.WEB_BOTGUARD),
            usesWebView = true,
        )

        override suspend fun getPoToken(
            videoId: String,
            visitorData: String,
            cookie: String?,
        ): InnerTubePoTokenResult? = withContext(Dispatchers.IO) {
            if (visitorData.isBlank()) return@withContext null
            // AccountLoginActivity and the PO-token WebView share Android's CookieManager.
            val tokens = generator.getWebClientPoToken(videoId, visitorData) ?: return@withContext null
            InnerTubePoTokenResult(
                playerRequestToken = tokens.playerRequestPoToken,
                streamingDataToken = tokens.streamingDataPoToken,
                visitorData = visitorData,
            )
        }
    }

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(initializationLock) {
            if (initialized) return
            ZemerCipher.initialize(context.applicationContext)
            initialized = true
        }
    }
}
