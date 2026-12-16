package com.castpocket.app.stream

import android.content.Context

enum class Platform(val defaultUrl: String) {
    TWITCH("rtmp://live.twitch.tv/app"),
    YOUTUBE("rtmp://a.rtmp.youtube.com/live2"),
    KICK(""),   // Kick her kullanıcıya kendi sunucu adresini verir
    CUSTOM("")
}

enum class AudioMode { MIC, INTERNAL, MIX }

/** Tüm yayın ve uygulama ayarları; uygulamanın kendi depolamasında saklanır. */
data class StreamSettings(
    // Bağlantı
    val platform: Platform = Platform.TWITCH,
    val serverUrl: String = Platform.TWITCH.defaultUrl,
    val streamKey: String = "",
    val autoReconnect: Boolean = true,
    val reconnectTries: Int = 5,
    // Görüntü
    val resolution: Int = 720,          // 480 / 720 / 1080 (kısa kenar)
    val fps: Int = 30,                  // 24 / 30 / 60
    val videoKbps: Int = 2500,          // 500..8000
    val keyframeSec: Int = 2,           // 1 / 2 / 4
    val portrait: Boolean = true,
    val adaptiveBitrate: Boolean = true,
    // Ses
    val audio: AudioMode = AudioMode.MIX,
    val audioKbps: Int = 160,           // 96 / 128 / 160 / 192 / 320
    val sampleRate: Int = 48_000,       // 44100 / 48000
    val stereo: Boolean = true,
    val echoCanceler: Boolean = false,
    val noiseSuppressor: Boolean = false,
    val micVolume: Int = 100,           // % (0..200)
    val internalVolume: Int = 100,      // % (0..200)
    // Aynı anda ek platform (sadece RTMP)
    val extraOn: Boolean = false,
    val extraPlatform: Platform = Platform.YOUTUBE,
    val extraServer: String = Platform.YOUTUBE.defaultUrl,
    val extraKey: String = ""
) {
    fun extraEndpoint(): String {
        val base = extraServer.trim().trimEnd('/')
        val key = extraKey.trim()
        return if (key.isEmpty()) base else "$base/$key"
    }

    /** Ek platform kullanılabilir mi: ikisi de rtmp(s) olmalı (WHIP sesi farklı kodlar). */
    fun extraUsable(): Boolean {
        fun rtmp(u: String) = u.trim().lowercase().let { it.startsWith("rtmp://") || it.startsWith("rtmps://") }
        return extraOn && rtmp(serverUrl) && rtmp(extraServer) && extraKey.isNotBlank()
    }

    /** Uzun kenar (16:9). */
    val longSide: Int get() = when (resolution) { 480 -> 854; 1080 -> 1920; else -> 1280 }

    /** http(s) sunucu adresi WHIP (WebRTC) demektir. */
    fun isWhip(): Boolean = serverUrl.trim().lowercase().let { it.startsWith("https://") || it.startsWith("http://") }

    /** RTMP adresi: sunucu + "/" + anahtar. */
    fun endpoint(): String {
        val base = serverUrl.trim().trimEnd('/')
        val key = streamKey.trim()
        return if (key.isEmpty()) base else "$base/$key"
    }

    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("platform", platform.name)
            .putString("server_${platform.name}", serverUrl)
            .putString("key_${platform.name}", streamKey)
            .putBoolean("extra_on", extraOn)
            .putString("extra_platform", extraPlatform.name)
            .putString("extra_server", extraServer)
            .putString("extra_key", extraKey)
            .putBoolean("auto_reconnect", autoReconnect)
            .putInt("reconnect_tries", reconnectTries)
            .putInt("resolution", resolution)
            .putInt("fps", fps)
            .putInt("video_kbps", videoKbps)
            .putInt("keyframe", keyframeSec)
            .putBoolean("portrait", portrait)
            .putBoolean("adaptive", adaptiveBitrate)
            .putString("audio", audio.name)
            .putInt("audio_kbps", audioKbps)
            .putInt("sample_rate", sampleRate)
            .putBoolean("stereo", stereo)
            .putBoolean("echo", echoCanceler)
            .putBoolean("noise", noiseSuppressor)
            .putInt("mic_volume", micVolume)
            .putInt("internal_volume", internalVolume)
            .apply()
    }

    companion object {
        private const val PREFS = "stream"

        /** Kalite seçilince önerilen bit hızı (kbps). */
        fun recommendedKbps(resolution: Int, fps: Int): Int {
            val base = when (resolution) { 480 -> 1200; 1080 -> 4500; else -> 2500 }
            return if (fps >= 60) (base * 1.5).toInt() else base
        }

        fun load(context: Context, platformOverride: Platform? = null): StreamSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = StreamSettings()
            val platform = platformOverride
                ?: runCatching { Platform.valueOf(p.getString("platform", null)!!) }.getOrDefault(d.platform)
            // Eski sürümdeki "quality" ayarını koru
            val oldQuality = p.getString("quality", null)
            val res = p.getInt("resolution", if (oldQuality == "FULL_HD") 1080 else d.resolution)
            val fps = p.getInt("fps", d.fps)
            return StreamSettings(
                platform = platform,
                serverUrl = p.getString("server_${platform.name}", null) ?: platform.defaultUrl,
                streamKey = p.getString("key_${platform.name}", "") ?: "",
                autoReconnect = p.getBoolean("auto_reconnect", d.autoReconnect),
                reconnectTries = p.getInt("reconnect_tries", d.reconnectTries),
                resolution = res,
                fps = fps,
                videoKbps = p.getInt("video_kbps", recommendedKbps(res, fps)),
                keyframeSec = p.getInt("keyframe", d.keyframeSec),
                portrait = p.getBoolean("portrait", d.portrait),
                adaptiveBitrate = p.getBoolean("adaptive", d.adaptiveBitrate),
                audio = runCatching { AudioMode.valueOf(p.getString("audio", null)!!) }.getOrDefault(d.audio),
                audioKbps = p.getInt("audio_kbps", d.audioKbps),
                sampleRate = p.getInt("sample_rate", d.sampleRate),
                stereo = p.getBoolean("stereo", d.stereo),
                echoCanceler = p.getBoolean("echo", d.echoCanceler),
                noiseSuppressor = p.getBoolean("noise", d.noiseSuppressor),
                micVolume = p.getInt("mic_volume", d.micVolume),
                internalVolume = p.getInt("internal_volume", d.internalVolume),
                extraOn = p.getBoolean("extra_on", d.extraOn),
                extraPlatform = runCatching { Platform.valueOf(p.getString("extra_platform", null)!!) }.getOrDefault(d.extraPlatform),
                extraServer = p.getString("extra_server", null) ?: d.extraServer,
                extraKey = p.getString("extra_key", null) ?: d.extraKey
            )
        }
    }
}
