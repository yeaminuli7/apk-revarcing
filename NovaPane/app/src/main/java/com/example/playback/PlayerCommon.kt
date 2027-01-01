package com.example.playback

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

/** Snapshot of everything the player UIs need, refreshed from the controller. */
data class PlaybackUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val currentIndex: Int = 0,
    val itemCount: Int = 0,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleEnabled: Boolean = false,
    val playbackSpeed: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val artworkData: ByteArray? = null,
    val isEnded: Boolean = false,
    val errorMessage: String? = null
)

/**
 * URI for any supported source: local file path, `content://`, `file://`,
 * or a streaming URL (`http://` / `https://` — MP4, HLS `.m3u8`, DASH `.mpd`, …).
 */
fun novaMediaUri(path: String): Uri =
    if (path.contains("://")) {
        Uri.parse(path)
    } else {
        File(path).toUri()
    }

/** True when [path] is a plain local filesystem path (not a URI/URL). */
private fun isPlainLocalPath(path: String): Boolean = !path.contains("://")

/**
 * Reads embedded metadata (title/artist/album + cover art) from a local
 * media file. Cheap metadata-only work; every failure falls back to nulls
 * so an exotic file can never break playlist loading.
 */
private fun novaEmbeddedMetadata(path: String): Triple<String?, String?, ByteArray?> {
    if (!isPlainLocalPath(path)) return Triple(null, null, null)
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        Triple(
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            retriever.embeddedPicture
        )
    } catch (_: Exception) {
        Triple(null, null, null)
    } finally {
        runCatching { retriever.release() }
    }
}

fun novaMediaItem(path: String, title: String, extractMetadata: Boolean = true): MediaItem {
    val (artist, album, artwork) =
        if (extractMetadata) novaEmbeddedMetadata(path) else Triple(null, null, null)
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setDisplayTitle(title)
    artist?.let { metadata.setArtist(it) }
    album?.let { metadata.setAlbumTitle(it) }
    artwork?.let { metadata.setArtworkData(it) }
    return MediaItem.Builder()
        .setUri(novaMediaUri(path))
        .setMediaMetadata(metadata.build())
        .build()
}

/**
 * Loads [paths] into the controller unless the same playlist/file is already
 * loaded (e.g. re-entering the screen while background playback continues —
 * in that case it simply resumes instead of restarting from zero).
 */
fun MediaController.loadPlaylistOnce(
    paths: List<String>,
    names: List<String>,
    startPath: String
) {
    if (paths.isEmpty()) return
    val startIndex = paths.indexOf(startPath).coerceAtLeast(0)
    val startUri = novaMediaUri(paths[startIndex])
    val alreadyLoaded = mediaItemCount == paths.size &&
        currentMediaItem?.requestMetadata?.mediaUri == startUri
    if (!alreadyLoaded) {
        val items = paths.mapIndexed { index, path ->
            val title = names.getOrElse(index) { File(path).name }
            // Embedded-metadata reads are metadata-only but still per-file work:
            // do them for every item in short lists, otherwise only the start
            // item (notification artwork/tags for the rest stay filename-based).
            val extract = paths.size <= 20 || index == startIndex
            novaMediaItem(path, title, extractMetadata = extract)
        }
        setMediaItems(items, startIndex, 0L)
        prepare()
    }
    play()
}

/**
 * Connects to [PlaybackService] and disconnects when the composable leaves.
 * Releasing the controller never stops the service player — background
 * playback continues (that is the whole point of the service).
 */
@Composable
fun rememberNovaMediaController(): MediaController? {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }

    // Android 13+: the media notification (background controls) needs this.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val permissionLauncher =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context.applicationContext, token).buildAsync()
        val listener = Runnable {
            runCatching { future.get() }.getOrNull()?.let { controller = it }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { MediaController.releaseFuture(future) }
            controller = null
        }
    }
    return controller
}

private fun MediaController.snapshot(connected: Boolean, error: String?): PlaybackUiState {
    val item = currentMediaItem
    val metadata = item?.mediaMetadata
    val duration = duration
    return PlaybackUiState(
        connected = connected,
        isPlaying = isPlaying,
        isBuffering = playbackState == Player.STATE_BUFFERING,
        positionMs = currentPosition.coerceAtLeast(0L),
        durationMs = if (duration == C.TIME_UNSET || duration < 0) 0L else duration,
        bufferedMs = bufferedPosition.coerceAtLeast(0L),
        currentIndex = currentMediaItemIndex,
        itemCount = mediaItemCount,
        title = metadata?.title?.toString()
            ?: metadata?.displayTitle?.toString()
            ?: item?.localConfiguration?.uri?.lastPathSegment,
        artist = metadata?.artist?.toString(),
        album = metadata?.albumTitle?.toString(),
        repeatMode = repeatMode,
        shuffleEnabled = shuffleModeEnabled,
        playbackSpeed = playbackParameters.speed,
        videoWidth = videoSize.width,
        videoHeight = videoSize.height,
        artworkData = metadata?.artworkData,
        isEnded = playbackState == Player.STATE_ENDED,
        errorMessage = error
    )
}

/** Observes a controller and keeps a [PlaybackUiState] snapshot up to date. */
@Composable
fun rememberPlaybackState(controller: MediaController?): PlaybackUiState {
    var state by remember(controller) { mutableStateOf(PlaybackUiState()) }
    var lastError by remember(controller) { mutableStateOf<String?>(null) }

    DisposableEffect(controller) {
        if (controller == null) {
            onDispose { }
        } else {
            fun refresh() {
                state = controller.snapshot(connected = true, error = lastError)
            }
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    // A successful (re)buffer clears any previous error — this is
                    // what makes the UI "Retry" button effective after a network drop.
                    if (playbackState == Player.STATE_READY) lastError = null
                    refresh()
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
                override fun onRepeatModeChanged(repeatMode: Int) = refresh()
                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refresh()
                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) = refresh()
                override fun onPlayerError(error: PlaybackException) {
                    lastError = error.message ?: "Playback error (${error.errorCodeName})"
                    refresh()
                }
            }
            controller.addListener(listener)
            refresh()
            onDispose { controller.removeListener(listener) }
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            delay(250)
            val active = controller ?: continue
            if (active.isPlaying || active.playbackState == Player.STATE_BUFFERING) {
                state = active.snapshot(connected = true, error = lastError)
            }
        }
    }
    return state
}

fun formatPlaybackTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** Seek slider with current/total time labels; drag updates are local until release. */
@Composable
fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var draggingValue by remember { mutableStateOf<Float?>(null) }
    val effectiveDuration = durationMs.coerceAtLeast(1L)
    val shownPosition = (draggingValue?.toLong() ?: positionMs).coerceIn(0, effectiveDuration)

    Column(modifier = modifier.fillMaxWidth()) {
        Slider(
            value = shownPosition.toFloat(),
            onValueChange = { draggingValue = it },
            onValueChangeFinished = {
                draggingValue?.let { onSeek(it.toLong().coerceIn(0, effectiveDuration)) }
                draggingValue = null
            },
            valueRange = 0f..effectiveDuration.toFloat(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        ) {
            Text(
                formatPlaybackTime(shownPosition),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (bufferedMs > positionMs && bufferedMs > 0) {
                Text(
                    "buffered ${formatPlaybackTime(bufferedMs)}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text("", modifier = Modifier.weight(1f))
            }
            Text(
                formatPlaybackTime(durationMs),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp
            )
        }
    }
}

/** Finds the hosting Activity from a Compose context (for fullscreen/PiP). */
fun novaFindActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** Hands the file to a system/external player — fallback for exotic codecs. */
fun novaOpenExternally(context: Context, path: String, isVideo: Boolean) {
    val uri = novaMediaUri(path)
    val cleanPath = path.substringBefore('?').substringBefore('#')
    val mime = when (cleanPath.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "aac", "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "3gp" -> "video/3gpp"
        "mov" -> "video/quicktime"
        else -> if (isVideo) "video/*" else "audio/*"
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (novaFindActivity(context) == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

// ---------------------------------------------------------------------------
// Gesture helpers: system music volume + window brightness (video player).
// ---------------------------------------------------------------------------

/** Current music-stream volume as a 0f..1f fraction. */
fun novaMusicVolumeFraction(context: Context): Float {
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.5f
    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return 0f
    return manager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
}

/** Sets the music-stream volume from a 0f..1f fraction (no UI shown). */
fun novaSetMusicVolume(context: Context, fraction: Float) {
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return
    val value = (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
    runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
}

/** Current window brightness override, or -1 when following the system setting. */
fun novaWindowBrightness(activity: Activity): Float = activity.window.attributes.screenBrightness

/** Overrides window brightness (0.01..1). Reset with [novaResetBrightness]. */
fun novaSetBrightness(activity: Activity, fraction: Float) {
    val params = activity.window.attributes
    params.screenBrightness = fraction.coerceIn(0.01f, 1f)
    activity.window.attributes = params
}

/** Removes the brightness override so the window follows the system setting again. */
fun novaResetBrightness(activity: Activity) {
    val params = activity.window.attributes
    params.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    activity.window.attributes = params
}
