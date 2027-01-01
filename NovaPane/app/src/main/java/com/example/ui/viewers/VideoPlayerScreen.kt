package com.example.ui.viewers

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Build
import android.util.Rational
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.playback.PlayerSeekBar
import com.example.playback.loadPlaylistOnce
import com.example.playback.novaFindActivity
import com.example.playback.novaMusicVolumeFraction
import com.example.playback.novaOpenExternally
import com.example.playback.novaResetBrightness
import com.example.playback.novaSetBrightness
import com.example.playback.novaSetMusicVolume
import com.example.playback.novaWindowBrightness
import com.example.playback.rememberNovaMediaController
import com.example.playback.rememberPlaybackState
import kotlinx.coroutines.delay

/**
 * Full-screen internal video player (Media3/ExoPlayer, service-backed).
 *
 * Supports MP4/MOV/WebM/MKV/3GP, HLS (.m3u8) and DASH (.mpd) streams plus
 * whatever the device decoders offer. Truly unsupported codecs show an
 * error card with an "open externally" fallback instead of a black screen.
 * Leaving this screen keeps the audio playing in the background.
 */
@Composable
fun VideoPlayerScreen(
    filePath: String,
    displayName: String,
    playlistPaths: List<String> = emptyList(),
    playlistNames: List<String> = emptyList(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { novaFindActivity(context) }
    val controller = rememberNovaMediaController()
    val state = rememberPlaybackState(controller)
    val latestState by rememberUpdatedState(state)

    val paths = remember(playlistPaths, filePath) {
        if (playlistPaths.isNotEmpty()) playlistPaths else listOf(filePath)
    }
    val names = remember(playlistNames, displayName) {
        if (playlistNames.isNotEmpty()) playlistNames else listOf(displayName)
    }

    var showControls by remember { mutableStateOf(true) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var hud by remember { mutableStateOf<GestureHud?>(null) }
    var hudKey by remember { mutableIntStateOf(0) }

    fun showHud(text: String, fraction: Float?, alignRight: Boolean) {
        hud = GestureHud(text, fraction, alignRight)
        hudKey++
    }

    LaunchedEffect(controller, paths) {
        controller?.loadPlaylistOnce(paths, names, filePath)
    }

    LaunchedEffect(hudKey) {
        if (hudKey > 0) {
            delay(850)
            hud = null
        }
    }

    LaunchedEffect(state.isPlaying, showControls, isLocked) {
        if (showControls && state.isPlaying && !isLocked) {
            delay(3_500)
            showControls = false
        }
    }

    fun applyImmersive(screenBarsVisible: Boolean) {
        val act = activity ?: return
        val insetsController = WindowCompat.getInsetsController(act.window, act.window.decorView)
        if (screenBarsVisible) {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    fun toggleFullscreen() {
        val act = activity ?: return
        if (!isFullscreen) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            applyImmersive(screenBarsVisible = false)
        } else {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            applyImmersive(screenBarsVisible = true)
        }
        isFullscreen = !isFullscreen
        showControls = true
    }

    /** Screen lock: freeze orientation and hide/disable every control & gesture. */
    fun setLocked(locked: Boolean) {
        val act = activity
        if (locked) {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else if (act != null) {
            act.requestedOrientation = if (isFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        isLocked = locked
        if (!locked) showControls = true
    }

    fun cycleResizeMode() {
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        showControls = true
    }

    fun resizeModeLabel(): String = when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        else -> "Fit"
    }

    fun enterPictureInPicture() {
        val act = activity ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val width = state.videoWidth.coerceIn(1, 10_000)
            val height = state.videoHeight.coerceIn(1, 10_000)
            val ratio = if (state.videoWidth > 0 && state.videoHeight > 0) {
                Rational(width, height)
            } else {
                Rational(16, 9)
            }
            val params = PictureInPictureParams.Builder().setAspectRatio(ratio)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setAutoEnterEnabled(true)
            }
            act.enterPictureInPictureMode(params.build())
        } catch (_: Exception) {
            // Device rejected the aspect ratio — background audio still works.
        }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.let {
                novaResetBrightness(it)
                WindowCompat.getInsetsController(it.window, it.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            update = { view ->
                if (view.player !== controller) view.player = controller
                if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer (disabled while screen-locked):
        //  - vertical swipe left half  → brightness
        //  - vertical swipe right half → volume
        //  - tap                        → show/hide controls
        //  - double-tap left/right      → seek -10s / +10s
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLocked, activity) {
                    if (!isLocked) {
                        var startBrightness = 0.5f
                        var startVolume = 0.5f
                        var dragOnRight = true
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                dragOnRight = offset.x >= size.width / 2f
                                val current = activity?.let { novaWindowBrightness(it) } ?: -1f
                                startBrightness = if (current >= 0f) current else 0.5f
                                startVolume = novaMusicVolumeFraction(context)
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val delta = -dragAmount / size.height.coerceAtLeast(1)
                                if (dragOnRight) {
                                    val fraction = (startVolume + delta).coerceIn(0f, 1f)
                                    novaSetMusicVolume(context, fraction)
                                    showHud("Volume ${(fraction * 100).toInt()}%", fraction, alignRight = true)
                                } else {
                                    val fraction = (startBrightness + delta).coerceIn(0.01f, 1f)
                                    activity?.let { novaSetBrightness(it, fraction) }
                                    showHud("Brightness ${(fraction * 100).toInt()}%", fraction, alignRight = false)
                                }
                            }
                        )
                    }
                }
                .pointerInput(controller, isLocked) {
                    if (!isLocked) {
                        detectTapGestures(
                            onTap = { showControls = !showControls },
                            onDoubleTap = { offset ->
                                val active = controller ?: return@detectTapGestures
                                val duration = latestState.durationMs
                                val onRight = offset.x >= size.width / 2f
                                if (duration > 0) {
                                    val delta = if (onRight) 10_000L else -10_000L
                                    active.seekTo(
                                        (latestState.positionMs + delta).coerceIn(0, duration)
                                    )
                                }
                                showHud(if (onRight) "+10s" else "-10s", fraction = null, alignRight = onRight)
                                showControls = true
                            }
                        )
                    }
                }
        )

        // Transient gesture HUD (volume / brightness / seek feedback).
        hud?.let { info ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = if (info.alignRight) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (info.fraction != null) {
                                Icon(
                                    if (info.alignRight) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Filled.WbSunny,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(info.text, color = Color.White, fontSize = 13.sp)
                        }
                        info.fraction?.let { frac ->
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(4.dp)
                                    .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac.coerceIn(0f, 1f))
                                        .height(4.dp)
                                        .background(Color.White, RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!state.connected || state.isBuffering) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        if (showControls && !isLocked) {
            // Top bar
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        state.title ?: displayName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            append(displayName)
                            if (state.videoWidth > 0 && state.videoHeight > 0) {
                                append(" · ${state.videoWidth}×${state.videoHeight}")
                            }
                            if (state.itemCount > 1) {
                                append(" · ${state.currentIndex + 1}/${state.itemCount}")
                            }
                        },
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    IconButton(onClick = { showSpeedMenu = true }) {
                        Text(
                            "${state.playbackSpeed}x",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                    DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                            DropdownMenuItem(
                                text = { Text("${speed}x") },
                                onClick = {
                                    controller?.setPlaybackSpeed(speed)
                                    showSpeedMenu = false
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = { enterPictureInPicture() }) {
                    Icon(Icons.Rounded.PictureInPictureAlt, "Picture in picture", tint = Color.White)
                }
                IconButton(onClick = { setLocked(true) }) {
                    Icon(Icons.Rounded.Lock, "Lock controls & orientation", tint = Color.White)
                }
                IconButton(onClick = { toggleFullscreen() }) {
                    Icon(
                        if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        "Toggle fullscreen",
                        tint = Color.White
                    )
                }
            }

            // Centre transport controls
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (state.itemCount > 1) {
                    IconButton(
                        onClick = { controller?.seekToPreviousMediaItem() },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous video", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }
                IconButton(
                    onClick = {
                        controller?.seekTo((state.positionMs - 10_000).coerceAtLeast(0))
                    },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Rounded.FastRewind, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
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
                        .background(Color.White.copy(alpha = 0.18f), CircleShape)
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(42.dp)
                    )
                }
                IconButton(
                    onClick = {
                        controller?.seekTo((state.positionMs + 10_000).coerceAtMost(state.durationMs.coerceAtLeast(0)))
                    },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Rounded.FastForward, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                if (state.itemCount > 1) {
                    IconButton(
                        onClick = { controller?.seekToNextMediaItem() },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.Rounded.SkipNext, "Next video", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }
            }

            // Bottom bar: seek + background-audio shortcut
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                PlayerSeekBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    bufferedMs = state.bufferedMs,
                    onSeek = { controller?.seekTo(it) }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { cycleResizeMode() }) {
                        Icon(Icons.Filled.AspectRatio, "Resize mode: Fit / Fill / Zoom", tint = Color.White)
                    }
                    Text(
                        resizeModeLabel(),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.MusicNote, "Continue audio in background", tint = Color.White)
                    }
                    Text(
                        "Background audio",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Screen-locked: everything is hidden except the unlock affordance.
        if (isLocked) {
            IconButton(
                onClick = { setLocked(false) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .background(Color.Black.copy(alpha = 0.4f), CircleShape)
            ) {
                Icon(Icons.Rounded.LockOpen, "Unlock controls", tint = Color.White)
            }
        }

        state.errorMessage?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.95f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.85f)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "This video format/codec is not supported by the built-in player.",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(error, fontSize = 11.sp, maxLines = 3)
                    Button(onClick = {
                        // Retry from the current position (useful after a network drop);
                        // the error clears automatically once buffering succeeds.
                        controller?.prepare()
                        controller?.play()
                    }) {
                        Icon(Icons.Filled.Replay, null, modifier = Modifier.size(18.dp))
                        Text(" Retry", fontSize = 13.sp)
                    }
                    Button(onClick = { novaOpenExternally(context, filePath, isVideo = true) }) {
                        Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                        Text(" Open with external player", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/** Transient gesture feedback chip shown during volume/brightness/seek gestures. */
private data class GestureHud(
    val text: String,
    val fraction: Float?,
    val alignRight: Boolean
)
