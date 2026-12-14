package com.alad.app.core.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

class LocalTtsManager(
    context: Context,
    private val targetLangCode: String
) {
    private var tts: TextToSpeech? = null
    @Volatile private var isReady = false
    @Volatile private var volume: Float = 1.0f
    @Volatile private var isMuted: Boolean = false

    companion object {
        private const val TAG = "LocalTtsManager"
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val locale = Locale(targetLangCode.split("-")[0])
                val res = tts?.setLanguage(locale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w(TAG, "TTS language $locale not fully supported, using default")
                }
                tts?.setSpeechRate(1.08f)
                isReady = true
                Log.d(TAG, "LocalTtsManager initialized for $locale")
            } else {
                Log.e(TAG, "TTS initialization failed: $status")
            }
        }
    }

    fun setAudio(volume: Float, isMuted: Boolean) {
        this.volume = volume.coerceIn(0f, 1f)
        this.isMuted = isMuted
        if (isMuted) {
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
        }
    }

    fun speak(text: String) {
        if (!isReady || isMuted || volume <= 0.01f) return
        val clean = text.trim()
        if (clean.isEmpty()) return

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        try {
            tts?.speak(clean, TextToSpeech.QUEUE_ADD, params, System.nanoTime().toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error speaking text", e)
        }
    }

    fun stop() {
        isReady = false
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            Log.w(TAG, "Error shutting down TTS", e)
        }
        tts = null
    }
}
