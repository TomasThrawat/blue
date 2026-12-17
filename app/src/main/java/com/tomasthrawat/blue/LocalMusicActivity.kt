package com.tomasthrawat.blue

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LocalAudio(val id: Long, val title: String, val artist: String, val album: String, val uri: android.net.Uri, val duration: Long)

class LocalMusicActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LocalMusicScreen(onBack = { finish() }) }
    }
}

@Composable
private fun LocalMusicScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    var tracks by remember { mutableStateOf<List<LocalAudio>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playingId by remember { mutableStateOf<Long?>(null) }
    val player = remember(context) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) { onDispose { player.release() } }

    val loadTracks: () -> Unit = {
        loading = true
        error = null
        // MediaStore is read off the main thread.
        scope.launch {
            try {
                tracks = withContext(Dispatchers.IO) {
                    val result = mutableListOf<LocalAudio>()
                    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION)
                    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
                    context.contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                        val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            result += LocalAudio(id, cursor.getString(titleCol) ?: "Unknown title", cursor.getString(artistCol) ?: "Unknown artist", cursor.getString(albumCol) ?: "Unknown album", ContentUris.withAppendedId(collection, id), cursor.getLong(durationCol))
                        }
                    }
                    result
                }
            } catch (e: Exception) { error = e.message ?: "Could not read device music" }
            finally { loading = false }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) loadTracks() else error = "Audio permission is required to show music stored on this device."
    }
    LaunchedEffect(granted) { if (granted) loadTracks() }

    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA58BFF), background = Color(0xFF090914), surface = Color(0xFF19172B))) {
        Column(Modifier.fillMaxSize().background(Color(0xFF090914)).padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text("On this device", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("${tracks.size} local audio files", color = Color(0xFFAAA7BF), fontSize = 12.sp)
                }
            }
            if (!granted) {
                Text("Allow Blue to access audio files stored on your phone.", color = Color(0xFFAAA7BF))
                Spacer(Modifier.height(12.dp))
                Button(onClick = { permissionLauncher.launch(permission) }) { Text("Allow audio access") }
            } else if (loading) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (tracks.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text(error ?: "No local music files found.", color = Color(0xFFAAA7BF)) }
            } else {
                error?.let { Text(it, color = Color(0xFFFF9B9B), fontSize = 12.sp) }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(tracks, key = { it.id }) { track ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF19172B)).clickable {
                            player.setMediaItem(MediaItem.fromUri(track.uri)); player.prepare(); player.play(); playingId = track.id
                        }.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${track.artist} · ${track.album}", color = Color(0xFFAAA7BF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                if (playingId == track.id && player.isPlaying) { player.pause(); playingId = null }
                                else { if (playingId != track.id) { player.setMediaItem(MediaItem.fromUri(track.uri)); player.prepare(); playingId = track.id }; player.play() }
                            }) { Icon(if (playingId == track.id && player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play ${track.title}", tint = Color(0xFFA58BFF)) }
                        }
                    }
                }
            }
        }
    }
}
