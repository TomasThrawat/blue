@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.tomasthrawat.blue

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest

private val Bg = Color.Black
private val Panel = Color.Black
private val Muted = Color(0xFFB8B8B8)

private data class DownloadBatchProgress(
    val completed: Int,
    val total: Int,
    val downloaded: Int,
    val failed: Int,
    val currentTrack: String? = null,
    val currentTrackNumber: Int = 0,
    val currentTrackBytes: Long = 0L,
    val currentTrackTotalBytes: Long? = null,
    val remainingMillis: Long? = null,
    val status: String = "",
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashDiagnostics.initialize(applicationContext)
        request60HzWindowMode()
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent { BlueApp() }
    }

    private fun request60HzWindowMode() {
        val supports60Hz = windowManager.defaultDisplay.supportedModes.any {
            kotlin.math.abs(it.refreshRate - 60f) < 0.5f
        }
        if (supports60Hz) {
            window.attributes = window.attributes.apply { preferredRefreshRate = 60f }
        }
    }
}

@Composable
private fun BlueApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { MusicRepository(context.applicationContext) }
    val playerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    var tabHistory by remember { mutableStateOf(listOf(0)) }
    var likedTracks by remember { mutableStateOf(LocalMusicStore.load(context, LocalMusicStore.LIKES_KEY)) }
    var downloadedTracks by remember { mutableStateOf(LocalMusicStore.load(context, LocalMusicStore.DOWNLOADS_KEY)) }
    var homeShelves by remember { mutableStateOf<List<MusicShelf>>(emptyList()) }
    var homeContinuation by remember { mutableStateOf<String?>(null) }
    var homeLoading by remember { mutableStateOf(false) }
    var homeRefreshing by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var accountConnected by remember { mutableStateOf(false) }
    var accountStatus by remember { mutableStateOf("Not connected") }
    var libraryLoading by remember { mutableStateOf(false) }
    var librarySection by remember { mutableIntStateOf(0) }
    var currentQueue by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var expandedPlayer by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var playerLoading by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var playerPositionMs by remember { mutableStateOf(0L) }
    var playerDurationMs by remember { mutableStateOf(0L) }
    var playerSeekable by remember { mutableStateOf(false) }
    var downloadingTrackId by remember { mutableStateOf<String?>(null) }
    var likesDownloadProgress by remember { mutableStateOf<DownloadBatchProgress?>(null) }
    var pendingNotificationAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentTrack = currentQueue.getOrNull(currentIndex)
    val downloadedIds = remember(downloadedTracks) {
        downloadedTracks.filter { !it.localUri.isNullOrBlank() }.mapTo(linkedSetOf()) { it.videoId }
    }
    val pendingLikedTracks = remember(likedTracks, downloadedIds) {
        likedTracks.filterNot { it.videoId in downloadedIds }
    }
    val hasCurrentTrack by rememberUpdatedState(currentTrack != null)

    fun toggleLike(track: MusicTrack) {
        likedTracks = LocalMusicStore.toggleLike(context, track)
    }

    fun loadHomeMusic(refresh: Boolean = false) {
        if (homeLoading) return
        if (!refresh && homeContinuation.isNullOrBlank() && homeShelves.isNotEmpty()) return
        homeLoading = true
        if (refresh) {
            homeRefreshing = true
            homeContinuation = null
            homeError = null
        }
        scope.launch {
            try {
                val page = repository.loadHomeMusic(if (refresh) null else homeContinuation)
                homeShelves = if (refresh || homeShelves.isEmpty()) page.shelves else {
                    (homeShelves + page.shelves).groupBy { it.title }.map { (title, shelves) ->
                        MusicShelf(title, shelves.flatMap { it.tracks }.distinctBy { it.videoId })
                    }
                }
                homeContinuation = page.continuation
                if (homeShelves.isEmpty()) homeError = "No music shelves were returned. Pull down to try again."
            } catch (error: Exception) {
                homeError = error.message ?: "Couldn't load music right now."
            } finally {
                homeLoading = false
                homeRefreshing = false
            }
        }
    }

    fun loadLikedMusic() {
        if (!repository.hasSession()) {
            accountConnected = false
            accountStatus = "Connect your account to sync Liked Music."
            return
        }
        libraryLoading = true
        accountStatus = "Syncing your Liked Music…"
        scope.launch {
            try {
                val remote = repository.loadLikedMusic()
                // Keep app-local favorites while refreshing the account collection.
                val merged = (likedTracks + remote).distinctBy { it.videoId }
                likedTracks = merged
                LocalMusicStore.save(context, LocalMusicStore.LIKES_KEY, merged)
                accountConnected = true
                accountStatus = if (remote.isEmpty()) "Connected · no liked songs returned" else "Synced ${remote.size} account songs"
            } catch (error: Exception) {
                accountStatus = error.message ?: "Couldn't sync your library."
                accountConnected = repository.hasSession()
            } finally {
                libraryLoading = false
            }
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            repository.restoreSession()
            accountConnected = repository.hasSession()
            loadLikedMusic()
        } else accountStatus = "Sign-in was cancelled."
    }

    val notificationsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val action = pendingNotificationAction
        pendingNotificationAction = null
        action?.invoke()
    }

    fun runWithNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotificationAction = action
            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val imported = uris.mapNotNull { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio file"
            MusicTrack(uri.toString(), name.substringBeforeLast('.', name), "On this device", "", null, uri.toString())
        }
        if (imported.isNotEmpty()) downloadedTracks = LocalMusicStore.addLocalAudio(context, imported)
    }

    fun downloadTrack(track: MusicTrack) {
        if (track.videoId in downloadedIds || !track.localUri.isNullOrBlank()) {
            Toast.makeText(context, "Already downloaded.", Toast.LENGTH_SHORT).show()
            return
        }
        if (downloadingTrackId != null || likesDownloadProgress != null) return
        runWithNotificationPermission {
            downloadingTrackId = track.videoId
            DownloadNotificationController.start(context, 1)
            scope.launch {
                val result = try {
                    TrackDownloader.downloadTrack(context, repository, track) { progress ->
                        DownloadNotificationController.update(context, progress)
                    }
                } finally {
                    DownloadNotificationController.finish(context)
                    downloadingTrackId = null
                }
                Toast.makeText(
                    context,
                    result.fold(
                        { savedUri ->
                            downloadedTracks = LocalMusicStore.addLocalAudio(
                                context,
                                listOf(track.copy(localUri = savedUri)),
                            )
                            currentQueue = currentQueue.map { queued ->
                                if (queued.videoId == track.videoId) queued.copy(localUri = savedUri) else queued
                            }
                            "Saved \"${track.title}\""
                        },
                        { it.message ?: "Download failed." },
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun downloadAllLikes() {
        val tracksToDownload = pendingLikedTracks
        if (tracksToDownload.isEmpty()) {
            Toast.makeText(context, "All liked songs are already downloaded.", Toast.LENGTH_SHORT).show()
            return
        }
        if (likesDownloadProgress != null || downloadingTrackId != null) return
        runWithNotificationPermission {
            scope.launch {
                likesDownloadProgress = DownloadBatchProgress(0, tracksToDownload.size, 0, 0)
                DownloadNotificationController.start(context, tracksToDownload.size)
                val (success, failed) = try {
                    TrackDownloader.downloadAll(context, repository, tracksToDownload) { progress ->
                        DownloadNotificationController.update(context, progress)
                        scope.launch {
                            if (progress.status == "Completed" && !progress.savedUri.isNullOrBlank()) {
                                downloadedTracks = LocalMusicStore.addLocalAudio(
                                    context,
                                    listOf(progress.track.copy(localUri = progress.savedUri)),
                                )
                                currentQueue = currentQueue.map { queued ->
                                    if (queued.videoId == progress.track.videoId) queued.copy(localUri = progress.savedUri) else queued
                                }
                            }
                            likesDownloadProgress = DownloadBatchProgress(
                                completed = progress.completedTracks + progress.failedTracks,
                                total = progress.totalTracks,
                                downloaded = progress.completedTracks,
                                failed = progress.failedTracks,
                                currentTrack = progress.track.title,
                                currentTrackNumber = progress.trackNumber,
                                currentTrackBytes = progress.downloadedBytes,
                                currentTrackTotalBytes = progress.totalBytes,
                                remainingMillis = progress.remainingMillis,
                                status = progress.status,
                            )
                        }
                    }
                } finally {
                    DownloadNotificationController.finish(context)
                }
                likesDownloadProgress = null
                Toast.makeText(
                    context,
                    "Downloaded $success song${if (success == 1) "" else "s"}" + if (failed > 0) " · $failed failed" else "",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun playQueue(tracks: List<MusicTrack>, selected: MusicTrack) {
        if (tracks.isEmpty()) return
        val localById = downloadedTracks.associateBy { it.videoId }
        val playableQueue = tracks.map { track ->
            val local = localById[track.videoId]?.localUri?.takeIf(String::isNotBlank)
            if (local != null) track.copy(localUri = local) else track
        }
        currentQueue = playableQueue
        currentIndex = playableQueue.indexOfFirst { it.videoId == selected.videoId }.coerceAtLeast(0)
        playerError = null
        expandedPlayer = true
    }

    fun nextTrack() { if (currentQueue.size > 1) currentIndex = (currentIndex + 1) % currentQueue.size }
    fun previousTrack() { if (currentQueue.size > 1) currentIndex = (currentIndex - 1 + currentQueue.size) % currentQueue.size }
    SideEffect { PlayerController.setQueueNavigation(::previousTrack, ::nextTrack) }
    fun togglePlayback() {
        if (currentTrack != null && !playerLoading && playerError == null) {
            PlayerController.setPlaying(!PlayerController.isPlaying())
            playing = PlayerController.isPlaying()
        }
    }

    LaunchedEffect(Unit) {
        TrackDownloader.migrateLegacyDownloadLocation(context.applicationContext)
        repository.restoreSession()
        accountConnected = repository.hasSession()
        loadHomeMusic(refresh = true)
        if (accountConnected) loadLikedMusic()
    }

    LaunchedEffect(currentTrack?.videoId) {
        val track = currentTrack
        playerPositionMs = 0L
        playerDurationMs = 0L
        playerSeekable = false
        playerError = null
        if (track == null) {
            PlayerController.stop()
            playing = false
            return@LaunchedEffect
        }
        playerLoading = true
        playing = false
        try {
            if (!track.localUri.isNullOrBlank()) {
                PlayerController.playLocal(context.applicationContext, Uri.parse(track.localUri), track.title, track.artist, track.thumbnailUrl)
            } else {
                val stream = repository.resolveAudio(track.videoId)
                PlayerController.playStream(context.applicationContext, stream.url, stream.headers, track.title, track.artist, track.thumbnailUrl)
            }
            playing = true
        } catch (error: Exception) {
            CrashDiagnostics.recordPlaybackFailure(error)
            playerError = error.message ?: "Couldn't play this song."
            playing = false
        } finally { playerLoading = false }
    }

    LaunchedEffect(Unit) {
        while (true) {
            // Read the latest track flag; a Unit-keyed effect must not capture the initial null track.
            if (hasCurrentTrack) {
                playerPositionMs = PlayerController.positionMs()
                playerDurationMs = PlayerController.durationMs()
                playerSeekable = PlayerController.isSeekable()
                playing = PlayerController.isPlaying()
            }
            delay(100L)
        }
    }

    DisposableEffect(repository) {
        onDispose {
            PlayerController.clearQueueNavigation()
            repository.close()
        }
    }

    val baseColors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        darkColorScheme(
            primary = Color(0xFFD0BCFF),
            onPrimary = Color(0xFF381E72),
            secondary = Color(0xFFCCC2DC),
            onSecondary = Color(0xFF332D41),
            tertiary = Color(0xFFEFB8C8),
        )
    }
    val colors = baseColors.copy(
        background = Bg,
        onBackground = Color.White,
        surface = Bg,
        onSurface = Color.White,
        surfaceVariant = Panel,
        onSurfaceVariant = Muted,
    )

    MaterialTheme(colorScheme = colors) {
        BackHandler(enabled = !expandedPlayer && ((selectedTab == 2 && librarySection != 0) || tabHistory.size > 1)) {
            when {
                selectedTab == 2 && librarySection != 0 -> librarySection = 0
                tabHistory.size > 1 -> { tabHistory = tabHistory.dropLast(1); selectedTab = tabHistory.last() }
            }
        }
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                Column {
                    AnimatedContent(
                        targetState = currentTrack,
                        label = "mini-player-visibility",
                        transitionSpec = {
                            (slideInVertically { it / 3 } + fadeIn()) togetherWith
                                (slideOutVertically { it / 3 } + fadeOut())
                        },
                    ) { miniTrack ->
                        if (miniTrack != null) {
                            MiniPlayer(
                                track = miniTrack,
                                playing = playing,
                                liked = likedTracks.any { it.videoId == miniTrack.videoId },
                                open = { expandedPlayer = true },
                                toggle = ::togglePlayback,
                                next = ::nextTrack,
                                toggleLike = { toggleLike(miniTrack) },
                            )
                        } else {
                            Spacer(Modifier.height(0.dp))
                        }
                    }
                    NavigationBar(
                        containerColor = Color.Black,
                        contentColor = Color.White,
                        tonalElevation = 0.dp,
                    ) {
                        val icons = listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LibraryMusic, Icons.Default.AccountCircle)
                        val names = listOf("Home", "Search", "Library", "Account")
                        icons.forEachIndexed { index, icon ->
                            NavigationBarItem(
                                selected = selectedTab == index,
                                onClick = {
                                    if (selectedTab != index) {
                                        selectedTab = index
                                        tabHistory = tabHistory + index
                                    }
                                },
                                icon = { Icon(icon, contentDescription = names[index]) },
                                alwaysShowLabel = false,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = Muted,
                                    unselectedTextColor = Muted,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            AnimatedContent(
                targetState = selectedTab,
                label = "main-tab-transition",
                transitionSpec = {
                    (slideInVertically { it / 12 } + fadeIn()) togetherWith
                        (slideOutVertically { -it / 12 } + fadeOut())
                },
            ) { tab ->
                when (tab) {
                    0 -> HomeScreen(
                        modifier = Modifier.padding(padding), shelves = homeShelves,
                        likedIds = likedTracks.mapTo(hashSetOf()) { it.videoId },
                        downloadedIds = downloadedIds,
                        loading = homeLoading, refreshing = homeRefreshing, error = homeError,
                        hasMore = !homeContinuation.isNullOrBlank(),
                        onRefresh = { loadHomeMusic(refresh = true) },
                        onLoadMore = { loadHomeMusic() },
                        onPlay = { shelf, track -> playQueue(shelf.tracks, track) },
                        onToggleLike = ::toggleLike,
                    )
                    1 -> SearchScreen(
                        modifier = Modifier.padding(padding), repository = repository,
                        likedIds = likedTracks.mapTo(hashSetOf()) { it.videoId },
                        downloadedIds = downloadedIds,
                        onToggleLike = ::toggleLike,
                        onPlay = { track -> playQueue(listOf(track), track) },
                    )
                    2 -> LibraryScreen(
                        modifier = Modifier.padding(padding), section = librarySection,
                        likes = likedTracks, downloads = downloadedTracks,
                        likesDownloadProgress = likesDownloadProgress,
                        downloadedIds = downloadedIds,
                        downloadableLikesCount = pendingLikedTracks.size,
                        onOpenLikes = { librarySection = 1 },
                        onOpenDownloads = { librarySection = 2 },
                        onBack = { librarySection = 0 },
                        onImportAudio = { audioPicker.launch(arrayOf("audio/*")) },
                        onDownloadAllLikes = ::downloadAllLikes,
                        onPlayLikes = { track -> playQueue(likedTracks, track) },
                        onPlayDownloads = { track -> playQueue(downloadedTracks, track) },
                        onRemoveLike = { track -> likedTracks = LocalMusicStore.remove(context, LocalMusicStore.LIKES_KEY, track) },
                        onRemoveDownload = { track ->
                            try {
                                context.contentResolver.releasePersistableUriPermission(Uri.parse(track.localUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            } catch (_: Exception) {}
                            downloadedTracks = LocalMusicStore.remove(context, LocalMusicStore.DOWNLOADS_KEY, track)
                        },
                    )
                    else -> AccountScreen(
                        modifier = Modifier.padding(padding), connected = accountConnected,
                        loading = libraryLoading, status = accountStatus,
                        onRefresh = ::loadLikedMusic,
                        onConnect = { loginLauncher.launch(Intent(context, AccountLoginActivity::class.java)) },
                        onShareDiagnostics = { CrashDiagnostics.share(context) },
                    )
                }
            }
        }
        if (expandedPlayer && currentTrack != null) {
            ModalBottomSheet(
                onDismissRequest = { expandedPlayer = false },
                sheetState = playerSheetState,
                containerColor = Color.Black,
                contentColor = Color.White,
                scrimColor = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = null,
            ) {
                PlayerScreen(
                    track = currentTrack,
                    playing = playing,
                    loading = playerLoading,
                    error = playerError,
                    positionMs = playerPositionMs,
                    durationMs = playerDurationMs,
                    seekable = playerSeekable,
                    liked = likedTracks.any { it.videoId == currentTrack.videoId },
                    downloaded = currentTrack.videoId in downloadedIds || !currentTrack.localUri.isNullOrBlank(),
                    downloading = downloadingTrackId == currentTrack.videoId,
                    close = { scope.launch { playerSheetState.hide(); expandedPlayer = false } },
                    toggle = ::togglePlayback,
                    previous = ::previousTrack,
                    next = ::nextTrack,
                    toggleLike = { toggleLike(currentTrack) },
                    onDownload = { downloadTrack(currentTrack) },
                    onSeek = { position -> PlayerController.seekTo(position) },
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                )
            }
        }

    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier,
    shelves: List<MusicShelf>,
    likedIds: Set<String>,
    downloadedIds: Set<String>,
    loading: Boolean,
    refreshing: Boolean,
    error: String?,
    hasMore: Boolean,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onPlay: (MusicShelf, MusicTrack) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
) {
    val listState = rememberLazyListState()
    var pullDistance by remember { mutableFloatStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val threshold = with(density) { 88.dp.toPx() }
    val refreshCallback by rememberUpdatedState(onRefresh)
    val connection = remember(listState, threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                    pullDistance += available.y
                    return Offset(0f, available.y * 0.65f)
                }
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (pullDistance >= threshold && !refreshing) refreshCallback()
                pullDistance = 0f
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(listState, shelves.size, loading, hasMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collectLatest { last ->
            if (!loading && hasMore && shelves.isNotEmpty() && last >= shelves.size - 2) onLoadMore()
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().nestedScroll(connection).padding(horizontal = 17.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(top = 17.dp, bottom = 20.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                        .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("B", color = MaterialTheme.colorScheme.onPrimary, fontSize = 29.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("BLUE", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text("Your music, one library", color = Muted, fontSize = 12.sp)
                }
            }
            if (pullDistance > 12f) Text("↓  Release to refresh", color = MaterialTheme.colorScheme.secondary, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
        }
        if (error != null && shelves.isEmpty()) item { EmptyState("Couldn't load music", error) }
        items(shelves, key = { it.title }) { shelf ->
            Column {
                Text(shelf.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(11.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(end = 8.dp)) {
                    items(shelf.tracks, key = { it.videoId }) { track ->
                        MusicCard(
                            track = track,
                            liked = track.videoId in likedIds,
                            downloaded = track.videoId in downloadedIds,
                            onClick = { onPlay(shelf, track) },
                            onToggleLike = { onToggleLike(track) },
                        )
                    }
                }
            }
        }
        if (loading && shelves.isNotEmpty()) item { Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary) } }
        if (!loading && shelves.isEmpty() && error == null) item { EmptyState("No shelves yet", "Pull down to refresh the music feed.") }
        if (!hasMore && shelves.isNotEmpty()) item { Text("You're all caught up", color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(10.dp)) }
    }
}

@Composable
private fun MusicCard(track: MusicTrack, liked: Boolean, downloaded: Boolean, onClick: () -> Unit, onToggleLike: () -> Unit) {
    Column(Modifier.width(160.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))) {
            Artwork(track, Modifier.fillMaxSize())
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.24f))),
                ).clickable(onClick = onClick),
            )
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(35.dp)
                    .background(Color.Black.copy(alpha = 0.62f), CircleShape),
            ) {
                Icon(
                    if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    "Like ${track.title}",
                    tint = if (liked) Color(0xFFFF5C8A) else Color.White,
                    modifier = Modifier.size(19.dp),
                )
            }
            FilledIconButton(
                onClick = onClick,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(39.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(Icons.Default.PlayArrow, "Play ${track.title}", modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                track.title,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(onClick = onClick),
            )
            if (downloaded) Icon(Icons.Default.CheckCircle, "Downloaded", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp).size(15.dp))
        }
        Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SearchScreen(
    modifier: Modifier,
    repository: MusicRepository,
    likedIds: Set<String>,
    downloadedIds: Set<String>,
    onToggleLike: (MusicTrack) -> Unit,
    onPlay: (MusicTrack) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var submittedQuery by remember { mutableStateOf("") }
    var continuation by remember { mutableStateOf<String?>(null) }
    var loadedContinuations by remember { mutableStateOf<Set<String>>(emptySet()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun loadNextPage() {
        val token = continuation ?: return
        if (loadingMore || searching || token in loadedContinuations || submittedQuery.isBlank()) return
        loadedContinuations = loadedContinuations + token
        scope.launch {
            loadingMore = true
            loadMoreError = null
            try {
                val page = repository.searchSongs(submittedQuery, token)
                results = (results + page.tracks).distinctBy { it.videoId }
                continuation = page.continuation?.takeIf { it !in loadedContinuations }
            } catch (failure: Exception) {
                loadMoreError = failure.message ?: "Couldn't load more search results."
            } finally {
                loadingMore = false
            }
        }
    }

    fun search() {
        if (query.isBlank() || searching) return
        val requestedQuery = query.trim()
        scope.launch {
            searching = true
            searched = true
            submittedQuery = requestedQuery
            error = null
            loadMoreError = null
            results = emptyList()
            continuation = null
            loadedContinuations = emptySet()
            try {
                val page = repository.searchSongs(requestedQuery)
                results = page.tracks
                continuation = page.continuation
            } catch (failure: Exception) {
                error = failure.message ?: "Music search failed."
            } finally {
                searching = false
            }
        }
    }

    LaunchedEffect(listState, submittedQuery) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }.collectLatest { lastVisible ->
            if (results.isNotEmpty() && lastVisible >= results.size - 5) loadNextPage()
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 19.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Search", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Find songs and play them instantly", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Songs, artists, albums…", color = Muted) }, singleLine = true,
            shape = RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            trailingIcon = { IconButton(onClick = ::search, enabled = query.isNotBlank() && !searching) { Icon(Icons.Default.Search, "Search", tint = MaterialTheme.colorScheme.secondary) } },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.primary, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant, focusedContainerColor = Color.Black, unfocusedContainerColor = Color.Black, disabledContainerColor = Color.Black, focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = MaterialTheme.colorScheme.secondary),
        )
        Spacer(Modifier.height(14.dp))
        when {
            searching -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary) }
            error != null -> EmptyState("Search couldn't finish", error ?: "Try again.")
            results.isNotEmpty() -> Column(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(results, key = { it.videoId }) { track ->
                        TrackRow(track, liked = track.videoId in likedIds, downloaded = track.videoId in downloadedIds, onClick = { onPlay(track) }, onToggleLike = { onToggleLike(track) })
                    }
                    if (loadingMore) {
                        item(key = "search-loading-more") {
                            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
                if (loadMoreError != null) {
                    TextButton(onClick = ::loadNextPage, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Couldn't load more. Tap to retry.", color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
            searched -> EmptyState("No songs found", "Try another title or artist.")
            else -> EmptyState("Search your next favourite", "Tap the heart to save songs to Likes.")
        }
    }
}

@Composable
private fun LibraryScreen(
    modifier: Modifier,
    section: Int,
    likes: List<MusicTrack>,
    downloads: List<MusicTrack>,
    likesDownloadProgress: DownloadBatchProgress?,
    downloadedIds: Set<String>,
    downloadableLikesCount: Int,
    onOpenLikes: () -> Unit,
    onOpenDownloads: () -> Unit,
    onBack: () -> Unit,
    onImportAudio: () -> Unit,
    onDownloadAllLikes: () -> Unit,
    onPlayLikes: (MusicTrack) -> Unit,
    onPlayDownloads: (MusicTrack) -> Unit,
    onRemoveLike: (MusicTrack) -> Unit,
    onRemoveDownload: (MusicTrack) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<MusicTrack?>(null) }
    val deletingDownload = section == 2
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(20.dp))
        if (section == 0) {
            Text("Library", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            Text("Your saved music and audio files", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LibraryCard("Likes", "${likes.size} songs", Icons.Default.Favorite, Modifier.weight(1f), onOpenLikes)
                LibraryCard("Downloaded", "${downloads.size} files", Icons.Default.Download, Modifier.weight(1f), onOpenDownloads)
            }
            Spacer(Modifier.height(16.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column {
                    Text(if (section == 1) "Likes" else "Downloaded", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text(if (section == 1) "Your favourite songs" else "Audio files stored on this device", color = Muted, fontSize = 11.sp)
                }
            }
            if (section == 2) {
                Button(onClick = onImportAudio, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Import audio files")
                }
                Text("Choose audio files already on your device. Long-press a file to remove it from this list.", color = Muted, fontSize = 11.sp)
            } else if (section == 1 && likes.isNotEmpty()) {
                val progress = likesDownloadProgress
                Button(onClick = onDownloadAllLikes, enabled = progress == null && downloadableLikesCount > 0, modifier = Modifier.fillMaxWidth()) {
                    if (progress != null) {
                        CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(Modifier.width(8.dp)); Text("Processed ${progress.completed} of ${progress.total} songs")
                    } else if (downloadableLikesCount == 0) {
                        Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("All liked songs downloaded")
                    } else {
                        Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Download $downloadableLikesCount remaining songs")
                    }
                }
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = progress.completed.toFloat() / progress.total.coerceAtLeast(1).toFloat(),
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = Color(0xFF292929),
                    )
                    Text("${progress.downloaded} downloaded · ${progress.failed} failed", color = Muted, fontSize = 11.sp)
                    progress.currentTrack?.let { current ->
                        Text(
                            "${progress.currentTrackNumber}/${progress.total} · $current · ${progress.status}",
                            color = Muted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text("Already downloaded songs are skipped automatically.", color = Muted, fontSize = 11.sp)
                }
            }
            val tracks = if (section == 1) likes else downloads
            if (tracks.isEmpty()) {
                EmptyState(if (section == 1) "No liked songs yet" else "No audio files yet", if (section == 1) "Tap the heart on any song to add it here." else "Import audio files from your device to listen offline.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)) {
                    items(tracks, key = { it.videoId }) { track ->
                        TrackRow(track, liked = section == 1, downloaded = section == 2 || track.videoId in downloadedIds, onClick = { if (section == 1) onPlayLikes(track) else onPlayDownloads(track) }, onToggleLike = if (section == 1) ({ onRemoveLike(track) }) else null, onLongClick = { pendingDelete = track })
                    }
                }
            }
        }
    }
    pendingDelete?.let { track ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = Color.Black,
            titleContentColor = Color.White,
            textContentColor = Muted,
            tonalElevation = 0.dp,
            title = { Text(if (deletingDownload) "Remove audio file?" else "Remove from Likes?") },
            text = { Text(if (deletingDownload) "This removes the file from Blue's list. The original file on your device is not deleted." else "This removes the song from your saved Likes list.") },
            confirmButton = {
                TextButton(onClick = { if (deletingDownload) onRemoveDownload(track) else onRemoveLike(track); pendingDelete = null }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LibraryCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black).clickable(onClick = onClick).padding(16.dp)) {
        Icon(icon, null, tint = if (title == "Likes") Color(0xFFFF5C8A) else MaterialTheme.colorScheme.secondary, modifier = Modifier.size(29.dp))
        Spacer(Modifier.height(20.dp))
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AccountScreen(
    modifier: Modifier, connected: Boolean, loading: Boolean, status: String,
    onRefresh: () -> Unit, onConnect: () -> Unit, onShareDiagnostics: () -> Unit,
) {
    Column(modifier.fillMaxSize().padding(horizontal = 19.dp)) {
        Spacer(Modifier.height(22.dp))
        Text("Account", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Connect your YouTube Music account", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AccountCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(38.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (connected) "Account connected" else "Not connected", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(status, color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (connected) {
            FilledTonalButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                if (loading) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Sync, null)
                Spacer(Modifier.width(7.dp)); Text("Sync Liked Music")
            }
        } else {
            Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Link, null); Spacer(Modifier.width(8.dp)); Text("Sign in") }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onShareDiagnostics, modifier = Modifier.fillMaxWidth()) {
            Text("Share diagnostic report")
        }
    }
}

@Composable
private fun PlayerScreen(
    track: MusicTrack, playing: Boolean, loading: Boolean, error: String?, positionMs: Long, durationMs: Long, seekable: Boolean,
    liked: Boolean, downloaded: Boolean, downloading: Boolean, close: () -> Unit, toggle: () -> Unit, previous: () -> Unit, next: () -> Unit,
    toggleLike: () -> Unit, onDownload: () -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier,
) {
    var sliderPosition by remember(track.videoId) { mutableFloatStateOf(0f) }
    var isDraggingSlider by remember(track.videoId) { mutableStateOf(false) }
    var pendingSeekMs by remember(track.videoId) { mutableStateOf<Long?>(null) }
    val effectiveDurationMs = durationMs.takeIf { it > 0L } ?: parseTrackDurationMs(track.duration) ?: 0L
    val hasDuration = effectiveDurationMs > 0L
    val canSeek = hasDuration && seekable
    val latestPositionMs by rememberUpdatedState(positionMs)

    LaunchedEffect(track.videoId, pendingSeekMs) {
        val requestedPosition = pendingSeekMs ?: return@LaunchedEffect
        withTimeoutOrNull(5_000L) {
            snapshotFlow { latestPositionMs }.first { actualPosition ->
                kotlin.math.abs(actualPosition - requestedPosition) <= 1_500L
            }
        }
        if (pendingSeekMs == requestedPosition) pendingSeekMs = null
    }

    val displayedPositionMs = when {
        isDraggingSlider && hasDuration -> (sliderPosition.coerceIn(0f, 1f) * effectiveDurationMs).toLong()
        pendingSeekMs != null -> pendingSeekMs ?: positionMs
        else -> positionMs
    }.coerceIn(0L, effectiveDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)

    fun commitSeek(targetMs: Long) {
        if (!canSeek) return
        val target = targetMs.coerceIn(0L, effectiveDurationMs)
        pendingSeekMs = target
        onSeek(target)
    }

    Column(modifier.fillMaxSize().background(Color.Black).padding(horizontal = 23.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.KeyboardArrowDown, "Collapse player", tint = Color.White, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.weight(1f)); Text("NOW PLAYING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp); Spacer(Modifier.weight(1f)); Spacer(Modifier.width(40.dp))
        }
        Spacer(Modifier.height(14.dp))
        AnimatedContent(
            targetState = track,
            label = "player-artwork-transition",
            transitionSpec = { fadeIn() togetherWith fadeOut() },
        ) { animatedTrack ->
            Artwork(animatedTrack, Modifier.fillMaxWidth().aspectRatio(1f), large = true)
        }
        Spacer(Modifier.height(20.dp))
        Text(track.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, color = Muted, fontSize = 14.sp, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = toggleLike) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Remove from Likes" else "Add to Likes", tint = if (liked) Color(0xFFFF5C8A) else Muted, modifier = Modifier.size(27.dp)) }
            when {
                downloaded || !track.localUri.isNullOrBlank() -> Icon(Icons.Default.CheckCircle, "Downloaded", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
                else -> IconButton(onClick = onDownload, enabled = !downloading) {
                    if (downloading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.secondary)
                    else Icon(Icons.Default.Download, "Download song", tint = Muted, modifier = Modifier.size(25.dp))
                }
            }
        }
        Slider(
            value = if (hasDuration) {
                (displayedPositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f,
            onValueChange = { value ->
                if (canSeek) {
                    sliderPosition = value.coerceIn(0f, 1f)
                    isDraggingSlider = true
                }
            },
            onValueChangeFinished = {
                if (isDraggingSlider && canSeek) {
                    val targetMs = (sliderPosition.coerceIn(0f, 1f) * effectiveDurationMs).toLong().coerceIn(0L, effectiveDurationMs)
                    commitSeek(targetMs)
                }
                isDraggingSlider = false
            },
            enabled = canSeek,
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.secondary, activeTrackColor = MaterialTheme.colorScheme.primary, inactiveTrackColor = Color(0xFF2A2A2A)),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(formatDuration(displayedPositionMs), color = Muted, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text(if (hasDuration) formatDuration(effectiveDurationMs) else track.duration.ifBlank { "—" }, color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = previous) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(35.dp)) }
            FilledIconButton(onClick = toggle, enabled = !loading && error == null, modifier = Modifier.size(68.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary)) {
                if (loading) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp) else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(35.dp)) }
        }
        if (error != null) Text(error, color = Color(0xFFFFA6A6), fontSize = 11.sp)
        else if (loading) Text("Preparing audio…", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun TrackRow(track: MusicTrack, liked: Boolean = false, downloaded: Boolean = false, onClick: () -> Unit, onToggleLike: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track, Modifier.size(58.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (downloaded || !track.localUri.isNullOrBlank()) Icon(Icons.Default.CheckCircle, "Downloaded", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(start = 5.dp).size(15.dp))
            }
            Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(track.duration, color = Muted, fontSize = 11.sp)
        if (onToggleLike != null) IconButton(onClick = onToggleLike) {
            Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Remove like" else "Add like", tint = if (liked) Color(0xFFFF5C8A) else Muted, modifier = Modifier.size(20.dp))
        }
    }
}

private fun highResolutionArtworkUrl(url: String): String {
    val sizedGoogleImage = url.replace(
        Regex("=w\\d+-h\\d+(?:-[^?&]*)?"),
        "=w1200-h1200-l90-rj",
    )
    if (sizedGoogleImage != url) return sizedGoogleImage
    if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
        return if ('?' in url) url else "$url=w1200-h1200-l90-rj"
    }
    if (url.contains("i.ytimg.com") || url.contains("img.youtube.com")) {
        return url.replace(
            Regex("/(?:default|mqdefault|hqdefault|sddefault)\\.jpg(?=\\?|$)"),
            "/maxresdefault.jpg",
        )
    }
    return url
}

@Composable
private fun Artwork(track: MusicTrack, modifier: Modifier = Modifier, large: Boolean = false) {
    val context = LocalContext.current
    var useOriginalArtwork by remember(track.videoId) { mutableStateOf(false) }
    val originalUrl = track.thumbnailUrl
    val highResolutionUrl = remember(originalUrl, track.videoId) {
        originalUrl?.takeIf(String::isNotBlank)?.let { highResolutionArtworkUrl(it) }
    }
    val imageUrl = if (useOriginalArtwork) originalUrl else highResolutionUrl
    val imageRequest = remember(imageUrl, context) {
        imageUrl?.takeIf(String::isNotBlank)?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(true)
                .size(Size.ORIGINAL)
                .build()
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(if (large) 26.dp else 15.dp))
            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, Color.Black))),
        contentAlignment = Alignment.Center,
    ) {
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = "Artwork for ${track.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = {
                    if (!useOriginalArtwork && highResolutionUrl != originalUrl) useOriginalArtwork = true
                },
            )
        } else {
            Text("♪", color = MaterialTheme.colorScheme.primary, fontSize = if (large) 112.sp else 27.sp, fontWeight = FontWeight.Light)
        }
    }
}

@Composable
private fun MiniPlayer(track: MusicTrack, playing: Boolean, liked: Boolean, open: () -> Unit, toggle: () -> Unit, next: () -> Unit, toggleLike: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
        IconButton(onClick = toggleLike) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (liked) Color(0xFFFF5C8A) else Muted, modifier = Modifier.size(18.dp)) }
        IconButton(onClick = toggle) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White) }
        IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(19.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(5.dp)); Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

private fun parseTrackDurationMs(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size !in 2..3 || parts.any { it.isBlank() }) return null
    val numbers = parts.map { it.toLongOrNull() ?: return null }
    if (numbers.first() < 0L || numbers.drop(1).any { it < 0L || it >= 60L }) return null
    var seconds = 0L
    for (part in numbers) {
        if (seconds > (Long.MAX_VALUE - part) / 60L) return null
        seconds = seconds * 60L + part
    }
    if (seconds == 0L || seconds > Long.MAX_VALUE / 1_000L) return null
    return seconds * 1_000L
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val seconds = ms / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
