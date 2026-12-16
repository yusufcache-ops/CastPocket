package com.castpocket.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/** Pil kısıtlaması (arka planda çalışma) ve hata günlüğü yardımcıları. */
object Background {
    private const val PREFS = "app"

    fun isExempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Sistemin "pil kısıtlamasını kaldır" penceresini açar. */
    @SuppressLint("BatteryLife")
    fun request(context: Context) {
        val intent = if (isExempt(context)) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
    }

    /** İlk yayında bir kez sorar. true dönerse pencere açıldı. */
    fun askOnce(context: Context): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (isExempt(context) || p.getBoolean("battery_asked", false)) return false
        p.edit().putBoolean("battery_asked", true).apply()
        request(context)
        return true
    }

    /** Uygulamanın kendi son günlük satırlarını panoya kopyalar. */
    fun copyLog(context: Context): Boolean = runCatching {
        // Temizlendiyse sadece o andan sonraki satırlar.
        val since = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log_since", null)
        val args = if (since != null) arrayOf("logcat", "-d", "-v", "time", "-T", since)
        else arrayOf("logcat", "-d", "-v", "time", "-t", "600")
        val p = Runtime.getRuntime().exec(args)
        val text = p.inputStream.bufferedReader().readText()
        val header = "CastPocket ${BuildConfig.VERSION_NAME} / Android ${android.os.Build.VERSION.RELEASE} / ${android.os.Build.MODEL}\n"
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("CastPocket log", header + text))
        true
    }.getOrDefault(false)

    /** Günlüğü temizler: sistem tamponunu siler, olmazsa bu andan öncesini gizler. */
    fun clearLog(context: Context) {
        runCatching { Runtime.getRuntime().exec(arrayOf("logcat", "-c")).waitFor() }
        val now = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("log_since", now).apply()
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", ""))
    }
}
