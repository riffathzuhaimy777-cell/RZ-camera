package com.example.engine.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.sqrt

data class AudioLevelState(
    val leftDb: Float = -60f,
    val rightDb: Float = -60f,
    val sampleRateHz: Int = 48000,
    val isStereo: Boolean = true,
    val isActive: Boolean = false
)

/**
 * Real-time AudioRecord RMS/peak dBFS meter for Pro Video monitoring.
 * Only starts when RECORD_AUDIO permission is explicitly granted.
 */
class AudioMonitorEngine {

    private val _levels = MutableStateFlow(AudioLevelState())
    val levels: StateFlow<AudioLevelState> = _levels.asStateFlow()

    private var job: Job? = null

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope, hasPermission: Boolean) {
        if (!hasPermission || job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            val sampleRate = 48000
            val stereoBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val isStereo = stereoBuf > 0
            val channelConfig = if (isStereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val minBuf = if (isStereo) stereoBuf else AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@launch

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.CAMCORDER,
                    sampleRate,
                    channelConfig,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: return@launch

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@launch
            }

            val buffer = ShortArray(minBuf / 2)
            try {
                recorder.startRecording()
                _levels.value = _levels.value.copy(sampleRateHz = sampleRate, isStereo = isStereo, isActive = true)
                while (isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sumL = 0.0
                        var sumR = 0.0
                        var nL = 0
                        var nR = 0
                        val stride = if (isStereo) 2 else 1
                        var i = 0
                        while (i < read) {
                            val sl = buffer[i].toDouble() / 32768.0
                            sumL += sl * sl
                            nL++
                            if (isStereo && i + 1 < read) {
                                val sr = buffer[i + 1].toDouble() / 32768.0
                                sumR += sr * sr
                                nR++
                            }
                            i += stride
                        }
                        val rmsL = if (nL > 0) sqrt(sumL / nL) else 0.0
                        val rmsR = if (isStereo && nR > 0) sqrt(sumR / nR) else rmsL
                        val dbL = if (rmsL > 1e-6) (20.0 * log10(rmsL)).toFloat().coerceIn(-60f, 0f) else -60f
                        val dbR = if (rmsR > 1e-6) (20.0 * log10(rmsR)).toFloat().coerceIn(-60f, 0f) else -60f
                        _levels.value = AudioLevelState(dbL, dbR, sampleRate, isStereo, true)
                    }
                }
            } catch (_: Throwable) {
                // Gracefully release on audio focus loss or device disconnect
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                _levels.value = _levels.value.copy(isActive = false, leftDb = -60f, rightDb = -60f)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _levels.value = _levels.value.copy(isActive = false, leftDb = -60f, rightDb = -60f)
    }
}
