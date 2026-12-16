package com.castpocket.app

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.castpocket.app.databinding.ActivityMainBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.Quality
import com.castpocket.app.stream.StreamService
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.stream.StreamState
import com.castpocket.app.update.AppUpdater

/** Ana sayfa ("Stüdyo"): yayın kartı, istatistikler ve alt menü. */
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
        applyInsets(binding.root, binding.content, binding.navBar)

        binding.versionText.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
        val openSettings = { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.settingsButton.setOnClickListener { openSettings() }
        binding.navProfile.setOnClickListener { openSettings() }
        binding.changePlatformChip.setOnClickListener { openSettings() }
        binding.platformChip.setOnClickListener { openSettings() }
        binding.navHome.isSelected = true
        binding.navHome.setOnClickListener { binding.scroll.smoothScrollTo(0, 0) }
        val soon = { Toast.makeText(this, R.string.coming_soon, Toast.LENGTH_SHORT).show() }
        binding.navScenes.setOnClickListener { soon() }
        binding.navAudio.setOnClickListener { soon() }
        binding.streamButton.setOnClickListener { toggleStream() }
        binding.navLive.setOnClickListener { toggleStream() }
    }

    override fun onStart() {
        super.onStart()
        settings = StreamSettings.load(this)
        showSummary()
        StreamService.listener = { render(it) }
        render(StreamService.state)
        maybeUpdate()
    }

    override fun onStop() {
        super.onStop()
        StreamService.listener = null
        ticker.removeCallbacksAndMessages(null)
    }

    // --- Ana sayfa içeriği ---

    private fun showSummary() {
        val s = settings
        val platformName = when (s.platform) {
            Platform.TWITCH -> "Twitch"
            Platform.YOUTUBE -> "YouTube"
            Platform.KICK -> "Kick"
            Platform.CUSTOM -> getString(R.string.platform_custom)
        }
        binding.platformChip.text = platformName
        val res = if (s.quality == Quality.FULL_HD) 1080 else 720
        binding.qualityText.text = getString(R.string.quality_format, res, s.quality.fps)
        val audio = getString(
            when (s.audio) {
                AudioMode.MIC -> R.string.audio_mic
                AudioMode.INTERNAL -> R.string.audio_internal
                AudioMode.MIX -> R.string.audio_mix
            }
        )
        val orient = getString(if (s.portrait) R.string.portrait else R.string.landscape)
        binding.subtitleText.text = getString(R.string.subtitle_format, audio, orient)
        binding.bitrateValue.text = (s.quality.bitrate / 1000).toString()
        updateBattery()
    }

    private fun updateBattery() {
        val bm = getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        binding.batteryValue.text = "$pct%"
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        binding.batteryUnit.text = if (charging) getString(R.string.battery_charging) else ""
    }

    // --- Yayın ---

    private fun toggleStream() {
        val st = StreamService.state
        if (st is StreamState.Live || st is StreamState.Connecting) {
            StreamService.stop(this)
            return
        }
        settings = StreamSettings.load(this)
        if (settings.serverUrl.isBlank() || (settings.streamKey.isBlank() && settings.platform != Platform.CUSTOM)) {
            Toast.makeText(this, R.string.setup_needed, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, SettingsActivity::class.java))
            return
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
        binding.streamButton.setText(if (busy) R.string.stop_stream else R.string.start_stream)
        binding.streamButton.setBackgroundResource(if (busy) R.drawable.bg_stop_button else R.drawable.bg_primary_button)
        binding.navLive.setImageResource(if (busy) R.drawable.square_white else R.drawable.dot_white)

        val (textRes, color) = when (state) {
            StreamState.Idle -> R.string.status_idle to R.color.cp_emerald
            StreamState.Connecting -> R.string.status_connecting to R.color.cp_amber
            is StreamState.Live -> R.string.status_live to R.color.cp_live_red
            is StreamState.Error -> 0 to R.color.cp_live_red
        }
        val c = ContextCompat.getColor(this, color)
        binding.statusDot.imageTintList = ColorStateList.valueOf(c)
        binding.statusText.setTextColor(c)
        if (state is StreamState.Error) binding.statusText.text = state.message else binding.statusText.setText(textRes)

        if (state is StreamState.Live) {
            val tick = object : Runnable {
                override fun run() {
                    val cur = StreamService.state as? StreamState.Live ?: return
                    binding.timeValue.text = DateUtils.formatElapsedTime((System.currentTimeMillis() - cur.startedAt) / 1000)
                    if (cur.bitrate > 0) binding.bitrateValue.text = (cur.bitrate / 1000).toString()
                    ticker.postDelayed(this, 1000)
                }
            }
            tick.run()
        } else {
            binding.timeValue.text = "00:00"
            binding.bitrateValue.text = (settings.quality.bitrate / 1000).toString()
        }
    }

    private fun has(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // --- Sessiz otomatik güncelleme ---

    /**
     * Uygulama her öne geldiğinde (en fazla 5 dakikada bir) yeni sürüm var mı bakar,
     * varsa ekranda bir şey göstermeden indirip kurar. Yayın sırasında güncelleme yapılmaz.
     */
    private fun maybeUpdate() {
        val now = SystemClock.elapsedRealtime()
        if (updating || now - lastCheck < 5 * 60_000L && lastCheck != 0L) return
        if (StreamService.state is StreamState.Live || StreamService.state is StreamState.Connecting) return
        if (!packageManager.canRequestPackageInstalls()) return
        lastCheck = now
        updating = true
        val app = applicationContext
        Thread {
            try {
                val info = AppUpdater.checkForUpdate() ?: return@Thread
                val apk = AppUpdater.download(app, info) { }
                if (StreamService.state is StreamState.Idle || StreamService.state is StreamState.Error) {
                    AppUpdater.install(app, apk)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Güncelleme başarısız", e)
            } finally {
                updating = false
            }
        }.start()
    }

    private companion object {
        const val TAG = "CastPocket"
        @Volatile var updating = false
        var lastCheck = 0L
    }
}
