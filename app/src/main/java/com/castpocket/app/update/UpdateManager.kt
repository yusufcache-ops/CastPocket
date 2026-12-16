package com.castpocket.app.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/** Güncellemenin arayüzde gösterilen durumu. */
sealed class UpdateState {
    object Idle : UpdateState()
    object Checking : UpdateState()
    object UpToDate : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(val percent: Int) : UpdateState()
    object Installing : UpdateState()
    object Failed : UpdateState()
}

/**
 * Yeni sürümü arka planda kontrol eder ama kendiliğinden KURMAZ.
 * Kullanıcı "Güncelle"ye basınca indirir ve kurar.
 */
object UpdateManager {
    private val main = Handler(Looper.getMainLooper())
    private var lastCheck = 0L

    var state: UpdateState = UpdateState.Idle
        private set
    /** Ana sayfa ve ayarlar ekranı ayrı ayrı dinler. */
    val listeners = mutableSetOf<(UpdateState) -> Unit>()

    private fun set(s: UpdateState) = main.post {
        state = s
        listeners.toList().forEach { it(s) }
    }

    /** Sessizce kontrol eder (zorlanmadıkça en fazla 5 dakikada bir). */
    fun check(force: Boolean = false) {
        val busy = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing
        if (busy) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastCheck != 0L && now - lastCheck < 5 * 60_000L) return
        lastCheck = now
        if (force) set(UpdateState.Checking)
        Thread {
            try {
                val info = AppUpdater.checkForUpdate()
                set(if (info != null) UpdateState.Available(info) else UpdateState.UpToDate)
            } catch (e: Exception) {
                Log.w("CastPocket", "Güncelleme kontrolü başarısız", e)
                set(if (force) UpdateState.Failed else UpdateState.Idle)
            }
        }.start()
    }

    /** Kullanıcı "Güncelle"ye bastığında: indir ve kur. */
    fun install(context: Context) {
        val info = (state as? UpdateState.Available)?.info ?: return
        val app = context.applicationContext
        set(UpdateState.Downloading(0))
        Thread {
            try {
                var last = -1
                val apk = AppUpdater.download(app, info) { p ->
                    if (p != last) { last = p; set(UpdateState.Downloading(p)) }
                }
                set(UpdateState.Installing)
                AppUpdater.install(app, apk)
            } catch (e: Exception) {
                Log.e("CastPocket", "Güncelleme başarısız", e)
                set(UpdateState.Available(info)) // tekrar denenebilsin
            }
        }.start()
    }
}
