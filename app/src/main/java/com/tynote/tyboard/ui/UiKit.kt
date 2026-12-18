package com.tynote.tyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.tynote.tyboard.dp
import com.tynote.tyboard.dpi
import com.tynote.tyboard.ime.KeyboardTheme
import kotlin.math.max

/** Small helpers for building the settings screens in code. */
object Ui {
    fun color(context: Context, attr: Int, fallback: Int): Int = MaterialColors.getColor(context, attr, fallback)

    fun surface(context: Context): Int =
        color(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFFEFEFF4.toInt())

    fun onSurface(context: Context): Int = color(context, com.google.android.material.R.attr.colorOnSurface, 0xFF1B1B1F.toInt())

    fun onSurfaceVariant(context: Context): Int =
        color(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666A75.toInt())

    fun primary(context: Context): Int = color(context, androidx.appcompat.R.attr.colorPrimary, 0xFF3D3BF3.toInt())

    fun rounded(color: Int, radiusDp: Float, context: Context): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = context.dp(radiusDp)
        setColor(color)
    }

    fun vertical(context: Context): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun horizontal(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun card(context: Context): LinearLayout = vertical(context).apply {
        background = rounded(surface(context), 18f, context)
        setPadding(context.dpi(16), context.dpi(14), context.dpi(16), context.dpi(14))
    }

    fun title(context: Context, s: String, size: Float = 17f): TextView = TextView(context).apply {
        text = s
        textSize = size
        setTextColor(onSurface(context))
        setTypeface(typeface, Typeface.BOLD)
    }

    fun body(context: Context, s: String, size: Float = 14f): TextView = TextView(context).apply {
        text = s
        textSize = size
        setTextColor(onSurfaceVariant(context))
        setLineSpacing(0f, 1.15f)
    }

    fun button(context: Context, label: String, filled: Boolean = true, onClick: () -> Unit): MaterialButton {
        val style = if (filled) 0 else com.google.android.material.R.attr.materialButtonOutlinedStyle
        val b = if (style == 0) MaterialButton(context) else MaterialButton(context, null, style)
        b.text = label
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        return b
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0, context: Context? = null): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        if (top != 0 && context != null) p.topMargin = context.dpi(top)
        return p
    }

    fun confirm(context: Context, title: String, message: String, positive: String, onYes: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positive) { _, _ -> onYes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun input(context: Context, hint: String, multiline: Boolean = false): EditText = EditText(context).apply {
        this.hint = hint
        inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_CLASS_TEXT
        textSize = 15f
        setSingleLine(!multiline)
    }

    fun onTextChanged(edit: EditText, action: (String) -> Unit) {
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = action(s?.toString() ?: "")
        })
    }

    /** RGB colour picker dialog. */
    fun pickColor(context: Context, title: String, initial: Int, onPicked: (Int) -> Unit) {
        val box = vertical(context)
        box.setPadding(context.dpi(24), context.dpi(12), context.dpi(24), 0)
        val swatch = View(context)
        box.addView(swatch, lp(h = context.dpi(48), context = context))
        val hex = TextView(context)
        hex.gravity = Gravity.CENTER
        hex.setTextColor(onSurface(context))
        box.addView(hex, lp(top = 6, context = context))
        val vals = intArrayOf(android.graphics.Color.red(initial), android.graphics.Color.green(initial), android.graphics.Color.blue(initial))
        fun refresh() {
            val c = android.graphics.Color.rgb(vals[0], vals[1], vals[2])
            swatch.background = rounded(c, 10f, context)
            hex.text = String.format("#%02X%02X%02X", vals[0], vals[1], vals[2])
        }
        val names = listOf("Red", "Green", "Blue")
        for (i in 0..2) {
            val row = horizontal(context)
            val l = TextView(context)
            l.text = names[i]
            l.setTextColor(onSurfaceVariant(context))
            row.addView(l, LinearLayout.LayoutParams(context.dpi(48), ViewGroup.LayoutParams.WRAP_CONTENT))
            val sb = SeekBar(context)
            sb.max = 255
            sb.progress = vals[i]
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    vals[i] = progress
                    refresh()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            row.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row, lp(top = 4, context = context))
        }
        refresh()
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Use colour") { _, _ -> onPicked(android.graphics.Color.rgb(vals[0], vals[1], vals[2])) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

/** Draws a miniature keyboard so themes and style options can be previewed before applying. */
class ThemePreviewView(context: Context) : View(context) {
    var theme: KeyboardTheme? = null
        set(value) {
            field = value
            invalidate()
        }
    var corner = 8f
    var style = "raised"
    var border = false
    var showLabels = true
    var rowsToDraw = 4
    var font: Typeface = Typeface.SANS_SERIF
    var opacity = 100

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val rowsText = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else (w * 0.48f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = t.background
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, context.dp(12f), context.dp(12f), paint)

        val stripH = h * 0.16f
        paint.color = t.strip
        canvas.save()
        canvas.clipRect(0f, 0f, w, stripH)
        canvas.drawRoundRect(rect, context.dp(12f), context.dp(12f), paint)
        canvas.restore()
        paint.color = t.text
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = font
        paint.textSize = stripH * 0.5f
        if (showLabels) {
            canvas.drawText("hello", w * 0.2f, stripH * 0.68f, paint)
            paint.setTypeface(Typeface.create(font, Typeface.BOLD))
            canvas.drawText("help", w * 0.5f, stripH * 0.68f, paint)
            paint.typeface = font
            canvas.drawText("held", w * 0.8f, stripH * 0.68f, paint)
        }

        val area = h - stripH
        val rows = rowsToDraw
        val rowH = area / rows
        val pad = w * 0.012f
        for (r in 0 until rows) {
            val letters = if (r < 3) rowsText[r] else "          "
            val n = if (r < 3) letters.length else 5
            val inset = if (r == 1) w * 0.025f else if (r == 2) w * 0.07f else 0f
            val kw = (w - 2 * pad - 2 * inset) / (if (r == 3) 5 else 10)
            for (i in 0 until n) {
                var x0 = pad + inset + i * kw
                var width = kw
                if (r == 3) {
                    // space bar row: wide centre key
                    when (i) {
                        0 -> {
                            width = kw * 1.3f
                        }
                        1 -> {
                            x0 = pad + inset + kw * 1.3f
                            width = kw * 2.6f
                        }
                        2 -> {
                            x0 = pad + inset + kw * 3.9f
                            width = kw * 1.1f
                        }
                        else -> continue
                    }
                }
                rect.set(x0 + pad, stripH + r * rowH + pad, x0 + width - pad, stripH + (r + 1) * rowH - pad)
                val special = r == 3 && i != 1
                val accent = r == 3 && i == 2
                val fill = when {
                    accent -> t.accent
                    special -> t.special
                    else -> t.key
                }
                val alpha = 255 * opacity / 100
                val radius = context.dp(corner * 0.7f)
                if (style == "raised") {
                    paint.color = 0xFF000000.toInt() and 0x00FFFFFF or ((if (t.dark) 90 else 45) shl 24)
                    canvas.drawRoundRect(rect.left, rect.top + context.dp(1f), rect.right, rect.bottom + context.dp(1f), radius, radius, paint)
                }
                paint.style = Paint.Style.FILL
                paint.color = (fill and 0x00FFFFFF) or (if (style == "outlined" && !accent) 60 shl 24 else alpha shl 24)
                canvas.drawRoundRect(rect, radius, radius, paint)
                if (border || style == "outlined") {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = context.dp(1f)
                    paint.color = if (style == "outlined") t.accent else t.hint
                    canvas.drawRoundRect(rect, radius, radius, paint)
                    paint.style = Paint.Style.FILL
                }
                if (showLabels && r < 3) {
                    paint.color = t.text
                    paint.typeface = font
                    paint.textSize = max(rowH * 0.4f, 8f)
                    val fm = paint.fontMetrics
                    canvas.drawText(letters[i].toString(), rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, paint)
                }
            }
        }
    }
}
