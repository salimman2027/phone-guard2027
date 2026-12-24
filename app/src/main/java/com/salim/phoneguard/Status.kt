package com.salim.phoneguard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Locale

/** إشعار ثابت بيوضح الحارس في أنهي وضع وفاضل كام */
object Status {
    private const val CHANNEL = "guard_status"
    private const val ID = 200

    enum class Mode { OFF, SESSION, WAITING, NIGHT, DONE }

    fun mode(ctx: Context): Mode {
        val p = Prefs(ctx)
        if (!p.enabled) return Mode.OFF
        if (p.inSession()) return Mode.SESSION
        if (Usage.overTarget(ctx)) return Mode.DONE
        // لو التنبيه الجاي بعد أكتر من ساعة يبقى إحنا برة المواعيد
        return if (p.nextAlertAt() - System.currentTimeMillis() > 61 * 60_000L) Mode.NIGHT else Mode.WAITING
    }

    fun hhmm(t: Long): String = SimpleDateFormat("h:mm a", Locale("ar")).format(t)

    fun update(ctx: Context) {
        val app = ctx.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)
        val p = Prefs(app)
        val m = mode(app)
        if (m == Mode.OFF) {
            nm.cancel(ID); return
        }
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "حالة الحارس", NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null); enableVibration(false); setShowBadge(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            app, 1, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        when (m) {
            Mode.SESSION -> b.setContentTitle("🟢 وقت الاستخدام شغال — فاضل:")
                .setContentText("بيخلص الساعة ${hhmm(p.sessionEnd)}")
                .setWhen(p.sessionEnd).setShowWhen(true)
                .setUsesChronometer(true).setChronometerCountDown(true)
            Mode.WAITING -> {
                val n = p.nextAlertAt()
                b.setContentTitle("⏳ سيب الموبايل — التنبيه الجاي بعد:")
                    .setContentText("الساعة ${hhmm(n)}")
                    .setWhen(n).setShowWhen(true)
                    .setUsesChronometer(true).setChronometerCountDown(true)
            }
            Mode.DONE -> b.setContentTitle("🎯 خلصت وقتك النهارده")
                .setContentText("مفيش تنبيهات تاني لحد بكرة")
            Mode.NIGHT -> b.setContentTitle("🌙 برة المواعيد")
                .setContentText("التنبيهات هتبدأ الساعة ${hhmm(p.nextAlertAt())}")
            else -> {}
        }
        try {
            nm.notify(ID, b.build())
        } catch (_: SecurityException) {
        }
    }
}
