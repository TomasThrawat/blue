package com.tomasthrawat.blue

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch

@Composable
internal fun DeviceMusicScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf("No audio selected") }
    var isPlaying by remember { mutableStateOf(false) }
    var downloadUrl by remember { mutableStateOf("") }
    var downloadBusy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            selectedUri = uri
            selectedName = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "Selected audio"
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("DEVICE MUSIC", color = Color(0xFF00B7FF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Your music, on your phone", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Import audio files and play them locally with the built-in player.", color = Color(0xFF9BB2D8), fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF081A3B)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, null, tint = Color(0xFF00B7FF))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Local audio", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(selectedName, color = Color(0xFF9BB2D8), fontSize = 12.sp)
                    }
                }
                Button(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Choose audio file") }
                OutlinedButton(onClick = { if (selectedUri != null) { if (player.isPlaying) player.pause() else player.play() } }, enabled = selectedUri != null, modifier = Modifier.fillMaxWidth()) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(8.dp)); Text(if (isPlaying) "Pause" else "Play")
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF081A3B)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Download an audio file", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Paste a direct HTTPS audio-file URL that you own or are authorized to download. YouTube / YouTube Music page links are not direct audio files.", color = Color(0xFF9BB2D8), fontSize = 12.sp)
                OutlinedTextField(value = downloadUrl, onValueChange = { downloadUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("https://…/audio.mp3") })
                Button(onClick = {
                    val parsed = runCatching { Uri.parse(downloadUrl.trim()) }.getOrNull()
                    if (parsed == null || parsed.scheme != "https" || parsed.host.isNullOrBlank()) {
                        Toast.makeText(context, "Enter a valid HTTPS file URL", Toast.LENGTH_LONG).show()
                    } else {
                        val rawName = parsed.lastPathSegment?.takeIf { it.contains('.') } ?: "audio-${System.currentTimeMillis()}.mp3"
                        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
                        try {
                            val request = DownloadManager.Request(parsed)
                                .setTitle(safeName)
                                .setDescription("Downloading to Music/Blue")
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Blue/$safeName")
                                .setAllowedOverMetered(true)
                                .setAllowedOverRoaming(false)
                            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                            Toast.makeText(context, "Download added to Music/Blue", Toast.LENGTH_LONG).show()
                            downloadUrl = ""
                        } catch (error: Exception) {
                            Toast.makeText(context, "Could not start download: ${'$'}{error.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Download to Music/Blue")
                }
            }
        }
        Text("Downloads are managed by Android and appear in your Music/Blue folder. Playback of imported files works offline.", color = Color(0xFF9BB2D8), fontSize = 11.sp)
    }
}
