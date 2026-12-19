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

    fun isActiveHour(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        val f = fromHour
        val t = toHour
        return if (f <= t) hour in f..t else (hour >= f || hour <= t)
    }
}
