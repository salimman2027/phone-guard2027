package com.salim.phoneguard

import android.content.Context
import java.util.Calendar

/** الإعدادات المحفوظة */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("guard", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** أول ساعة يشتغل فيها التنبيه (0-23) */
    var fromHour: Int
        get() = sp.getInt("from", 9)
        set(v) = sp.edit().putInt("from", v).apply()

    /** آخر ساعة يشتغل فيها التنبيه (0-23) */
    var toHour: Int
        get() = sp.getInt("to", 23)
        set(v) = sp.edit().putInt("to", v).apply()

    /** مدة الاستخدام المسموحة بالدقائق */
    var sessionMinutes: Int
        get() = sp.getInt("session", 15)
        set(v) = sp.edit().putInt("session", v).apply()

    /** الرنة المميزة تشتغل حتى لو الموبايل مش صامت */
    var ringAlways: Boolean
        get() = sp.getBoolean("ringAlways", false)
        set(v) = sp.edit().putBoolean("ringAlways", v).apply()

    /** الرنة المميزة للمكالمات مفعلة */
    var ringEnabled: Boolean
        get() = sp.getBoolean("ringEnabled", true)
        set(v) = sp.edit().putBoolean("ringEnabled", v).apply()

    /** وقت انتهاء فترة الاستخدام الحالية (0 = مفيش فترة شغالة) */
    var sessionEnd: Long
        get() = sp.getLong("sessionEnd", 0L)
        set(v) = sp.edit().putLong("sessionEnd", v).apply()

    var firstRunDone: Boolean
        get() = sp.getBoolean("firstRun", false)
        set(v) = sp.edit().putBoolean("firstRun", v).apply()

    fun inSession(now: Long = System.currentTimeMillis()) = sessionEnd > now

    /** معاد التنبيه الجاي (رأس أقرب ساعة داخل المواعيد) */
    fun nextAlertAt(now: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        repeat(25) {
            c.add(Calendar.HOUR_OF_DAY, 1)
            if (isActiveHour(c.get(Calendar.HOUR_OF_DAY))) return c.timeInMillis
        }
        return c.timeInMillis
    }

    /** فترة الصوت: تنبيه الساعة بيرن بصوت فيها بس، وبرّاها اهتزاز وإشعار */
    var soundFrom: Int
        get() = sp.getInt("soundFrom", 8)
        set(v) = sp.edit().putInt("soundFrom", v).apply()

    var soundTo: Int
        get() = sp.getInt("soundTo", 17)
        set(v) = sp.edit().putInt("soundTo", v).apply()

    fun isSoundHour(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        val f = soundFrom
        val t = soundTo
        return if (f <= t) hour in f..t else (hour >= f || hour <= t)
    }

    fun isActiveHour(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        val f = fromHour
        val t = toHour
        return if (f <= t) hour in f..t else (hour >= f || hour <= t)
    }
}
