package com.castpocket.app

import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/** Android 15+ kenardan kenara çizer; içeriği sistem çubuklarından ve klavyeden uzak tut. */
fun applyInsets(root: View, content: View, extraBottomView: View? = null, padContent: Boolean = true) {
    val l = content.paddingLeft; val t = content.paddingTop; val r = content.paddingRight; val b = content.paddingBottom
    val navMargin = (extraBottomView?.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        if (padContent) content.updatePadding(left = l + bars.left, top = t + bars.top, right = r + bars.right, bottom = b + bars.bottom)
        extraBottomView?.let { v ->
            (v.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = navMargin + bars.bottom
            v.requestLayout()
        }
        insets
    }
}
