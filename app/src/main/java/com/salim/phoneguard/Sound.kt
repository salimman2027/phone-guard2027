package com.salim.phoneguard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * تشغيل الصوت على قناة "المنبّه" (Alarm) علشان يشتغل حتى والموبايل صامت أو فيبريشن،
 * والاهتزاز بصفة منبّه علشان يشتغل في الوضع الصامت.
 */
object Sound {

    private val alarmAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** وضع عدم الإزعاج شغال؟ */
    fun dndOn(ctx: Context): Boolean {
        val f = ctx.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter
        return f != android.app.NotificationManager.INTERRUPTION_FILTER_ALL &&
            f != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    private var savedVolume = -1
    private var users = 0

    /** يرفع صوت المنبّه مؤقتاً لو كان واطي، ويرجعه بعد ما الصوت يخلص */
    @Synchronized
    private fun boostVolume(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java)
        users++
        if (users > 1) return
        try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val target = (max * 0.8).toInt().coerceAtLeast(1)
            if (cur < target) {
                savedVolume = cur
                am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
            } else savedVolume = -1
        } catch (_: Exception) {
            savedVolume = -1
        }
    }

    @Synchronized
    private fun restoreVolume(ctx: Context) {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        if (savedVolume >= 0) {
            try {
                ctx.getSystemService(AudioManager::class.java)
                    .setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {
            }
            savedVolume = -1
        }
    }

    /** يشغّل ملف صوت من res/raw. لو loop = true يفضل يعيد لحد ما تقفله */
    fun play(ctx: Context, resId: Int, loop: Boolean = false, onDone: (() -> Unit)? = null): MediaPlayer? {
        val app = ctx.applicationContext
        return try {
            boostVolume(app)
            val mp = MediaPlayer()
            mp.setAudioAttributes(alarmAttrs)
            app.resources.openRawResourceFd(resId).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.isLooping = loop
            mp.setOnCompletionListener {
                it.release()
                restoreVolume(app)
                onDone?.invoke()
            }
            mp.prepare()
            mp.start()
            mp
        } catch (e: Exception) {
            restoreVolume(app)
            onDone?.invoke()
            null
        }
    }

    fun stop(ctx: Context, mp: MediaPlayer?) {
        if (mp == null) return
        try {
            mp.stop()
        } catch (_: Exception) {
        }
        try {
            mp.release()
        } catch (_: Exception) {
        }
        restoreVolume(ctx.applicationContext)
    }

    private fun vibrator(ctx: Context): Vibrator =
        if (Build.VERSION.SDK_INT >= 31)
            ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else
            ctx.getSystemService(Vibrator::class.java)

    /** repeat = -1 مرة واحدة، repeat = 0 يفضل يكرر لحد cancelVibration */
    @Suppress("DEPRECATION")
    fun vibrate(ctx: Context, pattern: LongArray, repeat: Int = -1) {
        try {
            val v = vibrator(ctx)
            val effect = VibrationEffect.createWaveform(pattern, repeat)
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                v.vibrate(effect, alarmAttrs)
            }
        } catch (_: Exception) {
        }
    }

    fun cancelVibration(ctx: Context) {
        try {
            vibrator(ctx).cancel()
        } catch (_: Exception) {
        }
    }

    // أنماط اهتزاز مختلفة لكل تنبيه
    val HOURLY_PATTERN = longArrayOf(0, 300, 150, 300, 150, 700)
    // «سيب الموبايل»: اهتزاز طويل وواضح لأنه من غير صوت
    val END_PATTERN = longArrayOf(0, 800, 200, 800, 200, 800, 200, 1200, 600, 800, 200, 800, 200, 1500)
    val RING_PATTERN = longArrayOf(0, 200, 100, 200, 100, 200, 900)
}
