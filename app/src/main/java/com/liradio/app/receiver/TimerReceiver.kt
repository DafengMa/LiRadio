package com.liradio.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.liradio.app.service.RadioPlaybackService
import com.liradio.app.timer.TimerScheduler

/** 接收定时开启 / 定时关闭的闹钟广播 */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = when (intent.action) {
            TimerScheduler.ACTION_PLAY -> RadioPlaybackService.ACTION_PLAY
            TimerScheduler.ACTION_STOP -> RadioPlaybackService.ACTION_STOP
            else -> return
        }
        val service = Intent(context, RadioPlaybackService::class.java).setAction(action)
        runCatching { context.startForegroundService(service) }
            .onFailure { runCatching { context.startService(service) } }
    }
}
