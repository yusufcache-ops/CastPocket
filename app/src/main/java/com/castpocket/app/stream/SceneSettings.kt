package com.castpocket.app.stream

import android.content.Context

enum class Scene { SCREEN, BRB, END, CUSTOM }

/** Kullanıcının oluşturduğu sahne: yazı, renk ve isteğe bağlı arka plan resmi. */
data class CustomScene(val id: Int, val name: String, val text: String, val color: Int, val hasImage: Boolean = false) {
    fun imageFile(context: Context) = java.io.File(context.filesDir, "scene_$id.png")

    fun toJson() = org.json.JSONObject().put("id", id).put("name", name).put("text", text)
        .put("color", color).put("image", hasImage)

    companion object {
        fun fromJson(o: org.json.JSONObject) = CustomScene(
            o.getInt("id"), o.optString("name"), o.optString("text"), o.optInt("color", 0xFF6D4AFF.toInt()), o.optBoolean("image")
        )
    }
}

/** Sahne ve ses mikseri ayarları (yayın sırasında da değiştirilebilir). */
data class SceneSettings(
    val scene: Scene = Scene.SCREEN,
    val brbText: String = "Birazdan dönüyoruz",
    val endText: String = "İzlediğin için teşekkürler!",
    val bannerOn: Boolean = false,
    val bannerText: String = "",
    val micMuted: Boolean = false,
    val internalMuted: Boolean = false,
    val facecamOn: Boolean = false,
    val facecamSize: Int = 128,         // dp: 96 / 128 / 168
    val logoOn: Boolean = false,
    val logoCorner: Int = 1,            // 0 sol üst, 1 sağ üst, 2 sol alt, 3 sağ alt
    val logoSize: Int = 18,             // yayın genişliğinin yüzdesi: 10 / 18 / 28
    val fade: Boolean = true,           // sahne geçişi: yumuşak (true) / kes (false)
    val filter: Int = 0,                // 0 yok, 1 siyah-beyaz, 2 sepya, 3 canlı renk, 4 keskin
    val chatOn: Boolean = false,
    val chatUrl: String = "",          // Eggarcade "Katman adresi"
    val chatWidth: Int = 240,           // dp: 180 / 240 / 300
    val alertOn: Boolean = false,
    val alertUrl: String = "",         // Eggarcade "Birleşik uyarı adresi"
    val alertWidth: Int = 320,          // dp: 240 / 320 / 400 (oran 640x180)
    val custom: List<CustomScene> = emptyList(),
    val activeCustom: Int = -1
) {
    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("scene", scene.name)
            .putString("brb_text", brbText)
            .putString("end_text", endText)
            .putBoolean("banner_on", bannerOn)
            .putString("banner_text", bannerText)
            .putBoolean("mic_muted", micMuted)
            .putBoolean("internal_muted", internalMuted)
            .putBoolean("facecam_on", facecamOn)
            .putInt("facecam_size", facecamSize)
            .putBoolean("logo_on", logoOn)
            .putInt("logo_corner", logoCorner)
            .putInt("logo_size", logoSize)
            .putBoolean("fade", fade)
            .putInt("filter", filter)
            .putBoolean("chat_on", chatOn)
            .putString("chat_url", chatUrl)
            .putInt("chat_width", chatWidth)
            .putBoolean("alert_on", alertOn)
            .putString("alert_url", alertUrl)
            .putInt("alert_width", alertWidth)
            .putString("custom_scenes", org.json.JSONArray().apply { custom.forEach { put(it.toJson()) } }.toString())
            .putInt("active_custom", activeCustom)
            .apply()
    }

    /** Yayındaki özel sahne (seçili değilse null). */
    fun activeCustomScene(): CustomScene? = if (scene == Scene.CUSTOM) custom.firstOrNull { it.id == activeCustom } else null

    companion object {
        private const val PREFS = "scene"

        /** Galeriden seçilen logo/resim burada saklanır. */
        fun logoFile(context: Context) = java.io.File(context.filesDir, "logo.png")

        fun load(context: Context): SceneSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = SceneSettings()
            return SceneSettings(
                scene = runCatching { Scene.valueOf(p.getString("scene", null)!!) }.getOrDefault(d.scene),
                brbText = p.getString("brb_text", null) ?: d.brbText,
                endText = p.getString("end_text", null) ?: d.endText,
                bannerOn = p.getBoolean("banner_on", d.bannerOn),
                bannerText = p.getString("banner_text", null) ?: d.bannerText,
                micMuted = p.getBoolean("mic_muted", d.micMuted),
                internalMuted = p.getBoolean("internal_muted", d.internalMuted),
                facecamOn = p.getBoolean("facecam_on", d.facecamOn),
                facecamSize = p.getInt("facecam_size", d.facecamSize),
                logoOn = p.getBoolean("logo_on", d.logoOn),
                logoCorner = p.getInt("logo_corner", d.logoCorner),
                logoSize = p.getInt("logo_size", d.logoSize),
                fade = p.getBoolean("fade", d.fade),
                filter = p.getInt("filter", d.filter),
                chatOn = p.getBoolean("chat_on", d.chatOn),
                chatUrl = p.getString("chat_url", null) ?: d.chatUrl,
                chatWidth = p.getInt("chat_width", d.chatWidth),
                alertOn = p.getBoolean("alert_on", d.alertOn),
                alertUrl = p.getString("alert_url", null) ?: d.alertUrl,
                alertWidth = p.getInt("alert_width", d.alertWidth),
                custom = runCatching {
                    val a = org.json.JSONArray(p.getString("custom_scenes", "[]"))
                    (0 until a.length()).map { CustomScene.fromJson(a.getJSONObject(it)) }
                }.getOrDefault(emptyList()),
                activeCustom = p.getInt("active_custom", -1)
            )
        }
    }
}
