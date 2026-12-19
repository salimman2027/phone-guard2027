package com.salim.phoneguard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

object Alerts {
    private const val CHANNEL = "guard_alerts"
    private const val NOTIF_ID = 100

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "تنبيهات حارس الموبايل", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "تنبيه كل ساعة وتنبيه انتهاء وقت الاستخدام"
            setSound(null, null)      // الصوت بنشغله إحنا على قناة المنبه علشان يشتغل في الصامت
            enableVibration(false)    // والاهتزاز كمان
        }
        nm.createNotificationChannel(ch)
    }

    fun whatsappLine(): String {
        val s = WaListener.stats()
            ?: return "⚠️ فعّل «قراءة الإشعارات» من التطبيق علشان أقدر أعد رسايل الواتس."
        if (s.messages == 0) return "💬 مفيش رسايل واتس مستنية رد 👌"
        val names = s.names.take(5).joinToString("، ")
        val more = if (s.names.size > 5) " و${s.names.size - 5} غيرهم" else ""
        return "💬 عندك ${s.messages} رسالة واتس من ${s.chats} محادثة لسه مارديتش عليها\n($names$more)"
    }

    /** تنبيه رأس الساعة */
    fun hourly(ctx: Context, done: () -> Unit) {
        val prefs = Prefs(ctx)
        val mins = prefs.sessionMinutes
        val body = whatsappLine() + "\n⏳ معاك $mins دقيقة بس تستخدم فيها الموبايل، وبعدها هنبهك تسيبه."
        post(ctx, "⏰ وقت الموبايل", body)
        Scheduler.scheduleEnd(ctx, mins)
        Sound.vibrate(ctx, Sound.HOURLY_PATTERN)
        playThenFinish(ctx, R.raw.chime, done)
    }

    /** تنبيه انتهاء الربع ساعة */
    fun end(ctx: Context, done: () -> Unit) {
        val prefs = Prefs(ctx)
        val next = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }.get(Calendar.HOUR_OF_DAY)
        val nextText = if (prefs.isActiveHour(next)) "التنبيه الجاي الساعة $next:00" else "نشوفك بكرة الساعة ${prefs.fromHour}:00"
        post(ctx, "⛔ خلصت الـ ${prefs.sessionMinutes} دقيقة", "سيب الموبايل دلوقتي 🙏\n$nextText")
        Sound.vibrate(ctx, Sound.END_PATTERN)
        playThenFinish(ctx, R.raw.end_alert, done)
    }

    private fun playThenFinish(ctx: Context, res: Int, done: () -> Unit) {
        val once = AtomicBoolean(false)
        val finish: () -> Unit = { if (once.compareAndSet(false, true)) done() }
        Sound.play(ctx, res, onDone = finish)
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 8_000)
    }

    private fun post(ctx: Context, title: String, body: String) {
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
        }
    }
}
