package com.salim.phoneguard

import android.app.Notification
import android.service.notification.StatusBarNotification

/** الخرايط في وضع الملاحة؟ (Google Maps / Waze ...) */
object Nav {
    private val NAV_APPS = setOf(
        "com.google.android.apps.maps", "com.google.android.apps.mapslite",
        "com.waze", "ru.yandex.yandexnavi", "com.here.app.maps", "com.sygic.aura"
    )

    fun isNav(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (n.category == "navigation") return true
        return sbn.packageName in NAV_APPS && (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
    }

    /** الخرايط مفتوحة قدامك على الشاشة دلوقتي (بيتحدث كل 10 ثواني) */
    @Volatile var mapsInFront = false

    /** وقت مش بيتحسب: ملاحة شغالة أو الخرايط مفتوحة قدامك */
    fun free(): Boolean = mapsInFront || active()

    fun isMapsPkg(pkg: String?) = pkg != null && pkg in NAV_APPS

    fun hasUsageAccess(ctx: android.content.Context): Boolean {
        val ops = ctx.getSystemService(android.app.AppOpsManager::class.java)
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName)
        return mode == android.app.AppOpsManager.MODE_ALLOWED
    }

    /** اسم التطبيق اللي على الشاشة دلوقتي */
    fun foregroundPkg(ctx: android.content.Context): String? {
        if (!hasUsageAccess(ctx)) return null
        val um = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val ev = um.queryEvents(now - 3 * 3600_000L, now)
        val e = android.app.usage.UsageEvents.Event()
        var last: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND) last = e.packageName
        }
        return last
    }

    fun active(): Boolean {
        val l = WaListener.instance ?: return false
        return try {
            l.activeNotifications?.any { isNav(it) } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
