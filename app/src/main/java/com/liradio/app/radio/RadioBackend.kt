package com.liradio.app.radio

import com.liradio.app.model.Band
import com.liradio.app.model.RadioMode

/** 播放目标：频率 + 可选的本地缓存文件 / 网络流地址 */
data class PlayTarget(
    val band: Band,
    val frequencyKhz: Int,
    val cachedFile: String? = null,
    val streamUrl: String? = null
)

/** 所有收音后端共用的接口，UI 不关心底层是射频芯片还是音频文件 */
interface RadioBackend {
    val mode: RadioMode

    /** 当前设备/环境是否具备使用该后端的条件 */
    fun isAvailable(): Boolean

    /** 后台预缓冲：提前拉流并囤积音频但不出声，点播放时可秒开。默认空实现，硬件后端无需支持 */
    fun prepare(target: PlayTarget, volume: Int) {}

    fun play(target: PlayTarget, volume: Int)

    fun stop()

    fun setVolume(volume: Int)

    fun onError(listener: (String) -> Unit)

    fun release()
}
