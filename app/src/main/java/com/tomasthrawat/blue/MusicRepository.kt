package com.tomasthrawat.blue

import android.content.Context
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrBootstrap
import com.tomasthrawat.blue.playback.AndroidTokenProvider
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import android.util.Base64
import kotlin.math.abs

internal data class MusicTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val duration: String,
    val thumbnailUrl: String?,
    val localUri: String? = null,
)

internal data class MusicShelf(val title: String, val tracks: List<MusicTrack>)
internal data class HomeMusicPage(val shelves: List<MusicShelf>, val continuation: String?)
internal data class MusicSearchPage(val tracks: List<MusicTrack>, val continuation: String?)

internal data class ResolvedMusicStream(
    val url: String,
    val headers: Map<String, String>,
    val mimeType: String? = null,
    val sabrBootstrap: SabrBootstrap? = null,
    val sabrTokenSupplier: (suspend () -> ByteArray?)? = null,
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
    private val innerTube = InnerTube(httpClient = httpClient).apply {
        locale = BlueYouTubeLocale.current()
    }
    private val tokenProvider = AndroidTokenProvider(appContext)
    private val playerConfigStore = RemotePlayerConfigStore(
        httpClient = httpClient,
        repository = PlayerConfigRepository.disabled(),
    )
    private val cipherService = YouTubeCipherService(httpClient, playerConfigStore)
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

    internal fun restoreSession() {
        val session = MusicSessionStore.load(appContext)
        innerTube.replaceSession(
            cookie = session?.cookie,
            visitorData = session?.visitorData,
            dataSyncId = session?.dataSyncId?.takeIf(String::isNotBlank),
            authUser = session?.authUser ?: "0",
            // Keep ordinary Home/Search browse requests anonymous; authenticated library
            // requests opt in explicitly with setLogin = true.
            useLoginForBrowse = false,
            delegatedSessionId = session?.delegatedSessionId,
        )
    }

    internal fun hasSession(): Boolean = MusicSessionStore.load(appContext) != null

    internal fun disconnect() {
        MusicSessionStore.clear(appContext)
        restoreSession()
    }

    internal suspend fun loadHomeMusic(continuation: String? = null): HomeMusicPage = withContext(Dispatchers.IO) {
        val response = if (continuation.isNullOrBlank()) {
            innerTube.browse(client = YouTubeClient.WEB_REMIX, browseId = "FEmusic_home", setLogin = false)
        } else {
            innerTube.browse(client = YouTubeClient.WEB_REMIX, continuation = continuation, setLogin = false)
        }
        val payload = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw IOException("Home browse failed with HTTP ${response.status.value}: ${extractError(payload)}")
        }
        val root = JSONObject(payload)
        val shelves = ArrayList<MusicShelf>()
        collectShelves(root, shelves)
        if (shelves.isEmpty()) {
            val fallback = LinkedHashMap<String, MusicTrack>()
            collectTracks(root, fallback)
            if (fallback.isNotEmpty()) shelves += MusicShelf("For you", fallback.values.toList())
        }
        HomeMusicPage(shelves.filter { it.tracks.isNotEmpty() }, findPageContinuation(root))
    }

    internal suspend fun loadLikedMusic(): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!hasSession()) throw IOException("Connect your account first.")
        val songs = LinkedHashMap<String, MusicTrack>()
        val seenTokens = HashSet<String>()
        var response = innerTube.browse(
            client = YouTubeClient.WEB_REMIX,
            browseId = "FEmusic_liked_videos",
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
                val detail = runCatching {
                    val error = JSONObject(payload).optJSONObject("error")
                    error?.optString("message")?.takeIf(String::isNotBlank)
                }.getOrNull()
                val status = runCatching { JSONObject(payload).optJSONObject("error")?.optString("status") }.getOrNull()
                throw IOException(
                    buildString {
                        append("Liked music request failed: HTTP ${response.status.value}")
                        status?.takeIf(String::isNotBlank)?.let { append(" · ").append(it.take(80)) }
                        detail?.let { append(" · ").append(it.take(500)) }
                    },
                )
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

    internal suspend fun searchSongs(query: String, continuation: String? = null): MusicSearchPage = withContext(Dispatchers.IO) {
        if (continuation.isNullOrBlank() && query.isBlank()) {
            return@withContext MusicSearchPage(emptyList(), null)
        }
        val response = if (continuation.isNullOrBlank()) {
            innerTube.search(
                client = YouTubeClient.WEB_REMIX,
                query = query.trim(),
                setLogin = false,
            )
        } else {
            innerTube.search(
                client = YouTubeClient.WEB_REMIX,
                continuation = continuation,
                setLogin = false,
            )
        }
        val payload = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw IOException("Music search failed: HTTP ${response.status.value}: ${extractError(payload)}")
        }
        val root = JSONObject(payload)
        val songs = LinkedHashMap<String, MusicTrack>()
        collectSearchTracks(root, songs)
        MusicSearchPage(songs.values.toList(), findSearchContinuation(root))
    }

    /** Mirrors Metrolist's result-section parsing: top cards, music shelves, and item sections. */
    private fun collectSearchTracks(root: JSONObject, output: MutableMap<String, MusicTrack>) {
        val tabContents = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
        val sections = tabContents ?: findObject(root, "sectionListRenderer")?.optJSONArray("contents")
        if (sections != null) {
            for (index in 0 until sections.length()) {
                val section = sections.optJSONObject(index) ?: continue
                val cardShelf = section.optJSONObject("musicCardShelfRenderer")
                if (cardShelf != null) {
                    parseCardShelfTrack(cardShelf)?.let { output.putIfAbsent(it.videoId, it) }
                    cardShelf.optJSONArray("contents")?.let { collectTracks(it, output) }
                }
                section.optJSONObject("musicShelfRenderer")?.let { collectTracks(it, output) }
                section.optJSONObject("musicPlaylistShelfRenderer")?.let { collectTracks(it, output) }
                section.optJSONObject("musicCarouselShelfRenderer")?.let { collectTracks(it, output) }
                section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")?.let {
                    collectTracks(it, output)
                }
            }
        }
        // Continuation responses and renderer variants can use a different wrapper.
        if (output.isEmpty()) collectTracks(root, output)
        root.optJSONObject("continuationContents")
            ?.optJSONObject("musicShelfContinuation")
            ?.let { collectTracks(it, output) }
    }

    private fun parseCardShelfTrack(cardShelf: JSONObject): MusicTrack? {
        val titleObject = cardShelf.optJSONObject("title") ?: return null
        val title = runsText(titleObject).trim()
        if (title.isBlank()) return null
        val titleNavigation = titleObject.optJSONArray("runs")
            ?.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")
        val navigation = cardShelf.optJSONObject("onTap") ?: titleNavigation
        val videoId = findObject(navigation, "watchEndpoint")?.optString("videoId")
            ?.takeIf { VIDEO_ID.matches(it) }
            ?: findObject(cardShelf, "watchEndpoint")?.optString("videoId")?.takeIf { VIDEO_ID.matches(it) }
            ?: return null
        val subtitle = cardShelf.optJSONObject("subtitle")?.let(::runsText).orEmpty()
        val artist = subtitle.substringAfter('•', subtitle).substringBefore(" · ").trim()
            .ifBlank { "Unknown artist" }
        val duration = cardShelf.optJSONObject("lengthText")?.let(::runsText).orEmpty()
        return MusicTrack(videoId, title, artist, duration, findThumbnail(cardShelf))
    }

    private fun findSearchContinuation(root: JSONObject): String? {
        val contents = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
        if (contents != null) {
            for (index in contents.length() - 1 downTo 0) {
                val section = contents.optJSONObject(index) ?: continue
                val shelf = section.optJSONObject("musicShelfRenderer")
                    ?: section.optJSONObject("musicPlaylistShelfRenderer")
                    ?: section.optJSONObject("musicCarouselShelfRenderer")
                val token = shelf?.let(::findContinuation)
                if (!token.isNullOrBlank()) return token
            }
        }
        val continuationShelf = root.optJSONObject("continuationContents")
            ?.optJSONObject("musicShelfContinuation")
        return continuationShelf?.let(::findContinuation) ?: findContinuation(root)
    }

    internal suspend fun resolveAudio(videoId: String): ResolvedMusicStream {
        if (!VIDEO_ID.matches(videoId)) throw IOException("Invalid video ID.")
        // YouTube now routes many clients through SABR (server-driven adaptive streaming), which
        // this app's simple ExoPlayer + HTTP data source setup cannot consume: the extractor
        // signals it with a non-HTTP "sabr://<videoId>" placeholder instead of a real media URL.
        // Disabling SABR here keeps the extractor on clients that still hand back a direct,
        // playable HTTPS URL (progressive or the classic cipher-decoded adaptive audio stream).
        val hints = ContentHints(wantVideo = false).withStreamCapabilities(
            allowHls = true,
            allowSabr = false,
            allowProgressive = true,
        )
        val stream = streamExtractor.extract(
            videoId = videoId,
            hints = hints,
            audioQuality = AudioQuality.HIGH,
        ) ?: throw IOException("No playable audio stream was returned for this song.")
        if (!stream.audioUrl.startsWith("https://")) {
            throw IOException("YouTube only offered a non-playable stream for this song. Try again later.")
        }
        return ResolvedMusicStream(stream.audioUrl, stream.headers)
    }

    /** Resolve a download-capable audio resource, including YouTube's segmented SABR transport. */
    internal suspend fun resolveDownloadAudio(
        videoId: String,
        preferSabr: Boolean = false,
    ): ResolvedMusicStream {
        if (!VIDEO_ID.matches(videoId)) throw IOException("Invalid video ID.")
        val hints = ContentHints(wantVideo = false, sabrFirst = preferSabr).withStreamCapabilities(
            allowHls = false,
            allowSabr = true,
            allowBoundedRange = true,
            allowProgressive = true,
        )
        val stream = streamExtractor.extract(
            videoId = videoId,
            hints = hints,
            audioQuality = AudioQuality.HIGH,
        ) ?: throw IOException("No downloadable audio stream was returned for this song.")
        val bootstrap = stream.sabrBootstrap
        if (bootstrap == null && !stream.audioUrl.startsWith("https://")) {
            throw IOException("YouTube returned no supported audio transport for this song.")
        }
        val tokenSupplier: (suspend () -> ByteArray?)? =
            bootstrap?.takeIf { it.poToken == null }?.let { sabrBootstrap ->
                suspend {
                    val session = innerTube.sessionSnapshot()
                    val visitorData = sabrBootstrap.tokenVisitorData?.takeIf(String::isNotBlank)
                        ?: session.visitorData?.takeIf(String::isNotBlank)
                    if (visitorData.isNullOrBlank()) {
                        null
                    } else {
                        val result = tokenProvider.getPoToken(sabrBootstrap.videoId, visitorData, session.cookie)
                        if (result == null || result.visitorData != visitorData || result.streamingDataToken.isBlank()) {
                            null
                        } else {
                            val normalized = result.streamingDataToken.replace('-', '+').replace('_', '/')
                            val padded = normalized.padEnd(normalized.length + (4 - normalized.length % 4) % 4, '=')
                            runCatching { Base64.decode(padded, Base64.DEFAULT) }
                                .getOrNull()
                                ?.takeIf { it.isNotEmpty() && it.size <= 16 * 1024 }
                        }
                    }
                }
            }
        return ResolvedMusicStream(
            url = stream.audioUrl,
            headers = stream.headers,
            mimeType = stream.mimeType ?: bootstrap?.mimeType,
            sabrBootstrap = bootstrap,
            sabrTokenSupplier = tokenSupplier,
        )
    }

    /** Download all ordered SABR chunks; never treat the SABR placeholder URL as a normal HTTP file. */
    @OptIn(ExperimentalSabrApi::class)
    internal suspend fun downloadSabrAudio(
        stream: ResolvedMusicStream,
        destination: File,
        onProgress: (downloaded: Long, total: Long?, remainingMillis: Long?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val bootstrap = stream.sabrBootstrap ?: throw IOException("Missing SABR audio session.")
        val expectedBytes = bootstrap.contentLengthBytes
        if (expectedBytes != null && expectedBytes !in 1..MAX_SABR_DOWNLOAD_BYTES) {
            throw IOException("The audio stream reported an invalid file size.")
        }
        var written = 0L
        var lastEndMs = 0L
        destination.outputStream().buffered().use { output ->
            SabrAudioStream(
                httpClient = httpClient,
                bootstrap = bootstrap,
                maxRequestsWithoutProgress = 2,
                tokenSupplier = stream.sabrTokenSupplier,
            ).chunks().collect { chunk ->
                currentCoroutineContext().ensureActive()
                if (chunk.startRange != written) {
                    throw IOException("SABR audio arrived with a missing or out-of-order segment.")
                }
                val end = chunk.endRangeExclusive
                if (end > MAX_SABR_DOWNLOAD_BYTES || (expectedBytes != null && end > expectedBytes)) {
                    throw IOException("The audio stream exceeded its reported size.")
                }
                output.write(chunk.data)
                written = end
                val startMs = chunk.startMs
                val durationMs = chunk.durationMs
                if (startMs != null && durationMs != null && startMs >= 0L && durationMs >= 0L && startMs <= Long.MAX_VALUE - durationMs) {
                    lastEndMs = maxOf(lastEndMs, startMs + durationMs)
                }
                onProgress(written, expectedBytes, null)
            }
            output.flush()
        }
        currentCoroutineContext().ensureActive()
        if (written < 1024L || (expectedBytes != null && written != expectedBytes)) {
            throw IOException("SABR audio ended before the complete track was downloaded.")
        }
        val expectedDuration = bootstrap.durationMs
        if (expectedDuration > 0L && abs(lastEndMs - expectedDuration) > maxOf(2_000L, expectedDuration / 100L)) {
            throw IOException("SABR audio did not contain the complete track duration.")
        }
    }

    internal fun close() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            tokenProvider.close()
            innerTube.close()
            httpClient.close()
        }
    }

    private fun extractError(payload: String): String = runCatching {
        JSONObject(payload).optJSONObject("error")?.optString("message")?.takeIf(String::isNotBlank)
    }.getOrNull()?.take(350) ?: "YouTube rejected the request."

    private fun findPageContinuation(root: JSONObject): String? {
        val section = findObject(root, "sectionListRenderer") ?: return null
        val continuations = section.optJSONArray("continuations") ?: return null
        for (i in 0 until continuations.length()) {
            val item = continuations.optJSONObject(i) ?: continue
            val next = item.optJSONObject("nextContinuationData")?.optString("continuation")
                ?: item.optJSONObject("reloadContinuationData")?.optString("continuation")
            if (!next.isNullOrBlank()) return next
        }
        return null
    }

    private fun collectShelves(node: Any?, output: MutableList<MusicShelf>) {
        when (node) {
            is JSONObject -> {
                for (key in node.keys()) {
                    val child = node.opt(key)
                    if ((key == "musicCarouselShelfRenderer" || key == "musicShelfRenderer") && child is JSONObject) {
                        val title = child.optJSONObject("header")?.let { header ->
                            findObject(header, "title")?.let(::runsText)
                        } ?: child.optJSONObject("title")?.let(::runsText) ?: "Music"
                        val tracks = LinkedHashMap<String, MusicTrack>()
                        collectTracks(child, tracks)
                        if (tracks.isNotEmpty()) output += MusicShelf(title, tracks.values.toList())
                    } else collectShelves(child, output)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectShelves(node.opt(i), output)
        }
    }

    private fun collectTracks(node: Any?, output: MutableMap<String, MusicTrack>) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = node.opt(key)
                    if (child is JSONObject && (key == "musicResponsiveListItemRenderer" || key == "musicTwoRowItemRenderer")) {
                        parseTrack(child)?.let { output.putIfAbsent(it.videoId, it) }
                    } else if (child is JSONObject && key == "musicCardShelfRenderer") {
                        parseCardShelfTrack(child)?.let { output.putIfAbsent(it.videoId, it) }
                        child.optJSONArray("contents")?.let { collectTracks(it, output) }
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
            ?: item.optJSONObject("headline")?.let(::runsText)
            ?: return null
        if (title.isBlank()) return null
        val videoId = findObject(item, "watchEndpoint")?.optString("videoId")
            ?.takeIf(String::isNotBlank)
            ?: findObject(item, "playlistItemData")?.optString("videoId")?.takeIf(String::isNotBlank)
            ?: return null
        val subtitle = columns?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText)
            ?: item.optJSONObject("subtitle")?.let(::runsText).orEmpty()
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
                val candidates = (0 until array.length()).mapNotNull { index ->
                    val thumbnail = array.optJSONObject(index) ?: return@mapNotNull null
                    val url = thumbnail.optString("url").takeIf { it.startsWith("https://") }
                        ?: return@mapNotNull null
                    val width = thumbnail.optInt("width").coerceAtLeast(0).toLong()
                    val height = thumbnail.optInt("height").coerceAtLeast(0).toLong()
                    Triple(index, url, width * height)
                }
                // YouTube Music can return thumbnail sizes in different orders; prefer the largest image.
                candidates.maxWithOrNull(compareBy<Triple<Int, String, Long>> { it.third }.thenBy { it.first })?.second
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
        const val MAX_SABR_DOWNLOAD_BYTES = 512L * 1024L * 1024L
        const val MAX_PLAYLIST_PAGES = 200
        const val MAX_HOME_RESULTS = 60
        val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    }
}
