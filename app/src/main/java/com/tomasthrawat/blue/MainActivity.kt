package com.tomasthrawat.blue

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Bg = Color(0xFF030B1D)
private val Panel = Color(0xFF081A3B)
private val Accent = Color(0xFF168BFF)
private val AccentGlow = Color(0xFF00B7FF)
private val Muted = Color(0xFF9BB2D8)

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
    val repository = remember { MusicRepository(context.applicationContext) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var tabHistory by remember { mutableStateOf(listOf(0)) }
    var likedTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var accountConnected by remember { mutableStateOf(false) }
    var accountStatus by remember { mutableStateOf("Not connected") }
    var libraryLoading by remember { mutableStateOf(false) }
    var currentQueue by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var expandedPlayer by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var playerLoading by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var playerPositionMs by remember { mutableStateOf(0L) }
    var playerDurationMs by remember { mutableStateOf(0L) }
    val currentTrack = currentQueue.getOrNull(currentIndex)

    fun loadLikedMusic() {
        if (!repository.hasSession()) {
            accountConnected = false
            accountStatus = "Connect your account to load Liked music."
            return
        }
        libraryLoading = true
        accountStatus = "Loading your Liked music…"
        scope.launch {
            try {
                likedTracks = repository.loadLikedMusic()
                accountConnected = true
                accountStatus = if (likedTracks.isEmpty()) "Connected · no liked songs found" else "Connected · ${likedTracks.size} liked songs"
                currentQueue = emptyList()
                currentIndex = 0
            } catch (error: Exception) {
                accountStatus = error.message ?: "Couldn't load your library."
                accountConnected = repository.hasSession()
            } finally {
                libraryLoading = false
            }
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            repository.restoreSession()
            accountConnected = repository.hasSession()
            loadLikedMusic()
        } else {
            accountStatus = "Sign-in was cancelled."
        }
    }

    fun playQueue(tracks: List<MusicTrack>, selected: MusicTrack) {
        if (tracks.isEmpty()) return
        currentQueue = tracks
        currentIndex = tracks.indexOfFirst { it.videoId == selected.videoId }.coerceAtLeast(0)
        playerError = null
        expandedPlayer = true
    }

    fun shuffleTracks(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        currentQueue = shuffled
        currentIndex = 0
        playerError = null
        expandedPlayer = true
    }

    fun nextTrack() {
        if (currentQueue.size > 1) currentIndex = (currentIndex + 1) % currentQueue.size
    }

    fun previousTrack() {
        if (currentQueue.size > 1) currentIndex = (currentIndex - 1 + currentQueue.size) % currentQueue.size
    }

    fun togglePlayback() {
        if (currentTrack != null && !playerLoading && playerError == null) {
            PlayerController.setPlaying(!PlayerController.isPlaying())
            playing = PlayerController.isPlaying()
        }
    }

    LaunchedEffect(Unit) {
        repository.restoreSession()
        accountConnected = repository.hasSession()
        if (accountConnected) loadLikedMusic()
    }

    LaunchedEffect(currentTrack?.videoId) {
        val track = currentTrack
        playerPositionMs = 0L
        playerDurationMs = 0L
        playerError = null
        if (track == null) {
            PlayerController.stop()
            playing = false
            return@LaunchedEffect
        }
        playerLoading = true
        playing = false
        try {
            val stream = repository.resolveAudio(track.videoId)
            PlayerController.playStream(context.applicationContext, stream.url, stream.headers)
            playing = true
        } catch (error: Exception) {
            playerError = error.message ?: "Couldn't play this song."
            playing = false
        } finally {
            playerLoading = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(400)
            if (currentTrack != null) {
                playerPositionMs = PlayerController.positionMs()
                playerDurationMs = PlayerController.durationMs()
                playing = PlayerController.isPlaying()
            }
        }
    }

    DisposableEffect(repository) {
        onDispose {
            PlayerController.release()
            repository.close()
        }
    }

    val colors = darkColorScheme(
        primary = Accent,
        onPrimary = Color.White,
        secondary = AccentGlow,
        background = Bg,
        onBackground = Color.White,
        surface = Panel,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF0B2048),
        onSurfaceVariant = Muted,
    )

    MaterialTheme(colorScheme = colors) {
        BackHandler(enabled = expandedPlayer || tabHistory.size > 1) {
            when {
                expandedPlayer -> expandedPlayer = false
                tabHistory.size > 1 -> {
                    tabHistory = tabHistory.dropLast(1)
                    selectedTab = tabHistory.last()
                }
            }
        }

        if (expandedPlayer && currentTrack != null) {
            PlayerScreen(
                track = currentTrack,
                playing = playing,
                loading = playerLoading,
                error = playerError,
                positionMs = playerPositionMs,
                durationMs = playerDurationMs,
                close = { expandedPlayer = false },
                toggle = ::togglePlayback,
                previous = ::previousTrack,
                next = ::nextTrack,
                onSeek = { position -> PlayerController.seekTo(position); playerPositionMs = position },
            )
        } else {
            Scaffold(
                containerColor = Bg,
                bottomBar = {
                    Column {
                        if (currentTrack != null) {
                            MiniPlayer(
                                track = currentTrack,
                                playing = playing,
                                open = { expandedPlayer = true },
                                toggle = ::togglePlayback,
                                next = ::nextTrack,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                                .clip(RoundedCornerShape(28.dp)).background(Panel)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icons = listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LibraryMusic)
                            val names = listOf("Home", "Search", "Library")
                            icons.forEachIndexed { index, icon ->
                                Column(
                                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable {
                                        if (selectedTab != index) {
                                            selectedTab = index
                                            tabHistory = tabHistory + index
                                        }
                                    }.padding(vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Icon(icon, contentDescription = names[index], tint = if (selectedTab == index) AccentGlow else Muted, modifier = Modifier.size(24.dp))
                                    if (selectedTab == index) Spacer(Modifier.padding(top = 4.dp).width(22.dp).height(3.dp).clip(CircleShape).background(AccentGlow))
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                when (selectedTab) {
                    0 -> HomeScreen(
                        modifier = Modifier.padding(padding),
                        tracks = likedTracks,
                        connected = accountConnected,
                        status = accountStatus,
                        loading = libraryLoading,
                        onConnect = { loginLauncher.launch(Intent(context, AccountLoginActivity::class.java)) },
                        onRefresh = ::loadLikedMusic,
                        onPlay = { track -> playQueue(likedTracks, track) },
                        onShuffle = { shuffleTracks(likedTracks) },
                        onLibrary = { selectedTab = 2; tabHistory = tabHistory + 2 },
                    )
                    1 -> SearchScreen(
                        modifier = Modifier.padding(padding),
                        repository = repository,
                        onPlay = { track -> playQueue(listOf(track), track) },
                    )
                    else -> LibraryScreen(
                        modifier = Modifier.padding(padding),
                        tracks = likedTracks,
                        connected = accountConnected,
                        loading = libraryLoading,
                        status = accountStatus,
                        onPlay = { track -> playQueue(likedTracks, track) },
                        onShuffle = { shuffleTracks(likedTracks) },
                        onRefresh = ::loadLikedMusic,
                        onDisconnect = {
                            repository.disconnect()
                            accountConnected = false
                            likedTracks = emptyList()
                            currentQueue = emptyList()
                            accountStatus = "Not connected"
                        },
                        onConnect = { loginLauncher.launch(Intent(context, AccountLoginActivity::class.java)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier,
    tracks: List<MusicTrack>,
    connected: Boolean,
    status: String,
    loading: Boolean,
    onConnect: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (MusicTrack) -> Unit,
    onShuffle: () -> Unit,
    onLibrary: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 19.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(AccentGlow, Color(0xFF0755E8)))),
                contentAlignment = Alignment.Center,
            ) {
                Text("B", color = Color(0xFF00112E), fontSize = 31.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("MINIMAL BLUE", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                Text("Your music, one library", color = Muted, fontSize = 11.sp)
            }
            Icon(Icons.Default.Tune, contentDescription = "Music settings", tint = Muted)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF087DFF), Color(0xFF062B70), Panel)))
                .padding(18.dp),
        ) {
            Text("YOUR MUSIC", color = Color(0xFFC9E7FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(7.dp))
            Text("Listen without limits", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Search songs and play your Liked music in one place.", color = Color(0xFFD5E7FF), fontSize = 12.sp)
            Spacer(Modifier.height(15.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = if (connected) onRefresh else onConnect, enabled = !loading) {
                    if (loading) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                    else Icon(if (connected) Icons.Default.Sync else Icons.Default.Link, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (loading) "Loading…" else if (connected) "Refresh library" else "Connect account")
                }
                if (tracks.isNotEmpty()) {
                    FilledIconButton(onClick = onShuffle, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color(0xFF0755E8))) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Shuffle liked songs")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(status, color = Color(0xFFD5E7FF), fontSize = 11.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Liked music", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(if (connected) "${tracks.size} songs from your account" else "Connect to see your collection", color = Muted, fontSize = 11.sp)
            }
            if (tracks.isNotEmpty()) TextButton(onClick = onLibrary) { Text("See all  ›", color = AccentGlow) }
        }
        if (tracks.isEmpty()) {
            EmptyState(
                title = if (connected) "No liked songs yet" else "Your library starts here",
                subtitle = if (connected) "Songs you like will appear in this collection." else "Connect your account to load your Liked music playlist.",
            )
        } else {
            tracks.take(12).forEach { track -> TrackRow(track, onClick = { onPlay(track) }) }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SearchScreen(
    modifier: Modifier,
    repository: MusicRepository,
    onPlay: (MusicTrack) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (query.isBlank() || searching) return
        scope.launch {
            searching = true
            searched = true
            error = null
            results = emptyList()
            try {
                results = repository.searchSongs(query.trim())
            } catch (failure: Exception) {
                error = failure.message ?: "Music search failed."
            } finally {
                searching = false
            }
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 19.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Search", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Find songs and play them instantly", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Songs, artists, albums…", color = Muted) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            trailingIcon = {
                IconButton(onClick = { search() }, enabled = query.isNotBlank() && !searching) {
                    Icon(Icons.Default.Search, contentDescription = "Search", tint = AccentGlow)
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = Color(0xFF24406C),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = AccentGlow,
            ),
        )
        Spacer(Modifier.height(14.dp))
        when {
            searching -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentGlow)
            }
            error != null -> EmptyState("Search couldn't finish", error ?: "Try again.")
            results.isNotEmpty() -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(results, key = { it.videoId }) { track -> TrackRow(track, onClick = { onPlay(track) }) }
            }
            searched -> EmptyState("No songs found", "Try another title or artist.")
            else -> EmptyState("Search your next favourite", "Results show songs that can be played in Blue.")
        }
    }
}

@Composable
private fun LibraryScreen(
    modifier: Modifier,
    tracks: List<MusicTrack>,
    connected: Boolean,
    loading: Boolean,
    status: String,
    onPlay: (MusicTrack) -> Unit,
    onShuffle: () -> Unit,
    onRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onConnect: () -> Unit,
) {
    Column(modifier.fillMaxSize().padding(horizontal = 19.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Your library", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Your Liked music collection", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF087DFF), Color(0xFF062B70), Panel)))
                .clickable(enabled = tracks.isNotEmpty(), onClick = onShuffle).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(29.dp))
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text("Liked music", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("${tracks.size} songs", color = Color(0xFFD5E7FF), fontSize = 11.sp)
            }
            Icon(Icons.Default.Shuffle, null, tint = Color.White)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(onClick = onRefresh, enabled = connected && !loading, modifier = Modifier.weight(1f)) {
                if (loading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Sync, null)
                Spacer(Modifier.width(5.dp)); Text("Refresh")
            }
            TextButton(onClick = if (connected) onDisconnect else onConnect) {
                Text(if (connected) "Disconnect" else "Connect", color = Muted)
            }
        }
        Text(status, color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        if (tracks.isEmpty()) {
            EmptyState("No music loaded", "Connect your account to see your Liked music playlist.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(tracks, key = { it.videoId }) { track -> TrackRow(track, onClick = { onPlay(track) }) }
            }
        }
    }
}

@Composable
private fun PlayerScreen(
    track: MusicTrack,
    playing: Boolean,
    loading: Boolean,
    error: String?,
    positionMs: Long,
    durationMs: Long,
    close: () -> Unit,
    toggle: () -> Unit,
    previous: () -> Unit,
    next: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF082B68), Bg, Bg)))
            .padding(horizontal = 23.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.ArrowBack, "Close player", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("NOW PLAYING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(40.dp))
        }
        Spacer(Modifier.height(14.dp))
        Artwork(track, Modifier.fillMaxWidth().aspectRatio(1f), large = true)
        Spacer(Modifier.height(20.dp))
        Text(track.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, color = Muted, fontSize = 14.sp, maxLines = 1)
        Spacer(Modifier.height(17.dp))
        val hasDuration = durationMs > 0L
        Slider(
            value = if (hasDuration) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
            onValueChange = { value -> if (hasDuration) onSeek((value * durationMs).toLong()) },
            enabled = hasDuration,
            colors = SliderDefaults.colors(thumbColor = AccentGlow, activeTrackColor = Accent, inactiveTrackColor = Color(0xFF344B70)),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(positionMs), color = Muted, fontSize = 11.sp)
            Text(if (hasDuration) formatDuration(durationMs) else track.duration.ifBlank { "—" }, color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = previous) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(35.dp)) }
            FilledIconButton(
                onClick = toggle,
                enabled = !loading && error == null,
                modifier = Modifier.size(68.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Accent),
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(35.dp)) }
        }
        when {
            error != null -> Text(error, color = Color(0xFFFFA6A6), fontSize = 11.sp)
            loading -> Text("Resolving audio stream…", color = Muted, fontSize = 11.sp)
            else -> Text("Playing audio", color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun TrackRow(track: MusicTrack, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track, Modifier.size(54.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(track.duration, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun Artwork(track: MusicTrack, modifier: Modifier = Modifier, large: Boolean = false) {
    Box(
        modifier.clip(RoundedCornerShape(if (large) 28.dp else 13.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF087DFF), Color(0xFF06316F), Panel))),
        contentAlignment = Alignment.Center,
    ) {
        val url = track.thumbnailUrl
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = "Artwork for ${track.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("♪", color = Color.White, fontSize = if (large) 112.sp else 27.sp, fontWeight = FontWeight.Light)
        }
    }
}

@Composable
private fun MiniPlayer(
    track: MusicTrack,
    playing: Boolean,
    open: () -> Unit,
    toggle: () -> Unit,
    next: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
            .clip(RoundedCornerShape(18.dp)).background(Color(0xFF0A2048)).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
        IconButton(onClick = toggle) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White) }
        IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(19.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(5.dp))
        Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val seconds = ms / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
