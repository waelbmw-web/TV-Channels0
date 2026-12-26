package com.example.tvchannels

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    channel: Channel,
    menuVisible: Boolean,
    onShowMenu: () -> Unit,
    onStep: (Int) -> Unit,
    onFail: (Channel) -> Unit = {}
) {
    val context = LocalContext.current
    // ذاكرة مؤقتة أكبر: تقلل التقطيع في البثوث غير المستقرة
    val player = remember {
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(20_000, 60_000, 3_000, 6_000)
                    .build()
            )
            .build()
            .apply { playWhenReady = true }
    }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val retries = remember { intArrayOf(0) }
    // [0] عدد التقطعات، [1] تجاهل التحميل الناتج عن التقديم، [2] بدأ التشغيل فعلاً
    val stalls = remember { intArrayOf(0, 0, 0) }
    var buffering by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val currentChannel by rememberUpdatedState(channel)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_BUFFERING && stalls[2] == 1) {
                    if (stalls[1] == 1) stalls[1] = 0
                    else {
                        // تقطع متكرر: اخفض الجودة تدريجياً (إن وفّرت القناة أكثر من جودة)
                        stalls[0]++
                        val h = when { stalls[0] >= 5 -> 480; stalls[0] >= 2 -> 720; else -> 0 }
                        if (h > 0) player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon().setMaxVideoSize(Int.MAX_VALUE, h).build()
                    }
                }
                if (state == Player.STATE_READY) {
                    stalls[1] = 0
                    stalls[2] = 1
                    errorText = null
                    retries[0] = 0
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) stalls[1] = 1
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // تأخرنا عن البث المباشر: عد إليه فوراً
                    player.seekToDefaultPosition()
                    player.prepare()
                } else if (retries[0] < 3) {
                    // إعادة اتصال تلقائية قبل الاستسلام
                    retries[0]++
                    errorText = null
                    buffering = true
                    handler.postDelayed({
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                    }, 2_000)
                } else {
                    errorText = "هذه القناة لا تعمل حالياً، جرّب قناة أخرى"
                    buffering = false
                    onFail(currentChannel)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(channel.url) {
        errorText = null
        buffering = true
        retries[0] = 0
        stalls.fill(0)
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon().clearVideoSizeConstraints().build()
        handler.removeCallbacksAndMessages(null)
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(10_000)
            .setUserAgent(
                channel.userAgent
                    ?: "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
            )
        channel.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        val source = DefaultMediaSourceFactory(http)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))
            .createMediaSource(
                MediaItem.Builder()
                    .setUri(channel.url)
                    // ابتعد عن حافة البث المباشر ليتكوّن مخزون يمتص بطء الشبكة
                    .setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(35_000).build()
                    )
                    .apply { if (channel.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                    .build()
            )
        player.setMediaSource(source)
        player.prepare()
        player.play()

        // مراقب التجمّد: 15 ثانية تحميل متواصل = إعادة اتصال، ثم الرابط البديل
        var waited = 0
        var reconnects = 0
        while (true) {
            delay(1_000)
            if (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady) waited++ else waited = 0
            if (waited >= 15) {
                waited = 0
                reconnects++
                if (reconnects >= 2 && currentChannel.alts.isNotEmpty()) {
                    onFail(currentChannel)
                    break
                }
                player.stop()
                player.seekToDefaultPosition()
                player.prepare()
            }
        }
    }
    // اسم القناة: يظهر عند تغيير القناة أو إخفاء القائمة، ثم يتلاشى بعد 5 ثوانٍ
    var titleVisible by remember { mutableStateOf(true) }
    LaunchedEffect(channel.key, menuVisible) {
        titleVisible = true
        if (!menuVisible) {
            delay(5_000)
            titleVisible = false
        }
    }
    // عند إخفاء القائمة يعود التركيز إلى الفيديو ليلتقط زر OK
    LaunchedEffect(menuVisible) {
        if (!menuVisible) {
            delay(80)
            runCatching { focus.requestFocus() }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(
                if (!menuVisible) Modifier
                    .focusRequester(focus)
                    .focusTarget()
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.nativeKeyEvent.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                            AndroidKeyEvent.KEYCODE_ENTER,
                            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> { onShowMenu(); true }
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                player.seekTo(player.currentPosition + 10_000); true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                            AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                                player.seekTo(maxOf(0L, player.currentPosition - 10_000)); true
                            }
                            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                if (player.isPlaying) player.pause() else player.play(); true
                            }
                            AndroidKeyEvent.KEYCODE_CHANNEL_UP,
                            AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
                            AndroidKeyEvent.KEYCODE_DPAD_UP -> { onStep(1); true }
                            AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
                            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { onStep(-1); true }
                            else -> false
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onShowMenu() }
                else Modifier
            )
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                }
            }
        )

        if (!menuVisible) AnimatedVisibility(
            visible = titleVisible,
            enter = fadeIn(tween(300)),
            exit = fadeOut(tween(1_000)),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            Text(
                text = channel.name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(16.dp)
                    .background(Color(0x99000000))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        if (channel.radio) Text(
            "📻\n" + channel.name,
            color = Color.White,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(24.dp)
        )

        if (buffering && errorText == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        errorText?.let {
            Text(
                it,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xAA000000))
                    .padding(16.dp)
            )
        }
    }
}
