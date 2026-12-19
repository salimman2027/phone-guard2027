package com.salim.phoneguard

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager

/** الرنة المميزة للمكالمات الواردة وقت ما الموبايل صامت */
object RingPlayer {
    private var player: MediaPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private val safetyStop = Runnable { stopNow() }
    private var appCtx: Context? = null

    fun onCallState(ctx: Context, state: Int) {
        main.post {
            if (state == TelephonyManager.CALL_STATE_RINGING) start(ctx) else stopNow()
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
        if (player != null) return
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (!prefs.ringEnabled) return
        val am = app.getSystemService(AudioManager::class.java)
        val silent = am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!silent && !prefs.ringAlways) return
        appCtx = app
        player = Sound.play(app, R.raw.ring, loop = true)
        Sound.vibrate(app, Sound.RING_PATTERN, repeat = 0)
        // أمان: يقفل لوحده بعد دقيقة ونص لو ما وصلناش إن المكالمة خلصت
        main.removeCallbacks(safetyStop)
        main.postDelayed(safetyStop, 90_000)
    }

    /** للتجربة من الشاشة الرئيسية */
    fun test(ctx: Context, seconds: Long = 6) {
        main.post {
            stopNow()
            val app = ctx.applicationContext
            appCtx = app
            player = Sound.play(app, R.raw.ring, loop = true)
            Sound.vibrate(app, Sound.RING_PATTERN, repeat = 0)
            main.removeCallbacks(safetyStop)
            main.postDelayed(safetyStop, seconds * 1000)
        }
    }

    private fun stopNow() {
        main.removeCallbacks(safetyStop)
        val ctx = appCtx ?: return
        Sound.stop(ctx, player)
        player = null
        Sound.cancelVibration(ctx)
        appCtx = null
    }
}
