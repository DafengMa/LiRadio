package com.liradio.app.model

import java.util.Locale

/** 调频 / 调幅 */
enum class Band(val shortLabel: String, val fullLabel: String) {
    FM("FM", "调频"),
    AM("AM", "调幅")
}

/**
 * 一个电台。frequencyKhz 统一用 kHz 存储：
 * FM 98.6MHz -> 98600 kHz；AM 900kHz -> 900 kHz
 */
data class Station(
    val id: String = frequencyKey(Band.FM, 98600),
    val name: String,
    val band: Band,
    val frequencyKhz: Int,
    val streamUrl: String? = null,
    val cachedFile: String? = null
) {
    val displayFrequency: String
        get() = if (band == Band.FM) {
            String.format(Locale.getDefault(), "%.1f", frequencyKhz / 1000.0)
        } else {
            frequencyKhz.toString()
        }

    val unit: String get() = if (band == Band.FM) "MHz" else "kHz"

    val key: String get() = frequencyKey(band, frequencyKhz)

    companion object {
        fun frequencyKey(band: Band, khz: Int): String = "${band.name}:$khz"

        /** 持久化编码：name|band|freq|url */
        fun encode(station: Station): String = listOf(
            station.name.replace("|", ""),
            station.band.name,
            station.frequencyKhz.toString(),
            station.streamUrl ?: ""
        ).joinToString("|")

        fun decode(raw: String): Station? = runCatching {
            val p = raw.split("|")
            if (p.size < 3) return@runCatching null
            Station(
                name = p[0],
                band = Band.valueOf(p[1]),
                frequencyKhz = p[2].toInt(),
                streamUrl = p.getOrNull(3)?.takeIf { it.isNotEmpty() }
            )
        }.getOrNull()
    }
}

/** 中国地区常用调频 / 中波频段范围与步进 */
object BandSpec {
    fun range(band: Band): IntRange = when (band) {
        Band.FM -> 87_500..108_000
        Band.AM -> 531..1_602
    }

    fun step(band: Band): Int = when (band) {
        Band.FM -> 100
        Band.AM -> 9
    }

    fun clamp(band: Band, khz: Int): Int = khz.coerceIn(range(band))

    /** 对齐到合法步进，并限制在频段内 */
    fun snap(band: Band, khz: Int): Int {
        val r = range(band)
        val s = step(band)
        val lower = r.first
        val snapped = lower + ((khz - lower) / s) * s
        return snapped.coerceIn(r)
    }

    fun shift(band: Band, khz: Int, steps: Int): Int = snap(band, khz + step(band) * steps)

    /**
     * 预置电台：频率为常见调谐演示值，streamUrl 为公开网络广播流。
     * 网络流来自公开电台目录，可能随运营商/地区变化而失效，用户可在「自定义」里替换地址。
     */
    val defaultPresets: List<Station> = listOf(
        Station(
            name = "音乐之声", band = Band.FM, frequencyKhz = 90_000,
            streamUrl = "https://lhttp.qtfm.cn/live/1260/64k.mp3"
        ),
        Station(
            name = "都市生活", band = Band.FM, frequencyKhz = 94_100,
            streamUrl = "https://lhttp.qtfm.cn/live/1736/64k.mp3"
        ),
        Station(
            name = "新闻综合", band = Band.FM, frequencyKhz = 98_600,
            streamUrl = "https://lhttp.qtfm.cn/live/1220/64k.mp3"
        ),
        Station(
            name = "交通之声", band = Band.FM, frequencyKhz = 101_700,
            streamUrl = "https://lhttp.qtfm.cn/live/1262/64k.mp3"
        ),
        Station(
            name = "城市音乐", band = Band.FM, frequencyKhz = 103_500,
            streamUrl = "https://lhttp.qtfm.cn/live/20567/64k.mp3"
        ),
        Station(
            name = "新闻广播", band = Band.AM, frequencyKhz = 540,
            streamUrl = "https://lhttp.qtfm.cn/live/339/64k.mp3"
        ),
        Station(
            name = "经济广播", band = Band.AM, frequencyKhz = 720,
            streamUrl = "https://lhttp.qtfm.cn/live/1668/64k.mp3"
        ),
        Station(
            name = "文艺广播", band = Band.AM, frequencyKhz = 900,
            streamUrl = "https://lhttp.qtfm.cn/live/1670/64k.mp3"
        ),
        Station(
            name = "交通广播", band = Band.AM, frequencyKhz = 1_170,
            streamUrl = "https://lhttp.qtfm.cn/live/336/64k.mp3"
        )
    )
}
