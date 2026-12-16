package com.castpocket.app.update

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.castpocket.app.R

/** Güncellemeden önce "Yenilikler" penceresi; kurulum sadece "Güncelle"ye basınca başlar. */
object UpdateDialog {
    fun show(context: Context, info: UpdateInfo, onUpdate: () -> Unit) {
        val notes = info.notes.trim().ifEmpty { context.getString(R.string.update_no_notes) }
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.update_whats_new, info.versionName))
            .setMessage(notes)
            .setPositiveButton(R.string.update_now) { _, _ -> onUpdate() }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }
}
