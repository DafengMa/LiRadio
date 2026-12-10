package com.liradio.app.radio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import com.liradio.app.model.RadioMode
import java.io.File

/**
 * 基于单一 ExoPlayer 的播放后端（最简可靠架构）。
 *
 * 【重要教训】曾尝试"双播放器 + 共享缓存预热"方案，搬运播放器也开启音频焦点管理，
 * 与主播放器争抢焦点导致网络直播完全无声；并发写缓存也会冲突。已彻底废弃。
 * 现在：一个播放器、一条播放路径，play() 一律完整 setMediaItem + prepare + playWhenReady=true，
 * 这是唯一经过验证"一定能出声"的可靠路径。秒开靠提前调用 play（UI 层），不靠预缓冲。
 *
 * 针对公网流首包慢、供速低、易超时的优化只保留低风险的：
 *  - 读超时 30s、连接超时 15s、跟随重定向
 *  - 起播阈值 1s（尽快出声）、缓冲 min 8s / max 60s、rebuffer 恢复 4s
 *  - 直播流自动静默重连（指数退避），本地文件循环播放
 */
@UnstableApi
class MediaRadioBackend(context: Context) : RadioBackend {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var player: ExoPlayer? = null
    private var currentSource: String? = null
    private var wantPlaying = false
    private var isLive = false
    private var released = false
    private var retryCount = 0
    private var currentVolume = 70
    private var errorListener: (String) -> Unit = {}
    private var playGeneration = 0

    init {
        // 构造时创建唯一播放器并预热渲染器，首次播放不等待初始化
        mainHandler.post {
            if (!released && player == null) player = createPlayer()
        }
    }

    override val mode: RadioMode get() = RadioMode.NETWORK

    override fun isAvailable(): Boolean = true

    override fun onError(listener: (String) -> Unit) {
        errorListener = listener
    }

    /** 不做预缓冲：双播放器预热方案已证明会导致无声。真正秒开请提前调用 play() 或用离线缓存。 */
    override fun prepare(target: PlayTarget, volume: Int) {
        // 仅确保播放器实例已创建（渲染器预热），不拉流、不碰媒体源。
        mainHandler.post {
            if (!released && player == null) player = createPlayer()
        }
    }

    override fun play(target: PlayTarget, volume: Int) {
        val cached = target.cachedFile?.takeIf { File(it).exists() }
        val source = cached ?: target.streamUrl
        if (source.isNullOrBlank()) {
            errorListener("该电台既没有本地缓存也没有网络地址，请先下载缓存")
            return
        }
        isLive = cached == null
        currentVolume = volume.coerceIn(0, 100)
        wantPlaying = true
        retryCount = 0
        val gen = ++playGeneration
        mainHandler.post {
            if (released || gen != playGeneration) return@post
            val exo = player ?: createPlayer().also { player = it }
            exo.volume = currentVolume / 100f
            startPlayback(exo, source, playWhenReady = true)
        }
    }

    /** 唯一播放路径：完整重建媒体源。playWhenReady 在 prepare 之前设置，保证一定出声。 */
    private fun startPlayback(exo: ExoPlayer, source: String, playWhenReady: Boolean) {
        currentSource = source
        val uri = if (isLive) Uri.parse(source) else Uri.fromFile(File(source))
        if (exo.playbackState != Player.STATE_IDLE) exo.stop()
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.repeatMode = if (isLive) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        exo.playWhenReady = playWhenReady
        exo.prepare()
    }

    private fun createPlayer(): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 60_000, 1_000, 4_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("LiRadio/1.0")
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(
            dataSourceFactory, DefaultExtractorsFactory()
        )
        return ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { it.addListener(playerListener) }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                retryCount = 0
            } else if (playbackState == Player.STATE_ENDED && wantPlaying && isLive) {
                scheduleReconnect("直播流已结束")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (wantPlaying) scheduleReconnect(error.message ?: "播放出错")
        }
    }

    /** 静默指数退避重连，连续失败 6 次才提示用户 */
    private fun scheduleReconnect(reason: String) {
        if (!wantPlaying || released) return
        mainHandler.removeCallbacks(reconnectRunnable)
        if (retryCount >= 6) {
            wantPlaying = false
            errorListener("网络不稳定，已停止自动重连（$reason）。请检查网络或换一个电台。")
            return
        }
        val delay = (400L shl minOf(retryCount, 4)).coerceAtMost(6_400L)
        retryCount++
        mainHandler.postDelayed(reconnectRunnable, delay)
    }

    private val reconnectRunnable = Runnable {
        if (!wantPlaying || released) return@Runnable
        val exo = player ?: return@Runnable
        val src = currentSource ?: return@Runnable
        startPlayback(exo, src, playWhenReady = true)
    }

    override fun stop() {
        wantPlaying = false
        playGeneration++
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.post { player?.playWhenReady = false }
    }

    override fun setVolume(volume: Int) {
        currentVolume = volume.coerceIn(0, 100)
        mainHandler.post { player?.volume = currentVolume / 100f }
    }

    override fun release() {
        if (released) return
        released = true
        wantPlaying = false
        playGeneration++
        retryCount = 0
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.post {
            player?.runCatching { release() }
            player = null
            currentSource = null
        }
    }
}
