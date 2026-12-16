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
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
import com.castpocket.app.databinding.FragmentHomeBinding
import com.castpocket.app.stream.AudioMode
import com.castpocket.app.stream.Platform
import com.castpocket.app.stream.StreamService
import com.castpocket.app.stream.StreamSettings
import com.castpocket.app.stream.StreamState
import com.castpocket.app.update.UpdateManager
import com.castpocket.app.update.UpdateState

/** Ana sayfa ("Stüdyo"): yayın kartı ve istatistikler. */
class HomeFragment : Fragment() {

    private val ctx get() = requireContext()

    private lateinit var binding: FragmentHomeBinding
    private var settings = StreamSettings()
    /** Ekran izni sonrası: true ise sadece kayıt (yayın yok). */
    private var pendingRecordOnly = false
    private val ticker = Handler(Looper.getMainLooper())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { requestScreenCapture() }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            StreamService.start(ctx, result.resultCode, data, recordOnly = pendingRecordOnly)
        } else {
            Toast.makeText(ctx, R.string.screen_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(inflater: android.view.LayoutInflater, container: android.view.ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyInsets(binding.root, binding.content)
        binding.platformChip.setOnClickListener { (activity as? MainActivity)?.goTo(MainActivity.PAGE_SETTINGS) }
        binding.updateButton.setOnClickListener { startUpdate() }
        binding.streamButton.setOnClickListener { toggleStream() }
        binding.recordButton.setOnClickListener { toggleRecord() }
    }

    override fun onStart() {
        super.onStart()
        settings = StreamSettings.load(ctx)
        showSummary()
        StreamService.listener = { render(it) }
        render(StreamService.state)
        UpdateManager.listeners += updateListener
        renderUpdate(UpdateManager.state)
        UpdateManager.check()
    }

    // Sayfalar arası kaydırmada onStart çağrılmaz; ayarlar değiştiyse özeti tazele.
    override fun onResume() {
        super.onResume()
        settings = StreamSettings.load(ctx)
        showSummary()
    }

    override fun onStop() {
        super.onStop()
        StreamService.listener = null
        UpdateManager.listeners -= updateListener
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
        val extraName = if (s.extraUsable()) when (s.extraPlatform) {
            Platform.TWITCH -> "Twitch"
            Platform.YOUTUBE -> "YouTube"
            Platform.KICK -> "Kick"
            Platform.CUSTOM -> getString(R.string.platform_custom)
        } else null
        binding.platformChip.text = if (extraName != null) "$platformName + $extraName" else platformName
        binding.qualityText.text = getString(R.string.quality_format, s.resolution, s.fps)
        val audio = getString(
            when (s.audio) {
                AudioMode.MIC -> R.string.audio_mic
                AudioMode.INTERNAL -> R.string.audio_internal
                AudioMode.MIX -> R.string.audio_mix
            }
        )
        val orient = getString(if (s.portrait) R.string.portrait else R.string.landscape)
        binding.subtitleText.text = getString(R.string.subtitle_format, audio, orient)
        binding.bitrateValue.text = s.videoKbps.toString()
        updateBattery()
    }

    private fun updateBattery() {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        binding.batteryValue.text = "$pct%"
        val status = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        binding.batteryUnit.text = if (charging) getString(R.string.battery_charging) else ""
    }

    // --- Yayın ---

    /** Yayın sürüyorsa kaydı aç/kapat; yoksa sadece ekran kaydı başlat. */
    private fun toggleRecord() {
        val st = StreamService.state
        if (st is StreamState.Live) { StreamService.toggleRecord(); return }
        if (st is StreamState.Connecting) return
        settings = StreamSettings.load(ctx)
        pendingRecordOnly = true
        askPermissionsThenCapture()
    }

    private fun toggleStream() {
        val st = StreamService.state
        if (st is StreamState.Live || st is StreamState.Connecting) {
            StreamService.stop(ctx)
            return
        }
        settings = StreamSettings.load(ctx)
        pendingRecordOnly = false
        if (settings.serverUrl.isBlank() || (settings.streamKey.isBlank() && settings.platform != Platform.CUSTOM)) {
            Toast.makeText(ctx, R.string.setup_needed, Toast.LENGTH_SHORT).show()
            (activity as? MainActivity)?.goTo(MainActivity.PAGE_SETTINGS)
            return
        }
        val scheme = settings.serverUrl.trim().substringBefore("://", "").lowercase()
        if (scheme !in listOf("rtmp", "rtmps", "srt", "rtsp", "rtsps", "udp", "http", "https")) {
            binding.statusText.setText(R.string.server_scheme_bad)
            Toast.makeText(ctx, R.string.server_scheme_bad, Toast.LENGTH_LONG).show()
            return
        }
        // Samsung vb. arka planda kapatmasın: ilk yayında bir kez pil izni sor.
        if (Background.askOnce(ctx)) {
            Toast.makeText(ctx, R.string.battery_then_start, Toast.LENGTH_LONG).show()
            return
        }
        askPermissionsThenCapture()
    }

    private fun askPermissionsThenCapture() {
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
            Toast.makeText(ctx, R.string.mic_denied_internal, Toast.LENGTH_LONG).show()
        }
        val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun render(state: StreamState) {
        ticker.removeCallbacksAndMessages(null)
        val busy = state is StreamState.Live || state is StreamState.Connecting
        val live = state as? StreamState.Live
        binding.streamButton.setText(if (busy) R.string.stop_stream else R.string.start_stream)
        binding.recordButton.setText(if (live?.recording == true) R.string.record_stop else R.string.record_start)
        binding.recordButton.isEnabled = state !is StreamState.Connecting
        // Sadece kayıt sırasında yayın düğmesi gizlenir; kaydı "Kaydı durdur" bitirir.
        binding.streamButton.visibility = if (live != null && !live.streaming) View.GONE else View.VISIBLE
        binding.streamButton.setBackgroundResource(if (busy) R.drawable.bg_stop_button else R.drawable.bg_primary_button)

        val (textRes, color) = when (state) {
            StreamState.Idle -> R.string.status_idle to R.color.cp_emerald
            StreamState.Connecting -> R.string.status_connecting to R.color.cp_amber
            is StreamState.Live -> R.string.status_live to R.color.cp_live_red
            is StreamState.Error -> 0 to R.color.cp_live_red
        }
        val c = ContextCompat.getColor(ctx, color)
        binding.statusDot.imageTintList = ColorStateList.valueOf(c)
        binding.statusText.setTextColor(c)
        when {
            state is StreamState.Error -> binding.statusText.text = state.message
            live != null && !live.streaming -> binding.statusText.setText(R.string.status_recording)
            live != null && live.recording -> binding.statusText.setText(R.string.status_live_rec)
            else -> binding.statusText.setText(textRes)
        }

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
            binding.bitrateValue.text = settings.videoKbps.toString()
        }
    }

    private fun has(p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    // --- Güncelleme (sadece kullanıcı isteyince kurulur) ---

    private val updateListener: (UpdateState) -> Unit = { renderUpdate(it) }

    private fun renderUpdate(u: UpdateState) {
        val chip = binding.updateButton
        when (u) {
            is UpdateState.Available -> { chip.visibility = View.VISIBLE; chip.setText(R.string.update_now); chip.isEnabled = true }
            is UpdateState.Downloading -> { chip.visibility = View.VISIBLE; chip.text = getString(R.string.update_percent, u.percent); chip.isEnabled = false }
            UpdateState.Installing -> { chip.visibility = View.VISIBLE; chip.setText(R.string.update_installing); chip.isEnabled = false }
            else -> chip.visibility = View.GONE
        }
    }

    private fun startUpdate() {
        if (StreamService.state is StreamState.Live || StreamService.state is StreamState.Connecting) {
            Toast.makeText(ctx, R.string.update_while_live, Toast.LENGTH_SHORT).show()
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(ctx, R.string.update_allow_install, Toast.LENGTH_LONG).show()
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${ctx.packageName}")))
            return
        }
        val info = (UpdateManager.state as? UpdateState.Available)?.info
        if (info == null) { UpdateManager.install(ctx); return }
        com.castpocket.app.update.UpdateDialog.show(ctx, info) { UpdateManager.install(ctx) }
    }

}
