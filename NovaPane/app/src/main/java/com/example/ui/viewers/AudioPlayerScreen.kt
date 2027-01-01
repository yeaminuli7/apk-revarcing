package com.example.ui.viewers

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.playback.PlayerSeekBar
import com.example.playback.formatPlaybackTime
import com.example.playback.loadPlaylistOnce
import com.example.playback.novaOpenExternally
import com.example.playback.rememberNovaMediaController
import com.example.playback.rememberPlaybackState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors

/**
 * Beautiful in-app audio player (Media3/ExoPlayer, service-backed).
 *
 * Playback lives in [com.example.playback.PlaybackService], so music keeps
 * playing in the background (minimised app, screen off, notification and
 * lock-screen controls). Includes queue list, shuffle/repeat, ±10 s seek
 * and an external-player fallback for unsupported files.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(
    filePath: String,
    displayName: String,
    playlistPaths: List<String> = emptyList(),
    playlistNames: List<String> = emptyList(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val nova = LocalNovaColors.current
    val controller = rememberNovaMediaController()
    val state = rememberPlaybackState(controller)

    val paths = remember(playlistPaths, filePath) {
        if (playlistPaths.isNotEmpty()) playlistPaths else listOf(filePath)
    }
    val names = remember(playlistNames, displayName) {
        if (playlistNames.isNotEmpty()) playlistNames else listOf(displayName)
    }

    LaunchedEffect(controller, paths) {
        controller?.loadPlaylistOnce(paths, names, filePath)
    }

    // Embedded cover art (if the current track has any) decoded once per track.
    val artworkBitmap = remember(state.artworkData) {
        state.artworkData?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Music Player") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = nova.toolbarBg,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = nova.panelInactiveBg
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // ---- Now playing card ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = nova.panelActiveBg),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .background(nova.mediaTint.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (artworkBitmap != null) {
                            Image(
                                bitmap = artworkBitmap.asImageBitmap(),
                                contentDescription = "Artwork",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = nova.mediaTint,
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        state.title ?: displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val subtitle = listOfNotNull(
                        state.artist,
                        state.album,
                        if (state.itemCount > 1) "${state.currentIndex + 1} of ${state.itemCount}" else null
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            fontSize = 12.sp,
                            color = nova.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    PlayerSeekBar(
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        bufferedMs = state.bufferedMs,
                        onSeek = { controller?.seekTo(it) }
                    )

                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Repeat: OFF -> ALL -> ONE
                        IconButton(onClick = {
                            val active = controller ?: return@IconButton
                            active.repeatMode = when (active.repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                        }) {
                            Icon(
                                if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne
                                else Icons.Rounded.Repeat,
                                contentDescription = "Repeat",
                                tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) nova.mediaTint else nova.mutedText,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        IconButton(
                            onClick = { controller?.seekToPreviousMediaItem() },
                            enabled = state.itemCount > 1
                        ) {
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous track",
                                tint = if (state.itemCount > 1) MaterialTheme.colorScheme.onSurface else nova.mutedText,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                val active = controller ?: return@IconButton
                                if (state.isPlaying) {
                                    active.pause()
                                } else {
                                    if (state.isEnded) active.seekTo(active.currentMediaItemIndex, 0L)
                                    active.play()
                                }
                            },
                            modifier = Modifier
                                .size(72.dp)
                                .background(nova.mediaTint, CircleShape)
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        IconButton(
                            onClick = { controller?.seekToNextMediaItem() },
                            enabled = state.itemCount > 1
                        ) {
                            Icon(
                                Icons.Rounded.SkipNext,
                                contentDescription = "Next track",
                                tint = if (state.itemCount > 1) MaterialTheme.colorScheme.onSurface else nova.mutedText,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        IconButton(onClick = {
                            val active = controller ?: return@IconButton
                            active.shuffleModeEnabled = !active.shuffleModeEnabled
                        }) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (state.shuffleEnabled) nova.mediaTint else nova.mutedText,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            controller?.seekTo((state.positionMs - 10_000).coerceAtLeast(0))
                        }) {
                            Text("-10s", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = {
                            controller?.seekTo(
                                (state.positionMs + 10_000).coerceAtMost(state.durationMs.coerceAtLeast(0))
                            )
                        }) {
                            Text("+10s", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    if (state.errorMessage != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Playback error: ${state.errorMessage}",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                        Button(onClick = {
                            controller?.prepare()
                            controller?.play()
                        }) {
                            Icon(Icons.Filled.Replay, null, modifier = Modifier.size(18.dp))
                            Text(" Retry", fontSize = 13.sp)
                        }
                        Button(onClick = { novaOpenExternally(context, filePath, isVideo = false) }) {
                            Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                            Text(" Open with external player", fontSize = 13.sp)
                        }
                    }
                }
            }

            // ---- Queue ----
            if (paths.size > 1) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Up next · ${paths.size} tracks",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    itemsIndexed(paths) { index, path ->
                        val isActive = index == state.currentIndex && state.connected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isActive) nova.mediaTint.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { controller?.seekToDefaultPosition(index) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(nova.mediaTint.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isActive) {
                                    Icon(Icons.Rounded.Equalizer, null, tint = nova.mediaTint, modifier = Modifier.size(22.dp))
                                } else {
                                    Icon(Icons.Rounded.MusicNote, null, tint = nova.mediaTint, modifier = Modifier.size(22.dp))
                                }
                            }
                            Spacer(Modifier.size(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    names.getOrElse(index) { path.substringAfterLast('/') },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isActive) nova.mediaTint else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (isActive) "Now playing" else path.substringAfterLast('/'),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = nova.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isActive && state.isPlaying) {
                                Text(formatPlaybackTime(state.positionMs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.mutedText)
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Playing in background — close this screen, minimise the app or turn the screen off; controls stay in the notification.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    fontSize = 12.sp,
                    color = nova.mutedText
                )
            }
        }
    }
}
