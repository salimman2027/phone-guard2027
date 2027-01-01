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
    const val CHANNEL = "guard_alerts"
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
            ?: return "⚠️ «قراءة الإشعارات» مش متفعلة، فمش قادر أعد رسايل الواتس. افتح التطبيق وفعّلها."
        val sb = StringBuilder()
        if (s.messages == 0) sb.append("💬 مفيش رسايل واتس مستنية رد 👌")
        else {
            val names = s.names.take(5).joinToString("، ")
            val more = if (s.names.size > 5) " و${s.names.size - 5} غيرهم" else ""
            sb.append("💬 عندك ${s.messages} رسالة واتس من ${s.chats} محادثة لسه مارديتش عليها\n($names$more)")
        }
        if (s.others.isNotEmpty()) {
            val total = s.others.values.sum()
            val list = s.others.entries.sortedByDescending { it.value }.take(4)
                .joinToString("، ") { "${it.key} ${it.value}" }
            sb.append("\n🔔 وكمان $total إشعار تاني: $list")
        }
        return sb.toString()
    }

    /** تنبيه رأس الساعة */
    fun hourly(ctx: Context, test: Boolean = false, done: () -> Unit) {
        val prefs = Prefs(ctx)
        val mins = prefs.sessionMinutes
        val calls = Calls.line(ctx)?.let { "\n$it" } ?: ""
        val body = whatsappLine() + calls + "\n" + Usage.line(ctx) + "\n⏳ معاك $mins دقيقة بس تستخدم فيها الموبايل، وبعدها هنبهك تسيبه."
        post(ctx, if (test) "⏰ وقت الموبايل (تجربة)" else "⏰ وقت الموبايل", body)
        if (!test) {
            Bank.flushPaused(ctx)
            prefs.sessionEnd = System.currentTimeMillis() + mins * 60_000L
            Scheduler.scheduleEnd(ctx, mins)
            Status.update(ctx)
        }
        Sound.vibrate(ctx, Sound.HOURLY_PATTERN)
        // برّه فترة الصوت: اهتزاز وإشعار بس
        if (!test && (!prefs.isSoundHour() || Calls.inCall(ctx) || Nav.free())) {
            Handler(Looper.getMainLooper()).postDelayed({ done() }, Sound.HOURLY_PATTERN.sum() + 500)
            return
        }
        playThenFinish(ctx, R.raw.chime, done)
    }

    /** تنبيه انتهاء الربع ساعة */
    fun end(ctx: Context, test: Boolean = false, done: () -> Unit) {
        val prefs = Prefs(ctx)
        if (!test) {
            prefs.sessionEnd = 0L
            Status.update(ctx)
            // الشاشة مقفولة أصلاً، أو انت في مكالمة = مفيش داعي للتنبيه
            if (!ctx.getSystemService(android.os.PowerManager::class.java).isInteractive || Calls.inCall(ctx) || Nav.free()) {
                done(); return
            }
        }
        val next = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }.get(Calendar.HOUR_OF_DAY)
        val nextText = if (prefs.isActiveHour(next)) "التنبيه الجاي الساعة $next:00" else "نشوفك بكرة الساعة ${prefs.fromHour}:00"
        val (ext, extMin) = Usage.extToday(ctx)
        val extText = if (ext > 0) "\n⏱️ مددت النهارده $ext مرة ($extMin دقيقة)" else ""
        post(ctx, "⛔ خلصت المهلة — سيب الموبايل", "من فضلك اترك الموبايل 🙏\n${Usage.line(ctx)}$extText\n$nextText", withExtend = true)
        // اهتزاز + صوت بيقول «من فضلك اترك الموبايل» بدل النغمة
        Sound.vibrate(ctx, Sound.END_PATTERN)
        if (Sound.dndOn(ctx)) {
            Handler(Looper.getMainLooper()).postDelayed({ done() }, Sound.END_PATTERN.sum() + 500)
            return
        }
        Speaker.say(ctx, "من فضلك، اترك الموبايل", done = done)
    }

    private fun playThenFinish(ctx: Context, res: Int, done: () -> Unit) {
        val once = AtomicBoolean(false)
        val finish: () -> Unit = { if (once.compareAndSet(false, true)) done() }
        // في وضع عدم الإزعاج (اجتماع): اهتزاز بس من غير صوت
        if (Sound.dndOn(ctx)) { finish(); return }
        Sound.play(ctx, res, onDone = finish)
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 8_000)
    }

    /** تمديد وقت الاستخدام (بيتحسب عليك) */
    fun extend(ctx: Context, minutes: Int) {
        Speaker.stop()
        Sound.cancelVibration(ctx)
        val p = Prefs(ctx)
        if (!p.enabled) { p.enabled = true; Scheduler.scheduleNextHourly(ctx) }
        val now = System.currentTimeMillis()
        p.sessionEnd = maxOf(now, p.sessionEnd) + minutes * 60_000L
        Scheduler.scheduleEndAt(ctx, p.sessionEnd)
        Usage.recordExtension(ctx, minutes)
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        Status.update(ctx)
    }

    /** تقرير آخر اليوم */
    fun report(ctx: Context) {
        val now = System.currentTimeMillis()
        Usage.snapshotTarget(ctx, now)
        val d = Usage.day(ctx, now)
        val ok = d.usageSec <= d.targetMin * 60L
        val diff = kotlin.math.abs(d.targetMin * 60L - d.usageSec)
        val verdict = if (ok) "✅ حققت الهدف! وفّرت ${Usage.dur(diff)} 👏" else "❌ ما حققتش الهدف — زودت ${Usage.dur(diff)}"
        val ext = if (d.ext > 0) "\n⏱️ مددت ${d.ext} مرة (${d.extMin} دقيقة)" else "\n⏱️ ما مددتش ولا مرة 👌"
        post(
            ctx, "📊 تقرير النهارده",
            "📱 استخدامك الفعلي: ${Usage.dur(d.usageSec)}\n🎯 الهدف: ${Usage.dur(d.targetMin * 60L)}\n$verdict$ext",
            id = 101
        )
        Sound.vibrate(ctx, Sound.HOURLY_PATTERN)
    }

    private fun post(ctx: Context, title: String, body: String, withExtend: Boolean = false, id: Int = NOTIF_ID) {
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
        if (withExtend) {
            // أي لمسة على الإشعار (فتحه أو مسحه) تسكّت الصوت
            val silenceOpen = PendingIntent.getActivity(
                ctx, 7, Intent(ctx, MainActivity::class.java).putExtra("silence", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val silenceSwipe = PendingIntent.getBroadcast(
                ctx, 8, Intent(ctx, ExtendReceiver::class.java).putExtra("silence", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            n.setContentIntent(silenceOpen).setDeleteIntent(silenceSwipe)
            for (m in listOf(10, 15, 30)) {
                val i = Intent(ctx, ExtendReceiver::class.java).putExtra("m", m)
                val pi = PendingIntent.getBroadcast(ctx, 50 + m, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                n.addAction(0, "+$m د", pi)
            }
        }
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(id, n.build())
        } catch (_: SecurityException) {
        }
    }
}
