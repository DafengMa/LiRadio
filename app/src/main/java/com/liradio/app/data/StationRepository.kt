package com.liradio.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.liradio.app.model.Band
import com.liradio.app.model.BandSpec
import com.liradio.app.model.RadioMode
import com.liradio.app.model.Station
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

private val Context.liradioPrefs: DataStore<Preferences> by preferencesDataStore("liradio_prefs")

private object Keys {
    val FAVORITES = stringSetPreferencesKey("favorites")
    val CUSTOM = stringSetPreferencesKey("custom_stations")
    val CACHED = stringSetPreferencesKey("cached_keys")
    val VOLUME = intPreferencesKey("volume")
    val BAND = stringPreferencesKey("band")
    val FM_FREQ = intPreferencesKey("fm_freq")
    val AM_FREQ = intPreferencesKey("am_freq")
    val MODE = stringPreferencesKey("mode")
    val START_TIME = stringPreferencesKey("start_time")
    val STOP_TIME = stringPreferencesKey("stop_time")
    val TIMER_ENABLED = booleanPreferencesKey("timer_enabled")
    val TIMER_REPEAT = booleanPreferencesKey("timer_repeat")
}

data class Settings(
    val band: Band = Band.FM,
    val fmFreq: Int = 98_600,
    val amFreq: Int = 900,
    val volume: Int = 70,
    val mode: RadioMode = RadioMode.HARDWARE,
    val startTime: String = "07:00",
    val stopTime: String = "23:00",
    val timerEnabled: Boolean = false,
    val timerRepeat: Boolean = false,
    val cachedKeys: Set<String> = emptySet()
) {
    fun currentFrequency(): Int = if (band == Band.FM) fmFreq else amFreq
}

/**
 * 电台与设置仓库。
 *
 * 性能设计：所有读写先命中内存 StateFlow，界面刷新零磁盘 IO；
 * 持久化统一走 debounce 合并，拖动滑杆时只在停手后写一次盘。
 */
@OptIn(FlowPreview::class)
class StationRepository private constructor(private val context: Context) {

    private val prefs = context.liradioPrefs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(Settings())
    val settingsFlow: StateFlow<Settings> = _settings.asStateFlow()

    private val _favorites = MutableStateFlow<List<Station>>(emptyList())
    val favoritesFlow: StateFlow<List<Station>> = _favorites.asStateFlow()

    private val _customStations = MutableStateFlow<List<Station>>(emptyList())
    val customStationsFlow: StateFlow<List<Station>> = _customStations.asStateFlow()

    /** 合并写盘信号：连续操作时只保留最后一次状态 */
    private val persistSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 初始化完成信号：开机广播等场景必须等设置真正加载完再读取 */
    private val ready = CompletableDeferred<Unit>()

    init {
        scope.launch {
            runCatching {
                val p = prefs.data.first()
                _settings.value = Settings(
                    band = runCatching { Band.valueOf(p[Keys.BAND] ?: "FM") }.getOrDefault(Band.FM),
                    fmFreq = p[Keys.FM_FREQ] ?: 98_600,
                    amFreq = p[Keys.AM_FREQ] ?: 900,
                    volume = (p[Keys.VOLUME] ?: 70).coerceIn(0, 100),
                    mode = runCatching { RadioMode.valueOf(p[Keys.MODE] ?: "HARDWARE") }
                        .getOrDefault(RadioMode.HARDWARE),
                    startTime = p[Keys.START_TIME] ?: "07:00",
                    stopTime = p[Keys.STOP_TIME] ?: "23:00",
                    timerEnabled = p[Keys.TIMER_ENABLED] ?: false,
                    timerRepeat = p[Keys.TIMER_REPEAT] ?: false,
                    cachedKeys = p[Keys.CACHED] ?: emptySet()
                )
                _favorites.value = (p[Keys.FAVORITES] ?: emptySet()).mapNotNull(Station::decode)
                _customStations.value = (p[Keys.CUSTOM] ?: emptySet()).mapNotNull(Station::decode)
            }
            // 无论加载成功与否都放行，避免开机等待方永久挂起
            ready.complete(Unit)
        }
        persistSignal
            .debounce(200L)
            .onEach { persistNow() }
            .launchIn(scope)
    }

    /** 等待设置从磁盘加载完成（开机广播、进程冷启动等场景使用） */
    suspend fun awaitReady() {
        ready.await()
    }

    /** 同步读取，供播放服务零延迟使用 */
    fun settingsSnapshot(): Settings = _settings.value

    /** 同步读取全部已知电台，避免服务多次读取 DataStore */
    fun knownStationsSnapshot(): List<Station> =
        _favorites.value + _customStations.value + BandSpec.defaultPresets

    private fun requestPersist() {
        persistSignal.tryEmit(Unit)
    }

    private suspend fun persistNow() {
        val s = _settings.value
        val favorites = _favorites.value.map(Station::encode).toSet()
        val custom = _customStations.value.map(Station::encode).toSet()
        prefs.edit { p ->
            p[Keys.BAND] = s.band.name
            p[Keys.FM_FREQ] = s.fmFreq
            p[Keys.AM_FREQ] = s.amFreq
            p[Keys.VOLUME] = s.volume
            p[Keys.MODE] = s.mode.name
            p[Keys.START_TIME] = s.startTime
            p[Keys.STOP_TIME] = s.stopTime
            p[Keys.TIMER_ENABLED] = s.timerEnabled
            p[Keys.TIMER_REPEAT] = s.timerRepeat
            p[Keys.FAVORITES] = favorites
            p[Keys.CUSTOM] = custom
            p[Keys.CACHED] = s.cachedKeys
        }
    }

    fun toggleFavorite(station: Station) {
        val current = _favorites.value
        _favorites.value = if (current.any { it.key == station.key }) {
            current.filterNot { it.key == station.key }
        } else {
            current + station
        }
        requestPersist()
    }

    fun addCustomStation(station: Station) {
        _customStations.value = _customStations.value.filterNot { it.key == station.key } + station
        if (_favorites.value.none { it.key == station.key }) {
            _favorites.value = _favorites.value + station
        }
        requestPersist()
    }

    fun removeCustomStation(station: Station) {
        _customStations.value = _customStations.value.filterNot { it.key == station.key }
        _favorites.value = _favorites.value.filterNot { it.key == station.key }
        requestPersist()
    }

    fun setBand(band: Band) {
        _settings.value = _settings.value.copy(band = band)
        requestPersist()
    }

    fun setFrequency(band: Band, khz: Int) {
        val value = BandSpec.snap(band, khz)
        val s = _settings.value
        _settings.value = if (band == Band.FM) {
            s.copy(band = band, fmFreq = value)
        } else {
            s.copy(band = band, amFreq = value)
        }
        requestPersist()
    }

    fun setVolume(volume: Int) {
        _settings.value = _settings.value.copy(volume = volume.coerceIn(0, 100))
        requestPersist()
    }

    fun setMode(mode: RadioMode) {
        _settings.value = _settings.value.copy(mode = mode)
        requestPersist()
    }

    fun setTimer(enabled: Boolean, start: String, stop: String, repeat: Boolean) {
        _settings.value = _settings.value.copy(
            timerEnabled = enabled,
            startTime = start,
            stopTime = stop,
            timerRepeat = repeat
        )
        requestPersist()
    }

    fun cacheDir(): File = File(context.filesDir, "liradio_cache").apply { mkdirs() }

    fun cachedFileFor(station: Station): File? {
        val f = File(cacheDir(), "${station.band.name}_${station.frequencyKhz}.mp3")
        return f.takeIf { it.exists() && it.length() > 0 }
    }

    /** 下载电台流到本地，供离线模式播放。返回本地文件。 */
    suspend fun cacheStation(
        station: Station,
        onProgress: (Int) -> Unit = {}
    ): File? {
        val url = station.streamUrl ?: return null
        return withContext(Dispatchers.IO) {
            val target = File(cacheDir(), "${station.band.name}_${station.frequencyKhz}.mp3")
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                }
                connection.connect()
                if (connection.responseCode !in 200..299) return@withContext null
                val total = connection.contentLength
                val input = connection.inputStream
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                // 直播流没有终点，最多缓存约 16MB（64kbps 约 35 分钟），避免无限下载
                val maxBytes = 16L * 1024 * 1024
                var lastReported = -2
                FileOutputStream(target).use { out ->
                    while (downloaded < maxBytes) {
                        val want = minOf(buffer.size.toLong(), maxBytes - downloaded).toInt()
                        val read = input.read(buffer, 0, want)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0) {
                            ((downloaded * 100) / total).toInt()
                        } else {
                            ((downloaded * 100) / maxBytes).toInt()
                        }
                        // 进度节流：每变化 2% 才通知界面，避免频繁重组
                        if (percent >= lastReported + 2) {
                            lastReported = percent
                            onProgress(percent.coerceIn(0, 99))
                        }
                    }
                }
                input.close()
                onProgress(100)
                val s = _settings.value
                _settings.value = s.copy(cachedKeys = s.cachedKeys + station.key)
                requestPersist()
                target
            } catch (t: Throwable) {
                target.delete()
                null
            } finally {
                connection?.disconnect()
            }
        }
    }

    suspend fun deleteCache(station: Station) {
        withContext(Dispatchers.IO) {
            cachedFileFor(station)?.delete()
            val s = _settings.value
            _settings.value = s.copy(cachedKeys = s.cachedKeys - station.key)
            requestPersist()
        }
    }

    companion object {
        @Volatile
        private var instance: StationRepository? = null

        fun get(context: Context): StationRepository =
            instance ?: synchronized(this) {
                instance ?: StationRepository(context.applicationContext).also { instance = it }
            }
    }
}
