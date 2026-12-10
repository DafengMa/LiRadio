package com.liradio.app.radio

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.liradio.app.model.Band
import com.liradio.app.model.RadioMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EngineState(
    val playing: Boolean = false,
    val band: Band = Band.FM,
    val frequencyKhz: Int = 98_600,
    val volume: Int = 70,
    val mode: RadioMode = RadioMode.HARDWARE,
    val hardwareAvailable: Boolean = false,
    val stationName: String? = null,
    val error: String? = null
)

/** 全局播放引擎：UI 与前台服务共用同一个实例 */
object RadioEngine {

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var audioManager: AudioManager? = null
    private var backend: RadioBackend? = null
    private var activeMode: RadioMode? = null
    private var hardwareChecked = false
    private var hardwareUsable = false
    private var lastVolumeIndex = -1
    private val releaseHandler = Handler(Looper.getMainLooper())
    private val releaseRunnable = Runnable { releaseInternal() }

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        // 硬件能力只检测一次，避免每次播放都走系统服务与反射
        hardwareUsable = runCatching { SystemTunerBackend(requireContext()).isAvailable() }
            .getOrDefault(false)
        hardwareChecked = true
        _state.value = _state.value.copy(hardwareAvailable = hardwareUsable)
    }

    /**
     * 后台预缓冲：提前拉流囤音频，不改变播放状态、不弹错误。
     * 由 UI 在进入界面/切换电台时调用，让点播放时能够秒开。
     */
    fun prepare(target: PlayTarget, mode: RadioMode, volume: Int) {
        // 播放中不预缓冲，避免切换电台时误暂停正在播放的音频
        if (_state.value.playing) return
        if (mode == RadioMode.HARDWARE && !hardwareUsable) return
        releaseHandler.removeCallbacks(releaseRunnable)
        init(appContext ?: return)
        val selected = ensureBackend(mode) ?: return
        try {
            selected.prepare(target, volume)
        } catch (t: Throwable) {
            // 预缓冲失败完全静默，绝不影响用户当前界面
        }
    }

    fun play(target: PlayTarget, mode: RadioMode, volume: Int, stationName: String? = null) {
        releaseHandler.removeCallbacks(releaseRunnable)
        init(appContext ?: return)
        val selected = ensureBackend(mode) ?: return
        selected.onError { message ->
            _state.value = _state.value.copy(playing = false, error = message)
        }
        try {
            selected.play(target, volume)
            applySystemVolume(volume)
            _state.value = _state.value.copy(
                playing = true,
                band = target.band,
                frequencyKhz = target.frequencyKhz,
                volume = volume,
                mode = mode,
                stationName = stationName,
                error = null
            )
        } catch (t: Throwable) {
            selected.stop()
            _state.value = _state.value.copy(
                playing = false,
                error = t.message ?: "启动播放失败"
            )
        }
    }

    /** 只在切换收音模式时重建后端；同模式复用播放器实例 */
    private fun ensureBackend(mode: RadioMode): RadioBackend? {
        val existing = backend
        releaseHandler.removeCallbacks(releaseRunnable)
        if (existing != null && activeMode == mode) return existing

        existing?.runCatching { stop(); release() }
        if (!hardwareChecked) init(appContext ?: return null)
        val selected: RadioBackend = when (mode) {
            RadioMode.HARDWARE -> {
                if (!hardwareUsable) {
                    _state.value = _state.value.copy(
                        playing = false,
                        error = "当前设备未授予系统收音权限，无法使用硬件 FM/AM。请切换到「离线缓存」模式。"
                    )
                    return null
                }
                SystemTunerBackend(requireContext())
            }
            else -> MediaRadioBackend(requireContext())
        }
        backend = selected
        activeMode = mode
        return selected
    }

    fun stop() {
        // 先暂停保留快速恢复能力；30 秒内不再播放则彻底释放音频线程
        backend?.runCatching { stop() }
        _state.value = _state.value.copy(playing = false)
        releaseHandler.removeCallbacks(releaseRunnable)
        releaseHandler.postDelayed(releaseRunnable, 30_000L)
    }

    /** 立即彻底释放资源 */
    fun release() {
        releaseHandler.removeCallbacks(releaseRunnable)
        releaseInternal()
    }

    private fun releaseInternal() {
        backend?.runCatching { stop(); release() }
        backend = null
        activeMode = null
    }

    fun setVolume(volume: Int) {
        val v = volume.coerceIn(0, 100)
        backend?.setVolume(v)
        applySystemVolume(v)
        _state.value = _state.value.copy(volume = v)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun syncState(band: Band, frequencyKhz: Int, mode: RadioMode, volume: Int) {
        _state.value = _state.value.copy(
            band = band,
            frequencyKhz = frequencyKhz,
            mode = mode,
            volume = volume
        )
    }

    private fun applySystemVolume(volume: Int) {
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val index = ((max * volume) / 100f).toInt().coerceIn(if (volume > 0) 1 else 0, max)
        // 系统音量整数量化后相同就不重复下发，滑杆连续拖动时大幅减少 IPC
        if (index == lastVolumeIndex) return
        lastVolumeIndex = index
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) }
    }

    private fun requireContext(): Context =
        appContext ?: throw IllegalStateException("RadioEngine 尚未初始化")
}
