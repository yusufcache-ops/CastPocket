package com.castpocket.app

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.castpocket.app.databinding.FragmentScenesBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.CustomScene
import com.castpocket.app.stream.Scene
import com.castpocket.app.stream.SceneSettings
import com.castpocket.app.stream.StreamService
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.stream.StreamState

/** "Sahne ve Ses": sahne geçişi, yazı bandı, susturma ve ses mikseri. Yayın sırasında anında uygulanır. */
class ScenesFragment : FormFragment() {

    private lateinit var binding: FragmentScenesBinding
    private var sc = SceneSettings()
    private var st = StreamSettings()
    private var meter: ProgressBar? = null
    private var meterLabel: TextView? = null

    override fun onCreateView(inflater: android.view.LayoutInflater, container: android.view.ViewGroup?, savedInstanceState: Bundle?): android.view.View {
        binding = FragmentScenesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyInsets(binding.root, binding.content)
        sc = SceneSettings.load(ctx)
        st = StreamSettings.load(ctx)
        build()
    }

    override fun onStart() {
        super.onStart()
        StreamService.levelListener = { lvl ->
            meter?.progress = lvl
            meterLabel?.text = "${(lvl * 60 / 100) - 60} dB"
        }
    }

    override fun onStop() {
        super.onStop()
        StreamService.levelListener = null
        sc.save(ctx)
    }

    private fun updateScene(n: SceneSettings, overlays: Boolean = true) {
        sc = n
        sc.save(ctx)
        if (overlays) StreamService.applyScene(ctx) else StreamService.applyAudio(ctx)
    }

    private fun updateStream(n: StreamSettings) {
        // Sadece ses seviyelerini yaz; diğer ayarlar (anahtar, kalite) başka sayfada değişmiş olabilir.
        st = StreamSettings.load(ctx).copy(micVolume = n.micVolume, internalVolume = n.internalVolume)
        st.save(ctx)
        StreamService.applyAudio(ctx)
    }

    private fun build() {
        val root = binding.sections
        root.removeAllViews()

        // Sahneler (2x2 ızgara)
        val scenes = section(root, R.string.sec_scenes)
        // Hazır sahneler + kullanıcının sahneleri + "Sahne ekle"
        val cards = mutableListOf<View>()
        cards += sceneCard(getString(R.string.scene_screen), intArrayOf(0xFF0F172A.toInt(), 0xFF6D4AFF.toInt()), sc.scene == Scene.SCREEN) {
            updateScene(sc.copy(scene = Scene.SCREEN)); build() }
        cards += sceneCard(getString(R.string.scene_brb), intArrayOf(0xFFE11D48.toInt(), 0xFFFBBF24.toInt()), sc.scene == Scene.BRB) {
            updateScene(sc.copy(scene = Scene.BRB)); build() }
        cards += sceneCard(getString(R.string.scene_end), intArrayOf(0xFF0F0F1C.toInt(), 0xFF34D399.toInt()), sc.scene == Scene.END) {
            updateScene(sc.copy(scene = Scene.END)); build() }
        sc.custom.forEach { cs ->
            cards += sceneCard(cs.name, intArrayOf(0xFF0F0F1C.toInt(), cs.color), sc.scene == Scene.CUSTOM && sc.activeCustom == cs.id,
                onLong = { editCustomScene(cs) }) {
                updateScene(sc.copy(scene = Scene.CUSTOM, activeCustom = cs.id)); build() }
        }
        cards += sceneCard(getString(R.string.scene_add), null, false) { editCustomScene(null) }
        var row: LinearLayout? = null
        cards.forEachIndexed { i, card ->
            if (i % 2 == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                scenes.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = dp(10)
                })
            }
            row!!.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % 2 == 0) marginEnd = dp(10)
            })
        }
        if (cards.size % 2 == 1) row!!.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        label(scenes, R.string.scene_live_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        label(scenes, R.string.label_filter)
        chips(scenes, listOf(getString(R.string.filter_none), getString(R.string.filter_grey), getString(R.string.filter_sepia),
            getString(R.string.filter_vivid), getString(R.string.filter_sharp)), sc.filter.coerceIn(0, 4)) {
            updateScene(sc.copy(filter = it))
        }
        label(scenes, R.string.label_transition)
        chips(scenes, listOf(getString(R.string.transition_fade), getString(R.string.transition_cut)), if (sc.fade) 0 else 1) {
            updateScene(sc.copy(fade = it == 0), overlays = false)
        }
        label(scenes, R.string.label_brb_text)
        input(scenes, sc.brbText, R.string.scene_brb, InputType.TYPE_CLASS_TEXT) { updateScene(sc.copy(brbText = it), overlays = false) }
        label(scenes, R.string.label_end_text)
        input(scenes, sc.endText, R.string.scene_end, InputType.TYPE_CLASS_TEXT) { updateScene(sc.copy(endText = it), overlays = false) }

        // Kaynaklar
        val src = section(root, R.string.sec_sources)
        toggle(src, R.string.label_banner, sc.bannerOn, top = false) { updateScene(sc.copy(bannerOn = it)) }
        input(src, sc.bannerText, R.string.hint_banner, InputType.TYPE_CLASS_TEXT) { updateScene(sc.copy(bannerText = it), overlays = false) }
        toggle(src, R.string.label_logo, sc.logoOn) { on ->
            if (on && !SceneSettings.logoFile(ctx).exists()) launchLogoPicker()
            else { updateScene(sc.copy(logoOn = on)); build() }
        }
        if (sc.logoOn) {
            val pick = android.widget.Button(ctx, null, 0, R.style.CastPocket_SecondaryButton).apply {
                setText(R.string.logo_change)
                setOnClickListener { launchLogoPicker() }
            }
            src.addView(pick, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            label(src, R.string.label_logo_corner)
            chips(src, listOf(getString(R.string.corner_tl), getString(R.string.corner_tr), getString(R.string.corner_bl), getString(R.string.corner_br)),
                sc.logoCorner.coerceIn(0, 3)) { updateScene(sc.copy(logoCorner = it)) }
            label(src, R.string.label_logo_size)
            val lsizes = listOf(10, 18, 28)
            chips(src, listOf(getString(R.string.size_s), getString(R.string.size_m), getString(R.string.size_l)),
                lsizes.indexOf(sc.logoSize).coerceAtLeast(1)) { updateScene(sc.copy(logoSize = lsizes[it])) }
        }
        toggle(src, R.string.label_facecam, sc.facecamOn) { on ->
            if (on && !facecamPermissionsOk()) {
                pendingFacecam = true
                askFacecamPermissions()
            } else {
                updateScene(sc.copy(facecamOn = on), overlays = false)
                StreamService.applyFacecam(ctx)
            }
        }
        if (sc.facecamOn) {
            label(src, R.string.label_facecam_size)
            val sizes = listOf(96, 128, 168)
            chips(src, listOf(getString(R.string.size_s), getString(R.string.size_m), getString(R.string.size_l)),
                sizes.indexOf(sc.facecamSize).coerceAtLeast(1)) {
                updateScene(sc.copy(facecamSize = sizes[it]), overlays = false)
                StreamService.applyFacecam(ctx)
            }
            label(src, R.string.facecam_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }
        // Sohbet kutusu (Eggarcade sohbet katmanı, yayında görünür)
        toggle(src, R.string.label_chat, sc.chatOn) { on ->
            if (on && !android.provider.Settings.canDrawOverlays(ctx)) {
                android.widget.Toast.makeText(ctx, R.string.facecam_overlay_needed, android.widget.Toast.LENGTH_LONG).show()
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${ctx.packageName}")))
            }
            updateScene(sc.copy(chatOn = on), overlays = false)
            StreamService.applyChat(ctx)
            build()
        }
        if (sc.chatOn) {
            label(src, R.string.label_chat_url)
            input(src, sc.chatUrl, R.string.hint_chat_url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
                updateScene(sc.copy(chatUrl = it.trim()), overlays = false)
                StreamService.applyChat(ctx)
            }
            label(src, R.string.label_logo_size)
            val cw = listOf(180, 240, 300)
            chips(src, listOf(getString(R.string.size_s), getString(R.string.size_m), getString(R.string.size_l)),
                cw.indexOf(sc.chatWidth).coerceAtLeast(1)) {
                updateScene(sc.copy(chatWidth = cw[it]), overlays = false)
                StreamService.applyChat(ctx)
            }
            label(src, R.string.chat_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }
        // Uyarı katmanı (jeton gönderdi / takip etti)
        toggle(src, R.string.label_alert, sc.alertOn) { on ->
            if (on && !android.provider.Settings.canDrawOverlays(ctx)) {
                android.widget.Toast.makeText(ctx, R.string.facecam_overlay_needed, android.widget.Toast.LENGTH_LONG).show()
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${ctx.packageName}")))
            }
            updateScene(sc.copy(alertOn = on), overlays = false)
            StreamService.applyChat(ctx)
            build()
        }
        if (sc.alertOn) {
            label(src, R.string.label_alert_url)
            input(src, sc.alertUrl, R.string.hint_alert_url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
                updateScene(sc.copy(alertUrl = it.trim()), overlays = false)
                StreamService.applyChat(ctx)
            }
            label(src, R.string.label_logo_size)
            val aw = listOf(240, 320, 400)
            chips(src, listOf(getString(R.string.size_s), getString(R.string.size_m), getString(R.string.size_l)),
                aw.indexOf(sc.alertWidth).coerceAtLeast(1)) {
                updateScene(sc.copy(alertWidth = aw[it]), overlays = false)
                StreamService.applyChat(ctx)
            }
            label(src, R.string.alert_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }
        if (st.audio != AudioMode.INTERNAL) {
            sourceRow(src, R.string.source_mic, 0xFF34D399.toInt(), sc.micMuted) { updateScene(sc.copy(micMuted = it), overlays = false) }
        }
        if (st.audio != AudioMode.MIC) {
            sourceRow(src, R.string.source_internal, 0xFF22D3EE.toInt(), sc.internalMuted) { updateScene(sc.copy(internalMuted = it), overlays = false) }
        }

        // Ses mikseri
        val mix = section(root, R.string.sec_mixer)
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(TextView(ctx).apply {
            setText(R.string.level_live); setTextColor(ContextCompat.getColor(context, R.color.cp_text)); textSize = 13f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        meterLabel = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(context, R.color.cp_text_secondary)); textSize = 13f
            typeface = resources.getFont(R.font.jetbrains_mono)
        }
        head.addView(meterLabel)
        mix.addView(head)
        meter = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = ContextCompat.getDrawable(context, R.drawable.meter_level)
        }
        mix.addView(meter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply { topMargin = dp(8) })
        if (StreamService.state !is StreamState.Live) {
            label(mix, R.string.level_idle).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }
        if (st.audio != AudioMode.INTERNAL) {
            val l = label(mix, 0); l.text = getString(R.string.label_mic_volume, st.micVolume)
            slider(mix, 20, st.micVolume / 10) { v -> l.text = getString(R.string.label_mic_volume, v * 10); updateStream(st.copy(micVolume = v * 10)) }
        }
        if (st.audio != AudioMode.MIC) {
            val l = label(mix, 0); l.text = getString(R.string.label_internal_volume, st.internalVolume)
            slider(mix, 20, st.internalVolume / 10) { v -> l.text = getString(R.string.label_internal_volume, v * 10); updateStream(st.copy(internalVolume = v * 10)) }
        }
    }

    // --- Yüz kamerası izinleri: kamera + diğer uygulamaların üstünde gösterme ---

    private var pendingFacecam = false

    // Galeriden logo/resim seçimi (izin gerektirmeyen sistem seçici)
    private val pickLogo = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        if (saveLogo(uri)) {
            updateScene(sc.copy(logoOn = true))
            build()
        } else android.widget.Toast.makeText(ctx, R.string.logo_failed, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun launchLogoPicker() = pickLogo.launch(
        androidx.activity.result.PickVisualMediaRequest(
            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
        )
    )

    /** Seçilen resmi en fazla 512 px'e küçültüp PNG olarak saklar (saydamlık korunur). */
    private fun saveLogo(uri: android.net.Uri): Boolean = runCatching {
        val src = android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)
        val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val max = maxOf(info.size.width, info.size.height)
            if (max > 512) dec.setTargetSize(info.size.width * 512 / max, info.size.height * 512 / max)
            dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        SceneSettings.logoFile(ctx).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)

    private val cameraPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { askFacecamPermissions() }

    private fun facecamPermissionsOk() =
        ctx.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            android.provider.Settings.canDrawOverlays(ctx)

    private fun askFacecamPermissions() {
        when {
            ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                cameraPermission.launch(android.Manifest.permission.CAMERA)
            !android.provider.Settings.canDrawOverlays(ctx) -> {
                android.widget.Toast.makeText(ctx, R.string.facecam_overlay_needed, android.widget.Toast.LENGTH_LONG).show()
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${ctx.packageName}")))
            }
            else -> enablePendingFacecam()
        }
    }

    private fun enablePendingFacecam() {
        if (!pendingFacecam) return
        pendingFacecam = false
        updateScene(sc.copy(facecamOn = true), overlays = false)
        StreamService.applyFacecam(ctx)
        build()
    }

    override fun onResume() {
        super.onResume()
        // Ayarlardan izin verilip geri dönüldüyse yüz kamerasını aç
        if (pendingFacecam && facecamPermissionsOk()) enablePendingFacecam()
        else {
            // Ayarlardaki ses kaynağı değişmiş olabilir
            st = StreamSettings.load(ctx)
            sc = SceneSettings.load(ctx)
            build()
        }
    }

    private fun sceneCard(name: String, colors: IntArray?, selected: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit): View {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_scene_card)
            setPadding(dp(8), dp(8), dp(8), dp(10))
            isSelected = selected
            isClickable = true
            contentDescription = name
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }
        card.addView(TextView(ctx).apply {
            if (colors != null) background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(12).toFloat() }
            else { setBackgroundResource(R.drawable.bg_chip_dashed); text = "+"; textSize = 26f; gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.cp_text_muted)) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)))
        card.addView(TextView(ctx).apply {
            text = name
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(4), dp(8), 0, 0)
        })
        return card
    }

    // --- Özel sahne: ekle / düzenle / sil ---

    private val sceneColors = intArrayOf(0xFF6D4AFF.toInt(), 0xFFE11D48.toInt(), 0xFF34D399.toInt(), 0xFF22D3EE.toInt(), 0xFFF97316.toInt())
    private var pickingFor: ((android.net.Uri) -> Unit)? = null

    private val pickSceneImage = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) pickingFor?.invoke(uri); pickingFor = null }

    private fun editCustomScene(existing: CustomScene?) {
        val id = existing?.id ?: ((sc.custom.maxOfOrNull { it.id } ?: 0) + 1)
        var color = existing?.color ?: sceneColors[0]
        var hasImage = existing?.hasImage ?: false
        val form = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val name = EditText(ctx).apply { setHint(R.string.custom_name); setText(existing?.name ?: ""); isSingleLine = true }
        val text = EditText(ctx).apply { setHint(R.string.custom_text); setText(existing?.text ?: "") }
        form.addView(name); form.addView(text)
        val colorRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(4)) }
        val swatches = sceneColors.map { c ->
            View(ctx).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
                alpha = if (c == color) 1f else 0.35f
            }
        }
        swatches.forEachIndexed { i, v ->
            v.setOnClickListener { color = sceneColors[i]; swatches.forEachIndexed { j, o -> o.alpha = if (j == i) 1f else 0.35f } }
            colorRow.addView(v, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) })
        }
        form.addView(colorRow)
        val img = android.widget.Button(ctx, null, 0, R.style.CastPocket_SecondaryButton).apply {
            setText(if (hasImage) R.string.custom_image_change else R.string.custom_image_pick)
        }
        img.setOnClickListener {
            pickingFor = { uri ->
                if (saveImage(uri, java.io.File(ctx.filesDir, "scene_$id.png"), 1920)) { hasImage = true; img.setText(R.string.custom_image_change) }
            }
            pickSceneImage.launch(androidx.activity.result.PickVisualMediaRequest(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        form.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val b = androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setTitle(if (existing == null) R.string.scene_add else R.string.custom_edit)
            .setView(form)
            .setPositiveButton(R.string.custom_save) { _, _ ->
                val n = name.text.toString().trim().ifEmpty { getString(R.string.custom_default_name, id) }
                val cs = CustomScene(id, n, text.text.toString().trim(), color, hasImage)
                val list = sc.custom.filter { it.id != id } + cs
                updateScene(sc.copy(custom = list.sortedBy { it.id }))
                build()
            }
            .setNegativeButton(R.string.update_later, null)
        if (existing != null) b.setNeutralButton(R.string.custom_delete) { _, _ ->
            existing.imageFile(ctx).delete()
            val wasActive = sc.scene == Scene.CUSTOM && sc.activeCustom == id
            updateScene(sc.copy(custom = sc.custom.filter { it.id != id },
                scene = if (wasActive) Scene.SCREEN else sc.scene, activeCustom = if (wasActive) -1 else sc.activeCustom))
            build()
        }
        b.show()
    }

    private fun saveImage(uri: android.net.Uri, file: java.io.File, maxSide: Int): Boolean = runCatching {
        val src = android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)
        val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val max = maxOf(info.size.width, info.size.height)
            if (max > maxSide) dec.setTargetSize(info.size.width * maxSide / max, info.size.height * maxSide / max)
            dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)

    /** Tasarımdaki kaynak satırı: renkli nokta, ad, tür, susturma butonu. */
    private fun sourceRow(parent: LinearLayout, name: Int, dot: Int, muted: Boolean, onMute: (Boolean) -> Unit) {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(14), 0, dp(6), 0)
        }
        row.addView(View(ctx).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(dot) }
        }, LinearLayout.LayoutParams(dp(8), dp(8)))
        row.addView(TextView(ctx).apply {
            setText(name); setTextColor(ContextCompat.getColor(context, R.color.cp_text)); textSize = 15f
            setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(ctx).apply {
            setText(R.string.kind_audio); setTextColor(ContextCompat.getColor(context, R.color.cp_text_muted)); textSize = 12f
            typeface = resources.getFont(R.font.jetbrains_mono)
            setPadding(0, 0, dp(10), 0)
        })
        var isMuted = muted
        val btn = ImageButton(ctx).apply {
            setBackgroundResource(R.drawable.bg_glass_button)
            contentDescription = getString(R.string.mute)
            setImageResource(if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume)
            imageTintList = ContextCompat.getColorStateList(context, if (isMuted) R.color.cp_live_red else R.color.cp_text)
            setOnClickListener {
                isMuted = !isMuted
                setImageResource(if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume)
                imageTintList = ContextCompat.getColorStateList(context, if (isMuted) R.color.cp_live_red else R.color.cp_text)
                onMute(isMuted)
            }
        }
        row.addView(btn, LinearLayout.LayoutParams(dp(40), dp(40)))
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(8) })
    }
}
