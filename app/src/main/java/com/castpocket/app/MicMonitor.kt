package com.castpocket.app

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Mikrofonu açar ve ses seviyesini (0-100) [onLevel] ile bildirir.
 * 2. aşamada aynı ses verisi yayına gönderilecek.
 */
class MicMonitor(private val onLevel: (Int) -> Unit) {

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    val isRunning: Boolean get() = running

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(): Boolean {
        if (running) return true
        val bufSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (bufSize <= 0) return false
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize * 2
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        record = rec
        running = true
        rec.startRecording()
        thread = Thread({ readLoop(rec, bufSize) }, "CastPocket-Mic").also { it.start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        record?.run {
            runCatching { stop() }
            release()
        }
        record = null
        onLevel(0)
    }

    private fun readLoop(rec: AudioRecord, bufSize: Int) {
        val buf = ShortArray(bufSize / 2)
        while (running) {
            val n = rec.read(buf, 0, buf.size)
            if (n <= 0) continue
            var sum = 0.0
            for (i in 0 until n) sum += buf[i].toDouble() * buf[i]
            val rms = sqrt(sum / n)
            // -60 dBFS..0 dBFS -> 0..100
            val db = if (rms > 0) 20 * log10(rms / Short.MAX_VALUE) else -60.0
            onLevel(((db + 60) / 60 * 100).toInt().coerceIn(0, 100))
        }
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
    }
}
