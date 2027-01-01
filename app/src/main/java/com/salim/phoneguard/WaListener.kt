package com.salim.phoneguard

import android.Manifest
import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi

data class ChatInfo(
    val title: String,
    val count: Int,
    val lastText: String,
    val time: Long,
    val open: android.app.PendingIntent?
)

data class WaStats(
    val messages: Int,
    val chats: Int,
    val names: List<String>,
    /** إشعارات من تطبيقات تانية: اسم التطبيق -> العدد */
    val others: Map<String, Int> = emptyMap(),
    val chatList: List<ChatInfo> = emptyList()
)

/**
 * خدمة بتقرا إشعارات واتساب (من غير ما تفتح الرسايل) علشان تعد الرسايل اللي لسه ما اتردش عليها،
 * وكمان بتفضل شغالة في الخلفية فبنستخدمها نراقب المكالمات الواردة.
 */
class WaListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: WaListener? = null

        private val WA_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
        private val IGNORE = setOf("android", "com.android.systemui", "com.android.providers.downloads")

        /** null = الخدمة مش متفعلة */
        fun stats(): WaStats? {
            val l = instance ?: return null
            val arr = try {
                l.activeNotifications
            } catch (_: Exception) {
                return null
            } ?: return WaStats(0, 0, emptyList())

            val perChat = LinkedHashMap<String, Int>()
            val infos = LinkedHashMap<String, ChatInfo>()
            val others = LinkedHashMap<String, Int>()
            for (sbn in arr) {
                val n = sbn.notification
                if (sbn.packageName !in WA_PACKAGES) {
                    if (sbn.packageName in IGNORE || sbn.packageName == l.packageName) continue
                    if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                    if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) continue
                    if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) continue
                    if (!sbn.isClearable) continue
                    val label = l.appLabel(sbn.packageName, n)
                    others[label] = (others[label] ?: 0) + 1
                    continue
                }
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) continue
                val ex: Bundle = n.extras ?: continue
                val title = (ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                    ?: ex.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim()
                if (title.isNullOrEmpty() || title == "WhatsApp" || title == "WhatsApp Business") continue

                @Suppress("DEPRECATION")
                val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
                val count = maxOf(msgs?.size ?: 0, n.number, 1)
                perChat[title] = maxOf(perChat[title] ?: 0, count)
                val last = (msgs?.lastOrNull() as? Bundle)?.getCharSequence("text")
                    ?: ex.getCharSequence(Notification.EXTRA_TEXT) ?: ""
                val old = infos[title]
                if (old == null || old.count < count) {
                    infos[title] = ChatInfo(title, count, last.toString(), sbn.postTime, n.contentIntent)
                }
            }
            return WaStats(perChat.values.sum(), perChat.size, perChat.keys.toList(), others,
                infos.values.sortedByDescending { it.time })
        }
    }

    private var callCallback: Any? = null
    private val labels = HashMap<String, String>()

    fun appLabel(pkg: String, n: Notification): String = labels.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                val ai = n.extras?.getParcelable<android.content.pm.ApplicationInfo>("android.appInfo")
                ai?.loadLabel(packageManager)?.toString() ?: pkg.substringAfterLast('.')
            } catch (_: Exception) {
                pkg.substringAfterLast('.')
            }
        }
    }

    private var screenRx: android.content.BroadcastReceiver? = null

    private var navOn = false
    private val loopHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** كل 10 ثواني والشاشة مفتوحة: هل الخرايط قدامك؟ */
    private val fgLoop = object : Runnable {
        override fun run() {
            checkMaps()
            loopHandler.postDelayed(this, 10_000)
        }
    }

    private fun startLoop() { loopHandler.removeCallbacks(fgLoop); loopHandler.post(fgLoop) }
    private fun stopLoop() { loopHandler.removeCallbacks(fgLoop); Nav.mapsInFront = false }

    private fun checkMaps() {
        val inMaps = try { Nav.isMapsPkg(Nav.foregroundPkg(this)) } catch (_: Exception) { false }
        if (inMaps && !Nav.mapsInFront) {
            Usage.onScreenOff(this)
            Bank.onScreenOff(this)
            Nav.mapsInFront = true
        } else if (!inMaps && Nav.mapsInFront) {
            Nav.mapsInFront = false
            val pm = getSystemService(android.os.PowerManager::class.java)
            val km = getSystemService(android.app.KeyguardManager::class.java)
            if (pm.isInteractive && !km.isKeyguardLocked) {
                Usage.onUnlock(this)
                Bank.onUnlock(this)
            }
        }
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn != null && Nav.isNav(sbn) && !navOn) {
            navOn = true
            // الملاحة بدأت: نوقف عداد الاستخدام والمهلة
            Usage.onScreenOff(this)
            Bank.onScreenOff(this)
        }
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn != null && Nav.isNav(sbn) && navOn && !Nav.active()) {
            navOn = false
            // الملاحة خلصت: لو الشاشة مفتوحة نرجع نعد
            val pm = getSystemService(android.os.PowerManager::class.java)
            val km = getSystemService(android.app.KeyguardManager::class.java)
            if (pm.isInteractive && !km.isKeyguardLocked) {
                Usage.onUnlock(this)
                Bank.onUnlock(this)
            }
        }
    }

    override fun onListenerConnected() {
        instance = this
        navOn = Nav.active()
        registerCalls()
        registerScreen()
    }

    /** حساب وقت الاستخدام: فتح القفل -> قفل الشاشة */
    private fun registerScreen() {
        if (screenRx != null) return
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                when (i.action) {
                    android.content.Intent.ACTION_USER_PRESENT -> { Usage.onUnlock(c); Bank.onUnlock(c); startLoop() }
                    android.content.Intent.ACTION_SCREEN_OFF -> { stopLoop(); Usage.onScreenOff(c); Bank.onScreenOff(c) }
                    android.content.Intent.ACTION_SCREEN_ON -> { Usage.syncNow(c); startLoop() }
                }
            }
        }
        val f = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_USER_PRESENT)
            addAction(android.content.Intent.ACTION_SCREEN_OFF)
            addAction(android.content.Intent.ACTION_SCREEN_ON)
        }
        try {
            androidx.core.content.ContextCompat.registerReceiver(this, r, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
            screenRx = r
        } catch (_: Exception) {}
        Usage.syncNow(this)
        if (getSystemService(android.os.PowerManager::class.java).isInteractive) startLoop()
    }

    private fun unregisterScreen() {
        stopLoop()
        screenRx?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }
        screenRx = null
    }

    override fun onListenerDisconnected() {
        instance = null
        unregisterCalls()
        unregisterScreen()
        try {
            requestRebind(ComponentName(this, WaListener::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        instance = null
        unregisterCalls()
        unregisterScreen()
        super.onDestroy()
    }

    /** مراقبة حالة المكالمات (رن / رد / قفل) */
    fun registerCalls() {
        if (callCallback != null) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        try {
            callCallback = if (Build.VERSION.SDK_INT >= 31) {
                registerModern(tm)
            } else {
                val l = object : PhoneStateListener() {
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        RingPlayer.onCallState(this@WaListener, state)
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                l
            }
        } catch (_: Exception) {
            callCallback = null
        }
    }

    @RequiresApi(31)
    private fun registerModern(tm: TelephonyManager): Any {
        val cb = CallCb(this)
        tm.registerTelephonyCallback(mainExecutor, cb)
        return cb
    }

    @RequiresApi(31)
    private fun unregisterModern(tm: TelephonyManager, cb: Any) {
        tm.unregisterTelephonyCallback(cb as TelephonyCallback)
    }

    private fun unregisterCalls() {
        val cb = callCallback ?: return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31 && cb !is PhoneStateListener) {
                unregisterModern(tm, cb)
            } else if (cb is PhoneStateListener) {
                @Suppress("DEPRECATION")
                tm.listen(cb, PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {
        }
        callCallback = null
    }
}

@RequiresApi(31)
private class CallCb(val svc: WaListener) : TelephonyCallback(), TelephonyCallback.CallStateListener {
    override fun onCallStateChanged(state: Int) {
        RingPlayer.onCallState(svc, state)
    }
}
