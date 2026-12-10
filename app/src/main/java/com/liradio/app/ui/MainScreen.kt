package com.liradio.app.ui

import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liradio.app.data.Settings
import com.liradio.app.data.StationRepository
import com.liradio.app.model.Band
import com.liradio.app.model.BandSpec
import com.liradio.app.model.RadioMode
import com.liradio.app.model.Station
import com.liradio.app.radio.PlayTarget
import com.liradio.app.radio.RadioEngine
import com.liradio.app.service.RadioPlaybackService
import com.liradio.app.timer.TimerScheduler
import com.liradio.app.ui.theme.LiRadioRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(repository: StationRepository, scheduler: TimerScheduler) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val settings by repository.settingsFlow.collectAsState(initial = Settings())
    val favorites by repository.favoritesFlow.collectAsState(initial = emptyList())
    val customStations by repository.customStationsFlow.collectAsState(initial = emptyList())
    val engine by RadioEngine.state.collectAsState()

    var showDonation by remember { mutableStateOf(false) }
    var showAddStation by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Int?>(null) }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    // 进程启动后校正闹钟：防止闹钟被系统清理，也避免开机时读到未加载的默认值
    LaunchedEffect(Unit) {
        repository.awaitReady()
        val s = repository.settingsSnapshot()
        if (s.timerEnabled) {
            scheduler.schedule(TimerScheduler.ACTION_PLAY, s.startTime, s.timerRepeat)
            scheduler.schedule(TimerScheduler.ACTION_STOP, s.stopTime, s.timerRepeat)
        } else {
            scheduler.cancelAll()
        }
    }

    LaunchedEffect(engine.error) {
        engine.error?.let {
            snackbar.showSnackbar(it)
            RadioEngine.clearError()
        }
    }

    LaunchedEffect(settings.band, settings.fmFreq, settings.amFreq, settings.mode, settings.volume) {
        RadioEngine.syncState(settings.band, settings.currentFrequency(), settings.mode, settings.volume)
    }

    // 预缓冲：停在某个频率/模式时，后台提前把音频拉下来囤好，点播放即秒开。
    // 拖动滑杆时频率连续变化，用 350ms 防抖，只在稳定后对目标电台预缓冲一次。
    LaunchedEffect(settings.band, settings.fmFreq, settings.amFreq, settings.mode, favorites, customStations) {
        delay(350)
        val s = repository.settingsSnapshot()
        if (s.mode == RadioMode.HARDWARE) return@LaunchedEffect
        val f = s.currentFrequency()
        val station = repository.knownStationsSnapshot()
            .firstOrNull { it.band == s.band && it.frequencyKhz == f }
            ?: return@LaunchedEffect
        val cached = repository.cachedFileFor(station)
        val target = when (s.mode) {
            RadioMode.NETWORK -> PlayTarget(
                s.band, f, null, station.streamUrl ?: cached?.absolutePath
            )
            RadioMode.OFFLINE_CACHE -> PlayTarget(s.band, f, cached?.absolutePath, null)
            RadioMode.HARDWARE -> return@LaunchedEffect
        }
        if (target.streamUrl == null && target.cachedFile == null) return@LaunchedEffect
        RadioEngine.prepare(target, s.mode, s.volume)
    }

    val freq = settings.currentFrequency()
    val freqText = remember(settings.band, freq) { formatFrequency(settings.band, freq) }
    val allKnown = remember(favorites, customStations) {
        favorites + customStations + BandSpec.defaultPresets
    }
    val currentStation = allKnown.firstOrNull { it.band == settings.band && it.frequencyKhz == freq }
    val stationName = currentStation?.name ?: "自定义频率"
    val isFavorite = favorites.any { it.band == settings.band && it.frequencyKhz == freq }
    // 缓存状态来自内存，界面不再做文件 IO
    val hasCache = Station.frequencyKey(settings.band, freq) in settings.cachedKeys

    fun startPlayback() {
        if (settings.mode == RadioMode.OFFLINE_CACHE && !hasCache) {
            message("当前频率没有本地缓存。请先联网缓存，或切换到硬件收音模式。")
            return
        }
        val intent = Intent(context, RadioPlaybackService::class.java).setAction(
            if (engine.playing) RadioPlaybackService.ACTION_STOP else RadioPlaybackService.ACTION_PLAY
        )
        if (engine.playing) {
            context.startService(intent)
        } else {
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }

    fun applyTimer(
        enabled: Boolean = settings.timerEnabled,
        start: String = settings.startTime,
        stop: String = settings.stopTime,
        repeat: Boolean = settings.timerRepeat
    ) {
        scope.launch {
            repository.setTimer(enabled, start, stop, repeat)
            if (enabled) {
                scheduler.schedule(TimerScheduler.ACTION_PLAY, start, repeat)
                scheduler.schedule(TimerScheduler.ACTION_STOP, stop, repeat)
            } else {
                scheduler.cancelAll()
            }
            snackbar.showSnackbar("定时任务已保存：${start} 开播 / ${stop} 停止")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Radio,
                            contentDescription = null,
                            tint = LiRadioRed,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "LiRadio",
                            color = LiRadioRed,
                            fontWeight = FontWeight.Black,
                            fontSize = 22.sp
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDonation = true }) {
                        Icon(
                            Icons.Default.AttachMoney,
                            contentDescription = "打赏作者",
                            tint = LiRadioRed
                        )
                    }
                }
            )
        }
    ) { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

                // ---------- 收音主机面板 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Band.entries.forEach { band ->
                                FilterChip(
                                    selected = settings.band == band,
                                    onClick = { repository.setBand(band) },
                                    label = { Text("${band.shortLabel} ${band.fullLabel}") }
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = stationName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = freqText,
                                fontSize = 56.sp,
                                fontWeight = FontWeight.Black,
                                color = LiRadioRed,
                                lineHeight = 60.sp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (settings.band == Band.FM) "MHz" else "kHz",
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }

                        val range = BandSpec.range(settings.band)
                        Slider(
                            value = freq.toFloat(),
                            onValueChange = { repository.setFrequency(settings.band, it.toInt()) },
                            valueRange = range.first.toFloat()..range.last.toFloat(),
                            steps = (((range.last - range.first) / BandSpec.step(settings.band)).toInt() - 1)
                                .coerceAtLeast(0)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            IconButton(onClick = {
                                repository.setFrequency(
                                    settings.band,
                                    BandSpec.shift(settings.band, freq, -1)
                                )
                            }) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "降低频率")
                            }
                            Text(
                                text = "步进 ${BandSpec.step(settings.band)} kHz",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(onClick = {
                                repository.setFrequency(
                                    settings.band,
                                    BandSpec.shift(settings.band, freq, 1)
                                )
                            }) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "升高频率")
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { startPlayback() },
                                modifier = Modifier.width(140.dp)
                            ) {
                                Text(if (engine.playing) "停止播放" else "开始播放")
                            }
                            Spacer(Modifier.width(14.dp))
                            IconButton(onClick = {
                                repository.toggleFavorite(
                                    currentStation ?: Station(
                                        name = stationName,
                                        band = settings.band,
                                        frequencyKhz = freq
                                    )
                                )
                            }) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = "收藏电台",
                                    tint = if (isFavorite) Color(0xFFF9A825) else LiRadioRed,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                }

                // ---------- 音量 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = LiRadioRed,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("音量 ${settings.volume}%", style = MaterialTheme.typography.titleLarge)
                        }
                        Slider(
                            value = settings.volume.toFloat(),
                            onValueChange = {
                                val v = it.toInt()
                                repository.setVolume(v)
                                RadioEngine.setVolume(v)
                            },
                            valueRange = 0f..100f
                        )
                    }
                }

                // ---------- 收音来源 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("收音来源", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        RadioMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.mode == mode,
                                onClick = { repository.setMode(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            RadioMode.HARDWARE -> if (engine.hardwareAvailable) "硬件收音（可用）" else "硬件收音（需系统权限）"
                                            RadioMode.OFFLINE_CACHE -> "离线缓存"
                                            RadioMode.NETWORK -> "网络直播"
                                        }
                                    )
                                },
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = settings.mode.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (hasCache) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "当前频率已有本地缓存 · 飞行模式可听",
                                color = Color(0xFF2E7D32),
                                fontSize = 12.sp
                            )
                        }
                        if (currentStation?.streamUrl != null) {
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    val station = currentStation
                                    scope.launch {
                                        downloadProgress = 0
                                        val file = repository.cacheStation(station) { downloadProgress = it }
                                        downloadProgress = null
                                        message(
                                            if (file != null) "缓存完成，飞行模式下也能收听" else "缓存失败，请检查网络或流地址"
                                        )
                                    }
                                },
                                enabled = downloadProgress == null
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(downloadProgress?.let { "下载中 $it%" } ?: "下载到本地（供离线收听）")
                            }
                        }
                    }
                }

                // ---------- 收藏 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("我的收藏", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(10.dp))
                        if (favorites.isEmpty()) {
                            Text(
                                "还没有收藏。点击播放面板右侧的星标即可收藏当前频率。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(favorites, key = { it.key }) { station ->
                                    FilterChip(
                                        selected = station.band == settings.band && station.frequencyKhz == freq,
                                        onClick = {
                                            repository.setBand(station.band)
                                            repository.setFrequency(station.band, station.frequencyKhz)
                                            RadioEngine.stop()
                                        },
                                        label = { Text("${station.name} ${station.displayFrequency}") }
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------- 预置 / 自定义电台 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("预置电台", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { showAddStation = true }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("自定义")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(BandSpec.defaultPresets, key = { it.key }) { station ->
                                FilterChip(
                                    selected = station.band == settings.band && station.frequencyKhz == freq,
                                    onClick = {
                                        repository.setBand(station.band)
                                        repository.setFrequency(station.band, station.frequencyKhz)
                                    },
                                    label = { Text("${station.name} ${station.displayFrequency}") }
                                )
                            }
                        }
                        if (customStations.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("自定义电台", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(customStations, key = { it.key }) { station ->
                                    FilterChip(
                                        selected = station.band == settings.band && station.frequencyKhz == freq,
                                        onClick = {
                                            repository.setBand(station.band)
                                            repository.setFrequency(station.band, station.frequencyKhz)
                                        },
                                        label = { Text("${station.name} ${station.displayFrequency}") }
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------- 定时播放 / 停止 ----------
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("定时播放 / 停止", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.weight(1f))
                            Switch(
                                checked = settings.timerEnabled,
                                onCheckedChange = { applyTimer(enabled = it) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "开始 ${settings.startTime}   ·   停止 ${settings.stopTime}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
                        ) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "未获精确闹钟权限，定时可能延迟数分钟",
                                color = Color(0xFFF9A825),
                                fontSize = 12.sp
                            )
                            TextButton(onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            }) { Text("去授权") }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = {
                                showTimePicker(context, settings.startTime) { applyTimer(start = it) }
                            }) { Text("设置开始时间") }
                            Button(onClick = {
                                showTimePicker(context, settings.stopTime) { applyTimer(stop = it) }
                            }) { Text("设置停止时间") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = settings.timerRepeat,
                                onCheckedChange = { applyTimer(repeat = it) }
                            )
                            Text("每天重复")
                        }
                    }
                }

                // ---------- 打赏 ----------
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDonation = true },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Favorite,
                            contentDescription = null,
                            tint = LiRadioRed,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("打赏作者", color = LiRadioRed, fontWeight = FontWeight.Bold)
                            Text("点击支持作者", fontSize = 12.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Text("›", fontSize = 26.sp, color = LiRadioRed)
                    }
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showDonation) DonationDialog { showDonation = false }

    if (showAddStation) {
        AddStationDialog(
            defaultBand = settings.band,
            onDismiss = { showAddStation = false },
            onConfirm = { station ->
                repository.addCustomStation(station)
                showAddStation = false
                message("已添加并收藏：${station.name}")
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddStationDialog(
    defaultBand: Band,
    onDismiss: () -> Unit,
    onConfirm: (Station) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var band by remember { mutableStateOf(defaultBand) }
    var frequency by remember { mutableStateOf(if (defaultBand == Band.FM) "98.6" else "900") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加自定义电台") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("电台名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    Band.entries.forEach {
                        FilterChip(
                            selected = band == it,
                            onClick = { band = it },
                            label = { Text(it.shortLabel) },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = frequency,
                    onValueChange = { frequency = it },
                    label = { Text(if (band == Band.FM) "频率 MHz（如 98.6）" else "频率 kHz（如 900）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("音频流地址（可选，用于下载离线缓存）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = frequency.toDoubleOrNull() ?: return@TextButton
                val khz = if (band == Band.FM) (value * 1000).toInt() else value.toInt()
                if (name.isBlank()) return@TextButton
                onConfirm(
                    Station(
                        name = name.trim(),
                        band = band,
                        frequencyKhz = BandSpec.snap(band, khz),
                        streamUrl = url.trim().takeIf { it.isNotBlank() }
                    )
                )
            }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun showTimePicker(context: Context, initial: String, onPicked: (String) -> Unit) {
    val parts = initial.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
    val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    TimePickerDialog(
        context,
        { _, h, m -> onPicked(String.format(Locale.getDefault(), "%02d:%02d", h, m)) },
        hour,
        minute,
        true
    ).show()
}

private fun formatFrequency(band: Band, khz: Int): String =
    if (band == Band.FM) String.format(Locale.getDefault(), "%.1f", khz / 1000.0) else khz.toString()
