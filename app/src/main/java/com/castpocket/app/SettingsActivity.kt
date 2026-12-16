package com.castpocket.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.castpocket.app.databinding.ActivitySettingsBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.Quality
import com.castpocket.app.stream.StreamSettings

/** Yayın ayarları: platform, sunucu, anahtar, ses, kalite, yön. Çıkarken otomatik kaydeder. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var settings = StreamSettings()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root, binding.content)

        binding.versionText.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        binding.backButton.setOnClickListener { finish() }

        settings = StreamSettings.load(this)
        showSettings()

        binding.platformGroup.setOnCheckedChangeListener { _, id ->
            val p = when (id) {
                R.id.pYoutube -> Platform.YOUTUBE
                R.id.pKick -> Platform.KICK
                R.id.pCustom -> Platform.CUSTOM
                else -> Platform.TWITCH
            }
            if (p != settings.platform) {
                saveFromUi()
                settings = StreamSettings.load(this, p).copy(
                    audio = settings.audio, quality = settings.quality, portrait = settings.portrait
                )
                showSettings()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        saveFromUi()
    }

    private fun showSettings() {
        val s = settings
        binding.platformGroup.check(
            when (s.platform) {
                Platform.TWITCH -> R.id.pTwitch
                Platform.YOUTUBE -> R.id.pYoutube
                Platform.KICK -> R.id.pKick
                Platform.CUSTOM -> R.id.pCustom
            }
        )
        binding.serverInput.setText(s.serverUrl)
        binding.serverInput.setHint(if (s.platform == Platform.KICK) R.string.hint_server_kick else R.string.hint_server)
        binding.keyInput.setText(s.streamKey)
        binding.audioGroup.check(
            when (s.audio) {
                AudioMode.MIC -> R.id.aMic
                AudioMode.INTERNAL -> R.id.aInternal
                AudioMode.MIX -> R.id.aMix
            }
        )
        binding.qualityGroup.check(if (s.quality == Quality.FULL_HD) R.id.q1080 else R.id.q720)
        binding.orientationGroup.check(if (s.portrait) R.id.oPortrait else R.id.oLandscape)
    }

    private fun saveFromUi() {
        settings = settings.copy(
            serverUrl = binding.serverInput.text.toString().trim(),
            streamKey = binding.keyInput.text.toString().trim(),
            audio = when (binding.audioGroup.checkedRadioButtonId) {
                R.id.aMic -> AudioMode.MIC
                R.id.aInternal -> AudioMode.INTERNAL
                else -> AudioMode.MIX
            },
            quality = if (binding.qualityGroup.checkedRadioButtonId == R.id.q1080) Quality.FULL_HD else Quality.HD,
            portrait = binding.orientationGroup.checkedRadioButtonId != R.id.oLandscape
        )
        settings.save(this)
    }
}

/** Android 15+ kenardan kenara çizer; içeriği sistem çubuklarından ve klavyeden uzak tut. */
fun applyInsets(root: android.view.View, content: android.view.View, extraBottomView: android.view.View? = null) {
    val l = content.paddingLeft; val t = content.paddingTop; val r = content.paddingRight; val b = content.paddingBottom
    val navMargin = (extraBottomView?.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        content.updatePadding(left = l + bars.left, top = t + bars.top, right = r + bars.right, bottom = b + bars.bottom)
        extraBottomView?.let { v ->
            (v.layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin = navMargin + bars.bottom
            v.requestLayout()
        }
        insets
    }
}
