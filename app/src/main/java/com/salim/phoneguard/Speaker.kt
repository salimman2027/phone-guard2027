package com.salim.phoneguard

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** ينطق جملة بصوت عربي على قناة المنبه (تشتغل في الصامت). لو مفيش صوت عربي يشغّل النغمة. */
object Speaker {
    @Volatile private var stopper: (() -> Unit)? = null

    /** يسكّت الكلام فوراً (مثلاً لما تدوس تمديد) */
    fun stop() { stopper?.invoke() }

    fun say(ctx: Context, text: String, times: Int = 2, done: () -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        val once = AtomicBoolean(false)
        var tts: TextToSpeech? = null
        var boosted = false

        fun finish(fallback: Boolean) {
            if (!once.compareAndSet(false, true)) return
            stopper = null
            try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
            if (boosted) Sound.restoreVolume(app)
            if (fallback) Sound.play(app, R.raw.chime) { done() } else done()
        }

        stopper = { main.post { finish(false) } }
        // أمان: لو أي حاجة علّقت
        main.postDelayed({ finish(false) }, 9_000)

        tts = TextToSpeech(app) { status ->
            val t = tts
            if (once.get()) { try { t?.shutdown() } catch (_: Exception) {}; return@TextToSpeech }
            if (status != TextToSpeech.SUCCESS || t == null) { main.post { finish(true) }; return@TextToSpeech }
            val ok = listOf(Locale("ar", "EG"), Locale("ar", "SA"), Locale("ar")).any {
                t.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE
            }
            if (!ok) { main.post { finish(true) }; return@TextToSpeech }
            t.setAudioAttributes(Sound.alarmAttrs)
            t.setSpeechRate(0.9f)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == "last") main.post { finish(false) } }
                @Deprecated("old api")
                override fun onError(id: String?) { main.post { finish(true) } }
            })
            Sound.boostVolume(app); boosted = true
            val params = Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM) }
            for (i in 1..times) {
                val id = if (i == times) "last" else "u$i"
                t.speak(text, if (i == 1) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, id)
                if (i < times) t.playSilentUtterance(700, TextToSpeech.QUEUE_ADD, "gap$i")
            }
        }
    }
}
