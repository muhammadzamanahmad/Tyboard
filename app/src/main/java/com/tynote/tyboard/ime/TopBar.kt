package com.tynote.tyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.tynote.tyboard.dpi
import com.tynote.tyboard.withAlpha

/**
 * The strip above the keys. It shows word suggestions, the customizable toolbar, emoji search
 * results, or a small text-capture field (used for searching and editing clips).
 */
class TopBar(context: Context) : FrameLayout(context) {
    enum class Mode { SUGGEST, RESULTS, CAPTURE }

    var theme: KeyboardTheme = Themes.build(Themes.presets[0], false)
        set(value) {
            field = value
            render()
        }

    private var mode = Mode.SUGGEST
    private var toolbarOpen = false
    private val toggle = TextView(context)
    private val content = FrameLayout(context)

    private var suggestions: List<String> = emptyList()
    private var primary = 0
    private var onPick: (String) -> Unit = {}
    private var liveText: String? = null
    private var onLive: () -> Unit = {}
    private var toolbarItems: List<ToolbarItem> = emptyList()
    private var onToolbar: (ToolbarItem) -> Unit = {}

    private var resultsLabel = ""
    private var results: List<String> = emptyList()
    private var onResult: (String) -> Unit = {}
    private var onClose: () -> Unit = {}

    private var captureLabel = ""
    private var captureText = ""
    private var onOk: () -> Unit = {}
    private var captureView: TextView? = null

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        toggle.gravity = Gravity.CENTER
        toggle.textSize = 20f
        toggle.setOnClickListener {
            toolbarOpen = !toolbarOpen
            render()
        }
        addView(toggle, LayoutParams(context.dpi(40), LayoutParams.MATCH_PARENT))
        render()
    }

    // ---- public API ----------------------------------------------------------------------------
    fun setSuggestions(list: List<String>, primaryIndex: Int, liveTranslation: String?, pick: (String) -> Unit, live: () -> Unit) {
        suggestions = list
        primary = primaryIndex
        liveText = liveTranslation
        onPick = pick
        onLive = live
        if (mode == Mode.SUGGEST && !toolbarOpen) render()
    }

    fun setToolbar(items: List<ToolbarItem>, click: (ToolbarItem) -> Unit) {
        toolbarItems = items
        onToolbar = click
        if (mode == Mode.SUGGEST && toolbarOpen) render()
    }

    fun closeToolbar() {
        if (toolbarOpen) {
            toolbarOpen = false
            if (mode == Mode.SUGGEST) render()
        }
    }

    fun showResults(label: String, items: List<String>, pick: (String) -> Unit, close: () -> Unit) {
        mode = Mode.RESULTS
        resultsLabel = label
        results = items
        onResult = pick
        onClose = close
        render()
    }

    fun showCapture(label: String, text: String, ok: () -> Unit, cancel: () -> Unit) {
        mode = Mode.CAPTURE
        captureLabel = label
        captureText = text
        onOk = ok
        onClose = cancel
        render()
    }

    fun setCaptureText(text: String) {
        captureText = text
        captureView?.text = text
    }

    fun endSpecial() {
        if (mode != Mode.SUGGEST) {
            mode = Mode.SUGGEST
            render()
        }
    }

    // ---- rendering -----------------------------------------------------------------------------
    private fun render() {
        setBackgroundColor(theme.strip)
        content.removeAllViews()
        captureView = null
        val suggestMode = mode == Mode.SUGGEST
        toggle.visibility = if (suggestMode) View.VISIBLE else View.GONE
        toggle.setTextColor(theme.hint)
        toggle.text = if (toolbarOpen) "✕" else "⋯"
        content.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).also {
            it.leftMargin = if (suggestMode) context.dpi(40) else 0
        }
        when (mode) {
            Mode.SUGGEST -> content.addView(if (toolbarOpen) buildToolbar() else buildSuggestions())
            Mode.RESULTS -> content.addView(buildResults())
            Mode.CAPTURE -> content.addView(buildCapture())
        }
    }

    private fun cell(text: String, bold: Boolean, color: Int, size: Float = 16f): TextView {
        val tv = TextView(context)
        tv.text = text
        tv.textSize = size
        tv.setTextColor(color)
        tv.gravity = Gravity.CENTER
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.setPadding(context.dpi(6), 0, context.dpi(6), 0)
        if (bold) tv.setTypeface(tv.typeface, Typeface.BOLD)
        return tv
    }

    private fun buildSuggestions(): View {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        val entries = ArrayList<Pair<View, Boolean>>()
        val live = liveText
        var slots = 3
        if (live != null) {
            val tv = cell("🌐 $live", true, theme.accent, 15f)
            tv.setOnClickListener { onLive() }
            entries.add(tv to true)
            slots = 2
        }
        for ((i, s) in suggestions.take(slots).withIndex()) {
            val tv = cell(s, i == primary, theme.text)
            tv.setOnClickListener { onPick(s) }
            entries.add(tv to false)
        }
        for ((idx, e) in entries.withIndex()) {
            if (idx > 0) {
                val d = View(context)
                d.setBackgroundColor(theme.hint.withAlpha(70))
                val lp = LinearLayout.LayoutParams(context.dpi(1), context.dpi(22))
                lp.gravity = Gravity.CENTER_VERTICAL
                row.addView(d, lp)
            }
            row.addView(e.first, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        return row
    }

    private fun buildToolbar(): View {
        val inner = UI.row(context)
        for (item in toolbarItems) {
            val glyph = Icons.imageView(context, item.id, theme.text)
            if (glyph != null) {
                glyph.contentDescription = item.label
                glyph.setOnClickListener { onToolbar(item) }
                inner.addView(glyph, LinearLayout.LayoutParams(context.dpi(48), LinearLayout.LayoutParams.MATCH_PARENT))
                continue
            }
            val tv = TextView(context)
            tv.text = item.icon
            tv.gravity = Gravity.CENTER
            tv.setTextColor(theme.text)
            tv.contentDescription = item.label
            if (item.icon.length <= 3 && item.icon.all { it.isLetter() }) {
                tv.textSize = 12f
                tv.setTypeface(tv.typeface, Typeface.BOLD)
                tv.background = UI.rounded(theme.key, 6f, context)
                tv.setPadding(context.dpi(6), context.dpi(2), context.dpi(6), context.dpi(2))
            } else {
                tv.textSize = 20f
            }
            tv.setOnClickListener { onToolbar(item) }
            val lp = LinearLayout.LayoutParams(context.dpi(48), LinearLayout.LayoutParams.MATCH_PARENT)
            if (tv.background != null) {
                // keep the GIF label as a compact badge in the middle of its cell
                val wrap = FrameLayout(context)
                val badge = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                wrap.addView(tv, badge)
                wrap.setOnClickListener { onToolbar(item) }
                inner.addView(wrap, lp)
            } else {
                inner.addView(tv, lp)
            }
        }
        return UI.hscroll(context, inner)
    }

    private fun buildResults(): View {
        val row = UI.row(context)
        row.addView(UI.chip(context, "✕", theme, false, 14f) { onClose() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 4, context))
        val label = cell(resultsLabel, true, theme.hint, 14f)
        label.maxWidth = context.dpi(110)
        row.addView(label, LinearLayout.LayoutParams(UI.WRAP, UI.WRAP))
        val inner = UI.row(context)
        if (results.isEmpty()) {
            inner.addView(cell("Type to search", false, theme.hint, 13f), LinearLayout.LayoutParams(UI.WRAP, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        for (r in results) {
            val tv = cell(r, false, theme.text, 24f)
            tv.setOnClickListener { onResult(r) }
            inner.addView(tv, LinearLayout.LayoutParams(context.dpi(46), LinearLayout.LayoutParams.MATCH_PARENT))
        }
        row.addView(UI.hscroll(context, inner), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        return row
    }

    private fun buildCapture(): View {
        val row = UI.row(context)
        row.setPadding(context.dpi(8), 0, context.dpi(6), 0)
        val label = cell(captureLabel, true, theme.hint, 12f)
        row.addView(label, LinearLayout.LayoutParams(UI.WRAP, UI.WRAP))
        val text = TextView(context)
        text.text = captureText
        text.textSize = 16f
        text.setTextColor(theme.text)
        text.maxLines = 1
        text.ellipsize = TextUtils.TruncateAt.START
        text.gravity = Gravity.CENTER_VERTICAL
        text.setPadding(context.dpi(10), 0, context.dpi(10), 0)
        text.background = UI.rounded(theme.key, 8f, context)
        captureView = text
        val lp = LinearLayout.LayoutParams(0, context.dpi(34), 1f)
        lp.setMargins(context.dpi(6), 0, context.dpi(6), 0)
        row.addView(text, lp)
        row.addView(UI.chip(context, "✓", theme, true, 15f) { onOk() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        row.addView(UI.chip(context, "✕", theme, false, 15f) { onClose() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        return row
    }
}
