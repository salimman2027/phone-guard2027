package com.salim.phoneguard

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * رصيد الوقت: المهلة بتتحسب والشاشة مفتوحة بس.
 * لو قفلت الموبايل في نص المهلة، الباقي بيتحفظ لك وتقدر تستخدمه بعدين.
 */
object Bank {
    private const val NOTIF_ID = 102
    private const val RESUME_WINDOW = 2 * 60_000L   // لو رجعت قبل دقيقتين المهلة تكمل عادي

    private fun sp(ctx: Context): android.content.SharedPreferences {
        Usage.refresh(ctx)
        return ctx.applicationContext.getSharedPreferences("bank", Context.MODE_PRIVATE)
    }

    /** الرصيد بالثواني (بيتصفّر كل يوم) */
    fun balanceSec(ctx: Context): Long {
        val s = sp(ctx)
        if (s.getString("day", "") != Usage.dayKey()) return 0L
        return s.getLong("sec", 0L)
    }

    private fun setBalance(ctx: Context, sec: Long) {
        sp(ctx).edit().putString("day", Usage.dayKey()).putLong("sec", sec.coerceAtLeast(0)).apply()
    }

    private fun addToBank(ctx: Context, sec: Long) {
        if (sec < 60) return
        setBalance(ctx, balanceSec(ctx) + sec)
    }

    /** الشاشة اتقفلت: نوقف عداد المهلة */
    fun onScreenOff(ctx: Context) {
        val p = Prefs(ctx)
        if (!p.enabled || !p.inSession()) return
        val remaining = p.sessionEnd - System.currentTimeMillis()
        sp(ctx).edit().putLong("pausedRem", remaining).putLong("pausedAt", System.currentTimeMillis()).apply()
        p.sessionEnd = 0L
        Scheduler.cancelEnd(ctx)
        Status.update(ctx)
    }

    /** فتحت القفل: نكمل المهلة أو نحفظ الباقي رصيد */
    fun onUnlock(ctx: Context) {
        if (Nav.free()) return   // الخرايط شغالة: المهلة تفضل واقفة
        val s = sp(ctx)
        val rem = s.getLong("pausedRem", 0L)
        val at = s.getLong("pausedAt", 0L)
        s.edit().remove("pausedRem").remove("pausedAt").apply()
        val p = Prefs(ctx)
        if (rem > 0 && p.enabled && !p.inSession()) {
            if (System.currentTimeMillis() - at < RESUME_WINDOW) {
                p.sessionEnd = System.currentTimeMillis() + rem
                Scheduler.scheduleEndAt(ctx, p.sessionEnd)
                Status.update(ctx)
                return
            }
            addToBank(ctx, rem / 1000)
        }
        notifyIfAny(ctx)
    }

    /** التنبيه بتاع الساعة بدأ مهلة جديدة: أي باقي متوقف يتحفظ رصيد */
    fun flushPaused(ctx: Context) {
        val s = sp(ctx)
        val rem = s.getLong("pausedRem", 0L)
        if (rem > 0) addToBank(ctx, rem / 1000)
        s.edit().remove("pausedRem").remove("pausedAt").apply()
    }

    fun minutes(ctx: Context): Int = (balanceSec(ctx) / 60).toInt()

    /** استخدم الرصيد (مش بيتحسب تمديد) */
    fun use(ctx: Context) {
        Speaker.stop()
        Sound.cancelVibration(ctx)
        val sec = balanceSec(ctx)
        if (sec <= 0) return
        val p = Prefs(ctx)
        if (!p.enabled) { p.enabled = true; Scheduler.scheduleNextHourly(ctx) }
        p.sessionEnd = maxOf(System.currentTimeMillis(), p.sessionEnd) + sec * 1000
        Scheduler.scheduleEndAt(ctx, p.sessionEnd)
        setBalance(ctx, 0)
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        Status.update(ctx)
    }

    private fun notifyIfAny(ctx: Context) {
        val m = minutes(ctx)
        if (m <= 0 || Prefs(ctx).inSession()) return
        Alerts.ensureChannel(ctx)
        val usePi = PendingIntent.getBroadcast(
            ctx, 90, Intent(ctx, ExtendReceiver::class.java).putExtra("bank", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, Alerts.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("💰 ليك $m دقيقة قديمة")
            .setContentText("ده وقت من حقك ما استخدمتوش. تحب تستخدمه دلوقتي؟")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "✅ استخدم الـ $m دقيقة", usePi)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (_: SecurityException) {}
    }
}
