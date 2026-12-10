package com.liradio.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.liradio.app.R
import com.liradio.app.data.StationRepository
import com.liradio.app.model.Band
import com.liradio.app.model.RadioMode
import com.liradio.app.model.Station
import com.liradio.app.radio.EngineState
import com.liradio.app.radio.PlayTarget
import com.liradio.app.radio.RadioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 前台播放服务：保证后台与定时触发时仍能持续收音 */
class RadioPlaybackService : Service() {

    companion object {
        const val ACTION_PLAY = "com.liradio.app.action.PLAY"
        const val ACTION_STOP = "com.liradio.app.action.STOP"
        const val ACTION_TOGGLE = "com.liradio.app.action.TOGGLE"

        private const val CHANNEL_ID = "liradio_playback"
        private const val NOTIFICATION_ID = 1001
    }

    private data class NotificationKey(
        val playing: Boolean,
        val band: Band,
        val frequencyKhz: Int,
        val stationName: String?,
        val error: String?
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: StationRepository
    private var lastNotificationKey: NotificationKey? = null

    override fun onCreate() {
        super.onCreate()
        repository = StationRepository.get(this)
        RadioEngine.init(this)
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(RadioEngine.state.value))
        lastNotificationKey = notificationKey(RadioEngine.state.value)
        scope.launch {
            RadioEngine.state.collect { state -> updateNotification(state) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> play()
            ACTION_STOP -> {
                RadioEngine.stop()
                stopSelf()
            }
            ACTION_TOGGLE -> {
                if (RadioEngine.state.value.playing) {
                    RadioEngine.stop()
                    stopSelf()
                } else {
                    play()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // 服务意外销毁时停止残留播放，避免留下无通知的后台音频
        if (RadioEngine.state.value.playing) RadioEngine.stop()
        scope.cancel()
        super.onDestroy()
    }

    /** 读取内存快照，无磁盘 IO、无 Flow 解码延迟 */
    private fun play() {
        val settings = repository.settingsSnapshot()
        val freq = settings.currentFrequency()
        val station = repository.knownStationsSnapshot()
            .firstOrNull { it.band == settings.band && it.frequencyKhz == freq }
            ?: Station(name = "", band = settings.band, frequencyKhz = freq)
        val cached = repository.cachedFileFor(station)
        val target = when (settings.mode) {
            RadioMode.NETWORK -> PlayTarget(
                band = settings.band,
                frequencyKhz = freq,
                cachedFile = null,
                streamUrl = station.streamUrl ?: cached?.absolutePath
            )
            RadioMode.OFFLINE_CACHE -> PlayTarget(
                band = settings.band,
                frequencyKhz = freq,
                cachedFile = cached?.absolutePath,
                streamUrl = null
            )
            RadioMode.HARDWARE -> PlayTarget(
                band = settings.band,
                frequencyKhz = freq,
                cachedFile = cached?.absolutePath,
                streamUrl = station.streamUrl
            )
        }
        RadioEngine.play(target, settings.mode, settings.volume, station.name)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.notification_channel_desc) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: EngineState): android.app.Notification {
        val content = if (state.playing) {
            "正在播放 ${state.band.name} ${state.stationName ?: state.frequencyKhz}"
        } else {
            "LiRadio 已就绪"
        }
        val toggleLabel = if (state.playing) "暂停" else "播放"
        val toggleIcon = if (state.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radio)
            .setContentTitle("LiRadio")
            .setContentText(content)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(toggleIcon, toggleLabel, actionPendingIntent(ACTION_TOGGLE))
            .addAction(android.R.drawable.ic_delete, "停止", actionPendingIntent(ACTION_STOP))
            .build()
    }

    private fun notificationKey(state: EngineState) = NotificationKey(
        playing = state.playing,
        band = state.band,
        frequencyKhz = state.frequencyKhz,
        stationName = state.stationName,
        error = state.error
    )

    /** 只在播放状态或电台真正变化时刷新通知，避免拖动滑杆时的通知风暴 */
    private fun updateNotification(state: EngineState) {
        val key = notificationKey(state)
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun actionPendingIntent(action: String): PendingIntent {
        val intent = Intent(this, RadioPlaybackService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getService(this, action.hashCode(), intent, flags)
    }
}
