package com.castpocket.app.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.castpocket.app.MainActivity
import com.castpocket.app.R
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.BitrateAdapter

/** Yayının o anki durumu (arayüz bunu gösterir). */
sealed class StreamState {
    object Idle : StreamState()
    object Connecting : StreamState()
    data class Live(val startedAt: Long, val bitrate: Long) : StreamState()
    data class Error(val message: String) : StreamState()
}

/**
 * Ekranı yakalayıp RTMP ile yayınlayan ön plan servisi.
 * Android 14+ kuralı: ekran izni alındıktan sonra önce startForeground, sonra getMediaProjection.
 */
class StreamService : Service(), ConnectChecker {

    companion object {
        private const val TAG = "CastPocket"
        private const val CHANNEL_ID = "stream"
        private const val NOTIFY_ID = 1
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"
        private const val ACTION_STOP = "com.castpocket.app.STOP"

        private val main = Handler(Looper.getMainLooper())
        var state: StreamState = StreamState.Idle
            private set
        var listener: ((StreamState) -> Unit)? = null

        private fun publish(s: StreamState) = main.post {
            state = s
            listener?.invoke(s)
        }

        fun start(context: Context, resultCode: Int, data: Intent) {
            val i = Intent(context, StreamService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            context.startForegroundService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, StreamService::class.java).setAction(ACTION_STOP))
        }
    }

    private var stream: GenericStream? = null
    private var projection: MediaProjection? = null
    private var adapter: BitrateAdapter? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val settings = StreamSettings.load(this)
        val micAllowed = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val audioMode = if (micAllowed) settings.audio else AudioMode.INTERNAL

        var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (audioMode != AudioMode.INTERNAL) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        ServiceCompat.startForeground(this, NOTIFY_ID, buildNotification(), fgsType)

        try {
            startStreaming(resultCode, data, settings, audioMode)
        } catch (e: Exception) {
            Log.e(TAG, "Yayın başlatılamadı", e)
            publish(StreamState.Error(e.message ?: getString(R.string.stream_error_generic)))
            stopEverything(keepError = true)
        }
        return START_NOT_STICKY
    }

    private fun startStreaming(resultCode: Int, data: Intent, s: StreamSettings, audioMode: AudioMode) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(resultCode, data)
            ?: throw IllegalStateException(getString(R.string.stream_error_projection))
        // Kullanıcı sistemden ekran paylaşımını durdurursa yayını da bitir.
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopEverything() } }
        }, main)
        projection = mp

        val audio: AudioSource = when (audioMode) {
            AudioMode.MIC -> MicrophoneSource().apply { microphoneVolume = s.micVolume / 100f }
            AudioMode.INTERNAL -> InternalAudioSource(mp)
            AudioMode.MIX -> MixAudioSource(mp).apply {
                microphoneVolume = s.micVolume / 100f
                internalVolume = s.internalVolume / 100f
            }
        }
        val gs = GenericStream(applicationContext, this, ScreenSource(applicationContext, mp), audio)
        // Ekran değişmese de sabit kare hızı gönder (platformlar bunu ister).
        gs.getGlInterface().setForceRender(true, s.fps)
        val videoBps = s.videoKbps * 1000
        val ok = gs.prepareVideo(
            s.longSide, s.resolution, videoBps,
            fps = s.fps, iFrameInterval = s.keyframeSec, rotation = if (s.portrait) 90 else 0
        ) && gs.prepareAudio(
            s.sampleRate, s.stereo, s.audioKbps * 1000,
            echoCanceler = s.echoCanceler, noiseSuppressor = s.noiseSuppressor
        )
        if (!ok) throw IllegalStateException(getString(R.string.stream_error_prepare))
        if (s.adaptiveBitrate) {
            adapter = BitrateAdapter { gs.setVideoBitrateOnFly(it) }.apply { setMaxBitrate(videoBps) }
        }
        if (s.autoReconnect) gs.getStreamClient().setReTries(s.reconnectTries)
        stream = gs
        publish(StreamState.Connecting)
        gs.startStream(s.endpoint())
    }

    private fun stopEverything(keepError: Boolean = false) {
        stream?.let {
            if (it.isStreaming) it.stopStream()
            it.release()
        }
        stream = null
        projection?.stop()
        projection = null
        if (!keepError) publish(StreamState.Idle)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stream?.let { if (it.isStreaming) it.stopStream(); it.release() }
        projection?.stop()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, StreamService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop_stream), stop)
            .build()
    }

    // --- ConnectChecker (RootEncoder bağlantı olayları) ---
    override fun onConnectionStarted(url: String) { publish(StreamState.Connecting) }
    override fun onConnectionSuccess() { publish(StreamState.Live(System.currentTimeMillis(), 0)) }
    override fun onNewBitrate(bitrate: Long) {
        stream?.let { adapter?.adaptBitrate(bitrate, it.getStreamClient().hasCongestion()) }
        val cur = state
        if (cur is StreamState.Live) publish(cur.copy(bitrate = bitrate))
    }
    override fun onConnectionFailed(reason: String) {
        // Otomatik yeniden bağlanma: deneme hakkı varsa 5 sn sonra tekrar dener.
        val gs = stream
        if (gs != null && StreamSettings.load(this).autoReconnect && gs.getStreamClient().reTry(5000, reason)) {
            publish(StreamState.Connecting)
            return
        }
        publish(StreamState.Error(getString(R.string.stream_error_connect, reason)))
        main.post { stopEverything(keepError = true) }
    }
    override fun onDisconnect() {
        if (state !is StreamState.Error) publish(StreamState.Idle)
    }
    override fun onAuthError() {
        publish(StreamState.Error(getString(R.string.stream_error_auth)))
        main.post { stopEverything(keepError = true) }
    }
    override fun onAuthSuccess() = Unit
}
