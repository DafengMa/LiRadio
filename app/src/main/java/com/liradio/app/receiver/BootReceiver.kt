package com.liradio.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.liradio.app.data.StationRepository
import com.liradio.app.timer.TimerScheduler
import kotlinx.coroutines.runBlocking

/** 开机后恢复用户设置的定时任务 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.LOCKED_BOOT_COMPLETED"
        ) return

        runCatching {
            runBlocking {
                val repository = StationRepository.get(context)
                // 必须等磁盘设置真正加载完，否则读到的是默认关闭状态
                repository.awaitReady()
                val settings = repository.settingsSnapshot()
                if (settings.timerEnabled) {
                    val scheduler = TimerScheduler(context)
                    scheduler.schedule(TimerScheduler.ACTION_PLAY, settings.startTime, settings.timerRepeat)
                    scheduler.schedule(TimerScheduler.ACTION_STOP, settings.stopTime, settings.timerRepeat)
                }
            }
        }
    }
}
