package com.example.voice

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log

/**
 * Attaches Android hardware/platform audio effects (AcousticEchoCanceler, NoiseSuppressor,
 * AutomaticGainControl) to an active [android.media.AudioRecord] session when supported by the
 * device. Fails gracefully with zero exceptions on unsupported devices or emulators.
 */
data class AudioEffectsStatus(
    val aecAvailable: Boolean = false,
    val aecEnabled: Boolean = false,
    val nsAvailable: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcAvailable: Boolean = false,
    val agcEnabled: Boolean = false,
) {
    fun summary(): String {
        val parts = buildList {
            if (aecEnabled) add("AEC")
            if (nsEnabled) add("NS")
            if (agcEnabled) add("AGC")
        }
        return if (parts.isEmpty()) "Software VAD (hardware FX unavailable)" else "Hardware ${parts.joinToString("+")}"
    }
}

class MayaAudioEffectsHelper {
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    fun attachToSession(audioSessionId: Int): AudioEffectsStatus {
        release()
        if (audioSessionId <= 0) {
            return AudioEffectsStatus()
        }

        val aecAvail = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)
        val aecOn = if (aecAvail) {
            runCatching {
                AcousticEchoCanceler.create(audioSessionId)?.let { effect ->
                    effect.enabled = true
                    aec = effect
                    effect.enabled
                } ?: false
            }.onFailure {
                Log.w(TAG, "AcousticEchoCanceler attach failed: ${it.message}")
            }.getOrDefault(false)
        } else {
            false
        }

        val nsAvail = runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false)
        val nsOn = if (nsAvail) {
            runCatching {
                NoiseSuppressor.create(audioSessionId)?.let { effect ->
                    effect.enabled = true
                    ns = effect
                    effect.enabled
                } ?: false
            }.onFailure {
                Log.w(TAG, "NoiseSuppressor attach failed: ${it.message}")
            }.getOrDefault(false)
        } else {
            false
        }

        val agcAvail = runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)
        val agcOn = if (agcAvail) {
            runCatching {
                AutomaticGainControl.create(audioSessionId)?.let { effect ->
                    effect.enabled = true
                    agc = effect
                    effect.enabled
                } ?: false
            }.onFailure {
                Log.w(TAG, "AutomaticGainControl attach failed: ${it.message}")
            }.getOrDefault(false)
        } else {
            false
        }

        val status = AudioEffectsStatus(
            aecAvailable = aecAvail,
            aecEnabled = aecOn,
            nsAvailable = nsAvail,
            nsEnabled = nsOn,
            agcAvailable = agcAvail,
            agcEnabled = agcOn,
        )
        Log.d(TAG, "Attached audio effects for session=$audioSessionId -> ${status.summary()}")
        return status
    }

    fun release() {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { agc?.release() }
        aec = null
        ns = null
        agc = null
    }

    companion object {
        private const val TAG = "MayaAudioEffects"
    }
}
