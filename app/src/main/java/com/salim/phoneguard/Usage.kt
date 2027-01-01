package com.salim.phoneguard

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DayRec(val day: String, val label: String, val usageSec: Long, val targetMin: Int, val ext: Int, val extMin: Int)

/**
 * حساب وقت الاستخدام الفعلي: من أول ما تفتح قفل الموبايل لحد ما الشاشة تقفل.
 * وكمان عدد مرات التمديد والهدف اليومي.
 */
object Usage {
    /** اليوم بيبدأ من ساعة بداية التنبيهات (مثلاً 8 الصبح) مش من 12 بالليل */
    @Volatile private var startHour = 0

    fun refresh(ctx: Context) { startHour = Prefs(ctx).fromHour }

    private fun sp(ctx: Context): android.content.SharedPreferences {
        refresh(ctx)
        return ctx.applicationContext.getSharedPreferences("usage", Context.MODE_PRIVATE)
    }

    /** بداية "اليوم" اللي الوقت t تبعه */
    fun dayStart(t: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = t
            set(Calendar.HOUR_OF_DAY, startHour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis > t) c.add(Calendar.DAY_OF_YEAR, -1)
        return c.timeInMillis
    }

    private fun nextDayStart(t: Long): Long =
        Calendar.getInstance().apply { timeInMillis = dayStart(t); add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
    private val keyFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    fun dayKey(t: Long = System.currentTimeMillis()): String = keyFmt.format(Date(dayStart(t)))

    /** الهدف اليومي بالدقايق */
    fun target(ctx: Context): Int = sp(ctx).getInt("target", 120)
    fun setTarget(ctx: Context, m: Int) = sp(ctx).edit().putInt("target", m).putInt("t_${dayKey()}", m).apply()

    // ----- تتبع الشاشة -----
    fun onUnlock(ctx: Context) {
        if (Nav.free()) return   // وقت الخرايط مش بيتحسب
        val s = sp(ctx)
        if (s.getLong("start", 0L) == 0L) s.edit().putLong("start", System.currentTimeMillis()).apply()
    }

    fun onScreenOff(ctx: Context) {
        val s = sp(ctx)
        val start = s.getLong("start", 0L)
        if (start == 0L) return
        val now = System.currentTimeMillis()
        // لو الجلسة عدّت نص الليل نحسب كل جزء على يومه
        var from = start
        val e = s.edit()
        while (from < now) {
            val endOfDay = nextDayStart(from)
            val to = minOf(now, endOfDay)
            val k = "u_${dayKey(from)}"
            val sec = ((to - from) / 1000).coerceIn(0, 24 * 3600L)
            e.putLong(k, s.getLong(k, 0L) + sec)
            from = to
        }
        e.putLong("start", 0L).apply()
    }

    /** لما الخدمة تبدأ: لو الشاشة مفتوحة ومش مقفولة نبدأ العد */
    fun syncNow(ctx: Context) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        if (pm.isInteractive && !km.isKeyguardLocked) onUnlock(ctx)
        else if (!pm.isInteractive) onScreenOff(ctx)
    }

    /** استخدام النهارده بالثواني (شامل الجلسة الشغالة دلوقتي) */
    fun todaySec(ctx: Context): Long {
        val s = sp(ctx)
        val today = dayKey()
        var total = s.getLong("u_$today", 0L)
        val start = s.getLong("start", 0L)
        if (start > 0) {
            total += ((System.currentTimeMillis() - maxOf(start, dayStart())) / 1000).coerceAtLeast(0)
        }
        return total
    }

    // ----- التمديد -----
    fun recordExtension(ctx: Context, minutes: Int) {
        val s = sp(ctx)
        val d = dayKey()
        s.edit()
            .putInt("e_$d", s.getInt("e_$d", 0) + 1)
            .putInt("em_$d", s.getInt("em_$d", 0) + minutes)
            .apply()
    }

    fun extToday(ctx: Context): Pair<Int, Int> {
        val s = sp(ctx); val d = dayKey()
        return s.getInt("e_$d", 0) to s.getInt("em_$d", 0)
    }

    // ----- السجل -----
    fun day(ctx: Context, t: Long): DayRec {
        val s = sp(ctx)
        val k = dayKey(t)
        val usage = if (k == dayKey()) todaySec(ctx) else s.getLong("u_$k", 0L)
        val label = SimpleDateFormat("EEEE d/M", Locale("ar")).format(Date(dayStart(t)))
        return DayRec(k, label, usage, s.getInt("t_$k", target(ctx)), s.getInt("e_$k", 0), s.getInt("em_$k", 0))
    }

    fun snapshotTarget(ctx: Context, t: Long) {
        val s = sp(ctx); val k = "t_${dayKey(t)}"
        if (!s.contains(k)) s.edit().putInt(k, target(ctx)).apply()
    }

    fun history(ctx: Context, days: Int = 7): List<DayRec> =
        (0 until days).map { i -> day(ctx, System.currentTimeMillis() - i * 24 * 3600_000L) }

    fun dur(sec: Long): String {
        val m = sec / 60
        val h = m / 60
        val mm = m % 60
        return when {
            h == 0L -> "$mm د"
            mm == 0L -> "$h س"
            else -> "$h س $mm د"
        }
    }

    /** عدّى هدف النهارده؟ */
    fun overTarget(ctx: Context) = todaySec(ctx) >= target(ctx) * 60L

    /** سطر للإشعارات */
    fun line(ctx: Context): String {
        val used = todaySec(ctx)
        val tgt = target(ctx)
        val left = tgt * 60L - used
        return if (left >= 0) "📱 استخدمت النهارده ${dur(used)} من هدف ${dur(tgt * 60L)} (فاضل ${dur(left)})"
        else "📱 استخدمت النهارده ${dur(used)} — عديت الهدف بـ ${dur(-left)} ❌"
    }
}
