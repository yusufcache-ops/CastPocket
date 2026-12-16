package com.castpocket.app

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.castpocket.app.databinding.FragmentScenesBinding
import com.castpocket.app.stream.AudioMode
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
        val items = listOf(
            Triple(Scene.SCREEN, R.string.scene_screen, intArrayOf(0xFF0F172A.toInt(), 0xFF6D4AFF.toInt())),
            Triple(Scene.BRB, R.string.scene_brb, intArrayOf(0xFFE11D48.toInt(), 0xFFFBBF24.toInt())),
            Triple(Scene.END, R.string.scene_end, intArrayOf(0xFF0F0F1C.toInt(), 0xFF34D399.toInt()))
        )
        var row: LinearLayout? = null
        items.forEachIndexed { i, (scene, name, colors) ->
            if (i % 2 == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                scenes.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = dp(10)
                })
            }
            row!!.addView(sceneCard(scene, name, colors), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % 2 == 0) marginEnd = dp(10)
            })
        }
        if (items.size % 2 == 1) row!!.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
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

    private fun sceneCard(scene: Scene, name: Int, colors: IntArray): View {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_scene_card)
            setPadding(dp(8), dp(8), dp(8), dp(10))
            isSelected = sc.scene == scene
            isClickable = true
            contentDescription = getString(name)
            setOnClickListener {
                updateScene(sc.copy(scene = scene))
                build()
            }
        }
        card.addView(View(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(12).toFloat() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)))
        card.addView(TextView(ctx).apply {
            setText(name)
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(4), dp(8), 0, 0)
        })
        return card
    }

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
