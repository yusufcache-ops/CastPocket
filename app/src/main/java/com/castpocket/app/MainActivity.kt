package com.castpocket.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.castpocket.app.databinding.ActivityMainBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.Quality
import com.castpocket.app.stream.StreamService
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.stream.StreamState
import com.castpocket.app.update.AppUpdater
import com.castpocket.app.update.UpdateInfo

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var settings = StreamSettings()
    private val ticker = Handler(Looper.getMainLooper())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { requestScreenCapture() }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            StreamService.start(this, result.resultCode, data)
        } else {
            Toast.makeText(this, R.string.screen_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Android 15+ kenardan kenara çizer; içeriği sistem çubuklarından uzak tut.
        val basePad = binding.content.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            binding.content.updatePadding(
                left = basePad + bars.left, right = basePad + bars.right,
                top = basePad + bars.top, bottom = basePad + bars.bottom
            )
            insets
        }

        binding.versionText.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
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
        binding.streamButton.setOnClickListener {
            if (StreamService.state is StreamState.Live || StreamService.state is StreamState.Connecting) {
                StreamService.stop(this)
            } else {
                startStreamFlow()
            }
        }

        if (savedInstanceState == null) checkForUpdate()
    }

    override fun onStart() {
        super.onStart()
        StreamService.listener = { render(it) }
        render(StreamService.state)
    }

    override fun onStop() {
        super.onStop()
        StreamService.listener = null
        ticker.removeCallbacksAndMessages(null)
        saveFromUi()
    }

    // --- Ayarlar ---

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

    // --- Yayın ---

    private fun startStreamFlow() {
        saveFromUi()
        if (settings.serverUrl.isBlank()) {
            binding.serverInput.error = getString(R.string.need_server); return
        }
        if (settings.streamKey.isBlank() && settings.platform != Platform.CUSTOM) {
            binding.keyInput.error = getString(R.string.need_key); return
        }
        val needed = mutableListOf<String>()
        if (settings.audio != AudioMode.INTERNAL && !has(Manifest.permission.RECORD_AUDIO)) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray()) else requestScreenCapture()
    }

    private fun requestScreenCapture() {
        if (settings.audio != AudioMode.INTERNAL && !has(Manifest.permission.RECORD_AUDIO)) {
            Toast.makeText(this, R.string.mic_denied_internal, Toast.LENGTH_LONG).show()
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun render(state: StreamState) {
        ticker.removeCallbacksAndMessages(null)
        val busy = state is StreamState.Live || state is StreamState.Connecting
        binding.settingsCard.alpha = if (busy) 0.5f else 1f
        setEnabledRecursive(binding.settingsCard, !busy)
        binding.liveBadge.visibility = if (state is StreamState.Live) View.VISIBLE else View.GONE
        binding.statsText.visibility = if (state is StreamState.Live) View.VISIBLE else View.GONE
        if (busy) {
            binding.streamButton.setText(R.string.stop_stream)
            binding.streamButton.setBackgroundResource(R.drawable.bg_stop_button)
        } else {
            binding.streamButton.setText(R.string.start_stream)
            binding.streamButton.setBackgroundResource(R.drawable.bg_primary_button)
        }
        when (state) {
            StreamState.Idle -> binding.statusText.setText(R.string.status_idle)
            StreamState.Connecting -> binding.statusText.setText(R.string.status_connecting)
            is StreamState.Error -> binding.statusText.text = state.message
            is StreamState.Live -> {
                binding.statusText.setText(R.string.status_live)
                val tick = object : Runnable {
                    override fun run() {
                        val cur = StreamService.state as? StreamState.Live ?: return
                        val elapsed = DateUtils.formatElapsedTime((System.currentTimeMillis() - cur.startedAt) / 1000)
                        binding.statsText.text = getString(R.string.stats_format, elapsed, (cur.bitrate / 1000).toInt())
                        ticker.postDelayed(this, 1000)
                    }
                }
                tick.run()
            }
        }
    }

    private fun setEnabledRecursive(v: View, enabled: Boolean) {
        v.isEnabled = enabled
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) setEnabledRecursive(v.getChildAt(i), enabled)
    }

    private fun has(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // --- Uygulama içi güncelleme ---

    private fun checkForUpdate() {
        Thread {
            val info = runCatching { AppUpdater.checkForUpdate() }
                .onFailure { Log.w(TAG, "Güncelleme kontrolü başarısız", it) }
                .getOrNull() ?: return@Thread
            runOnUiThread { if (!isFinishing) showUpdateDialog(info) }
        }.start()
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_title, info.versionName))
            .setMessage(info.notes.ifBlank { getString(R.string.update_message) })
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdate(info) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun startUpdate(info: UpdateInfo) {
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, R.string.update_allow_install, Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        val toast = Toast.makeText(this, getString(R.string.update_downloading, 0), Toast.LENGTH_SHORT)
        toast.show()
        Thread {
            try {
                var last = -10
                val apk = AppUpdater.download(this, info) { p ->
                    if (p - last >= 10) {
                        last = p
                        runOnUiThread {
                            Toast.makeText(this, getString(R.string.update_downloading, p), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                AppUpdater.install(this, apk)
            } catch (e: Exception) {
                Log.e(TAG, "Güncelleme başarısız", e)
                runOnUiThread { Toast.makeText(this, R.string.update_failed, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        updateUiForPermissions()
    }

    override fun onPause() {
        super.onPause()
        if (mic.isRunning) mic.stop()
    }

    private companion object {
        const val TAG = "CastPocket"
    }
}
