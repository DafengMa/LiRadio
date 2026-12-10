package com.liradio.app.model

/** LiRadio 支持的三种收音来源 */
enum class RadioMode(val label: String, val description: String) {
    HARDWARE(
        "硬件收音",
        "直接驱动手机 FM/AM 射频芯片，完全不依赖网络。需要系统签名权限或已 root 的设备。"
    ),
    OFFLINE_CACHE(
        "离线缓存",
        "播放提前下载好的电台音频，飞行模式下也能听。需先联网缓存一次。"
    ),
    NETWORK(
        "网络直播",
        "实时播放网络电台流，音质稳定但必须联网。"
    )
}
