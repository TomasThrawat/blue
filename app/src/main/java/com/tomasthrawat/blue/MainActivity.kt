package com.tomasthrawat.blue

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF090914)
private val Panel = Color(0xFF19172B)
private val Purple = Color(0xFFA58BFF)
private val Muted = Color(0xFFAAA7BF)
private data class Track(val id: String, val title: String, val artist: String, val album: String, val tint: Color, val duration: String)
private val tracks = listOf(
    Track("1","Midnight City","M83","Hurry Up, We're Dreaming",Color(0xFF6652B8),"4:03"),
    Track("2","After Dark","Mr.Kitty","Time",Color(0xFF315C8B),"4:17"),
    Track("3","Space Song","Beach House","Depression Cherry",Color(0xFF526A9F),"5:20"),
    Track("4","Sunset Lover","Petit Biscuit","Presence",Color(0xFFBD8152),"3:57"),
    Track("5","The Less I Know The Better","Tame Impala","Currents",Color(0xFFB76C72),"3:36"),
    Track("6","A Real Hero","College & Electric Youth","Drive",Color(0xFF4C777D),"4:27")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { BlueApp() } }
}

@Composable
private fun BlueApp() {
    var tab by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var liked by remember { mutableStateOf(setOf("1","3","5")) }
    val song = tracks[current]
    MaterialTheme(colorScheme = darkColorScheme(primary = Purple, background = Bg, surface = Panel)) {
        if (expanded) {
            PlayerScreen(song, playing, song.id in liked,
                close = { expanded = false },
                toggle = { playing = !playing },
                like = { liked = if (song.id in liked) liked - song.id else liked + song.id },
                previous = { current = (current - 1 + tracks.size) % tracks.size },
                next = { current = (current + 1) % tracks.size })
        } else {
            Scaffold(containerColor = Bg, bottomBar = {
                Column {
                    MiniPlayer(song, playing, { expanded = true }, { playing = !playing }, { current = (current + 1) % tracks.size; playing = true })
                    NavigationBar(containerColor = Color(0xFF11101F)) {
                        val icons = listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LibraryMusic)
                        val names = listOf("Home","Search","Library")
                        icons.forEachIndexed { i, icon -> NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, names[i]) }, label = { Text(names[i]) }) }
                    }
                }
            }) { padding ->
                when (tab) {
                    0 -> Home(Modifier.padding(padding), liked.size, { current = it; playing = true; expanded = true }, { tab = 2 })
                    1 -> Search(Modifier.padding(padding), { current = it; playing = true; expanded = true })
                    else -> Library(Modifier.padding(padding), tracks.filter { it.id in liked },
                        { t -> current = tracks.indexOf(t).coerceAtLeast(0); playing = true; expanded = true },
                        { id -> liked = if (id in liked) liked - id else liked + id },
                        { val i = tracks.indexOfFirst { it.id in liked }; if (i >= 0) { current = i; playing = true; expanded = true } })
                }
            }
        }
    }
}

@Composable
private fun Home(modifier: Modifier, likedCount: Int, play: (Int) -> Unit, openLibrary: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Spacer(Modifier.height(18.dp))
            Text("YOUR SOUND, YOUR SPACE", color = Purple, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("Good evening", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(Color(0xFF553D91), Color(0xFF211D42), Panel))).padding(20.dp)) {
                Text("YOUR MUSIC", color = Color(0xFFD9CEFF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(9.dp))
                Text("Everything you love.\nAll in one place.", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                Spacer(Modifier.height(12.dp))
                Text("YouTube Music account connection is the next integration step.", color = Color(0xFFD0C7E8), fontSize = 12.sp)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your liked songs", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("$likedCount songs in this local preview", color = Muted, fontSize = 12.sp)
                }
                TextButton(onClick = openLibrary) { Text("SEE ALL", color = Purple) }
            }
        }
        items(tracks.take(5)) { t -> TrackRow(t, { play(tracks.indexOf(t)) }) }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun Search(modifier: Modifier, play: (Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(query) { tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) } }
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Discover", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Search this preview catalogue", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, tint = Purple)
            Spacer(Modifier.width(10.dp))
            BasicTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 14.sp), decorationBox = { inner ->
                if (query.isEmpty()) Text("Songs, artists or albums", color = Muted, fontSize = 14.sp)
                inner()
            })
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, null, tint = Muted) }
        }
        Spacer(Modifier.height(14.dp))
        if (matches.isEmpty()) Text("No matches in the preview catalogue.", color = Muted)
        else LazyColumn { items(matches) { t -> TrackRow(t, { play(tracks.indexOf(t)) }) } }
    }
}

@Composable
private fun Library(modifier: Modifier, liked: List<Track>, play: (Track) -> Unit, toggleLike: (String) -> Unit, playAll: () -> Unit) {
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Your library", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Your music collection", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF644BB2), Color(0xFF282044)))).clickable { playAll() }.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Liked songs", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("${liked.size} songs · Local preview", color = Color(0xFFD8D0F2), fontSize = 12.sp)
            }
            Icon(Icons.Default.PlayArrow, null, tint = Color.White)
        }
        Spacer(Modifier.height(16.dp))
        if (liked.isEmpty()) Text("No liked tracks yet.", color = Muted)
        else LazyColumn { items(liked) { t -> TrackRow(t, { play(t) }, liked = true, onLike = { toggleLike(t.id) }) } }
    }
}

@Composable
private fun PlayerScreen(song: Track, playing: Boolean, isLiked: Boolean, close: () -> Unit, toggle: () -> Unit, like: () -> Unit, previous: () -> Unit, next: () -> Unit) {
    var progress by remember(song.id) { mutableFloatStateOf(0.32f) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF292044), Bg, Bg))).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.KeyboardArrowDown, "Close", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("NOW PLAYING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.MoreHoriz, null, tint = Color.White)
        }
        Spacer(Modifier.weight(0.7f))
        Art(song, Modifier.fillMaxWidth().aspectRatio(1f), large = true)
        Spacer(Modifier.weight(0.7f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Muted, fontSize = 14.sp)
            }
            IconButton(onClick = like) { Icon(if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (isLiked) Purple else Muted) }
        }
        Slider(progress, { progress = it }, colors = SliderDefaults.colors(thumbColor = Purple, activeTrackColor = Purple, inactiveTrackColor = Color(0xFF49445D)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("1:18", color = Muted, fontSize = 11.sp)
            Text(song.duration, color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = previous) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp)) }
            FilledIconButton(onClick = toggle, modifier = Modifier.size(68.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Purple)) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp)) }
        }
        Spacer(Modifier.weight(1f))
        Text("Player controls are a UI preview; audio is not connected yet.", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit, liked: Boolean = false, onLike: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(track, Modifier.size(54.dp))
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 12.sp)
        }
        if (onLike != null) IconButton(onClick = onLike) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (liked) Purple else Muted) }
        else IconButton(onClick = onClick) { Icon(Icons.Default.MoreHoriz, "More", tint = Muted) }
    }
}

@Composable
private fun Art(track: Track, modifier: Modifier = Modifier, large: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(if (large) 30.dp else 13.dp)).background(Brush.linearGradient(listOf(track.tint, Color(0xFF211D42), Panel))), contentAlignment = Alignment.Center) {
        Text("♪", color = Color.White, fontSize = if (large) 112.sp else 27.sp)
    }
}

@Composable
private fun MiniPlayer(track: Track, playing: Boolean, open: () -> Unit, toggle: () -> Unit, next: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp).clip(RoundedCornerShape(18.dp)).background(Panel).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Art(track, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                Text(track.artist, color = Muted, fontSize = 11.sp)
            }
        }
        IconButton(onClick = toggle) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White) }
        IconButton(onClick = next) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
    }
}
