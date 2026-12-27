package dev.tidebox.app.ui.viewer

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.MusicOff
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import dev.tidebox.app.R
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.design.MorphIllustration
import dev.tidebox.app.ui.design.formatDuration
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.DetailsRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Streams video and audio with Media3 (Range requests, bearer token via the
 * shared OkHttp client), with the app's own controls: a play button that
 * morphs between circle and rounded square, ten-second skips and a seek bar.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerScreen(nav: AppNavigator, fileId: String) {
    val graph = nav.graph
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val haptics = rememberHaptics()
    var item by remember(fileId) { mutableStateOf<FileItem?>(FileOpener.known[fileId]) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(fileId) {
        if (item == null) {
            try {
                item = apiCall { graph.api().file(fileId) }.item.also { FileOpener.known[it.id] = it }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                error = e.userMessage(context)
            }
        }
    }

    val player = remember {
        val dataSource = OkHttpDataSource.Factory(graph.apiProvider.okHttp)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    var chrome by remember { mutableStateOf(true) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val cause = e.cause
                error = when {
                    cause is HttpDataSource.InvalidResponseCodeException ->
                        contextRes.getString(R.string.viewer_play_error_http, cause.responseCode)
                    e.errorCode in UNSUPPORTED_FORMAT_ERRORS -> contextRes.getString(R.string.viewer_play_error_format)
                    // 2xxx are the input/output (network) errors of Media3.
                    e.errorCode in 2000..2999 || e.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ->
                        contextRes.getString(R.string.viewer_play_error_network)
                    else -> contextRes.getString(R.string.viewer_play_error)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) chrome = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(item) {
        val it = item ?: return@LaunchedEffect
        val session = graph.sessions.current ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(session.absolute(graph.downloader.contentPath(it))))
        player.prepare()
        player.playWhenReady = true
    }
    // Position of the seek bar (the player has no callback for it).
    LaunchedEffect(player) {
        while (true) {
            if (!seeking) position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.takeIf { it > 0 } ?: 0L
            delay(250)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }

    val current = item
    val isAudio = current?.isAudio == true
    // Video controls hide by themselves while playing; audio keeps them.
    LaunchedEffect(chrome, playing, isAudio) {
        if (chrome && playing && !isAudio) {
            delay(3000)
            chrome = false
        }
    }
    val showChrome = chrome || isAudio || !playing

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { chrome = !chrome }) },
    ) {
        if (isAudio) {
            // The name is already in the top bar: only the illustration here.
            if (error == null) {
                Box(Modifier.fillMaxSize().padding(bottom = 200.dp), contentAlignment = Alignment.Center) {
                    MorphIllustration(Icons.Outlined.MusicNote, diameter = 200.dp)
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        keepScreenOn = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    }
                },
                update = { view -> view.player = player },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (buffering && error == null && current != null) {
            LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp), color = Color.White)
        }

        AnimatedVisibility(showChrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Top: back, title, save and details.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = nav::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                    }
                    Text(
                        current?.name ?: "",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (current != null) {
                        IconButton(onClick = { nav.opener.saveToDevice(current) }) {
                            Icon(Icons.Outlined.Download, stringResource(R.string.action_download), tint = Color.White)
                        }
                        IconButton(onClick = { nav.navigate(DetailsRoute(current.id)) }) {
                            Icon(Icons.Outlined.Info, stringResource(R.string.action_details), tint = Color.White)
                        }
                    }
                }

                // Centre: skip back, play/pause, skip forward.
                if (current != null && error == null) {
                    Row(
                        Modifier.align(Alignment.Center).then(if (isAudio) Modifier.padding(top = 220.dp) else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { haptics.tick(); player.seekBack() }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Filled.Replay10, stringResource(R.string.player_back_10), tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                        val corner by animateIntAsState(
                            if (playing) 30 else 50,
                            MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "play-shape",
                        )
                        Box(
                            Modifier
                                .size(84.dp)
                                .clip(RoundedCornerShape(corner))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable {
                                    haptics.tick()
                                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                                    if (player.isPlaying) player.pause() else player.play()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                stringResource(if (playing) R.string.player_pause else R.string.player_play),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(44.dp),
                            )
                        }
                        IconButton(onClick = { haptics.tick(); player.seekForward() }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Filled.Forward10, stringResource(R.string.player_forward_10), tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                }

                // Bottom: seek bar with elapsed and total time.
                if (duration > 0 && error == null) {
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                            .navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
                    ) {
                        val shown = if (seeking) seekValue else position.toFloat()
                        Slider(
                            value = shown.coerceIn(0f, duration.toFloat()),
                            onValueChange = {
                                seeking = true
                                seekValue = it
                            },
                            onValueChangeFinished = {
                                player.seekTo(seekValue.toLong())
                                position = seekValue.toLong()
                                seeking = false
                            },
                            valueRange = 0f..duration.toFloat(),
                            colors = SliderDefaults.colors(
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                        )
                        Row(Modifier.fillMaxWidth()) {
                            Text(formatDuration(shown / 1000.0), color = Color.White, style = MaterialTheme.typography.labelMedium)
                            Box(Modifier.weight(1f))
                            Text(formatDuration(duration / 1000.0), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Error: no controls, a plain message and another app to try.
        error?.let { message ->
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (isAudio) Icons.Outlined.MusicOff else Icons.Outlined.VideocamOff,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    message,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (current != null) {
                    Button(onClick = { nav.opener.openWith(current) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.viewer_open_with))
                    }
                }
            }
        }
    }
}

/** Media3 errors meaning this phone has no decoder for the file's format. */
private val UNSUPPORTED_FORMAT_ERRORS = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
)
