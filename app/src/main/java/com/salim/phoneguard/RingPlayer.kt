package com.salim.phoneguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * الرنة المميزة للمكالمات الواردة وقت ما الموبايل صامت:
 * بتشتغل مرة واحدة بس، وبتسكت لو دوست على زرار الباور أو الصوت.
 */
object RingPlayer {
    private var player: MediaPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private val safetyStop = Runnable { stopNow() }
    private var appCtx: Context? = null
    private var buttonsReceiver: BroadcastReceiver? = null
    private var playedForThisCall = false

    fun onCallState(ctx: Context, state: Int) {
        main.post {
            if (state == TelephonyManager.CALL_STATE_RINGING) start(ctx)
            else {
                playedForThisCall = false
                stopNow()
            }
        }
    }

    fun onCallStateString(ctx: Context, state: String?) {
        onCallState(
            ctx, when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
                TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
                else -> TelephonyManager.CALL_STATE_IDLE
            }
        )
    }

    private fun start(ctx: Context) {
        // مرة واحدة بس لكل مكالمة
        if (player != null || playedForThisCall) return
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (!prefs.ringEnabled) return
        if (Sound.dndOn(app)) return   // وضع عدم الإزعاج (اجتماع مثلاً)
        val am = app.getSystemService(AudioManager::class.java)
        val silent = am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!silent && !prefs.ringAlways) return
        playedForThisCall = true
        playOnce(app)
    }

    /** للتجربة من الشاشة الرئيسية */
    fun test(ctx: Context) {
        main.post {
            stopNow()
            playOnce(ctx.applicationContext)
        }
    }

    private fun playOnce(app: Context) {
        appCtx = app
        player = Sound.play(app, R.raw.chime, loop = false) { main.post { stopNow() } }
        main.postDelayed({ if (player != null) listenForButtons(app) }, 500)
        Sound.vibrate(app, Sound.RING_PATTERN)
        main.removeCallbacks(safetyStop)
        main.postDelayed(safetyStop, 10_000)
    }

    /** زرار الباور (الشاشة تقفل) أو زرار الصوت = سكّت الرنة */
    private fun listenForButtons(app: Context) {
        if (buttonsReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                // نتجاهل تغيير صوت المنبه اللي إحنا نفسنا بنعمله
                if (i.action == "android.media.VOLUME_CHANGED_ACTION" &&
                    i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_ALARM
                ) return
                main.post { stopNow() }
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        try {
            ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_EXPORTED)
            buttonsReceiver = r
        } catch (_: Exception) {
        }
    }

    fun stopNow() {
        main.removeCallbacks(safetyStop)
        val ctx = appCtx ?: return
        buttonsReceiver?.let {
            try {
                ctx.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        buttonsReceiver = null
        Sound.stop(ctx, player)
        player = null
        Sound.cancelVibration(ctx)
        appCtx = null
    }
}
