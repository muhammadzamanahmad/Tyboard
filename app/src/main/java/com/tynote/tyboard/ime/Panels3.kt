package com.tynote.tyboard.ime

import android.content.Context
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.dpi
import com.tynote.tyboard.store.PackStore

private fun iconOrText(context: Context, item: ToolbarItem, color: Int, sizeDp: Int): View {
    val d = Icons.drawable(item.id, color)
    if (d != null) {
        val iv = ImageView(context)
        iv.setImageDrawable(d)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        return iv
    }
    val tv = TextView(context)
    tv.text = item.icon
    tv.gravity = Gravity.CENTER
    tv.textSize = (sizeDp * 0.7f)
    tv.setTextColor(color)
    return tv
}

/** Panel that hosts a horizontal fling gesture for paging while still letting children handle taps. */
private class PagerFrame(context: Context, private val onFling: (Int) -> Unit) : FrameLayout(context) {
    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 != null && Math.abs(vx) > Math.abs(vy) && Math.abs(e2.x - e1.x) > context.dpi(60)) {
                onFling(if (vx < 0) 1 else -1)
                return true
            }
            return false
        }
    })

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }
}

/**
 * The expanded feature panel: a paged grid of pill buttons (Theme, Sticker, GIF, Emoji, One-handed,
 * Text editing, …) with a pencil button that opens the toolbar editor.
 */
class FeaturesPanel(
    context: Context,
    private val host: PanelHost,
    private val onPick: (ToolbarItem) -> Unit,
    private val onEdit: () -> Unit
) : Panel(context) {
    private val perPage = 6
    private var page = 0
    private val items = ToolbarItems.all
    private val pages = (items.size + perPage - 1) / perPage
    private val body = FrameLayout(context)
    private val dots = UI.row(context)

    init {
        val t = host.theme
        val root = UI.column(context)
        root.setPadding(context.dpi(14), context.dpi(8), context.dpi(14), context.dpi(6))
        val pager = PagerFrame(context) { dir -> showPage((page + dir).coerceIn(0, pages - 1)) }
        pager.addView(body, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        root.addView(pager, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))

        val footer = UI.row(context)
        dots.gravity = Gravity.CENTER
        footer.addView(dots, LinearLayout.LayoutParams(0, UI.MATCH, 1f))
        val pencil = FrameLayout(context)
        pencil.background = UI.rounded(0x00000000, 22f, context, t.hint)
        val pi = Icons.drawable("pencil", t.text)?.let { d -> ImageView(context).also { it.setImageDrawable(d) } }
        if (pi != null) pencil.addView(pi, FrameLayout.LayoutParams(context.dpi(22), context.dpi(22), Gravity.CENTER))
        pencil.contentDescription = "Edit toolbar"
        pencil.setOnClickListener { onEdit() }
        footer.addView(pencil, LinearLayout.LayoutParams(context.dpi(104), context.dpi(42)))
        root.addView(footer, LinearLayout.LayoutParams(UI.MATCH, context.dpi(48)))
        addView(root, LayoutParams(UI.MATCH, UI.MATCH))
        showPage(0)
    }

    private fun showPage(p: Int) {
        page = p
        val t = host.theme
        body.removeAllViews()
        val col = UI.column(context)
        col.weightSum = 3f
        val slice = items.drop(page * perPage).take(perPage)
        for (r in 0 until 3) {
            val row = UI.row(context)
            for (c in 0 until 2) {
                val item = slice.getOrNull(r * 2 + c)
                val cell: View = if (item == null) View(context) else pill(item)
                val lp = LinearLayout.LayoutParams(0, UI.MATCH, 1f)
                lp.setMargins(context.dpi(5), context.dpi(5), context.dpi(5), context.dpi(5))
                row.addView(cell, lp)
            }
            col.addView(row, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        }
        body.addView(col, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        dots.removeAllViews()
        for (i in 0 until pages) {
            val d = View(context)
            d.background = UI.rounded(if (i == page) t.text else t.hint.let { it and 0x00FFFFFF or 0x66000000 }, 6f, context)
            val s = context.dpi(8)
            val lp = LinearLayout.LayoutParams(s, s)
            lp.setMargins(context.dpi(5), 0, context.dpi(5), 0)
            d.setOnClickListener { showPage(i) }
            dots.addView(d, lp)
        }
    }

    private fun pill(item: ToolbarItem): View {
        val t = host.theme
        val row = UI.row(context)
        row.setPadding(context.dpi(18), 0, context.dpi(14), 0)
        val unavailable = (item.id == "gif" || item.id == "sticker") && !host.supportsImages()
        row.background = UI.ripple(UI.rounded(t.key, 28f, context), t.accent.let { it and 0x00FFFFFF or 0x55000000 })
        row.alpha = if (unavailable) 0.6f else 1f
        val icon = iconOrText(context, item, t.text, 24)
        row.addView(icon, LinearLayout.LayoutParams(context.dpi(26), context.dpi(26)))
        val label = TextView(context)
        label.text = item.label
        label.textSize = 16f
        label.setTextColor(t.text)
        label.maxLines = 1
        label.ellipsize = android.text.TextUtils.TruncateAt.END
        label.setPadding(context.dpi(14), 0, context.dpi(4), 0)
        row.addView(label, LinearLayout.LayoutParams(0, UI.WRAP, 1f))
        val chev = TextView(context)
        chev.text = "›"
        chev.textSize = 24f
        chev.setTextColor(t.text)
        row.addView(chev)
        row.contentDescription = item.label
        row.setOnClickListener { onPick(item) }
        return row
    }
}

/** In-keyboard theme chooser: presets, light/dark, installed theme packs, link to the store. */
class ThemePanel(context: Context, private val host: PanelHost) : Panel(context) {
    private val settings = Settings.get(context)

    init {
        val t = host.theme
        val root = UI.column(context)
        root.setPadding(context.dpi(6), context.dpi(6), context.dpi(6), 0)

        fun section(title: String, chips: List<View>) {
            root.addView(UI.text(context, title, 12f, t.hint).also { it.gravity = Gravity.START; it.setPadding(context.dpi(6), 0, 0, 0) },
                LinearLayout.LayoutParams(UI.MATCH, UI.WRAP))
            val row = UI.row(context)
            for (c in chips) {
                val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
                lp.setMargins(context.dpi(3), context.dpi(3), context.dpi(3), context.dpi(3))
                row.addView(c, lp)
            }
            root.addView(UI.hscroll(context, row), LinearLayout.LayoutParams(UI.MATCH, context.dpi(44)))
        }

        val usingPreset = !settings.bool(K.USE_CUSTOM, false)
        val currentPreset = settings.str(K.THEME, "indigo")
        section("Colour theme", Themes.presets.map { p ->
            UI.chip(context, p.name, t, usingPreset && p.id == currentPreset, 13f) {
                settings.putStr(K.THEME, p.id)
                settings.putBool(K.USE_CUSTOM, false)
                settings.remove(K.APPLIED_PACK)
            }
        })

        val mode = settings.str(K.MODE)
        section("Light / dark", listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").map { (id, label) ->
            UI.chip(context, label, t, mode == id, 13f) { settings.putStr(K.MODE, id) }
        })

        val applied = settings.str(K.APPLIED_PACK, "")
        val packs = PackStore.installed().filter { it.isTheme }
        val packChips = packs.map { p ->
            UI.chip(context, p.name, t, applied == p.id && settings.bool(K.USE_CUSTOM, false), 13f) {
                try {
                    PackStore.apply(context, p)
                } catch (e: Exception) {
                    host.toast("Couldn't apply ${p.name}")
                }
            }
        } + UI.chip(context, "＋ More themes", t, false, 13f) { host.openScreen("store") }
        section("Downloaded themes", packChips)

        root.addView(View(context), LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        val custom = UI.chip(context, "Colours & background", t, false, 13f) { host.openScreen("themes") }
        root.addView(panelBottomBar(context, host, listOf(custom)), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, LayoutParams(UI.MATCH, UI.MATCH))
    }
}

/** In-keyboard editor for the top toolbar: choose up to five tools and their order. */
class ToolbarEditPanel(context: Context, private val host: PanelHost) : Panel(context) {
    private val settings = Settings.get(context)
    private val list = UI.column(context)
    private val order = ArrayList<String>()
    private val shown = LinkedHashSet<String>()

    init {
        val t = host.theme
        val root = UI.column(context)
        val title = UI.text(context, "Choose up to $MAX tools for the toolbar", 14f, t.text, true)
        title.setPadding(context.dpi(10), context.dpi(8), context.dpi(10), context.dpi(4))
        root.addView(title, LinearLayout.LayoutParams(UI.MATCH, UI.WRAP))
        val sv = ScrollView(context)
        sv.addView(list, ViewGroup.LayoutParams(UI.MATCH, UI.WRAP))
        root.addView(sv, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        val reset = UI.chip(context, "Reset", t, false, 13f) {
            settings.putStr(K.TOOLBAR, Settings.DEFAULT_TOOLBAR)
            load()
            render()
        }
        val done = UI.chip(context, "Done", t, true, 13f) { host.showKeyboard() }
        root.addView(panelBottomBar(context, host, listOf(reset, done)), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, LayoutParams(UI.MATCH, UI.MATCH))
        load()
        render()
    }

    private fun load() {
        order.clear()
        shown.clear()
        val cur = settings.csv(K.TOOLBAR, Settings.DEFAULT_TOOLBAR).filter { ToolbarItems.byId(it) != null }
        order.addAll(cur)
        shown.addAll(cur)
        for (i in ToolbarItems.all) if (!order.contains(i.id)) order.add(i.id)
    }

    private fun save() {
        settings.putStr(K.TOOLBAR, order.filter { shown.contains(it) }.joinToString(","))
    }

    private fun render() {
        val t = host.theme
        list.removeAllViews()
        order.forEachIndexed { idx, id ->
            val item = ToolbarItems.byId(id) ?: return@forEachIndexed
            val row = UI.row(context)
            row.setPadding(context.dpi(10), context.dpi(2), context.dpi(6), context.dpi(2))
            row.background = UI.rounded(t.key, 12f, context)
            val icon = iconOrText(context, item, t.text, 22)
            row.addView(icon, LinearLayout.LayoutParams(context.dpi(24), context.dpi(24)))
            val label = UI.text(context, item.label, 15f, t.text)
            label.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            label.setPadding(context.dpi(12), 0, 0, 0)
            row.addView(label, LinearLayout.LayoutParams(0, UI.WRAP, 1f))
            row.addView(UI.chip(context, "▲", t, false, 13f) { move(idx, -1) })
            row.addView(UI.chip(context, "▼", t, false, 13f) { move(idx, 1) })
            row.addView(UI.chip(context, if (shown.contains(id)) "✓ Shown" else "Add", t, shown.contains(id), 13f) { toggle(id) },
                UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
            val lp = LinearLayout.LayoutParams(UI.MATCH, context.dpi(46))
            lp.setMargins(context.dpi(8), context.dpi(2), context.dpi(8), context.dpi(2))
            list.addView(row, lp)
        }
    }

    private fun toggle(id: String) {
        if (shown.contains(id)) {
            if (shown.size <= 1) {
                host.toast("Keep at least one tool")
                return
            }
            shown.remove(id)
        } else {
            if (shown.size >= MAX) {
                host.toast("The toolbar holds $MAX tools. Remove one first")
                return
            }
            shown.add(id)
        }
        save()
        render()
    }

    private fun move(idx: Int, dir: Int) {
        val to = idx + dir
        if (to < 0 || to >= order.size) return
        val id = order.removeAt(idx)
        order.add(to, id)
        save()
        render()
    }

    companion object {
        const val MAX = 5
    }
}
