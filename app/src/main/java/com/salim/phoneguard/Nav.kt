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

    fun active(): Boolean {
        val l = WaListener.instance ?: return false
        return try {
            l.activeNotifications?.any { isNav(it) } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
