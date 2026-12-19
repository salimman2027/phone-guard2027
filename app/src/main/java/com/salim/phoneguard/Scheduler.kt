package com.salim.phoneguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object Scheduler {
    const val ACTION_HOURLY = "com.salim.phoneguard.HOURLY"
    const val ACTION_END = "com.salim.phoneguard.END"

    /** التنبيه الجاي على رأس الساعة الجاية */
    fun scheduleNextHourly(ctx: Context) {
        val cal = Calendar.getInstance().apply {
            add(Calendar.HOUR_OF_DAY, 1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        setExact(ctx, cal.timeInMillis, ACTION_HOURLY, 1)
    }

    fun scheduleEnd(ctx: Context, minutes: Int) {
        setExact(ctx, System.currentTimeMillis() + minutes * 60_000L, ACTION_END, 2)
    }

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(pi(ctx, ACTION_HOURLY, 1))
        am.cancel(pi(ctx, ACTION_END, 2))
    }

    fun canExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    private fun pi(ctx: Context, action: String, code: Int): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setExact(ctx: Context, at: Long, action: String, code: Int) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = pi(ctx, action, code)
        if (canExact(ctx)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }
}
