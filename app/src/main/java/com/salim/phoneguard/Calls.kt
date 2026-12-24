package com.salim.phoneguard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog

data class MissedCall(val name: String, val number: String, val time: Long, val count: Int)

/** المكالمات الفايتة آخر 24 ساعة اللي لسه ما اتكلمتش فيها مع صاحبها */
object Calls {
    fun has(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    private fun key(n: String): String {
        val d = n.filter { it.isDigit() }
        return if (d.length > 9) d.takeLast(9) else d.ifEmpty { n }
    }

    /** null = مفيش إذن سجل المكالمات */
    fun unreturned(ctx: Context): List<MissedCall>? {
        if (!has(ctx)) return null
        val since = System.currentTimeMillis() - 24 * 3600_000L
        val map = LinkedHashMap<String, MissedCall>()
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.TYPE),
                "${CallLog.Calls.DATE} > ?", arrayOf(since.toString()),
                "${CallLog.Calls.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val num = c.getString(0) ?: ""
                    val name = c.getString(1)
                    val date = c.getLong(2)
                    val type = c.getInt(3)
                    val k = key(num)
                    when (type) {
                        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> {
                            val old = map[k]
                            map[k] = MissedCall(
                                if (!name.isNullOrBlank()) name else old?.name ?: num.ifEmpty { "رقم خاص" },
                                num, date, (old?.count ?: 0) + 1
                            )
                        }
                        CallLog.Calls.OUTGOING_TYPE, CallLog.Calls.INCOMING_TYPE -> map.remove(k)
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return map.values.sortedByDescending { it.time }
    }

    /** في مكالمة دلوقتي؟ (عادية أو واتساب/ماسنجر) */
    fun inCall(ctx: Context): Boolean {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                @Suppress("DEPRECATION")
                val st = ctx.getSystemService(android.telephony.TelephonyManager::class.java).callState
                if (st != android.telephony.TelephonyManager.CALL_STATE_IDLE) return true
            }
        } catch (_: Exception) {}
        val mode = ctx.getSystemService(android.media.AudioManager::class.java).mode
        if (mode == android.media.AudioManager.MODE_IN_CALL ||
            mode == android.media.AudioManager.MODE_IN_COMMUNICATION) return true
        // إشعار مكالمة شغالة من أي تطبيق (واتساب، ماسنجر...)
        val l = WaListener.instance ?: return false
        return try {
            l.activeNotifications?.any {
                it.notification.category == android.app.Notification.CATEGORY_CALL &&
                    (it.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0
            } ?: false
        } catch (_: Exception) { false }
    }

    fun line(ctx: Context): String? {
        val l = unreturned(ctx) ?: return null
        if (l.isEmpty()) return "📞 مفيش مكالمات فايتة مستنية ترجع عليها 👌"
        val total = l.sumOf { it.count }
        val names = l.take(4).joinToString("، ") { it.name }
        return "📞 عندك $total مكالمة فايتة من ${l.size} شخص لسه مارجعتلهمش ($names)"
    }
}
