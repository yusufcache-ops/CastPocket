package com.castpocket.app

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

/** Ayar ekranları için ortak, tema renkli form parçaları. */
abstract class FormFragment : Fragment() {

    protected val ctx get() = requireContext()


    // --- Küçük yardımcılar (tema renkleriyle) ---

    protected fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    protected fun section(parent: LinearLayout, title: Int): LinearLayout {
        parent.addView(TextView(ctx).apply {
            setText(title)
            setTextColor(ContextCompat.getColor(context, R.color.cp_aurora_light))
            textSize = 13f
            typeface = resources.getFont(R.font.jetbrains_mono)
            isAllCaps = true
            letterSpacing = 0.12f
            setPadding(dp(4), dp(24), 0, dp(10))
        })
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        parent.addView(card)
        return card
    }

    protected fun label(parent: LinearLayout, text: Int, top: Boolean = true): TextView {
        val t = TextView(ctx).apply {
            if (text != 0) setText(text)
            setTextColor(ContextCompat.getColor(context, R.color.cp_text_secondary))
            textSize = 13f
        }
        parent.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (top) dp(16) else 0
            bottomMargin = dp(8)
        })
        return t
    }

    protected fun chips(parent: LinearLayout, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val group = RadioGroup(ctx).apply { orientation = RadioGroup.HORIZONTAL }
        items.forEachIndexed { i, text ->
            val rb = RadioButton(ctx).apply {
                id = View.generateViewId()
                this.text = text
                buttonDrawable = null
                setBackgroundResource(R.drawable.bg_chip)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.cp_text))
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isChecked = i == selected
                setOnClickListener { onPick(i) }
            }
            group.addView(rb, RadioGroup.LayoutParams(0, dp(44), 1f).apply {
                if (i < items.size - 1) marginEnd = dp(6)
            })
        }
        parent.addView(group)
    }

    protected fun input(parent: LinearLayout, value: String, hint: Int, type: Int, onChange: (String) -> Unit): EditText {
        val e = EditText(ctx).apply {
            setText(value)
            setHint(hint)
            inputType = type
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(14), 0, dp(14), 0)
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            setHintTextColor(ContextCompat.getColor(context, R.color.cp_text_muted))
            textSize = 15f
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(t: android.text.Editable?) { onChange(t?.toString() ?: "") }
            })
        }
        parent.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        return e
    }

    protected fun toggle(parent: LinearLayout, text: Int, value: Boolean, top: Boolean = true, onChange: (Boolean) -> Unit) {
        val sw = SwitchCompat(ctx).apply {
            setText(text)
            isChecked = value
            setTextColor(ContextCompat.getColor(context, R.color.cp_text))
            textSize = 15f
            minHeight = dp(48)
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }
        parent.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (top) dp(8) else 0
        })
    }

    protected fun slider(parent: LinearLayout, max: Int, value: Int, onChange: (Int) -> Unit): SeekBar {
        val sb = SeekBar(ctx).apply {
            this.max = max
            progress = value.coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        }
        parent.addView(sb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        return sb
    }
}
