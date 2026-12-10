package com.liradio.app.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.liradio.app.receiver.TimerReceiver
import java.util.Calendar

/** 定时开启 / 定时关闭广播 */
class TimerScheduler(private val context: Context) {

    companion object {
        const val ACTION_PLAY = "com.liradio.app.action.TIMER_PLAY"
        const val ACTION_STOP = "com.liradio.app.action.TIMER_STOP"
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedule(action: String, time: String, repeatDaily: Boolean) {
        val intent = Intent(context, TimerReceiver::class.java).setAction(action)
        val requestCode = if (action == ACTION_PLAY) 1001 else 1002
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pi = PendingIntent.getBroadcast(context, requestCode, intent, flags)
        val trigger = nextOccurrence(time)

        // Android 12+ 精确闹钟需要用户授权；没有权限时降级，保证闹钟仍会触发
        val canScheduleExact =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (repeatDaily) {
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                trigger,
                AlarmManager.INTERVAL_DAY,
                pi
            )
        } else if (canScheduleExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        }
    }

    fun cancel(action: String) {
        val requestCode = if (action == ACTION_PLAY) 1001 else 1002
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val intent = Intent(context, TimerReceiver::class.java).setAction(action)
        alarmManager.cancel(PendingIntent.getBroadcast(context, requestCode, intent, flags))
    }

    fun cancelAll() {
        cancel(ACTION_PLAY)
        cancel(ACTION_STOP)
    }

    private fun nextOccurrence(time: String): Long {
        val parts = time.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
