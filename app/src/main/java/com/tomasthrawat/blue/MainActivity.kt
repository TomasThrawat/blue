package com.tomasthrawat.blue

import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.provider.OpenableColumns
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF030B1D)
private val Panel = Color(0xFF081A3B)
private val Purple = Color(0xFF168BFF)
private val Muted = Color(0xFF9BB2D8)
private val BlueGlow = Color(0xFF00B7FF)
private const val YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"

private data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val tint: Color,
    val duration: String,
    val videoId: String? = null,
    val localUri: Uri? = null
)

private val demoTracks = listOf(
    Track("1","Midnight City","M83","Hurry Up, We're Dreaming",Color(0xFF6652B8),"4:03"),
    Track("2","After Dark","Mr.Kitty","Time",Color(0xFF315C8B),"4:17"),
    Track("3","Space Song","Beach House","Depression Cherry",Color(0xFF526A9F),"5:20"),
    Track("4","Sunset Lover","Petit Biscuit","Presence",Color(0xFFBD8152),"3:57"),
    Track("5","The Less I Know The Better","Tame Impala","Currents",Color(0xFFB76C72),"3:36")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BlueApp() }
    }
}

@Composable
private fun BlueApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var tabHistory by remember { mutableStateOf(listOf(0)) }
    var current by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var likedIds by remember { mutableStateOf(setOf("1","3","5")) }
    var remoteLikes by remember { mutableStateOf<List<Track>?>(null) }
    var youtubeAccessToken by remember { mutableStateOf<String?>(null) }
    var accountStatus by remember { mutableStateOf("Not connected") }
    var loading by remember { mutableStateOf(false) }
    var selectedSearchTrack by remember { mutableStateOf<Track?>(null) }
    var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var showBatchDownload by remember { mutableStateOf(false) }
    var showOfflineDownloads by remember { mutableStateOf(false) }
    var offlineEntries by remember { mutableStateOf<List<OfflineDownloadsRepository.Entry>>(emptyList()) }
    var downloadUrls by remember { mutableStateOf("") }
    var mediaController by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        var disposed = false
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val controllerFuture = MediaController.Builder(context, token).buildAsync()
        controllerFuture.addListener({
            if (!disposed) runCatching { mediaController = controllerFuture.get() }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            MediaController.releaseFuture(controllerFuture)
            mediaController = null
        }
    }
    DisposableEffect(mediaController) {
        val controller = mediaController
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }
    val playLocalTrack: (Track) -> Unit = { track ->
        val uri = track.localUri
        val controller = mediaController
        if (uri != null && controller != null) {
            val item = MediaItem.Builder().setUri(uri).setMediaMetadata(
                MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build()
            ).build()
            controller.setMediaItem(item)
            controller.prepare()
            controller.play()
            playing = true
        }
    }
    val togglePlayback: () -> Unit = {
        mediaController?.let { controller ->
            if (controller.isPlaying) {
                controller.pause()
                playing = false
            } else {
                controller.play()
                playing = true
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val imported = uris.mapNotNull { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Audio file"
                Track("local:$uri", name.substringBeforeLast('.'), "Local audio", "On this device", Color(0xFF315C8B), "—", localUri = uri)
            } catch (_: Exception) { null }
        }
        localTracks = (localTracks + imported).distinctBy { it.id }
    }

    val loadLikes: (String) -> Unit = { accessToken ->
        youtubeAccessToken = accessToken
        loading = true
        accountStatus = "Loading YouTube likes…"
        scope.launch {
            try {
                val videos = withContext(Dispatchers.IO) {
                    YouTubeLikesRepository.fetchLikedVideos(accessToken)
                }
                remoteLikes = videos.map { video ->
                    Track(
                        id = "yt:${video.videoId}",
                        title = video.title,
                        artist = video.channelTitle,
                        album = "YouTube liked video",
                        tint = Color(0xFF55458B),
                        duration = "—",
                        videoId = video.videoId
                    )
                }
                current = 0
                accountStatus = "Connected · ${videos.size} liked videos"
            } catch (error: Exception) {
                accountStatus = "Could not load likes: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    val authLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            try {
                val authorization = Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(result.data!!)
                val token = authorization.accessToken
                if (!token.isNullOrBlank()) loadLikes(token)
                else accountStatus = "Google did not return an access token."
            } catch (error: Exception) {
                accountStatus = "Authorization failed: ${error.message ?: "unknown error"}"
            }
        } else {
            accountStatus = "Google account authorization was cancelled."
        }
    }

    val connectYouTube: () -> Unit = {
        accountStatus = "Waiting for Google authorization…"
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(YOUTUBE_READONLY)))
            .build()
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { authorization ->
                if (authorization.hasResolution()) {
                    val pendingIntent = authorization.pendingIntent
                    if (pendingIntent != null) {
                        authLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    } else {
                        accountStatus = "Google authorization needs another attempt."
                    }
                } else {
                    val token = authorization.accessToken
                    if (!token.isNullOrBlank()) loadLikes(token)
                    else accountStatus = "Google did not return an access token."
                }
            }
            .addOnFailureListener { error ->
                accountStatus = "Google authorization failed: ${error.message ?: "unknown error"}"
            }
    }

    val catalogue = (remoteLikes ?: demoTracks) + localTracks
    val safeCurrent = current.coerceIn(0, catalogue.lastIndex.coerceAtLeast(0))
    val song = selectedSearchTrack ?: (catalogue.getOrNull(safeCurrent) ?: demoTracks.first())
    val likedTracks = remoteLikes ?: demoTracks.filter { it.id in likedIds }
    val selectCatalogueTrack: (Int) -> Unit = { index ->
        val track = catalogue.getOrNull(index)
        if (track != null) {
            current = index
            selectedSearchTrack = null
            if (track.localUri != null) playLocalTrack(track) else {
                mediaController?.pause()
                playing = false
            }
        }
    }

    val appColors = darkColorScheme(primary = Purple, onPrimary = Color(0xFF001A35), secondary = BlueGlow, background = Bg, onBackground = Color.White, surface = Panel, onSurface = Color.White, surfaceVariant = Color(0xFF0B2048), onSurfaceVariant = Muted)
    MaterialTheme(colorScheme = appColors) {
        BackHandler {
            when {
                expanded -> { expanded = false; selectedSearchTrack = null }
                showOfflineDownloads -> showOfflineDownloads = false
                tabHistory.size > 1 -> {
                    tabHistory = tabHistory.dropLast(1)
                    tab = tabHistory.last()
                }
                else -> Unit // Keep the root screen open; a back gesture must not exit the app.
            }
        }
        if (showOfflineDownloads) {
            OfflineDownloadsScreen(
                entries = offlineEntries,
                onBack = { showOfflineDownloads = false },
                onRefresh = { offlineEntries = withContext(Dispatchers.IO) { OfflineDownloadsRepository.list(context) } },
                onCancel = { id -> scope.launch(Dispatchers.IO) { OfflineDownloadsRepository.cancel(context, id); val refreshed = OfflineDownloadsRepository.list(context); withContext(Dispatchers.Main) { offlineEntries = refreshed } } },
                onOpen = { entry ->
                    val uri = entry.localUri
                    if (uri != null) {
                        val track = Track("offline:${entry.id}", entry.title.substringBeforeLast('.'), "Offline download", "On this device", Color(0xFF315C8B), "—", localUri = uri)
                        localTracks = (localTracks.filterNot { it.id == track.id } + track)
                        selectedSearchTrack = track
                        current = (remoteLikes ?: demoTracks).size + localTracks.indexOf(track)
                        showOfflineDownloads = false
                        expanded = true
                        playLocalTrack(track)
                    }
                }
            )
        } else if (expanded) {
            PlayerScreen(
                song = song,
                playing = playing,
                isLiked = song.videoId != null || song.id in likedIds,
                close = { expanded = false; selectedSearchTrack = null },
                toggle = { if (song.localUri != null) togglePlayback() },
                like = { if (song.videoId == null) likedIds = if (song.id in likedIds) likedIds - song.id else likedIds + song.id },
                previous = { selectCatalogueTrack((safeCurrent - 1 + catalogue.size) % catalogue.size) },
                next = { selectCatalogueTrack((safeCurrent + 1) % catalogue.size) },
                openYouTubeMusic = {
                    song.videoId?.let { id ->
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/watch?v=" + id))
                        context.startActivity(intent)
                    }
                }
            )
        } else {
            Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
                Column {
                    if (catalogue.isNotEmpty()) {
                        MiniPlayer(song, playing, { expanded = true }, togglePlayback, {
                            selectCatalogueTrack((safeCurrent + 1) % catalogue.size)
                        })
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF061735)).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                        val icons = listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LibraryMusic)
                        val names = listOf("Home", "Search", "Library")
                        icons.forEachIndexed { index, icon ->
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable {
                                if (tab != index) { tab = index; tabHistory = tabHistory + index }
                            }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(icon, contentDescription = names[index], tint = if (tab == index) BlueGlow else Muted, modifier = Modifier.size(25.dp))
                                if (tab == index) Spacer(Modifier.padding(top = 5.dp).width(24.dp).height(3.dp).clip(RoundedCornerShape(3.dp)).background(BlueGlow))
                            }
                        }
                    }
                }
            }) { padding ->
                when (tab) {
                    0 -> HomeScreen(
                        modifier = Modifier.padding(padding),
                        catalogue = catalogue,
                        accountStatus = accountStatus,
                        loading = loading,
                        onConnect = connectYouTube,
                        onPlay = { index ->
                            current = index; selectedSearchTrack = null; expanded = true
                            val track = catalogue.getOrNull(index)
                            if (track?.localUri != null) playLocalTrack(track) else playing = false
                        },
                        onLibrary = { if (tab != 2) { tab = 2; tabHistory = tabHistory + 2 } },
                        onImportAudio = { audioPicker.launch(arrayOf("audio/*")) },
                        onBatchDownload = { showBatchDownload = true },
                        onOpenOffline = { scope.launch { offlineEntries = withContext(Dispatchers.IO) { OfflineDownloadsRepository.list(context) }; showOfflineDownloads = true } }
                    )
                    1 -> SearchScreen(
                        modifier = Modifier.padding(padding),
                        onPlayVideo = { result ->
                            val track = Track(
                                id = "ytmusic:${result.videoId}",
                                title = result.title,
                                artist = result.subtitle,
                                album = result.kind,
                                tint = Color(0xFF55458B),
                                duration = result.duration ?: "—",
                                videoId = result.videoId
                            )
                            selectedSearchTrack = track
                            playing = true
                            expanded = true
                        },
                        onOpenCatalogItem = { result ->
                            val target = if (result.browseId.isNullOrBlank()) "https://music.youtube.com" else "https://music.youtube.com/browse/${result.browseId}"
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                        },
                    )
                    else -> LibraryScreen(
                        Modifier.padding(padding),
                        likedTracks,
                        onPlay = { track ->
                            current = catalogue.indexOf(track).coerceAtLeast(0); selectedSearchTrack = track; expanded = true
                            if (track.localUri != null) playLocalTrack(track) else playing = false
                        },
                        onLike = { id -> likedIds = if (id in likedIds) likedIds - id else likedIds + id },
                        onPlayAll = { if (catalogue.isNotEmpty()) { current = 0; playing = false; expanded = true } },
                        onOpenLikedSongs = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/playlist?list=LM")))
                        }
                    )
                }
            }
        }
        if (showBatchDownload) {
            AlertDialog(
                onDismissRequest = { showBatchDownload = false },
                title = { Text("Batch download authorized audio") },
                text = {
                    Column {
                        Text("Direct HTTPS links to audio you own or are licensed to download, one per line.", color = Muted)
                        OutlinedTextField(value = downloadUrls, onValueChange = { downloadUrls = it }, modifier = Modifier.fillMaxWidth(), minLines = 4, placeholder = { Text("https://example.com/track.mp3") })
                    }
                },
                confirmButton = { TextButton(onClick = {
                    OfflineDownloadsRepository.enqueue(context, downloadUrls.lines())
                    downloadUrls = ""; showBatchDownload = false
                }) { Text("Download all") } },
                dismissButton = { TextButton(onClick = { showBatchDownload = false }) { Text("Cancel") } }
            )
        }
    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier,
    catalogue: List<Track>,
    accountStatus: String,
    loading: Boolean,
    onConnect: () -> Unit,
    onPlay: (Int) -> Unit,
    onLibrary: () -> Unit,
    onImportAudio: () -> Unit,
    onBatchDownload: () -> Unit,
    onOpenOffline: () -> Unit
) {
    LazyColumn(modifier.fillMaxSize().background(Bg).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF00C7FF), Color(0xFF0755E8)))), contentAlignment = Alignment.Center) {
                    Text("B", color = Color(0xFF00112E), fontSize = 31.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("MINIMAL BLUE", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text("Your music. Your way.", color = Muted, fontSize = 11.sp)
                }
                Icon(Icons.Default.Cast, contentDescription = "Cast", tint = Color.White, modifier = Modifier.padding(8.dp).size(22.dp))
                Icon(Icons.Default.AccountCircle, contentDescription = "Account", tint = BlueGlow, modifier = Modifier.padding(8.dp).size(25.dp))
            }
        }
        item {
            Box(Modifier.fillMaxWidth().height(188.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(Color(0xFF007BFF), Color(0xFF063A9A), Color(0xFF06122F)))).padding(22.dp)) {
                Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.62f)) {
                    Text("Minimal Blue", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Text("Your Music • Your Way", color = Color(0xFFB9D5FF), fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    Text("${catalogue.size} tracks in your collection", color = Color.White.copy(alpha = .8f), fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onConnect, enabled = !loading, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF13B8FF), contentColor = Color(0xFF00152F))) {
                        if (loading) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Link, null)
                        Spacer(Modifier.width(6.dp)); Text(if (loading) "Connecting…" else "Connect YouTube Music", fontSize = 11.sp)
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(bottom = 2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        OutlinedButton(onClick = onImportAudio, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Icon(Icons.Default.FolderOpen, null); Text("Import audio", fontSize = 10.sp) }
                        OutlinedButton(onClick = onBatchDownload, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Icon(Icons.Default.Download, null); Text("Batch download", fontSize = 10.sp) }
                        OutlinedButton(onClick = onOpenOffline, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Icon(Icons.Default.OfflinePin, null); Text("Offline", fontSize = 10.sp) }
                    }
                }
                Icon(Icons.Default.Headphones, null, tint = Color(0xFF49C9FF), modifier = Modifier.align(Alignment.CenterEnd).size(104.dp))
            }
        }
        item {
            Text("YouTube account · $accountStatus", color = Muted, fontSize = 11.sp)
            Text("Liked videos may include non-music videos.", color = Muted.copy(alpha = .7f), fontSize = 10.sp)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Recently played", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Pick up where you left off", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = onLibrary) { Text("See all  ›", color = BlueGlow) }
            }
        }
        items(catalogue.take(12)) { track -> TrackRow(track, { onPlay(catalogue.indexOf(track)) }) }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SearchScreen(
    modifier: Modifier,
    onPlayVideo: (YouTubeMusicSearchResult) -> Unit,
    onOpenCatalogItem: (YouTubeMusicSearchResult) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YouTubeMusicSearchResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("All") }
    val scope = rememberCoroutineScope()
    val filters = listOf("All", "Songs", "Artists", "Albums", "Playlists")
    val performSearch: () -> Unit = {
        if (query.isNotBlank() && !loading) scope.launch {
            loading = true
            searched = true
            error = null
            results = emptyList()
            try {
                results = withContext(Dispatchers.IO) { YouTubeMusicSearchRepository.search(query.trim()) }
            } catch (e: Exception) {
                error = e.message ?: "YouTube Music search failed."
                results = emptyList()
            } finally {
                loading = false
            }
        }
    }
    val visibleResults = remember(results, filter) {
        if (filter == "All") results else results.filter { it.kind.equals(filter.removeSuffix("s"), true) }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Search", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Find songs, artists, albums and playlists", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF0A2048)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 14.sp),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Songs, artists, albums or playlists", color = Muted, fontSize = 14.sp)
                    inner()
                }
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = ""; results = emptyList(); searched = false; error = null }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, null, tint = Muted)
                }
            }
            IconButton(onClick = performSearch, enabled = query.isNotBlank() && !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            filters.forEach { item ->
                FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item) })
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            error != null -> Text(error!!, color = Color(0xFFFFA6A6), fontSize = 12.sp)
            searched && !loading && visibleResults.isEmpty() -> Text("No results for this category. Try another filter or search term.", color = Muted)
            !searched -> Text("Search songs, artists, albums and playlists.", color = Muted, fontSize = 12.sp)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(visibleResults.distinctBy { it.videoId ?: it.browseId ?: it.id }, key = { "${it.kind}:${it.videoId ?: it.browseId ?: it.id}" }) { result ->
                val track = Track(
                    id = result.id, title = result.title, artist = result.subtitle,
                    album = result.kind, tint = Color(0xFF55458B), duration = result.duration ?: "—",
                    videoId = result.videoId
                )
                Row(Modifier.fillMaxWidth().clickable {
                    if (result.videoId != null) onPlayVideo(result) else onOpenCatalogItem(result)
                }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(track, Modifier.size(54.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        Text(result.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${result.kind} · ${result.subtitle}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(if (result.videoId != null) Icons.Default.PlayArrow else Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun OfflineDownloadsScreen(
    entries: List<OfflineDownloadsRepository.Entry>,
    onBack: () -> Unit,
    onRefresh: suspend () -> Unit,
    onCancel: (Long) -> Unit,
    onOpen: (OfflineDownloadsRepository.Entry) -> Unit
) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Offline library", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Authorized audio saved on this device", color = Muted, fontSize = 11.sp)
            }
            IconButton(onClick = { scope.launch { onRefresh() } }) { Icon(Icons.Default.Refresh, "Refresh", tint = BlueGlow) }
        }
        if (entries.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.OfflinePin, null, tint = BlueGlow, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("No offline downloads yet", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Use Batch download for direct HTTPS audio files you are allowed to save.", color = Muted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries, key = { it.id }) { entry ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (entry.status == "Downloaded") Icons.Default.AudioFile else Icons.Default.Downloading, null, tint = BlueGlow, modifier = Modifier.size(28.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(entry.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (entry.totalBytes > 0) "${entry.status} · ${entry.progress}%" else entry.status, color = Muted, fontSize = 11.sp)
                            if (entry.status == "Downloading" || entry.status == "Paused") LinearProgressIndicator(progress = { entry.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
                        }
                        if (entry.localUri != null) IconButton(onClick = { onOpen(entry) }) { Icon(Icons.Default.PlayArrow, "Play offline", tint = BlueGlow) }
                        else IconButton(onClick = { onCancel(entry.id) }) { Icon(Icons.Default.Close, "Remove download", tint = Muted) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    modifier: Modifier,
    likedTracks: List<Track>,
    onPlay: (Track) -> Unit,
    onLike: (String) -> Unit,
    onPlayAll: () -> Unit,
    onOpenLikedSongs: () -> Unit
) {
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Your library", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Your liked collection", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF087DFF), Color(0xFF062B70), Color(0xFF061735))))
            .clickable { onPlayAll() }.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Liked videos", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("${likedTracks.size} items", color = Color(0xFFD8D0F2), fontSize = 12.sp)
            }
            Icon(Icons.Default.PlayArrow, null, tint = Color.White)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onOpenLikedSongs,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            Icon(Icons.Default.OpenInNew, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Open liked songs in YouTube Music")
        }
        Spacer(Modifier.height(16.dp))
        if (likedTracks.isEmpty()) Text("No liked items loaded.", color = Muted)
        else LazyColumn { items(likedTracks) { track ->
            TrackRow(
                track,
                { onPlay(track) },
                liked = true,
                onLike = if (track.videoId == null) ({ onLike(track.id) }) else null
            )
        } }
    }
}

@Composable
private fun PlayerScreen(
    song: Track,
    playing: Boolean,
    isLiked: Boolean,
    close: () -> Unit,
    toggle: () -> Unit,
    like: () -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
    openYouTubeMusic: () -> Unit
) {
    var progress by remember(song.id) { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF082B68), Bg, Bg))).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.KeyboardArrowDown, "Close", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("NOW PLAYING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.MoreHoriz, null, tint = Color.White)
        }
        Spacer(Modifier.height(12.dp))
        if (song.videoId != null) {
            YouTubeEmbeddedPlayer(song.videoId, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        } else {
            Art(song, Modifier.fillMaxWidth().aspectRatio(1f), large = true)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Muted, fontSize = 14.sp)
            }
            IconButton(onClick = like, enabled = song.videoId == null) {
                Icon(if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (isLiked) MaterialTheme.colorScheme.primary else Muted)
            }
        }
        if (song.videoId == null) {
            Slider(progress, { progress = it }, colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary, inactiveTrackColor = Color(0xFF49445D)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("—:—", color = Muted, fontSize = 11.sp); Text(song.duration, color = Muted, fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = previous) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp)) }
                FilledIconButton(onClick = toggle, modifier = Modifier.size(68.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary)) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp)) }
            }
            Text(if (song.localUri != null) "Playing local audio with Media3" else "Demo item · import audio to play", color = Muted, fontSize = 10.sp)
        } else {
            Text("Playback is provided by the official embedded YouTube player.", color = Muted, fontSize = 10.sp)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = openYouTubeMusic) {
                Icon(Icons.Default.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open in YouTube Music")
            }
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun YouTubeEmbeddedPlayer(videoId: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.clip(RoundedCornerShape(18.dp)),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = WebChromeClient()
                loadUrl("https://www.youtube.com/embed/$videoId?playsinline=1&autoplay=1&controls=1")
            }
        },
        update = { view ->
            if (view.tag != videoId) {
                view.tag = videoId
                view.loadUrl("https://www.youtube.com/embed/$videoId?playsinline=1&autoplay=1&controls=1")
            }
        }
    )
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit, liked: Boolean = false, onLike: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(track, Modifier.size(54.dp))
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        if (onLike != null) IconButton(onClick = onLike) {
            Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (liked) MaterialTheme.colorScheme.primary else Muted)
        } else IconButton(onClick = onClick) { Icon(Icons.Default.MoreHoriz, "More", tint = Muted) }
    }
}

@Composable
private fun Art(track: Track, modifier: Modifier = Modifier, large: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(if (large) 30.dp else 13.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF087DFF), Color(0xFF06316F), Panel))), contentAlignment = Alignment.Center) {
        Text("♪", color = Color.White, fontSize = if (large) 112.sp else 27.sp)
    }
}

@Composable
private fun MiniPlayer(track: Track, playing: Boolean, open: () -> Unit, toggle: () -> Unit, next: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0A2048)).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Art(track, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                Text(track.artist, color = Muted, fontSize = 11.sp)
            }
        }
        IconButton(onClick = toggle, enabled = track.videoId == null) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White)
        }
        IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
    }
}
