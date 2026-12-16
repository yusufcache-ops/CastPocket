package com.castpocket.app.stream

import android.content.Context

enum class Platform(val defaultUrl: String) {
    TWITCH("rtmp://live.twitch.tv/app"),
    YOUTUBE("rtmp://a.rtmp.youtube.com/live2"),
    KICK(""),   // Kick her kullanıcıya kendi sunucu adresini verir
    CUSTOM("")
}

enum class AudioMode { MIC, INTERNAL, MIX }

enum class Quality(val width: Int, val height: Int, val bitrate: Int, val fps: Int) {
    HD(1280, 720, 2_500_000, 30),
    FULL_HD(1920, 1080, 4_500_000, 30)
}

/** Yayın ayarları; uygulamanın kendi depolamasında saklanır. */
data class StreamSettings(
    val platform: Platform = Platform.TWITCH,
    val serverUrl: String = Platform.TWITCH.defaultUrl,
    val streamKey: String = "",
    val audio: AudioMode = AudioMode.MIX,
    val quality: Quality = Quality.HD,
    val portrait: Boolean = true
) {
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
            .putString("audio", audio.name)
            .putString("quality", quality.name)
            .putBoolean("portrait", portrait)
            .apply()
    }

    companion object {
        private const val PREFS = "stream"

        fun load(context: Context, platformOverride: Platform? = null): StreamSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val platform = platformOverride
                ?: runCatching { Platform.valueOf(p.getString("platform", null)!!) }.getOrDefault(Platform.TWITCH)
            return StreamSettings(
                platform = platform,
                serverUrl = p.getString("server_${platform.name}", null) ?: platform.defaultUrl,
                streamKey = p.getString("key_${platform.name}", "") ?: "",
                audio = runCatching { AudioMode.valueOf(p.getString("audio", null)!!) }.getOrDefault(AudioMode.MIX),
                quality = runCatching { Quality.valueOf(p.getString("quality", null)!!) }.getOrDefault(Quality.HD),
                portrait = p.getBoolean("portrait", true)
            )
        }
    }
}
