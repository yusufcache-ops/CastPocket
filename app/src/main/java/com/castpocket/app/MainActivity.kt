package com.castpocket.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.castpocket.app.databinding.ActivityMainBinding
import com.castpocket.app.update.AppUpdater
import com.castpocket.app.update.UpdateInfo

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var cameraProvider: ProcessCameraProvider? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private val mic = MicMonitor { level -> runOnUiThread { binding.micLevel.progress = level } }
    private var micWanted = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { updateUiForPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Android 15+ uygulamayı kenardan kenara çizer; kontrolleri sistem çubuklarının üstünde tut.
        ViewCompat.setOnApplyWindowInsetsListener(binding.controls) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val pad = (16 * resources.displayMetrics.density).toInt() // 16dp, tasarımdaki kenar boşluğu
            v.updatePadding(left = bars.left + pad, right = bars.right + pad, bottom = bars.bottom + 2 * pad)
            insets
        }

        binding.switchCameraButton.setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            bindCamera()
        }
        binding.permissionButton.setOnClickListener { requestOrOpenSettings() }

        if (!hasPermission(Manifest.permission.CAMERA)) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
        if (savedInstanceState == null) checkForUpdate()
    }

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

    private fun updateUiForPermissions() {
        val camOk = hasPermission(Manifest.permission.CAMERA)
        binding.permissionPanel.visibility = if (camOk) View.GONE else View.VISIBLE
        binding.controls.visibility = if (camOk) View.VISIBLE else View.GONE
        if (camOk) {
            if (cameraProvider == null) startCamera()
            applyMicState()
        } else {
            val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            binding.permissionButton.setText(
                if (permanentlyDenied) R.string.open_settings else R.string.grant_permission
            )
        }
    }

    private fun requestOrOpenSettings() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        } else {
            // Kullanıcı "bir daha sorma" dediyse veya ilk istek reddedildiyse ayarlara yönlendir.
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            cameraProvider = future.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        if (!provider.hasCamera(selector)) {
            Toast.makeText(this, R.string.camera_error, Toast.LENGTH_SHORT).show()
            return
        }
        val preview = Preview.Builder().build().also {
            it.surfaceProvider = binding.previewView.surfaceProvider
        }
        try {
            provider.unbindAll()
            provider.bindToLifecycle(this, selector, preview)
        } catch (e: Exception) {
            Log.e(TAG, "Kamera bağlanamadı", e)
            Toast.makeText(this, R.string.camera_error, Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("MissingPermission") // izin hemen üstte kontrol ediliyor
    private fun applyMicState() {
        val micOk = hasPermission(Manifest.permission.RECORD_AUDIO)
        if (!micOk) {
            micWanted = false
            if (mic.isRunning) mic.stop()
            setMicButton(on = false, desc = R.string.mic_unavailable)
            binding.micButton.setOnClickListener {
                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            }
            return
        }
        binding.micButton.setOnClickListener {
            micWanted = !micWanted
            applyMicState()
        }
        if (micWanted && !mic.isRunning) {
            if (!mic.start()) micWanted = false
        } else if (!micWanted && mic.isRunning) {
            mic.stop()
        }
        setMicButton(on = micWanted, desc = if (micWanted) R.string.mic_on else R.string.mic_off)
    }

    private fun setMicButton(on: Boolean, desc: Int) {
        binding.micButton.isActivated = on
        binding.micButton.setImageResource(if (on) R.drawable.ic_mic else R.drawable.ic_mic_off)
        binding.micButton.contentDescription = getString(desc)
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "CastPocket"
    }
}
