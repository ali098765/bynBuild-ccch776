package com.alad.app.core.network

import android.util.Base64
import android.util.Log
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

class ALADWebSocketManager(private val client: OkHttpClient) {
    private var webSocket: WebSocket? = null
    var onBinaryMessageReceived: ((ByteArray) -> Unit)? = null
    var onTextMessageReceived: ((String) -> Unit)? = null
    var onSourceTextReceived: ((String) -> Unit)? = null
    var onTurnComplete: (() -> Unit)? = null
    var onStatusChanged: ((String) -> Unit)? = null

    companion object {
        private const val TAG = "ALADWebSocketManager"
        private const val GEMINI_WS_URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    }

    private var isSetupComplete = false
    private var currentVoicePersona = "AUTO"
    private var currentDubbingMode = "HYBRID"
    private var currentTargetDialect = ""
    private var currentUnfilteredMode = true

    fun connect(
        apiKey: String,
        sourceLang: String,
        targetLang: String,
        voicePersona: String = "AUTO",
        dubbingMode: String = "HYBRID",
        targetDialect: String = "",
        unfilteredMode: Boolean = true
    ) {
        currentVoicePersona = "AUTO"
        currentDubbingMode = dubbingMode
        currentTargetDialect = ""
        currentUnfilteredMode = unfilteredMode
        val finalUrl = "$GEMINI_WS_URL?key=$apiKey"
        val request = Request.Builder().url(finalUrl).build()
        isSetupComplete = false

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== this@ALADWebSocketManager.webSocket) return
                Log.d(TAG, "Connected to Gemini Live API")
                onStatusChanged?.invoke("Connected")
                sendGeminiSetup(targetLang, currentVoicePersona, currentDubbingMode, currentUnfilteredMode)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== this@ALADWebSocketManager.webSocket) return
                try {
                    val json = JSONObject(text)

                    if (json.has("serverContent") || json.has("server_content")) {
                        val serverContent = json.optJSONObject("serverContent") ?: json.optJSONObject("server_content")
                        if (serverContent != null) {
                            // 1. Output transcription: translated text for live subtitles
                            val outputTranscription = serverContent.optJSONObject("outputTranscription")
                                ?: serverContent.optJSONObject("output_transcription")
                            if (outputTranscription != null) {
                                val translatedText = outputTranscription.optString("text", "")
                                if (translatedText.isNotEmpty()) {
                                    Log.d(TAG, "Live subtitle output: $translatedText")
                                    onTextMessageReceived?.invoke(translatedText)
                                }
                            }

                            // 2. Input transcription: source speech transcript
                            val inputTranscription = serverContent.optJSONObject("inputTranscription")
                                ?: serverContent.optJSONObject("input_transcription")
                            if (inputTranscription != null) {
                                val sourceText = inputTranscription.optString("text", "")
                                if (sourceText.isNotEmpty()) {
                                    Log.d(TAG, "Source speech input: $sourceText")
                                    onSourceTextReceived?.invoke(sourceText)
                                }
                            }

                            // 3. Model turn parts: audio PCM chunks & optional text parts
                            val modelTurn = serverContent.optJSONObject("modelTurn") ?: serverContent.optJSONObject("model_turn")
                            val parts = modelTurn?.optJSONArray("parts")
                            if (parts != null) {
                                for (i in 0 until parts.length()) {
                                    val part = parts.getJSONObject(i)

                                    if (part.has("text")) {
                                        val textDelta = part.optString("text", "")
                                        if (textDelta.isNotEmpty()) {
                                            Log.d(TAG, "Part text: $textDelta")
                                            onTextMessageReceived?.invoke(textDelta)
                                        }
                                    }

                                    val inlineData = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                                    if (inlineData != null) {
                                        val base64Data = inlineData.getString("data")
                                        val audioBytes = Base64.decode(base64Data, Base64.DEFAULT)
                                        onBinaryMessageReceived?.invoke(audioBytes)
                                    }
                                }
                            }

                            // 4. Check for turn completion
                            val turnComplete = serverContent.optBoolean("turnComplete", false)
                                || serverContent.optBoolean("turn_complete", false)
                            if (turnComplete) {
                                Log.d(TAG, "Turn complete from Gemini Live API")
                                onTurnComplete?.invoke()
                            }
                        }
                    } else if (json.has("setupComplete") || json.has("setup_complete")) {
                        isSetupComplete = true
                        Log.d(TAG, "Gemini Setup Complete - Ready for audio streaming")
                        onStatusChanged?.invoke("Gemini Ready")
                    } else if (json.has("error")) {
                        val errMessage = json.getJSONObject("error").optString("message", "Unknown error")
                        Log.e(TAG, "API Error: $errMessage")
                        onStatusChanged?.invoke("Error: $errMessage")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing message", e)
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (webSocket !== this@ALADWebSocketManager.webSocket) return
                val text = bytes.utf8()
                onMessage(webSocket, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== this@ALADWebSocketManager.webSocket) return
                isSetupComplete = false
                Log.d(TAG, "Closing: $code $reason")
                onStatusChanged?.invoke("Disconnected: $reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== this@ALADWebSocketManager.webSocket) return
                isSetupComplete = false
                Log.e(TAG, "WebSocket error", t)
                onStatusChanged?.invoke("Error: ${t.message}")
            }
        })
    }

    private fun sendGeminiSetup(
        targetLang: String,
        voicePersona: String,
        dubbingMode: String,
        unfilteredMode: Boolean
    ) {
        val targetLangCode = targetLang.split("-")[0]

        val languageInstruction = if (targetLangCode == "ar") {
            "Translate exclusively into formal Modern Standard Arabic (الفصحى). Use correct classical and contemporary formal grammar, vocabulary, and spelling. Never use Egyptian, Iraqi, Levantine, Gulf, Maghrebi, or any other colloquial dialect. Avoid regional idioms and spoken dialect expressions. Do not mix dialects. IMPORTANT: NEVER translate \"Oh my God\", \"Oh God\", \"My God\", or \"OMG\" as \"يا الله\" or \"والله\"; ALWAYS translate them strictly as \"يا إلهي\". CRITICAL DIALOGUE GENDER TRACKING: Track carefully WHO is speaking to WHOM in the conversation so masculine vs. feminine addressing and terms of endearment are 100% accurate (for example, when a woman speaks to a man use masculine forms such as \"حبيبي\" and masculine imperatives/pronouns; when a man speaks to a woman use feminine forms such as \"حبيبتي\" and feminine imperatives/pronouns)."
        } else {
            "Translate into clear, neutral, standard $targetLangCode. Pay strict attention to speaker and listener gender in dialogue."
        }

        val fidelityInstruction = if (unfilteredMode) {
            "EXACT LITERAL TRANSLATION: Translate every single spoken sentence, phrase, word, slang term, profanity, insult, vulgarity, crude joke, and adult or sexual expression word-for-word and exactly as spoken with zero distortion, zero paraphrasing, zero summarizing, zero censoring, and zero softening. Never alter, omit, or embellish any sentence."
        } else {
            "Translate every spoken sentence faithfully and accurately word-for-word without altering or distorting the speaker's exact words."
        }

        val captureAllSpeechInstruction = "SENSITIVE SPEECH CAPTURE: Listen intently and translate EVERY spoken sound—including faint voices, whispers, low-volume murmurs, distant speakers, short fragments, and speech overlapping with loud background noise or music. Never ignore, drop, or skip quiet, brief, or noisy utterances."

        val voiceInstruction = "VOICE ADAPTATION: Automatically detect the original speaker's gender and vocal character (male or female, young or mature) from the incoming audio, and dynamically adapt your spoken vocal tone, pitch, cadence, and delivery to match that speaker naturally (masculine tone for male speakers, feminine tone for female speakers)."

        val setupPayload = JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", "models/gemini-3.5-live-translate-preview")
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))

                    put("translationConfig", JSONObject().apply {
                        put("targetLanguageCode", targetLangCode)
                        put("echoTargetLanguage", true)
                    })
                })

                put("realtimeInputConfig", JSONObject().apply {
                    put("automaticActivityDetection", JSONObject().apply {
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                        put("prefixPaddingMs", 100)
                        put("silenceDurationMs", 250)
                    })
                })

                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().apply {
                        put(
                            "text",
                            "You are an expert real-time translator and live audio dubber. $languageInstruction $fidelityInstruction $captureAllSpeechInstruction $voiceInstruction Deliver partial translated text immediately as each phrase is heard; do not wait for the full sentence. Maintain natural pacing and high clarity."
                        )
                    }))
                })

                // Direct children of BidiGenerateContentSetup according to Google Gemini Live API specification
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
                put("sessionResumption", JSONObject().apply {
                    put("handle", JSONObject.NULL)
                })
            })
        }
        Log.d(TAG, "Gemini Live setup: fusha-only, high-sensitivity VAD, exact literal mode=$unfilteredMode, voice=AUTO")
        webSocket?.send(setupPayload.toString())
    }

    fun sendAudioData(pcmData: ByteArray) {
        if (!isSetupComplete) return
        sendAudioNow(Base64.encodeToString(pcmData, Base64.NO_WRAP))
    }

    private fun sendAudioNow(base64Audio: String) {
        val socket = webSocket ?: return
        if (socket.queueSize() > 256 * 1024L) return
        val inputPayload = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("audio", JSONObject().apply {
                    put("mimeType", "audio/pcm;rate=16000")
                    put("data", base64Audio)
                })
            })
        }
        socket.send(inputPayload.toString())
    }

    fun disconnect() {
        isSetupComplete = false
        val oldSocket = webSocket
        webSocket = null
        oldSocket?.close(1000, "User requested stop")
        onStatusChanged?.invoke("Disconnected")
    }
}
