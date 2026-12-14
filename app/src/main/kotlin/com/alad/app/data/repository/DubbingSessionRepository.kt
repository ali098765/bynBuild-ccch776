package com.alad.app.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for the real-time dubbing session state.
 * Decouples the Android Service lifecycle from UI components (MainScreen, OverlayWidget).
 */
object DubbingSessionRepository {

    private var isNewTurn = true
    private var isNewSourceTurn = true
    private var currentTranslationTurn = ""
    private var currentSourceTurn = ""

    private val _isDubbingRunning = MutableStateFlow(false)
    val isDubbingRunning: StateFlow<Boolean> = _isDubbingRunning.asStateFlow()

    private val _audioAmplitude = MutableStateFlow(0f)
    val audioAmplitude: StateFlow<Float> = _audioAmplitude.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Disconnected")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    // Live translated subtitle text
    private val _liveSubtitleText = MutableStateFlow("")
    val liveSubtitleText: StateFlow<String> = _liveSubtitleText.asStateFlow()

    // Live source audio transcript text (for dual subtitle display)
    private val _liveSourceSubtitleText = MutableStateFlow("")
    val liveSourceSubtitleText: StateFlow<String> = _liveSourceSubtitleText.asStateFlow()

    private val _isSubtitleOverlayVisible = MutableStateFlow(true)
    val isSubtitleOverlayVisible: StateFlow<Boolean> = _isSubtitleOverlayVisible.asStateFlow()

    // Real-time audio mixer session controls
    private val _dubbingVolume = MutableStateFlow(1.0f)
    val dubbingVolume: StateFlow<Float> = _dubbingVolume.asStateFlow()

    private val _isDubbingMuted = MutableStateFlow(false)
    val isDubbingMuted: StateFlow<Boolean> = _isDubbingMuted.asStateFlow()

    private val _originalVolumeRatio = MutableStateFlow(0.30f)
    val originalVolumeRatio: StateFlow<Float> = _originalVolumeRatio.asStateFlow()

    private val _isOriginalMuted = MutableStateFlow(false)
    val isOriginalMuted: StateFlow<Boolean> = _isOriginalMuted.asStateFlow()

    private val _showDualSubtitles = MutableStateFlow(true)
    val showDualSubtitles: StateFlow<Boolean> = _showDualSubtitles.asStateFlow()

    private val _translationDelayMs = MutableStateFlow(0)
    val translationDelayMs: StateFlow<Int> = _translationDelayMs.asStateFlow()
    private val _backgroundTransparency = MutableStateFlow(0f)
    val backgroundTransparency: StateFlow<Float> = _backgroundTransparency.asStateFlow()
    private val _subtitleLines = MutableStateFlow(3)
    val subtitleLines: StateFlow<Int> = _subtitleLines.asStateFlow()
    private val _subtitleFontSize = MutableStateFlow(16f)
    val subtitleFontSize: StateFlow<Float> = _subtitleFontSize.asStateFlow()
    private val _subtitleTextAlpha = MutableStateFlow(1f)
    val subtitleTextAlpha: StateFlow<Float> = _subtitleTextAlpha.asStateFlow()
    private val _subtitleDisplayMode = MutableStateFlow("BOTH")
    val subtitleDisplayMode: StateFlow<String> = _subtitleDisplayMode.asStateFlow()

    fun setTranslationDelayMs(value: Int) { _translationDelayMs.value = value.coerceIn(0, 5000) }
    fun setBackgroundTransparency(value: Float) { _backgroundTransparency.value = value.coerceIn(0f, 100f) }
    fun setSubtitleLines(value: Int) { _subtitleLines.value = value.coerceIn(1, 8) }
    fun setSubtitleFontSize(value: Float) { _subtitleFontSize.value = value.coerceIn(10f, 32f) }
    fun setSubtitleTextAlpha(value: Float) { _subtitleTextAlpha.value = value.coerceIn(0f, 1f) }
    fun setSubtitleDisplayMode(value: String) { _subtitleDisplayMode.value = value }

    fun setDubbingRunning(running: Boolean) {
        _isDubbingRunning.value = running
        if (!running) {
            _audioAmplitude.value = 0f
            _connectionStatus.value = "Disconnected"
            clearSubtitle()
        }
    }

    fun setAudioAmplitude(amplitude: Float) {
        _audioAmplitude.value = amplitude
    }

    fun setConnectionStatus(status: String) {
        _connectionStatus.value = status
    }

    fun appendSubtitleText(textChunk: String) {
        val trimmed = textChunk.trim()
        if (trimmed.isEmpty()) return
        if (isNewTurn) {
            isNewTurn = false
            currentTranslationTurn = trimmed
            _liveSubtitleText.value = if (_liveSubtitleText.value.isEmpty()) trimmed else _liveSubtitleText.value + "\n" + trimmed
        } else {
            val updated = when {
                trimmed.startsWith(currentTranslationTurn, ignoreCase = true) -> trimmed
                currentTranslationTurn.startsWith(trimmed, ignoreCase = true) || currentTranslationTurn.endsWith(trimmed, ignoreCase = true) -> currentTranslationTurn
                else -> currentTranslationTurn + (if (currentTranslationTurn.endsWith(" ") || trimmed.startsWith(" ") || trimmed.startsWith(",") || trimmed.startsWith(".")) trimmed else " " + trimmed)
            }
            currentTranslationTurn = updated
            val old = _liveSubtitleText.value
            val prefix = old.substringBeforeLast("\n", "")
            _liveSubtitleText.value = (if (prefix.isEmpty()) updated else "$prefix\n$updated").takeLast(1600)
        }
    }

    fun appendSourceSubtitleText(textChunk: String) {
        val trimmed = textChunk.trim()
        if (trimmed.isEmpty()) return
        if (isNewSourceTurn) {
            isNewSourceTurn = false
            currentSourceTurn = trimmed
            _liveSourceSubtitleText.value = if (_liveSourceSubtitleText.value.isEmpty()) trimmed else _liveSourceSubtitleText.value + "\n" + trimmed
        } else {
            val updated = when {
                trimmed.startsWith(currentSourceTurn, ignoreCase = true) -> trimmed
                currentSourceTurn.startsWith(trimmed, ignoreCase = true) || currentSourceTurn.endsWith(trimmed, ignoreCase = true) -> currentSourceTurn
                else -> currentSourceTurn + (if (currentSourceTurn.endsWith(" ") || trimmed.startsWith(" ") || trimmed.startsWith(",") || trimmed.startsWith(".")) trimmed else " " + trimmed)
            }
            currentSourceTurn = updated
            val old = _liveSourceSubtitleText.value
            val prefix = old.substringBeforeLast("\n", "")
            _liveSourceSubtitleText.value = (if (prefix.isEmpty()) updated else "$prefix\n$updated").takeLast(1600)
        }
    }

    fun onTurnComplete() {
        isNewTurn = true
        isNewSourceTurn = true
        currentTranslationTurn = ""
        currentSourceTurn = ""
    }

    fun clearSubtitle() {
        _liveSubtitleText.value = ""
        _liveSourceSubtitleText.value = ""
        isNewTurn = true
        isNewSourceTurn = true
        currentTranslationTurn = ""
        currentSourceTurn = ""
    }

    fun toggleSubtitleOverlayVisibility() {
        val newVisibility = !_isSubtitleOverlayVisible.value
        _isSubtitleOverlayVisible.value = newVisibility
        if (newVisibility) {
            clearSubtitle()
        }
    }

    fun setSubtitleOverlayVisibility(visible: Boolean) {
        _isSubtitleOverlayVisible.value = visible
        if (visible) {
            clearSubtitle()
        }
    }

    fun setDubbingVolume(volume: Float) {
        _dubbingVolume.value = volume.coerceIn(0f, 1f)
    }

    fun toggleDubbingMute() {
        _isDubbingMuted.value = !_isDubbingMuted.value
    }

    fun setDubbingMuted(muted: Boolean) {
        _isDubbingMuted.value = muted
    }

    fun setOriginalVolumeRatio(ratio: Float) {
        _originalVolumeRatio.value = ratio.coerceIn(0f, 1f)
    }

    fun toggleOriginalMute() {
        _isOriginalMuted.value = !_isOriginalMuted.value
    }

    fun setOriginalMuted(muted: Boolean) {
        _isOriginalMuted.value = muted
    }

    fun setShowDualSubtitles(show: Boolean) {
        _showDualSubtitles.value = show
    }

    fun resetSession() {
        _isDubbingRunning.value = false
        _audioAmplitude.value = 0f
        _connectionStatus.value = "Disconnected"
        clearSubtitle()
    }
}
