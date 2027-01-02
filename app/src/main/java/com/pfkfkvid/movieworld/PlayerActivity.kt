package com.pfkfkvid.movieworld

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.abs

class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: return finish()
        val title = intent.getStringExtra("title").orEmpty()

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val exo = ExoPlayer.Builder(this).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            seekTo(savedInstanceState?.getLong("position") ?: 0L)
            prepare()
            playWhenReady = true
        }
        player = exo
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { PlayerScreen(exo, title) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        player?.let { outState.putLong("position", it.currentPosition) }
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        fun open(context: Context, url: String, title: String) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java).putExtra("url", url).putExtra("title", title)
            )
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms.coerceAtLeast(0)) / 1000
    val tail = "%02d:%02d".format(s / 60 % 60, s % 60)
    return if (s >= 3600) "${s / 3600}:$tail" else tail
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerScreen(player: ExoPlayer, title: String) {
    val activity = androidx.compose.ui.platform.LocalContext.current as PlayerActivity
    val audio = remember { activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var resize by remember { mutableStateOf(0) }
    var speed by remember { mutableStateOf(1f) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var scrub by remember { mutableStateOf<Long?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var showSpeed by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val modes = listOf(
        "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
        "Fill" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
        "Zoom" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    )

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "This video could not be played (${e.errorCodeName})."
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            playing = player.playWhenReady
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(300)
        }
    }
    LaunchedEffect(hint) {
        if (hint != null) { delay(900); hint = null }
    }
    BackHandler(enabled = locked) { hint = "Screen is locked" }

    fun seekBy(ms: Long) {
        val max = if (player.duration > 0) player.duration else Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0, max))
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false; this.player = player } },
            update = { it.resizeMode = modes[resize].second },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer
        Box(
            Modifier.fillMaxSize()
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = { offset ->
                            if (!locked) {
                                val forward = offset.x > size.width / 2
                                seekBy(if (forward) 10_000 else -10_000)
                                hint = if (forward) "+10s" else "-10s"
                            }
                        }
                    )
                }
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    var horizontal: Boolean? = null
                    var left = true
                    var volume = 0f
                    var brightness = 0.5f
                    var target = 0L
                    detectDragGestures(
                        onDragStart = { start ->
                            horizontal = null
                            left = start.x < size.width / 2
                            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                            brightness = activity.window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                            target = player.currentPosition
                        },
                        onDragEnd = { if (horizontal == true) player.seekTo(target); scrub = null },
                        onDragCancel = { scrub = null }
                    ) { change, drag ->
                        change.consume()
                        val isHorizontal = horizontal ?: (abs(drag.x) > abs(drag.y)).also { horizontal = it }
                        if (isHorizontal) {
                            // A full-width swipe moves 2 minutes.
                            target = (target + (drag.x / size.width * 120_000).toLong())
                                .coerceIn(0, player.duration.coerceAtLeast(0))
                            scrub = target
                            hint = clock(target)
                        } else if (left) {
                            brightness = (brightness - drag.y / size.height).coerceIn(0.02f, 1f)
                            activity.window.attributes = activity.window.attributes.also { it.screenBrightness = brightness }
                            hint = "Brightness ${(brightness * 100).toInt()}%"
                        } else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            volume = (volume - drag.y / size.height * max).coerceIn(0f, max.toFloat())
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume.toInt(), 0)
                            hint = "Volume ${(volume / max * 100).toInt()}%"
                        }
                    }
                }
        )

        hint?.let {
            Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center)
                .background(Color(0xAA000000)).padding(14.dp))
        }
        error?.let {
            Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center)
                .background(Color(0xDD000000)).padding(16.dp))
        }

        if (locked) {
            if (controls) {
                Button(onClick = { locked = false }, modifier = Modifier.align(Alignment.CenterStart).padding(16.dp)) {
                    Text("Unlock")
                }
            }
        } else if (controls) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0x99000000)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { activity.finish() }) { Text("Back") }
                Text(title, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(scrub ?: position), color = Color.White)
                    Slider(
                        value = (scrub ?: position).toFloat().coerceIn(0f, duration.toFloat()),
                        onValueChange = { scrub = it.toLong() },
                        onValueChangeFinished = { scrub?.let { player.seekTo(it) }; scrub = null },
                        valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(clock(duration), color = Color.White)
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        player.playWhenReady = !player.playWhenReady
                        playing = player.playWhenReady
                    }) { Text(if (playing) "Pause" else "Play") }
                    TextButton(onClick = { seekBy(-10_000) }) { Text("-10s") }
                    TextButton(onClick = { seekBy(10_000) }) { Text("+10s") }
                    Box {
                        TextButton(onClick = { showSpeed = true }) { Text("${speed}x") }
                        DropdownMenu(expanded = showSpeed, onDismissRequest = { showSpeed = false }) {
                            listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { value ->
                                DropdownMenuItem(text = { Text("${value}x") }, onClick = {
                                    speed = value
                                    player.setPlaybackSpeed(value)
                                    showSpeed = false
                                })
                            }
                        }
                    }
                    TextButton(onClick = { resize = (resize + 1) % modes.size }) { Text(modes[resize].first) }
                    TextButton(onClick = { showTracks = true }) { Text("Audio / Subtitles") }
                    TextButton(onClick = { locked = true }) { Text("Lock") }
                }
            }
        }
    }

    if (showTracks) TrackDialog(player) { showTracks = false }
}

@Composable
private fun TrackDialog(player: ExoPlayer, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Audio / Subtitles") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(C.TRACK_TYPE_AUDIO to "Audio", C.TRACK_TYPE_TEXT to "Subtitles").forEach { (type, name) ->
                    Text(name)
                    val groups = player.currentTracks.groups.filter { it.type == type }
                    if (groups.isEmpty()) Text("Not available in this video")
                    if (type == C.TRACK_TYPE_TEXT && groups.isNotEmpty()) {
                        TextButton(onClick = {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(type, true).build()
                            onClose()
                        }) { Text("Off") }
                    }
                    var number = 0
                    groups.forEach { group ->
                        for (i in 0 until group.length) {
                            if (!group.isTrackSupported(i)) continue
                            number++
                            val format = group.getTrackFormat(i)
                            val label = format.label ?: format.language ?: "Track $number"
                            TextButton(onClick = {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(type, false)
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                    .build()
                                onClose()
                            }) { Text(if (group.isTrackSelected(i)) "$label (selected)" else label) }
                        }
                    }
                }
            }
        }
    )
}
