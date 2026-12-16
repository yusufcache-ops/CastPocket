package com.castpocket.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.castpocket.app.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** GitHub'daki en son sürüm bilgisi. */
data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val notes: String)

/**
 * Uygulama içi güncelleme: GitHub Releases'ten en son sürümü kontrol eder,
 * APK'yı indirir ve Android'in paket yükleyicisiyle kurar.
 * Sürüm etiketi "build-<versionCode>" biçiminde olmalı (CI böyle yayınlar).
 * Tüm fonksiyonlar ağ kullanır; arka plan iş parçacığında çağrılmalı.
 */
object AppUpdater {

    private const val TAG_PREFIX = "build-"

    /** Daha yeni bir sürüm varsa bilgisini, yoksa null döner. */
    fun checkForUpdate(): UpdateInfo? {
        val url = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val code = tag.removePrefix(TAG_PREFIX).toIntOrNull() ?: return null
            if (code <= BuildConfig.VERSION_CODE) return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    return UpdateInfo(
                        versionCode = code,
                        versionName = json.optString("name", tag),
                        apkUrl = a.getString("browser_download_url"),
                        notes = runCatching { collectNotes() }.getOrNull() ?: json.optString("body")
                    )
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    /** Kullanıcının sürümünden sonraki tüm sürümlerin notlarını (yeniden eskiye) birleştirir. */
    private fun collectNotes(): String? {
        val conn = (URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=50")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode != 200) return null
            val arr = org.json.JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val parts = mutableListOf<Pair<Int, String>>()
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val code = r.optString("tag_name").removePrefix(TAG_PREFIX).toIntOrNull() ?: continue
                if (code <= BuildConfig.VERSION_CODE) continue
                val body = r.optString("body").trim()
                if (body.isNotEmpty()) parts += code to "0.1.$code\n$body"
            }
            if (parts.isEmpty()) return null
            // Aynı madde birden çok sürümde geçtiyse bir kez göster (en yeni sürümde).
            val seen = HashSet<String>()
            return parts.sortedByDescending { it.first }.mapNotNull { (_, text) ->
                val lines = text.lines()
                val kept = listOf(lines.first()) + lines.drop(1).filter { it.isBlank() || seen.add(it.trim()) }
                if (kept.size > 1) kept.joinToString("\n") else null
            }.joinToString("\n\n").ifEmpty { null }
        } finally {
            conn.disconnect()
        }
    }

    /** APK'yı önbelleğe indirir. [onProgress] 0-100 arası yüzde verir. */
    fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "castpocket-${info.versionCode}.apk")
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            check(conn.responseCode == 200) { "İndirme hatası: HTTP ${conn.responseCode}" }
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return out
    }

    /** İndirilen APK'yı kurar. Android kullanıcıya onay ekranı gösterir. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        // Android 12+: uygulama kendini güncellerken onay ekranı gösterilmez
        // (ilk kurulumu başka bir uygulama yaptıysa Android bir kez onay ister).
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("castpocket.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
        }
    }
}
