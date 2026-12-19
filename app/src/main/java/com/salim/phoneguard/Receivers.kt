package com.salim.phoneguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        if (!prefs.enabled) return
        when (intent.action) {
            Scheduler.ACTION_HOURLY -> {
                Scheduler.scheduleNextHourly(ctx)
                if (prefs.isActiveHour()) {
                    val pr = goAsync()
                    Alerts.hourly(ctx.applicationContext) { pr.finish() }
                } else Status.update(ctx)
            }
            Scheduler.ACTION_END -> {
                val pr = goAsync()
                Alerts.end(ctx.applicationContext) { pr.finish() }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val p = Prefs(ctx)
        if (!p.enabled) return
        Scheduler.scheduleNextHourly(ctx)
        if (p.inSession()) Scheduler.scheduleEnd(ctx, ((p.sessionEnd - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0))
        Status.update(ctx)
    }
}

/** احتياطي لو خدمة الإشعارات مش شغالة: يلقط المكالمات الواردة برضه */
class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        RingPlayer.onCallStateString(ctx, intent.getStringExtra(TelephonyManager.EXTRA_STATE))
    }
}
