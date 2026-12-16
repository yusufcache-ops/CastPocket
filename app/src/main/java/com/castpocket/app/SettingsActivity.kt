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
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.castpocket.app.databinding.ActivitySettingsBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.update.UpdateManager
import com.castpocket.app.update.UpdateState

/**
 * Tüm ayarlar: bağlantı, görüntü, ses ve uygulama.
 * Ekran kodla kurulur; her değişiklik anında kaydedilir.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var s = StreamSettings()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root, binding.content)
        binding.versionText.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        binding.backButton.setOnClickListener { finish() }
        binding.resetButton.setOnClickListener {
            // Platform, sunucu ve anahtar korunur; diğer her şey varsayılana döner.
            update(StreamSettings(platform = s.platform, serverUrl = s.serverUrl, streamKey = s.streamKey))
            build()
        }
        s = StreamSettings.load(this)
        build()
    }

    override fun onPause() {
        super.onPause()
        s.save(this)
    }

    private fun update(n: StreamSettings) {
        s = n
        s.save(this)
    }

    // --- Ekranı kur ---

    private fun build() {
        val root = binding.sections
        root.removeAllViews()

        // Bağlantı
        val conn = section(root, R.string.sec_connection)
        label(conn, R.string.label_platform, top = false)
        chips(conn, listOf("Twitch", "YouTube", "Kick", getString(R.string.platform_custom)),
            Platform.entries.indexOf(s.platform)) { i ->
            val p = Platform.entries[i]
            if (p != s.platform) {
                s.save(this)
                val other = StreamSettings.load(this, p)
                update(s.copy(platform = p, serverUrl = other.serverUrl, streamKey = other.streamKey))
                build()
            }
        }
        label(conn, R.string.label_server)
        input(conn, s.serverUrl, if (s.platform == Platform.KICK) R.string.hint_server_kick else R.string.hint_server,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { update(s.copy(serverUrl = it.trim())) }
        label(conn, R.string.label_key)
        val keyField = input(conn, s.streamKey, R.string.hint_key,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { update(s.copy(streamKey = it.trim())) }
        toggle(conn, R.string.label_show_key, false) { show ->
            val sel = keyField.selectionEnd
            keyField.inputType = InputType.TYPE_CLASS_TEXT or
                if (show) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            keyField.setSelection(sel.coerceAtLeast(0))
        }
        toggle(conn, R.string.label_reconnect, s.autoReconnect) { update(s.copy(autoReconnect = it)) }
        label(conn, R.string.label_reconnect_tries)
        val tries = listOf(3, 5, 10)
        chips(conn, tries.map { it.toString() }, tries.indexOf(s.reconnectTries).coerceAtLeast(0)) {
            update(s.copy(reconnectTries = tries[it]))
        }

        // Görüntü
        val video = section(root, R.string.sec_video)
        lateinit var bitrateSlider: SeekBar
        lateinit var bitrateLabel: TextView
        fun refreshBitrate() {
            val rec = StreamSettings.recommendedKbps(s.resolution, s.fps)
            update(s.copy(videoKbps = rec))
            bitrateSlider.progress = (rec - MIN_KBPS) / STEP_KBPS
            bitrateLabel.text = getString(R.string.label_video_bitrate, rec)
        }
        label(video, R.string.label_resolution, top = false)
        val resList = listOf(480, 720, 1080)
        chips(video, resList.map { "${it}p" }, resList.indexOf(s.resolution).coerceAtLeast(1)) {
            update(s.copy(resolution = resList[it])); refreshBitrate()
        }
        label(video, R.string.label_fps)
        val fpsList = listOf(24, 30, 60)
        chips(video, fpsList.map { it.toString() }, fpsList.indexOf(s.fps).coerceAtLeast(1)) {
            update(s.copy(fps = fpsList[it])); refreshBitrate()
        }
        bitrateLabel = label(video, 0)
        bitrateLabel.text = getString(R.string.label_video_bitrate, s.videoKbps)
        bitrateSlider = slider(video, (MAX_KBPS - MIN_KBPS) / STEP_KBPS, (s.videoKbps - MIN_KBPS) / STEP_KBPS) { v ->
            val kbps = MIN_KBPS + v * STEP_KBPS
            bitrateLabel.text = getString(R.string.label_video_bitrate, kbps)
            update(s.copy(videoKbps = kbps))
        }
        label(video, R.string.label_keyframe)
        val kf = listOf(1, 2, 4)
        chips(video, kf.map { it.toString() }, kf.indexOf(s.keyframeSec).coerceAtLeast(1)) { update(s.copy(keyframeSec = kf[it])) }
        label(video, R.string.label_orientation)
        chips(video, listOf(getString(R.string.portrait), getString(R.string.landscape)), if (s.portrait) 0 else 1) {
            update(s.copy(portrait = it == 0))
        }
        toggle(video, R.string.label_adaptive, s.adaptiveBitrate) { update(s.copy(adaptiveBitrate = it)) }

        // Ses
        val audio = section(root, R.string.sec_audio)
        label(audio, R.string.label_audio, top = false)
        chips(audio, listOf(getString(R.string.audio_mic), getString(R.string.audio_internal), getString(R.string.audio_mix)),
            AudioMode.entries.indexOf(s.audio)) { update(s.copy(audio = AudioMode.entries[it])); build() }
        if (s.audio != AudioMode.INTERNAL) {
            val micLabel = label(audio, 0)
            micLabel.text = getString(R.string.label_mic_volume, s.micVolume)
            slider(audio, 20, s.micVolume / 10) { v ->
                micLabel.text = getString(R.string.label_mic_volume, v * 10)
                update(s.copy(micVolume = v * 10))
            }
        }
        if (s.audio == AudioMode.MIX) {
            val inLabel = label(audio, 0)
            inLabel.text = getString(R.string.label_internal_volume, s.internalVolume)
            slider(audio, 20, s.internalVolume / 10) { v ->
                inLabel.text = getString(R.string.label_internal_volume, v * 10)
                update(s.copy(internalVolume = v * 10))
            }
        }
        label(audio, R.string.label_audio_bitrate)
        val ab = listOf(96, 128, 160, 192, 320)
        chips(audio, ab.map { it.toString() }, ab.indexOf(s.audioKbps).coerceAtLeast(2)) { update(s.copy(audioKbps = ab[it])) }
        label(audio, R.string.label_sample_rate)
        val sr = listOf(44_100, 48_000)
        chips(audio, listOf("44.1 kHz", "48 kHz"), sr.indexOf(s.sampleRate).coerceAtLeast(1)) { update(s.copy(sampleRate = sr[it])) }
        toggle(audio, R.string.label_stereo, s.stereo) { update(s.copy(stereo = it)) }
        toggle(audio, R.string.label_echo, s.echoCanceler) { update(s.copy(echoCanceler = it)) }
        toggle(audio, R.string.label_noise, s.noiseSuppressor) { update(s.copy(noiseSuppressor = it)) }

        // Uygulama
        val app = section(root, R.string.sec_app)
        updateStatus = label(app, 0, top = false)
        updateAction = android.widget.Button(this, null, 0, R.style.CastPocket_PrimaryButton).apply {
            setOnClickListener {
                if (UpdateManager.state is UpdateState.Available) startUpdate() else UpdateManager.check(force = true)
            }
        }
        app.addView(updateAction, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        renderUpdate(UpdateManager.state)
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
        if (!packageManager.canRequestPackageInstalls()) {
            android.widget.Toast.makeText(this, R.string.update_allow_install, android.widget.Toast.LENGTH_LONG).show()
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:$packageName")))
            return
        }
        UpdateManager.install(this)
    }

    // --- Küçük yardımcılar (tema renkleriyle) ---

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun section(parent: LinearLayout, title: Int): LinearLayout {
        parent.addView(TextView(this).apply {
            setText(title)
            setTextColor(ContextCompat.getColor(context, R.color.cp_aurora_light))
            textSize = 13f
            typeface = resources.getFont(R.font.jetbrains_mono)
            isAllCaps = true
            letterSpacing = 0.12f
            setPadding(dp(4), dp(24), 0, dp(10))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        parent.addView(card)
        return card
    }

    private fun label(parent: LinearLayout, text: Int, top: Boolean = true): TextView {
        val t = TextView(this).apply {
            if (text != 0) setText(text)
            setTextColor(ContextCompat.getColor(context, R.color.cp_text_secondary))
            textSize = 13f
        }
        parent.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (top) dp(16) else 0
            bottomMargin = dp(8)
        })
        return t
    }

    private fun chips(parent: LinearLayout, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        items.forEachIndexed { i, text ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                this.text = text
                buttonDrawable = null
                setBackgroundResource(R.drawable.bg_chip)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.cp_text))
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isChecked = i == selected
                setOnClickListener { onPick(i) }
            }
            group.addView(rb, RadioGroup.LayoutParams(0, dp(44), 1f).apply {
                if (i < items.size - 1) marginEnd = dp(6)
            })
        }
        parent.addView(group)
    }

    private fun input(parent: LinearLayout, value: String, hint: Int, type: Int, onChange: (String) -> Unit): EditText {
        val e = EditText(this).apply {
            setText(value)
            setHint(hint)
            inputType = type
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(14), 0, dp(14), 0)
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            setHintTextColor(ContextCompat.getColor(context, R.color.cp_text_muted))
            textSize = 15f
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(t: android.text.Editable?) { onChange(t?.toString() ?: "") }
            })
        }
        parent.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        return e
    }

    private fun toggle(parent: LinearLayout, text: Int, value: Boolean, top: Boolean = true, onChange: (Boolean) -> Unit) {
        val sw = SwitchCompat(this).apply {
            setText(text)
            isChecked = value
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            textSize = 15f
            minHeight = dp(48)
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }
        parent.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (top) dp(8) else 0
        })
    }

    private fun slider(parent: LinearLayout, max: Int, value: Int, onChange: (Int) -> Unit): SeekBar {
        val sb = SeekBar(this).apply {
            this.max = max
            progress = value.coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        }
        parent.addView(sb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        return sb
    }

    private companion object {
        const val MIN_KBPS = 500
        const val MAX_KBPS = 8000
        const val STEP_KBPS = 100
    }
}

/** Android 15+ kenardan kenara çizer; içeriği sistem çubuklarından ve klavyeden uzak tut. */
fun applyInsets(root: View, content: View, extraBottomView: View? = null) {
    val l = content.paddingLeft; val t = content.paddingTop; val r = content.paddingRight; val b = content.paddingBottom
    val navMargin = (extraBottomView?.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        content.updatePadding(left = l + bars.left, top = t + bars.top, right = r + bars.right, bottom = b + bars.bottom)
        extraBottomView?.let { v ->
            (v.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = navMargin + bars.bottom
            v.requestLayout()
        }
        insets
    }
}
