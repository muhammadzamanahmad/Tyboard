package com.tynote.tyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tynote.tyboard.data.ClipItem
import com.tynote.tyboard.data.ClipboardStore
import com.tynote.tyboard.data.EmojiStore
import com.tynote.tyboard.dpi
import com.tynote.tyboard.withAlpha

/** Makes [this] fire [action] immediately on touch and repeat while held (used for backspace). */
@SuppressLint("ClickableViewAccessibility")
fun View.onRepeatClick(action: () -> Unit) {
    val h = Handler(Looper.getMainLooper())
    val r = object : Runnable {
        override fun run() {
            action()
            h.postDelayed(this, 55)
        }
    }
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                action()
                h.postDelayed(r, 380)
                v.isPressed = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                h.removeCallbacks(r)
                v.isPressed = false
            }
        }
        true
    }
}

/** Bottom bar shared by panels: back-to-keyboard on the left, optional extras, backspace on the right. */
fun panelBottomBar(context: Context, host: PanelHost, extras: List<View> = emptyList(), withDelete: Boolean = true): LinearLayout {
    val t = host.theme
    val bar = UI.row(context)
    bar.setPadding(context.dpi(6), context.dpi(2), context.dpi(6), context.dpi(2))
    bar.addView(UI.chip(context, "ABC", t, false, 14f) { host.showKeyboard() })
    for (v in extras) {
        val p = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
        p.leftMargin = context.dpi(6)
        bar.addView(v, p)
    }
    bar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
    if (withDelete) {
        val del = UI.chip(context, "⌫", t, false, 18f) {}
        del.onRepeatClick { host.deleteBackward() }
        bar.addView(del)
    }
    return bar
}

class EmojiPanel(context: Context, private val host: PanelHost, private val store: EmojiStore) : Panel(context) {
    private val categories = EmojiData.categories()
    private val tabsRow = UI.row(context)
    private val adapter = EmojiAdapter()
    private val grid = RecyclerView(context)
    private val empty = TextView(context)
    private lateinit var toneChip: TextView
    private var current = if (store.recents().isNotEmpty()) "recent" else categories.firstOrNull()?.id ?: "recent"

    init {
        val t = host.theme
        val root = UI.column(context)
        val tabScroll = UI.hscroll(context, tabsRow)
        root.addView(tabScroll, LinearLayout.LayoutParams(UI.MATCH, context.dpi(42)))

        grid.layoutManager = GridLayoutManager(context, 8)
        grid.adapter = adapter
        grid.clipToPadding = false
        grid.setPadding(context.dpi(4), 0, context.dpi(4), 0)

        empty.setTextColor(t.hint)
        empty.textSize = 14f
        empty.gravity = Gravity.CENTER
        empty.visibility = View.GONE

        val frame = android.widget.FrameLayout(context)
        frame.addView(grid, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        frame.addView(empty, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        root.addView(frame, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))

        val search = UI.chip(context, "🔍 Search", t, false, 14f) { host.startEmojiSearch() }
        toneChip = UI.chip(context, EmojiTone.apply("✋", store.skinTone), t, false, 16f) {
            store.skinTone = (store.skinTone + 1) % 6
            toneChip.text = EmojiTone.apply("✋", store.skinTone)
            host.toast(if (store.skinTone == 0) "Skin tone: default" else "Skin tone: ${store.skinTone} of 5")
            showCurrent()
        }
        root.addView(panelBottomBar(context, host, listOf(search, toneChip)), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        rebuildTabs()
        showCurrent()
    }

    override fun onShown() {
        if (current == "recent" || current == "fav" || current == "freq") showCurrent()
    }

    private fun rebuildTabs() {
        val t = host.theme
        tabsRow.removeAllViews()
        fun add(id: String, icon: String) {
            val chip = UI.chip(context, icon, t, id == current, 18f) {
                current = id
                rebuildTabs()
                showCurrent()
            }
            val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
            lp.setMargins(context.dpi(3), context.dpi(4), context.dpi(3), context.dpi(4))
            tabsRow.addView(chip, lp)
        }
        add("recent", "🕘")
        add("freq", "🔥")
        add("fav", "⭐")
        for (c in categories) add(c.id, c.icon)
    }

    private fun showCurrent() {
        val list: List<String> = when (current) {
            "recent" -> store.recents()
            "freq" -> store.frequent()
            "fav" -> store.favorites()
            else -> categories.firstOrNull { it.id == current }?.emojis?.map { it.char } ?: emptyList()
        }
        adapter.items = list
        adapter.notifyDataSetChanged()
        grid.scrollToPosition(0)
        if (list.isEmpty()) {
            empty.visibility = View.VISIBLE
            empty.text = when (current) {
                "fav" -> "Long-press an emoji to add it to favourites"
                "freq" -> "Your most-used emoji will appear here"
                else -> "Emoji you use will appear here"
            }
        } else {
            empty.visibility = View.GONE
        }
    }

    private inner class EmojiAdapter : RecyclerView.Adapter<EmojiVH>() {
        var items: List<String> = emptyList()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EmojiVH {
            val tv = TextView(parent.context)
            tv.textSize = 26f
            tv.gravity = Gravity.CENTER
            tv.layoutParams = RecyclerView.LayoutParams(UI.MATCH, parent.context.dpi(46))
            return EmojiVH(tv)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: EmojiVH, position: Int) {
            val e = EmojiTone.apply(EmojiTone.base(items[position]), store.skinTone)
            holder.tv.text = e
            holder.tv.setOnClickListener {
                host.insertText(e)
                store.addRecent(e)
            }
            holder.tv.setOnLongClickListener {
                val added = store.toggleFavorite(e)
                host.toast(if (added) "Added $e to favourites" else "Removed $e from favourites")
                if (current == "fav") showCurrent()
                true
            }
        }
    }
}

class ClipboardPanel(context: Context, private val host: PanelHost, private val store: ClipboardStore) : Panel(context) {
    private val adapter = ClipAdapter()
    private val list = RecyclerView(context)
    private val empty = TextView(context)

    init {
        val t = host.theme
        val root = UI.column(context)

        val header = UI.row(context)
        header.setPadding(context.dpi(10), context.dpi(4), context.dpi(6), context.dpi(2))
        val title = UI.text(context, "Clipboard", 15f, t.text, true)
        header.addView(title, LinearLayout.LayoutParams(0, UI.WRAP, 1f).also { it.gravity = Gravity.START })
        title.gravity = Gravity.START
        header.addView(UI.chip(context, "Save current", t, false, 13f) {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            val text = try {
                cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            } catch (e: Exception) {
                ""
            }
            when {
                text.isBlank() -> host.toast("Nothing on the clipboard right now")
                store.addCopied(text, false) -> {
                    refresh()
                    host.toast("Saved")
                }
                else -> host.toast("Not saved (looks sensitive, or incognito/off)")
            }
        })
        header.addView(UI.chip(context, "Clear", t, false, 13f) {
            store.clear(false)
            refresh()
            host.toast("Clipboard history cleared (pinned clips kept)")
        })
        root.addView(header, LinearLayout.LayoutParams(UI.MATCH, context.dpi(42)))

        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        empty.setTextColor(t.hint)
        empty.textSize = 13f
        empty.gravity = Gravity.CENTER
        empty.text = "Text you copy while Tyboard is your keyboard shows up here.\nAndroid doesn't let keyboards read anything copied earlier, so use \"Save current\" to add what's on the clipboard now.\nTap an item to paste it. Pin (📌) keeps it. Passwords, card numbers and codes are never saved."
        val frame = android.widget.FrameLayout(context)
        frame.addView(list, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        frame.addView(empty, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        root.addView(frame, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))

        root.addView(panelBottomBar(context, host, withDelete = true), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        refresh()
    }

    override fun onShown() = refresh()

    fun refresh() {
        adapter.items = store.all()
        adapter.notifyDataSetChanged()
        empty.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class ClipAdapter : RecyclerView.Adapter<ClipVH>() {
        var items: List<ClipItem> = emptyList()

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClipVH {
            val c = parent.context
            val t = host.theme
            val row = UI.row(c)
            row.layoutParams = RecyclerView.LayoutParams(UI.MATCH, UI.WRAP)
            row.setPadding(c.dpi(10), c.dpi(6), c.dpi(4), c.dpi(6))
            row.background = UI.rounded(t.key, 10f, c)
            val text = UI.text(c, "", 14f, t.text)
            text.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            text.maxLines = 2
            text.ellipsize = TextUtils.TruncateAt.END
            row.addView(text, LinearLayout.LayoutParams(0, UI.WRAP, 1f))
            fun btn(label: String): TextView {
                val b = UI.text(c, label, 16f, t.text)
                b.setPadding(c.dpi(9), c.dpi(6), c.dpi(9), c.dpi(6))
                row.addView(b, LinearLayout.LayoutParams(UI.WRAP, UI.WRAP))
                return b
            }
            val copy = btn("📋")
            val pin = btn("📌")
            val edit = btn("✎")
            val del = btn("🗑")
            return ClipVH(row, text, copy, pin, edit, del)
        }

        override fun onBindViewHolder(holder: ClipVH, position: Int) {
            val item = items[position]
            val c = holder.row.context
            val lp = holder.row.layoutParams as RecyclerView.LayoutParams
            lp.setMargins(c.dpi(6), c.dpi(2), c.dpi(6), c.dpi(2))
            holder.text.text = item.text
            holder.pin.alpha = if (item.pinned) 1f else 0.35f
            holder.row.setOnClickListener { host.insertText(item.text) }
            holder.copy.setOnClickListener {
                val cm = c.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Tyboard", item.text))
                host.toast("Copied")
            }
            holder.pin.setOnClickListener {
                store.setPinned(item.id, !item.pinned)
                refresh()
            }
            holder.edit.setOnClickListener {
                host.startCapture("Edit clip", item.text) { newText ->
                    store.edit(item.id, newText)
                    refresh()
                }
            }
            holder.del.setOnClickListener {
                store.delete(item.id)
                refresh()
            }
        }
    }
}

private class EmojiVH(val tv: TextView) : RecyclerView.ViewHolder(tv)

private class ClipVH(val row: LinearLayout, val text: TextView, val copy: TextView, val pin: TextView, val edit: TextView, val del: TextView) :
    RecyclerView.ViewHolder(row)

class EditPanel(context: Context, private val host: PanelHost) : Panel(context) {
    private var selecting = false
    private lateinit var selectChip: TextView

    init {
        val t = host.theme
        val root = UI.column(context)
        root.setPadding(context.dpi(6), context.dpi(6), context.dpi(6), 0)

        fun key(code: Int, meta: Int = 0): () -> Unit = {
            host.sendKey(code, if (selecting) meta or KeyEvent.META_SHIFT_ON else meta)
        }

        fun addRow(items: List<Pair<String, () -> Unit>>, select: Boolean = false) {
            val row = UI.row(context)
            for ((label, action) in items) {
                val chip = UI.chip(context, label, t, false, 15f, action)
                row.addView(chip, UI.lp(0, UI.MATCH, 1f, 2, context))
            }
            root.addView(row, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        }

        // Row 1: selection mode + arrows
        run {
            val row = UI.row(context)
            selectChip = UI.chip(context, "Select", t, false, 14f) {
                selecting = !selecting
                restyleSelect()
            }
            row.addView(selectChip, UI.lp(0, UI.MATCH, 1.3f, 2, context))
            val arrows = listOf(
                "◀" to key(KeyEvent.KEYCODE_DPAD_LEFT),
                "▲" to key(KeyEvent.KEYCODE_DPAD_UP),
                "▼" to key(KeyEvent.KEYCODE_DPAD_DOWN),
                "▶" to key(KeyEvent.KEYCODE_DPAD_RIGHT)
            )
            for ((label, action) in arrows) row.addView(UI.chip(context, label, t, false, 16f, action), UI.lp(0, UI.MATCH, 1f, 2, context))
            root.addView(row, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        }
        addRow(
            listOf(
                "⇤ Home" to key(KeyEvent.KEYCODE_MOVE_HOME),
                "End ⇥" to key(KeyEvent.KEYCODE_MOVE_END),
                "◀ Word" to key(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON),
                "Word ▶" to key(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_CTRL_ON),
                "⌫ Word" to { host.sendKey(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON) }
            )
        )
        addRow(
            listOf(
                "Select all" to { host.contextAction(android.R.id.selectAll) },
                "Copy" to { host.contextAction(android.R.id.copy) },
                "Cut" to { host.contextAction(android.R.id.cut) },
                "Paste" to { host.contextAction(android.R.id.paste) }
            )
        )
        addRow(
            listOf(
                "↶ Undo" to { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON) },
                "↷ Redo" to { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON) },
                "Delete" to { host.sendKey(KeyEvent.KEYCODE_FORWARD_DEL) }
            )
        )
        root.addView(panelBottomBar(context, host), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, android.widget.FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
    }

    private fun restyleSelect() {
        val t = host.theme
        selectChip.setTextColor(if (selecting) t.onAccent else t.text)
        selectChip.background = UI.ripple(UI.rounded(if (selecting) t.accent else t.key, 18f, context), t.accent.withAlpha(90))
        selectChip.text = if (selecting) "Selecting" else "Select"
    }
}
