package com.alad.app.core.audio

import kotlin.math.sqrt

/**
 * Utility functions for audio signal processing, whisper/low-volume boost, and amplitude calculation.
 */
object AudioUtils {

    private const val MAX_AMPLITUDE_16BIT = 32767f

    /**
     * Calculates the Root Mean Square (RMS) of 16-bit signed PCM audio bytes.
     */
    fun calculateRms(pcmData: ByteArray): Float {
        if (pcmData.isEmpty()) return 0f

        var sum = 0.0
        val sampleCount = pcmData.size / 2

        for (i in 0 until sampleCount) {
            val byteIndex = i * 2
            if (byteIndex + 1 < pcmData.size) {
                val low = pcmData[byteIndex].toInt() and 0xFF
                val high = pcmData[byteIndex + 1].toInt() shl 8
                val sample = (low or high).toShort().toFloat()
                sum += sample * sample
            }
        }

        return if (sampleCount > 0) {
            sqrt(sum / sampleCount).toFloat()
        } else {
            0f
        }
    }

    /**
     * Gently boosts quiet/whispered speech (low RMS) without clipping normal or loud speech,
     * helping speech detection catch faint voices and whispers even near background noise.
     */
    fun applyWhisperBoost(pcmData: ByteArray): ByteArray {
        if (pcmData.size < 2) return pcmData
        val rms = calculateRms(pcmData)
        // Skip pure digital silence or already-loud audio
        if (rms < 12f || rms >= 2400f) return pcmData

        val targetRms = 2600f
        val gain = (targetRms / rms).coerceIn(1.0f, 4.5f)
        if (gain <= 1.05f) return pcmData

        val boosted = ByteArray(pcmData.size)
        val sampleCount = pcmData.size / 2
        for (i in 0 until sampleCount) {
            val byteIndex = i * 2
            val low = pcmData[byteIndex].toInt() and 0xFF
            val high = pcmData[byteIndex + 1].toInt() shl 8
            val sample = (low or high).toShort().toFloat()
            val scaled = (sample * gain).coerceIn(-MAX_AMPLITUDE_16BIT, MAX_AMPLITUDE_16BIT).toInt()
            boosted[byteIndex] = (scaled and 0xFF).toByte()
            boosted[byteIndex + 1] = ((scaled shr 8) and 0xFF).toByte()
        }
        return boosted
    }

    /**
     * Normalizes the RMS value to a 0.0f - 1.0f range with an optional visual boost factor.
     */
    fun normalizeRms(rms: Float, boostFactor: Float = 3.0f): Float {
        return (rms / MAX_AMPLITUDE_16BIT * boostFactor).coerceIn(0f, 1f)
    }

    /**
     * Applies a low-pass filter to smooth amplitude transitions for fluid UI animations.
     */
    fun smoothAmplitude(current: Float, target: Float, alpha: Float = 0.5f): Float {
        return current * (1f - alpha) + target * alpha
    }

    /**
     * Complete pipeline: takes raw PCM data and the previous amplitude,
     * calculates RMS, normalizes it, and returns the smoothed amplitude.
     */
    fun processPcmAmplitude(pcmData: ByteArray, currentAmplitude: Float): Float {
        val rms = calculateRms(pcmData)
        val normalized = normalizeRms(rms, boostFactor = 3.0f)
        return smoothAmplitude(current = currentAmplitude, target = normalized, alpha = 0.5f)
    }
}
