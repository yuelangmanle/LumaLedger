package com.example.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

/**
 * Tactile in-app AAC voice memo recorder outputting real-time waveform bars (~24fps) and elapsed ms.
 */
class VoiceMemoRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startElapsedMs: Long = 0L
    private var meterJob: Job? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _waveformBars = MutableStateFlow(List(24) { 0.12f })
    val waveformBars: StateFlow<List<Float>> = _waveformBars.asStateFlow()

    fun start(destFile: File, scope: CoroutineScope): Result<Unit> {
        if (_isRecording.value) return Result.success(Unit)
        return runCatching {
            destFile.parentFile?.mkdirs()
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context.applicationContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(128_000)
            mr.setAudioSamplingRate(44_100)
            mr.setOutputFile(destFile.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            outputFile = destFile
            startElapsedMs = System.currentTimeMillis()
            _elapsedMs.value = 0L
            _waveformBars.value = List(24) { 0.12f }
            _isRecording.value = true

            meterJob?.cancel()
            meterJob = scope.launch(Dispatchers.Main.immediate) {
                while (isActive && _isRecording.value) {
                    _elapsedMs.value = (System.currentTimeMillis() - startElapsedMs).coerceAtLeast(0L)
                    val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                    val normalized = sqrt((amp / 32767f).coerceIn(0f, 1f)).coerceIn(0.10f, 1f)
                    val current = _waveformBars.value
                    _waveformBars.value = current.drop(1) + normalized
                    delay(48L)
                }
            }
        }.onFailure {
            cancelAndClean()
        }
    }

    fun stopAndReturnFile(): Pair<File, Long>? {
        val file = outputFile
        val elapsed = _elapsedMs.value
        meterJob?.cancel()
        meterJob = null
        _isRecording.value = false
        val stoppedCleanly = runCatching {
            recorder?.stop()
            true
        }.getOrDefault(false)
        runCatching { recorder?.release() }
        recorder = null
        outputFile = null
        if (!stoppedCleanly || file == null || !file.exists() || file.length() < 512L) {
            file?.delete()
            return null
        }
        val measuredDuration = MediaProbeHelper.probeVideoOrAudioDuration(file.absolutePath).coerceAtLeast(elapsed)
        return file to measuredDuration
    }

    fun cancelAndClean() {
        meterJob?.cancel()
        meterJob = null
        _isRecording.value = false
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        outputFile?.delete()
        outputFile = null
        _elapsedMs.value = 0L
        _waveformBars.value = List(24) { 0.12f }
    }
}
