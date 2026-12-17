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

private val bg = Color(0xFF090914)
private val panel = Color(0xFF19172B)
private val accent = Color(0xFFA58BFF)
private val muted = Color(0xFFAAA7BF)
private data class Track(val title: String, val artist: String, val color: Color)
private val samples = listOf(
    Track("Midnight City", "M83", Color(0xFF6652B8)),
    Track("After Dark", "Mr.Kitty", Color(0xFF315C8B)),
    Track("Space Song", "Beach House", Color(0xFF526A9F)),
    Track("Sunset Lover", "Petit Biscuit", Color(0xFFBD8152)),
    Track("The Less I Know The Better", "Tame Impala", Color(0xFFB76C72))
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BlueApp() }
    }
}

@Composable
private fun BlueApp() {
    var tab by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    MaterialTheme {
        Scaffold(
            containerColor = bg,
            bottomBar = {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                            .clip(RoundedCornerShape(18.dp)).background(panel).padding(9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Art(samples[current], Modifier.size(42.dp))
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(samples[current].title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(samples[current].artist, color = muted, fontSize = 11.sp)
                        }
                        IconButton(onClick = { playing = !playing }) {
                            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White)
                        }
                        IconButton(onClick = { current = (current + 1) % samples.size; playing = true }) {
                            Icon(Icons.Default.SkipNext, null, tint = Color.White)
                        }
                    }
                    NavigationBar(containerColor = Color(0xFF11101F)) {
                        listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.LibraryMusic).forEachIndexed { i, icon ->
                            NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, null) }, label = { Text(listOf("Home", "Search", "Library")[i]) })
                        }
                    }
                }
            }
        ) { padding ->
            when (tab) {
                0 -> Home(Modifier.padding(padding), onPlay = { current = it; playing = true })
                1 -> Column(Modifier.fillMaxSize().padding(padding).padding(22.dp)) {
                    Text("Discover", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text("Search will be connected to your music library in a later step.", color = muted)
                }
                else -> Library(Modifier.padding(padding), onPlay = { current = it; playing = true })
            }
        }
    }
}

@Composable
private fun Home(modifier: Modifier, onPlay: (Int) -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Spacer(Modifier.height(18.dp))
            Text("YOUR SOUND, YOUR SPACE", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("Good evening", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF553D91), Color(0xFF211D42), panel))).padding(20.dp)) {
                Text("YOUR MUSIC", color = Color(0xFFD9CEFF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(9.dp))
                Text("Everything you love.\nAll in one place.", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                Spacer(Modifier.height(12.dp))
                Text("Connect YouTube Music", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Account sync is not connected in this preview.", color = Color(0xFFD0C7E8), fontSize = 11.sp)
            }
        }
        item { Text("Made for you", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        items(samples) { track ->
            val index = samples.indexOf(track)
            TrackRow(track) { onPlay(index) }
        }
    }
}

@Composable
private fun Library(modifier: Modifier, onPlay: (Int) -> Unit) {
    Column(modifier.fillMaxSize().padding(22.dp)) {
        Text("Your library", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text("Liked songs preview", color = muted)
        Spacer(Modifier.height(20.dp))
        samples.forEachIndexed { index, track -> TrackRow(track) { onPlay(index) } }
        Spacer(Modifier.height(12.dp))
        Text("Your real YouTube Music likes will appear after account sync is implemented.", color = muted, fontSize = 12.sp)
    }
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(track, Modifier.size(54.dp))
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = muted, fontSize = 12.sp)
        }
        IconButton(onClick = onClick) { Icon(Icons.Default.PlayArrow, null, tint = accent) }
    }
}

@Composable
private fun Art(track: Track, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(track.color, panel))), contentAlignment = Alignment.Center) {
        Text("♪", color = Color.White, fontSize = 27.sp)
    }
}
