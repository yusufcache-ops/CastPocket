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
import com.pedro.library.base.StreamBase
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.BitrateAdapter
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.sqrt

/** Yayının o anki durumu (arayüz bunu gösterir). */
sealed class StreamState {
    object Idle : StreamState()
    object Connecting : StreamState()
    data class Live(val startedAt: Long, val bitrate: Long, val streaming: Boolean = true, val recording: Boolean = false) : StreamState()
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
        private const val EXTRA_RECORD_ONLY = "record_only"
        private const val ACTION_STOP = "com.castpocket.app.STOP"

        private val main = Handler(Looper.getMainLooper())
        var state: StreamState = StreamState.Idle
            private set
        var listener: ((StreamState) -> Unit)? = null
        /** Canlı ses seviyesi 0..100 (ses mikseri ekranı dinler). */
        var levelListener: ((Int) -> Unit)? = null
        private var instance: StreamService? = null

        /** Yayın sırasında sahneyi / bindirmeleri günceller. */
        fun applyScene(context: Context) { main.post { instance?.applyOverlays(SceneSettings.load(context)) } }

        /** Yayın sırasında yüz kamerasını açar/kapatır (uygulama öndeyken çağrılmalı). */
        fun applyFacecam(context: Context) { main.post { instance?.updateFacecam(SceneSettings.load(context)) } }

        /** Yayın sırasında sohbet kutusunu açar/kapatır/günceller. */
        fun applyChat(context: Context) { main.post { instance?.updateChat(SceneSettings.load(context)) } }

        /** Yayın sırasında ses seviyelerini ve susturmayı günceller. */
        fun applyAudio(context: Context) {
            main.post { instance?.applyAudioLevels(StreamSettings.load(context), SceneSettings.load(context)) }
        }

        private fun publish(s: StreamState) = main.post {
            state = s
            listener?.invoke(s)
        }

        /** Çıkış görüntüsü boyutu (önizleme oranı için); yayın yoksa 0. */
        val outputSize: Pair<Int, Int> get() = instance?.let { it.streamW to it.streamH } ?: (0 to 0)

        /** Uygulama içi önizleme: yayının işlenmiş görüntüsünü bu yüzeye çizer. */
        fun attachPreview(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
            main.post { instance?.startPreviewOn(st, w, h) }
        }

        fun detachPreview() { main.post { instance?.stopPreviewSafe() } }

        /** Yayında kaydı açar/kapatır. */
        fun toggleRecord() { main.post { instance?.toggleRecording() } }

        fun start(context: Context, resultCode: Int, data: Intent, recordOnly: Boolean = false) {
            val i = Intent(context, StreamService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
                .putExtra(EXTRA_RECORD_ONLY, recordOnly)
            context.startForegroundService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, StreamService::class.java).setAction(ACTION_STOP))
        }
    }

    private var stream: StreamBase? = null
    private var projection: MediaProjection? = null
    private var adapter: BitrateAdapter? = null
    private var audioSource: AudioSource? = null
    private var streamW = 0
    private var streamH = 0
    private var lastLevelAt = 0L
    private var recordOnly = false
    private var recordFile: java.io.File? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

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

        micInFgs = audioMode != AudioMode.INTERNAL
        startFg(withCamera = facecamAllowed(SceneSettings.load(this)))

        recordOnly = intent?.getBooleanExtra(EXTRA_RECORD_ONLY, false) ?: false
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
            AudioMode.MIC -> MicrophoneSource()
            AudioMode.INTERNAL -> InternalAudioSource(mp)
            AudioMode.MIX -> MixAudioSource(mp)
        }
        audioSource = audio
        // Ses seviyesini ölçmek için PCM verisine bakan efekt (sesi değiştirmez).
        val meter = object : CustomAudioEffect() {
            override fun process(pcmBuffer: ByteArray): ByteArray {
                val now = SystemClock.elapsedRealtime()
                if (now - lastLevelAt >= 100 && levelListener != null) {
                    lastLevelAt = now
                    var sum = 0.0
                    var n = 0
                    var i = 0
                    while (i + 1 < pcmBuffer.size) {
                        val v = ((pcmBuffer[i + 1].toInt() shl 8) or (pcmBuffer[i].toInt() and 0xFF)).toShort().toDouble()
                        sum += v * v; n++; i += 2
                    }
                    if (n > 0) {
                        val rms = sqrt(sum / n)
                        val db = if (rms > 0) 20 * log10(rms / Short.MAX_VALUE) else -60.0
                        val level = ((db + 60) / 60 * 100).toInt().coerceIn(0, 100)
                        main.post { levelListener?.invoke(level) }
                    }
                }
                return pcmBuffer
            }
        }
        when (audio) {
            is MicrophoneSource -> audio.setAudioEffect(meter)
            is InternalAudioSource -> audio.setAudioEffect(meter)
            is MixAudioSource -> audio.setAudioEffect(meter)
        }
        // http(s) adresi = WHIP (WebRTC); anahtar Bearer token olarak gider.
        val whip = s.isWhip() && !recordOnly
        val screen = ScreenSource(applicationContext, mp)
        val gs: StreamBase = if (whip) {
            CpWhipStream(applicationContext, this, screen, audio).also {
                it.getStreamClient().setAuthorization(s.streamKey.trim().ifEmpty { null })
            }
        } else GenericStream(applicationContext, this, screen, audio)
        // Ekran değişmese de sabit kare hızı gönder (platformlar bunu ister).
        gs.getGlInterface().setForceRender(true, if (whip) minOf(s.fps, 30) else s.fps)
        // WebRTC (WHIP) izleyicileri tarayıcıda çözer: en uyumlu H.264 profili,
        // en fazla 30 fps, sık anahtar kare ve makul bit hızı.
        val fps = if (whip) minOf(s.fps, 30) else s.fps
        val videoBps = (if (whip) minOf(s.videoKbps, 3000) else s.videoKbps) * 1000
        val ok = gs.prepareVideo(
            s.longSide, s.resolution, videoBps,
            fps = fps, iFrameInterval = if (whip) 1 else s.keyframeSec, rotation = if (s.portrait) 90 else 0,
            profile = if (whip) android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline else -1
        ) && gs.prepareAudio(
            if (whip) 48000 else s.sampleRate, s.stereo, s.audioKbps * 1000,
            echoCanceler = s.echoCanceler, noiseSuppressor = s.noiseSuppressor
        )
        if (!ok) throw IllegalStateException(getString(R.string.stream_error_prepare))
        if (s.adaptiveBitrate) {
            adapter = BitrateAdapter { gs.setVideoBitrateOnFly(it) }.apply { setMaxBitrate(videoBps) }
        }
        if (s.autoReconnect) gs.getStreamClient().setReTries(s.reconnectTries)
        streamW = if (s.portrait) s.resolution else s.longSide
        streamH = if (s.portrait) s.longSide else s.resolution
        stream = gs
        val sc = SceneSettings.load(this)
        applyAudioLevels(s, sc)
        applyOverlays(sc)
        updateFacecam(sc)
        updateChat(sc)
        if (recordOnly) {
            if (!startRecording()) throw IllegalStateException(getString(R.string.record_failed))
            publish(StreamState.Live(System.currentTimeMillis(), 0, streaming = false, recording = true))
            return
        }
        publish(StreamState.Connecting)
        gs.startStream(if (whip) s.serverUrl.trim() else s.endpoint())
    }

    // --- Ön plan servisi türleri ve yüz kamerası ---

    private var micInFgs = false
    private var cameraInFgs = false
    private var facecam: FacecamOverlay? = null

    private fun startFg(withCamera: Boolean) {
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (micInFgs) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (withCamera) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        ServiceCompat.startForeground(this, NOTIFY_ID, buildNotification(), type)
        cameraInFgs = withCamera
    }

    private fun facecamAllowed(sc: SceneSettings) = sc.facecamOn &&
        android.provider.Settings.canDrawOverlays(this) &&
        checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun updateFacecam(sc: SceneSettings) {
        if (stream == null) return
        if (facecamAllowed(sc)) {
            try {
                if (!cameraInFgs) startFg(withCamera = true)
                val f = facecam ?: FacecamOverlay(this).also { facecam = it }
                f.hide() // boyut değişmiş olabilir
                f.show(sc.facecamSize)
            } catch (e: Exception) {
                Log.w(TAG, "Yüz kamerası açılamadı", e)
            }
        } else {
            facecam?.hide()
        }
    }

    // --- Sohbet kutusu (Eggarcade sohbet katmanı) ---

    private var chat: ChatOverlay? = null
    private var alerts: ChatOverlay? = null

    private fun updateChat(sc: SceneSettings) {
        if (stream == null) return
        val canDraw = android.provider.Settings.canDrawOverlays(this)
        val url = sc.chatUrl.trim()
        if (sc.chatOn && url.startsWith("http") && canDraw) {
            runCatching { (chat ?: ChatOverlay(this).also { chat = it }).show(url, sc.chatWidth) }
                .onFailure { Log.w(TAG, "sohbet kutusu açılamadı", it) }
        } else chat?.hide()
        // Uyarı katmanı (jeton / takip), Eggarcade'in 640x180 oranında
        val aUrl = sc.alertUrl.trim()
        if (sc.alertOn && aUrl.startsWith("http") && canDraw) {
            runCatching { (alerts ?: ChatOverlay(this, "alert", 180f / 640f, 72).also { alerts = it }).show(aUrl, sc.alertWidth) }
                .onFailure { Log.w(TAG, "uyarı katmanı açılamadı", it) }
        } else alerts?.hide()
    }

    // --- Sahneler ve bindirmeler ---

    private var cardFilter: ImageObjectFilterRender? = null
    private var bannerFilter: ImageObjectFilterRender? = null
    private var lastScene: String? = null
    private var cardBitmap: android.graphics.Bitmap? = null
    private val fadeHandler = Handler(Looper.getMainLooper())

    /** Filtrenin saydamlığını ~400 ms'de from→to götürür; bitince done çağrılır. */
    private fun fade(f: ImageObjectFilterRender, from: Float, to: Float, done: (() -> Unit)? = null) {
        val steps = 16
        f.alpha = from
        for (i in 1..steps) fadeHandler.postDelayed({
            f.alpha = from + (to - from) * i / steps
            if (i == steps) done?.invoke()
        }, i * 25L)
    }

    private fun applyOverlays(sc: SceneSettings) {
        val gs = stream ?: return
        if (streamW == 0 || streamH == 0) return
        val gl = gs.getGlInterface()
        fadeHandler.removeCallbacksAndMessages(null)
        gl.clearFilters()
        val prevScene = lastScene
        val prevCard = cardBitmap
        val sceneKey = if (sc.scene == Scene.CUSTOM) "c${sc.activeCustom}" else sc.scene.name
        lastScene = sceneKey
        val animate = sc.fade && prevScene != null && prevScene != sceneKey
        cardFilter = null
        cardBitmap = null
        // Görüntü filtresi önce: bindirmeler (yazı, logo, kart) filtreden etkilenmez.
        when (sc.filter) {
            1 -> gl.addFilter(com.pedro.encoder.input.gl.render.filters.GreyScaleFilterRender())
            2 -> gl.addFilter(com.pedro.encoder.input.gl.render.filters.SepiaFilterRender())
            3 -> gl.addFilter(com.pedro.encoder.input.gl.render.filters.SaturationFilterRender().apply { setSaturation(0.5f) })
            4 -> gl.addFilter(com.pedro.encoder.input.gl.render.filters.SharpnessFilterRender())
            else -> Unit
        }
        bannerFilter = null
        if (sc.bannerOn && sc.bannerText.isNotBlank()) {
            val bmp = OverlayArt.banner(this, sc.bannerText.trim(), streamW, streamH)
            bannerFilter = ImageObjectFilterRender().also { f ->
                gl.addFilter(f)
                f.setImage(bmp)
                f.setScale(bmp.width * 100f / streamW, bmp.height * 100f / streamH)
                f.setPosition(3f, 3f)
            }
        }
        val logoFile = SceneSettings.logoFile(this)
        if (sc.logoOn && logoFile.exists()) {
            val bmp = android.graphics.BitmapFactory.decodeFile(logoFile.absolutePath)
            if (bmp != null && bmp.width > 0) {
                val w = sc.logoSize.toFloat()
                val h = w * bmp.height / bmp.width * streamW / streamH
                val m = 3f
                val x = if (sc.logoCorner % 2 == 0) m else 100f - m - w
                // Sol üstte yazı bandı varsa logoyu altına kaydır.
                val bannerShift = if (bannerFilter != null && sc.logoCorner == 0) 10f else 0f
                val y = if (sc.logoCorner < 2) m + bannerShift else 100f - m - h
                ImageObjectFilterRender().also { f ->
                    gl.addFilter(f)
                    f.setImage(bmp)
                    f.setScale(w, h)
                    f.setPosition(x, y)
                }
            }
        }
        val custom = sc.activeCustomScene()
        if (sc.scene == Scene.BRB || sc.scene == Scene.END || custom != null) {
            val bmp = if (custom != null) {
                val img = if (custom.hasImage) android.graphics.BitmapFactory.decodeFile(custom.imageFile(this).absolutePath) else null
                OverlayArt.customCard(this, custom.text, streamW, streamH, custom.color, img)
            } else {
                val text = if (sc.scene == Scene.BRB) sc.brbText else sc.endText
                val accent = if (sc.scene == Scene.BRB) 0xFFE11D48.toInt() else 0xFF34D399.toInt()
                OverlayArt.card(this, text, streamW, streamH, accent)
            }
            cardBitmap = bmp
            // Kartlar arası geçişte eski kart altta kalır, yenisi üstünde belirir.
            val under = if (animate && prevCard != null) fullScreen(gl, prevCard) else null
            cardFilter = fullScreen(gl, bmp).also { f ->
                if (animate) fade(f, 0f, 1f) { under?.let { gl.removeFilter(it) } }
            }
        } else if (animate && prevCard != null) {
            // Ekrana dönüş: eski kart yavaşça kaybolur.
            val out = fullScreen(gl, prevCard)
            fade(out, 1f, 0f) { gl.removeFilter(out) }
        }
    }

    private fun fullScreen(gl: com.pedro.library.view.GlStreamInterface, bmp: android.graphics.Bitmap) =
        ImageObjectFilterRender().also { f ->
            gl.addFilter(f)
            f.setImage(bmp)
            f.setScale(100f, 100f)
            f.setPosition(0f, 0f)
        }

    private fun applyAudioLevels(s: StreamSettings, sc: SceneSettings) {
        val mic = if (sc.micMuted) 0f else s.micVolume / 100f
        val internal = if (sc.internalMuted) 0f else s.internalVolume / 100f
        when (val a = audioSource) {
            is MicrophoneSource -> a.microphoneVolume = mic
            is InternalAudioSource -> a.internalVolume = internal
            is MixAudioSource -> { a.microphoneVolume = mic; a.internalVolume = internal }
            else -> Unit
        }
    }

    // --- Önizleme ---

    private fun startPreviewOn(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
        val gs = stream ?: return
        if (gs.isOnPreview) gs.stopPreview()
        runCatching { gs.startPreview(st, w, h) }.onFailure { Log.w(TAG, "önizleme açılamadı", it) }
    }

    private fun stopPreviewSafe() {
        val gs = stream ?: return
        if (gs.isOnPreview) runCatching { gs.stopPreview() }
    }

    // --- Yerel kayıt ---

    private fun startRecording(): Boolean {
        val gs = stream ?: return false
        if (gs.isRecording) return true
        val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: filesDir
        val name = "CastPocket_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".mp4"
        val f = java.io.File(dir, name)
        return runCatching {
            gs.startRecord(f.absolutePath) { status -> Log.i(TAG, "kayıt: $status") }
            recordFile = f
            true
        }.onFailure { Log.e(TAG, "kayıt başlatılamadı", it) }.getOrDefault(false)
    }

    private fun stopRecording() {
        val gs = stream ?: return
        if (!gs.isRecording) return
        runCatching { gs.stopRecord() }
        val f = recordFile ?: return
        recordFile = null
        // Dosya kapanınca galeriye (Filmler/CastPocket) taşı.
        Thread {
            Thread.sleep(500)
            val ok = runCatching { RecordSaver.toGallery(this, f) }.onFailure { Log.e(TAG, "galeriye kaydedilemedi", it) }.getOrDefault(false)
            if (ok) main.post { android.widget.Toast.makeText(applicationContext, R.string.record_saved, android.widget.Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun toggleRecording() {
        val gs = stream ?: return
        val cur = state as? StreamState.Live
        if (gs.isRecording) {
            if (recordOnly) { stopEverything(); return }
            stopRecording()
        } else if (!startRecording()) {
            android.widget.Toast.makeText(applicationContext, R.string.record_failed, android.widget.Toast.LENGTH_SHORT).show()
        }
        if (cur != null) publish(cur.copy(recording = gs.isRecording))
    }

    private fun stopEverything(keepError: Boolean = false) {
        stopPreviewSafe()
        stopRecording()
        facecam?.hide()
        facecam = null
        chat?.hide()
        chat = null
        alerts?.hide()
        alerts = null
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
        if (instance === this) instance = null
        facecam?.hide()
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
    override fun onConnectionStarted(url: String) { Log.i(TAG, "bağlanıyor: ${url.substringBefore("://")}"); publish(StreamState.Connecting) }
    override fun onConnectionSuccess() { Log.i(TAG, "bağlandı"); publish(StreamState.Live(System.currentTimeMillis(), 0, recording = stream?.isRecording == true)) }
    override fun onNewBitrate(bitrate: Long) {
        stream?.let { adapter?.adaptBitrate(bitrate, it.getStreamClient().hasCongestion()) }
        val cur = state
        if (cur is StreamState.Live) publish(cur.copy(bitrate = bitrate))
    }
    override fun onConnectionFailed(reason: String) {
        Log.w(TAG, "bağlantı hatası: $reason")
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
