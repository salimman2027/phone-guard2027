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
                if (prefs.isActiveHour() && !Usage.overTarget(ctx)) {
                    val pr = goAsync()
                    Alerts.hourly(ctx.applicationContext) { pr.finish() }
                } else Status.update(ctx)
            }
            Scheduler.ACTION_REPORT -> {
                Scheduler.scheduleReport(ctx)
                Alerts.report(ctx.applicationContext)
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
        Scheduler.scheduleReport(ctx)
        if (p.inSession()) Scheduler.scheduleEnd(ctx, ((p.sessionEnd - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0))
        Status.update(ctx)
    }
}

/** زراير +10 / +15 / +30 في إشعار انتهاء المهلة */
class ExtendReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Speaker.stop()
        Sound.cancelVibration(ctx)
        if (intent.getBooleanExtra("silence", false)) return
        if (intent.getBooleanExtra("bank", false)) { Bank.use(ctx.applicationContext); return }
        val m = intent.getIntExtra("m", 0)
        if (m > 0) Alerts.extend(ctx.applicationContext, m)
    }
}

/** احتياطي لو خدمة الإشعارات مش شغالة: يلقط المكالمات الواردة برضه */
class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        RingPlayer.onCallStateString(ctx, intent.getStringExtra(TelephonyManager.EXTRA_STATE))
    }
}
