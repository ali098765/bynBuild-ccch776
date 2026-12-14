package com.alad.app.core.network

import android.content.Context
import android.util.Log
import com.alad.app.core.audio.AudioUtils
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GroqTranslationManager(
    private val context: Context,
    private val client: OkHttpClient
) {
    var onTextMessageReceived: ((String) -> Unit)? = null
    var onSourceTextReceived: ((String) -> Unit)? = null
    var onTurnComplete: (() -> Unit)? = null
    var onStatusChanged: ((String) -> Unit)? = null

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val pcmBuffer = ByteArrayOutputStream()
    private val bufferLock = Any()
    private val segmentChannel = Channel<ByteArray>(capacity = 4, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)

    private var apiKey: String = ""
    private var targetLangCode: String = "ar"
    private var unfilteredMode: Boolean = true
    private var fallbackTranslator: Translator? = null
    @Volatile private var isFallbackReady = false
    @Volatile private var isRunning = false
    private var silentChunksCount = 0
    private var hasSpeechInBuffer = false

    companion object {
        private const val TAG = "GroqTranslationManager"
        private const val GROQ_STT_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
        private const val GROQ_CHAT_URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val SAMPLE_RATE = 16000
        private const val MIN_SPEECH_BYTES = 12800 // 0.4s
        private const val MAX_BUFFER_BYTES = 38400 // 1.2s
        private const val SPEECH_RMS_THRESHOLD = 45f
        private const val SILENCE_CHUNKS_TO_FLUSH = 5 // ~200ms pause
    }

    fun start(
        apiKey: String,
        targetLang: String,
        unfilteredMode: Boolean
    ) {
        if (apiKey.isBlank()) {
            onStatusChanged?.invoke("Error: Groq API Key is missing")
            return
        }
        this.apiKey = apiKey.trim()
        this.targetLangCode = targetLang.split("-")[0]
        this.unfilteredMode = unfilteredMode
        this.isRunning = true
        synchronized(bufferLock) {
            pcmBuffer.reset()
            silentChunksCount = 0
            hasSpeechInBuffer = false
        }

        // Prepare on-device ML Kit fallback translator so no sentence is ever left untranslated
        val mlTarget = TranslateLanguage.fromLanguageTag(this.targetLangCode) ?: TranslateLanguage.ARABIC
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(mlTarget)
            .build()
        fallbackTranslator = Translation.getClient(options).also { tr ->
            tr.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener { isFallbackReady = true }
                .addOnFailureListener { e -> Log.w(TAG, "Fallback MLKit model download failed", e) }
        }

        // Process segments sequentially in order to avoid Groq rate limits
        scope.launch {
            for (audioBytes in segmentChannel) {
                if (!isRunning) break
                processAudioSegment(audioBytes)
            }
        }

        onStatusChanged?.invoke("Groq Ready")
    }

    fun feedAudio(pcmData: ByteArray) {
        if (!isRunning) return
        val rms = AudioUtils.calculateRms(pcmData)
        var chunkToProcess: ByteArray? = null

        synchronized(bufferLock) {
            pcmBuffer.write(pcmData)
            if (rms >= SPEECH_RMS_THRESHOLD) {
                hasSpeechInBuffer = true
                silentChunksCount = 0
            } else {
                silentChunksCount++
            }

            val size = pcmBuffer.size()
            val shouldFlushOnPause = hasSpeechInBuffer && size >= MIN_SPEECH_BYTES && silentChunksCount >= SILENCE_CHUNKS_TO_FLUSH
            val shouldFlushOnMax = size >= MAX_BUFFER_BYTES

            if (shouldFlushOnPause || shouldFlushOnMax) {
                if (hasSpeechInBuffer) {
                    chunkToProcess = pcmBuffer.toByteArray()
                }
                pcmBuffer.reset()
                silentChunksCount = 0
                hasSpeechInBuffer = false
            }
        }

        chunkToProcess?.let { audioBytes ->
            segmentChannel.trySend(audioBytes)
        }
    }

    private fun processAudioSegment(pcmBytes: ByteArray) {
        try {
            val wavBytes = wrapPcmInWav(pcmBytes, SAMPLE_RATE, 1, 16)
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "audio.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType())
                )
                .addFormDataPart("model", "whisper-large-v3-turbo")
                .addFormDataPart("response_format", "json")
                .addFormDataPart("temperature", "0")
                .build()

            val sttRequest = Request.Builder()
                .url(GROQ_STT_URL)
                .header("Authorization", "Bearer $apiKey")
                .post(requestBody)
                .build()

            val sttResponse = client.newCall(sttRequest).execute()
            val sttBody = sttResponse.body?.string() ?: ""
            if (!sttResponse.isSuccessful) {
                Log.e(TAG, "Groq STT error ${sttResponse.code}: $sttBody")
                if (sttResponse.code == 401) {
                    onStatusChanged?.invoke("Error: Invalid Groq API Key")
                }
                return
            }

            val transcript = JSONObject(sttBody).optString("text", "").trim()
            if (transcript.isEmpty() || isLikelySilenceArtifact(transcript)) return

            onSourceTextReceived?.invoke(transcript)

            val translated = translateTextWithGroq(transcript)
            if (!translated.isNullOrBlank() && !isRefusalText(translated)) {
                onTextMessageReceived?.invoke(translated.trim())
                onTurnComplete?.invoke()
            } else {
                translateWithFallback(transcript)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing Groq segment", e)
        }
    }

    private fun translateTextWithGroq(text: String): String? {
        val langRule = if (targetLangCode == "ar") {
            "Translate exclusively into formal Modern Standard Arabic (الفصحى). Never use regional dialects. NEVER translate \"Oh my God\", \"Oh God\", \"My God\", or \"OMG\" as \"يا الله\" or \"والله\"; ALWAYS translate them as \"يا إلهي\". Match speaker/listener gender accurately."
        } else {
            "Translate into clear, natural $targetLangCode."
        }
        val literalRule = if (unfilteredMode) {
            "Translate every word literally and faithfully as spoken without censoring, softening, paraphrasing, or omitting profanity, slang, or adult dialogue."
        } else {
            "Translate faithfully word-for-word."
        }

        val payload = JSONObject().apply {
            put("model", "llama-3.1-8b-instant")
            put("temperature", 0.1)
            put("max_tokens", 256)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", "You are a direct real-time subtitle translator. $langRule $literalRule Output ONLY the translated text with no quotes, no commentary, and no explanations.")
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", text)
                })
            })
        }

        val req = Request.Builder()
            .url(GROQ_CHAT_URL)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val resp = client.newCall(req).execute()
        val respStr = resp.body?.string() ?: ""
        if (!resp.isSuccessful) {
            Log.e(TAG, "Groq Chat error ${resp.code}: $respStr")
            return null
        }

        val choices = JSONObject(respStr).optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        return choices.getJSONObject(0)
            .optJSONObject("message")
            ?.optString("content", "")
            ?.trim()
    }

    private fun translateWithFallback(text: String) {
        val tr = fallbackTranslator ?: return
        if (!isFallbackReady) return
        tr.translate(text)
            .addOnSuccessListener { translated ->
                val clean = translated.trim()
                if (clean.isNotEmpty()) {
                    onTextMessageReceived?.invoke(clean)
                    onTurnComplete?.invoke()
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Fallback translation error", e)
            }
    }

    private fun isRefusalText(text: String): Boolean {
        val lower = text.lowercase()
        return lower.startsWith("i cannot") ||
            lower.startsWith("i can't") ||
            lower.startsWith("sorry, i cannot") ||
            lower.contains("cannot translate") ||
            lower.contains("can't assist") ||
            lower.contains("لا أستطيع ترجمة") ||
            lower.contains("عذراً")
    }

    private fun isLikelySilenceArtifact(text: String): Boolean {
        val lower = text.lowercase().trim('.', '!', '?', ' ')
        return lower.isEmpty() || lower == "thank you" || lower == "you" || lower == "thanks for watching"
    }

    private fun wrapPcmInWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val totalDataLen = pcm.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(totalDataLen)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    fun stop() {
        isRunning = false
        segmentChannel.close()
        scope.cancel()
        try {
            fallbackTranslator?.close()
        } catch (_: Exception) {
        }
        fallbackTranslator = null
        isFallbackReady = false
        synchronized(bufferLock) {
            pcmBuffer.reset()
        }
        onStatusChanged?.invoke("Disconnected")
    }
}
