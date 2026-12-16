package com.castpocket.app

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.castpocket.app.databinding.FragmentSettingsBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.stream.StreamService
import com.castpocket.app.update.UpdateManager
import com.castpocket.app.update.UpdateState

/**
 * Tüm ayarlar: bağlantı, görüntü, ses ve uygulama.
 * Ekran kodla kurulur; her değişiklik anında kaydedilir.
 */
class SettingsFragment : FormFragment() {

    private lateinit var binding: FragmentSettingsBinding
    private var s = StreamSettings()

    override fun onCreateView(inflater: android.view.LayoutInflater, container: android.view.ViewGroup?, savedInstanceState: Bundle?): android.view.View {
        binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyInsets(binding.root, binding.content)
        binding.versionText.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        binding.resetButton.setOnClickListener {
            // Platform, sunucu ve anahtar korunur; diğer her şey varsayılana döner.
            update(StreamSettings(platform = s.platform, serverUrl = s.serverUrl, streamKey = s.streamKey))
            build()
        }
        s = StreamSettings.load(ctx)
        build()
    }

    override fun onResume() {
        super.onResume()
        // Sayfaya her gelişte güncel ayarları göster
        s = StreamSettings.load(ctx)
        build()
    }


    private fun update(n: StreamSettings) {
        // Ses seviyeleri Sahne ve Ses sayfasında değişir; onları ezme.
        val cur = StreamSettings.load(ctx)
        s = n.copy(micVolume = cur.micVolume, internalVolume = cur.internalVolume)
        s.save(ctx)
        StreamService.applyAudio(ctx) // yayın sürüyorsa ses seviyeleri anında değişir
    }

    // --- Ekranı kur ---

    private var showAdvanced = false

    private fun build() {
        val root = binding.sections
        root.removeAllViews()

        // --- Temel: yayına başlamak için gereken her şey ---
        val basic = section(root, R.string.sec_stream)
        label(basic, R.string.label_platform, top = false)
        chips(basic, listOf("Twitch", "YouTube", "Kick", getString(R.string.platform_custom)),
            Platform.entries.indexOf(s.platform)) { i ->
            val p = Platform.entries[i]
            if (p != s.platform) {
                s.save(ctx)
                val other = StreamSettings.load(ctx, p)
                update(s.copy(platform = p, serverUrl = other.serverUrl, streamKey = other.streamKey))
                build()
            }
        }
        // Twitch ve YouTube adresi hazır; sadece Kick ve Özel için sunucu sorulur.
        if (s.platform == Platform.KICK || s.platform == Platform.CUSTOM || s.serverUrl != s.platform.defaultUrl) {
            label(basic, R.string.label_server)
            input(basic, s.serverUrl, if (s.platform == Platform.KICK) R.string.hint_server_kick else R.string.hint_server,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { update(s.copy(serverUrl = it.trim())) }
        }
        label(basic, R.string.label_key)
        val keyField = input(basic, s.streamKey, R.string.hint_key,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { update(s.copy(streamKey = it.trim())) }
        toggle(basic, R.string.label_show_key, false) { show ->
            val sel = keyField.selectionEnd
            keyField.inputType = InputType.TYPE_CLASS_TEXT or
                if (show) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            keyField.setSelection(sel.coerceAtLeast(0))
        }
        label(basic, R.string.label_quality)
        val resList = listOf(480, 720, 1080)
        chips(basic, listOf(getString(R.string.q_low), getString(R.string.q_mid), getString(R.string.q_high)),
            resList.indexOf(s.resolution).coerceAtLeast(1)) {
            update(s.copy(resolution = resList[it], videoKbps = StreamSettings.recommendedKbps(resList[it], s.fps)))
            if (showAdvanced) build()
        }
        label(basic, R.string.label_orientation)
        chips(basic, listOf(getString(R.string.portrait), getString(R.string.landscape)), if (s.portrait) 0 else 1) {
            update(s.copy(portrait = it == 0))
        }
        label(basic, R.string.label_audio)
        chips(basic, listOf(getString(R.string.audio_mic), getString(R.string.audio_internal), getString(R.string.audio_mix)),
            AudioMode.entries.indexOf(s.audio)) { update(s.copy(audio = AudioMode.entries[it])) }

        // --- Aynı anda ek platform ---
        val multi = section(root, R.string.sec_multi)
        toggle(multi, R.string.label_extra_on, s.extraOn, top = false) { update(s.copy(extraOn = it)); build() }
        if (s.extraOn) {
            label(multi, R.string.label_platform)
            chips(multi, listOf("Twitch", "YouTube", "Kick", getString(R.string.platform_custom)),
                Platform.entries.indexOf(s.extraPlatform)) { i ->
                val p = Platform.entries[i]
                if (p != s.extraPlatform) { update(s.copy(extraPlatform = p, extraServer = p.defaultUrl)); build() }
            }
            if (s.extraPlatform == Platform.KICK || s.extraPlatform == Platform.CUSTOM) {
                label(multi, R.string.label_server)
                input(multi, s.extraServer, R.string.hint_server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
                    update(s.copy(extraServer = it.trim()))
                }
            }
            label(multi, R.string.label_key)
            input(multi, s.extraKey, R.string.hint_key, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) {
                update(s.copy(extraKey = it.trim()))
            }
            label(multi, R.string.extra_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }

        // --- Gelişmiş: varsayılanlar çoğu kişi için yeterli, istenirse açılır ---
        val adv = section(root, R.string.sec_advanced)
        toggle(adv, R.string.label_show_advanced, showAdvanced, top = false) { showAdvanced = it; build() }
        if (showAdvanced) {
            label(adv, R.string.label_fps)
            val fpsList = listOf(24, 30, 60)
            lateinit var bitrateSlider: SeekBar
            lateinit var bitrateLabel: TextView
            chips(adv, fpsList.map { it.toString() }, fpsList.indexOf(s.fps).coerceAtLeast(1)) {
                val rec = StreamSettings.recommendedKbps(s.resolution, fpsList[it])
                update(s.copy(fps = fpsList[it], videoKbps = rec))
                bitrateSlider.progress = (rec - MIN_KBPS) / STEP_KBPS
                bitrateLabel.text = getString(R.string.label_video_bitrate, rec)
            }
            bitrateLabel = label(adv, 0)
            bitrateLabel.text = getString(R.string.label_video_bitrate, s.videoKbps)
            bitrateSlider = slider(adv, (MAX_KBPS - MIN_KBPS) / STEP_KBPS, (s.videoKbps - MIN_KBPS) / STEP_KBPS) { v ->
                val kbps = MIN_KBPS + v * STEP_KBPS
                bitrateLabel.text = getString(R.string.label_video_bitrate, kbps)
                update(s.copy(videoKbps = kbps))
            }
            label(adv, R.string.label_keyframe)
            val kf = listOf(1, 2, 4)
            chips(adv, kf.map { it.toString() }, kf.indexOf(s.keyframeSec).coerceAtLeast(1)) { update(s.copy(keyframeSec = kf[it])) }
            toggle(adv, R.string.label_adaptive, s.adaptiveBitrate) { update(s.copy(adaptiveBitrate = it)) }
            label(adv, R.string.label_audio_bitrate)
            val ab = listOf(96, 128, 160, 192, 320)
            chips(adv, ab.map { it.toString() }, ab.indexOf(s.audioKbps).coerceAtLeast(2)) { update(s.copy(audioKbps = ab[it])) }
            label(adv, R.string.label_sample_rate)
            val sr = listOf(44_100, 48_000)
            chips(adv, listOf("44.1 kHz", "48 kHz"), sr.indexOf(s.sampleRate).coerceAtLeast(1)) { update(s.copy(sampleRate = sr[it])) }
            toggle(adv, R.string.label_stereo, s.stereo) { update(s.copy(stereo = it)) }
            toggle(adv, R.string.label_echo, s.echoCanceler) { update(s.copy(echoCanceler = it)) }
            toggle(adv, R.string.label_noise, s.noiseSuppressor) { update(s.copy(noiseSuppressor = it)) }
            toggle(adv, R.string.label_reconnect, s.autoReconnect) { update(s.copy(autoReconnect = it)) }
            label(adv, R.string.label_reconnect_tries)
            val tries = listOf(3, 5, 10)
            chips(adv, tries.map { it.toString() }, tries.indexOf(s.reconnectTries).coerceAtLeast(0)) {
                update(s.copy(reconnectTries = tries[it]))
            }
            label(adv, R.string.label_server_hint_adv).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        }

        // Uygulama
        val app = section(root, R.string.sec_app)
        updateStatus = label(app, 0, top = false)
        updateAction = android.widget.Button(ctx, null, 0, R.style.CastPocket_PrimaryButton).apply {
            setOnClickListener {
                if (UpdateManager.state is UpdateState.Available) startUpdate() else UpdateManager.check(force = true)
            }
        }
        app.addView(updateAction, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        renderUpdate(UpdateManager.state)

        toggle(app, R.string.background_run, Background.isExempt(ctx)) { Background.request(ctx) }
        label(app, R.string.background_hint).setTextColor(ContextCompat.getColor(ctx, R.color.cp_text_muted))
        val logButton = android.widget.Button(ctx, null, 0, R.style.CastPocket_PrimaryButton).apply {
            setText(R.string.copy_log)
            setOnClickListener {
                val ok = Background.copyLog(ctx)
                android.widget.Toast.makeText(ctx, if (ok) R.string.copy_log_done else R.string.copy_log_fail, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        app.addView(logButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val clearButton = android.widget.Button(ctx, null, 0, R.style.CastPocket_PrimaryButton).apply {
            setText(R.string.clear_log)
            setOnClickListener {
                Background.clearLog(ctx)
                android.widget.Toast.makeText(ctx, R.string.clear_log_done, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        app.addView(clearButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    // --- Güncelleme (Uygulama bölümü) ---

    private var updateStatus: TextView? = null
    private var updateAction: android.widget.Button? = null
    private val updateListener: (UpdateState) -> Unit = { renderUpdate(it) }

    override fun onStart() {
        super.onStart()
        UpdateManager.listeners += updateListener
        renderUpdate(UpdateManager.state)
    }

    override fun onStop() {
        super.onStop()
        UpdateManager.listeners -= updateListener
    }

    private fun renderUpdate(u: UpdateState) {
        val status = updateStatus ?: return
        val btn = updateAction ?: return
        btn.isEnabled = true
        when (u) {
            UpdateState.Idle -> { status.text = getString(R.string.version_label, BuildConfig.VERSION_NAME); btn.setText(R.string.update_check) }
            UpdateState.Checking -> { status.setText(R.string.update_checking); btn.setText(R.string.update_check); btn.isEnabled = false }
            UpdateState.UpToDate -> { status.setText(R.string.update_uptodate); btn.setText(R.string.update_check) }
            UpdateState.Failed -> { status.setText(R.string.update_failed); btn.setText(R.string.update_check) }
            is UpdateState.Available -> { status.text = getString(R.string.update_available, u.info.versionName); btn.setText(R.string.update_now) }
            is UpdateState.Downloading -> { btn.text = getString(R.string.update_percent, u.percent); btn.isEnabled = false }
            UpdateState.Installing -> { btn.setText(R.string.update_installing); btn.isEnabled = false }
        }
    }

    private fun startUpdate() {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            android.widget.Toast.makeText(ctx, R.string.update_allow_install, android.widget.Toast.LENGTH_LONG).show()
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${ctx.packageName}")))
            return
        }
        val info = (UpdateManager.state as? UpdateState.Available)?.info
        if (info == null) { UpdateManager.install(ctx); return }
        com.castpocket.app.update.UpdateDialog.show(ctx, info) { UpdateManager.install(ctx) }
    }

    private companion object {
        const val MIN_KBPS = 500
        const val MAX_KBPS = 8000
        const val STEP_KBPS = 100
    }
}

