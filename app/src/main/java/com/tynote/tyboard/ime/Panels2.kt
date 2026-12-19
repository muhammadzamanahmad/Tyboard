package com.tynote.tyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.data.SettingsRegistry
import com.tynote.tyboard.dp
import com.tynote.tyboard.dpi
import com.tynote.tyboard.net.GifResult
import com.tynote.tyboard.net.Giphy
import com.tynote.tyboard.net.Http
import com.tynote.tyboard.net.ImageCache
import com.tynote.tyboard.net.Translator
import com.tynote.tyboard.voice.VoiceInput
import java.io.File
import kotlin.math.max

object StickerPack {
    val stickers: List<String> = listOf(
        "😀", "😂", "🥰", "😍", "😎", "🤩", "🥳", "😭", "😡", "🤯",
        "🤔", "😴", "🙄", "😅", "🤗", "😇", "🥺", "😱", "🤢", "🤒",
        "👍", "👎", "👏", "🙌", "🙏", "💪", "👋", "🤝", "✌️", "🤞",
        "❤️", "💔", "🔥", "💯", "✨", "🎉", "🎂", "🎁", "🌹", "☕",
        "🍕", "🍔", "🍻", "⚽", "🏆", "🚀", "🌈", "☀️", "🌙", "⭐"
    )

    /** Renders an emoji to a transparent PNG so it can be sent as a sticker image. */
    fun render(context: Context, emoji: String): File {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size * 0.78f
        p.textAlign = Paint.Align.CENTER
        val fm = p.fontMetrics
        c.drawText(emoji, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p)
        val dir = File(context.cacheDir, "shared")
        dir.mkdirs()
        val f = File(dir, "sticker_${emoji.hashCode()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }
}

private class GifVH(val image: ImageView) : RecyclerView.ViewHolder(image)
private class StickerVH(val tv: TextView) : RecyclerView.ViewHolder(tv)

class GifPanel(context: Context, private val host: PanelHost) : Panel(context) {
    private val settings = Settings.get(context)
    private val tabsRow = UI.row(context)
    private val chipsRow = UI.row(context)
    private val grid = RecyclerView(context)
    private val message = TextView(context)
    private var tab = "gif"
    private var gifs: List<GifResult> = emptyList()
    private var requestId = 0
    private val gifAdapter = GifAdapter()
    private val stickerAdapter = StickerAdapter()
    private val topics = listOf("Trending", "Happy", "Love", "LOL", "Thanks", "Yes", "No", "Wow", "Sad", "Hello", "Congrats")
    private var activeTopic = "Trending"

    init {
        val t = host.theme
        val root = UI.column(context)

        val tabsScroll = UI.hscroll(context, tabsRow)
        root.addView(tabsScroll, LinearLayout.LayoutParams(UI.MATCH, context.dpi(42)))
        val chipsScroll = UI.hscroll(context, chipsRow)
        root.addView(chipsScroll, LinearLayout.LayoutParams(UI.MATCH, context.dpi(40)))

        grid.clipToPadding = false
        grid.setPadding(context.dpi(4), 0, context.dpi(4), 0)
        message.setTextColor(t.hint)
        message.textSize = 13f
        message.gravity = Gravity.CENTER
        message.setPadding(context.dpi(20), 0, context.dpi(20), 0)
        message.visibility = View.GONE
        val frame = FrameLayout(context)
        frame.addView(grid, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        frame.addView(message, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        root.addView(frame, LinearLayout.LayoutParams(UI.MATCH, 0, 1f))

        val credit = UI.text(context, "Powered by GIPHY", 11f, t.hint)
        root.addView(panelBottomBar(context, host, listOf(credit)), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        rebuildTabs()
        selectTab("gif")
    }

    private fun rebuildTabs() {
        val t = host.theme
        tabsRow.removeAllViews()
        fun add(label: String, selected: Boolean, action: () -> Unit) {
            val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
            lp.setMargins(context.dpi(4), context.dpi(4), context.dpi(4), context.dpi(4))
            tabsRow.addView(UI.chip(context, label, t, selected, 14f, action), lp)
        }
        add("GIFs", tab == "gif") { selectTab("gif") }
        add("Stickers", tab == "stickers") { selectTab("stickers") }
        if (tab == "gif") add("🔍 Search", false) { host.startGifSearch() }

        chipsRow.removeAllViews()
        if (tab == "gif") {
            for (topic in topics) {
                val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
                lp.setMargins(context.dpi(3), context.dpi(3), context.dpi(3), context.dpi(3))
                chipsRow.addView(UI.chip(context, topic, t, topic == activeTopic && tab == "gif", 12f) {
                    activeTopic = topic
                    rebuildTabs()
                    load(if (topic == "Trending") "" else topic)
                }, lp)
            }
        }
        (chipsRow.parent as? View)?.visibility = if (tab == "gif") View.VISIBLE else View.GONE
    }

    fun showStickers() = selectTab("stickers")

    private fun selectTab(which: String) {
        tab = which
        rebuildTabs()
        if (which == "gif") {
            grid.layoutManager = GridLayoutManager(context, 3)
            grid.adapter = gifAdapter
            load(if (activeTopic == "Trending") "" else activeTopic)
        } else {
            requestId++
            grid.layoutManager = GridLayoutManager(context, 5)
            grid.adapter = stickerAdapter
            message.visibility = View.GONE
        }
    }

    override fun onShown() {
        if (tab == "gif" && gifs.isEmpty()) load("")
    }

    /** Called by the keyboard when the user finishes typing a GIF search. */
    fun runSearch(query: String) {
        tab = "gif"
        activeTopic = ""
        rebuildTabs()
        grid.layoutManager = GridLayoutManager(context, 3)
        grid.adapter = gifAdapter
        load(query)
    }

    private fun showMessage(text: String?) {
        if (text == null) {
            message.visibility = View.GONE
        } else {
            message.text = text
            message.visibility = View.VISIBLE
        }
    }

    private fun load(query: String) {
        if (host.isPrivateField()) {
            showMessage("GIF search is switched off in password and private fields.")
            return
        }
        if (!settings.bool(K.GIF_ENABLED) || settings.str(K.GIPHY_KEY).isBlank()) {
            gifs = emptyList()
            gifAdapter.notifyDataSetChanged()
            showMessage(
                "GIF search is optional and off by default.\n\nTo use it: open Tyboard settings → GIFs & stickers, " +
                    "switch it on and add a free Giphy API key. Only your search words are sent to Giphy."
            )
            return
        }
        val id = ++requestId
        showMessage("Loading…")
        Http.async({ Giphy.fetch(settings, query) }) { r ->
            if (id != requestId) return@async
            r.onSuccess {
                gifs = it
                gifAdapter.notifyDataSetChanged()
                showMessage(if (it.isEmpty()) "No GIFs found" else null)
            }.onFailure {
                showMessage("Couldn't load GIFs (${it.message ?: "network error"})")
            }
        }
    }

    private fun sendGif(g: GifResult) {
        host.toast("Preparing GIF…")
        Http.async({
            val f = File(context.cacheDir, "shared/gif_${g.id}.gif")
            if (!f.exists() || f.length() == 0L) Http.download(g.fullUrl, f)
            f
        }) { r ->
            r.onSuccess { f ->
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                host.commitContent(uri, "image/gif", "GIF", g.pageUrl.ifEmpty { g.fullUrl })
            }.onFailure { host.toast("Couldn't load that GIF") }
        }
    }

    private fun sendSticker(emoji: String) {
        try {
            val f = StickerPack.render(context, emoji)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            host.commitContent(uri, "image/png", "Sticker", emoji)
        } catch (e: Exception) {
            host.insertText(emoji)
        }
    }

    private inner class GifAdapter : RecyclerView.Adapter<GifVH>() {
        override fun getItemCount(): Int = gifs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GifVH {
            val c = parent.context
            val iv = ImageView(c)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            val lp = RecyclerView.LayoutParams(UI.MATCH, c.dpi(96))
            lp.setMargins(c.dpi(2), c.dpi(2), c.dpi(2), c.dpi(2))
            iv.layoutParams = lp
            iv.background = UI.rounded(host.theme.key, 8f, c)
            iv.clipToOutline = true
            iv.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            return GifVH(iv)
        }

        override fun onBindViewHolder(holder: GifVH, position: Int) {
            val g = gifs[position]
            holder.image.setImageDrawable(null)
            holder.image.tag = g.id
            ImageCache.load(g.previewUrl) { bmp ->
                if (bmp != null && holder.image.tag == g.id) holder.image.setImageBitmap(bmp)
            }
            holder.image.setOnClickListener { sendGif(g) }
        }
    }

    private inner class StickerAdapter : RecyclerView.Adapter<StickerVH>() {
        override fun getItemCount(): Int = StickerPack.stickers.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StickerVH {
            val tv = TextView(parent.context)
            tv.textSize = 38f
            tv.gravity = Gravity.CENTER
            tv.layoutParams = RecyclerView.LayoutParams(UI.MATCH, parent.context.dpi(64))
            return StickerVH(tv)
        }

        override fun onBindViewHolder(holder: StickerVH, position: Int) {
            val e = StickerPack.stickers[position]
            holder.tv.text = e
            holder.tv.setOnClickListener { sendSticker(e) }
        }
    }
}

class TranslatePanel(context: Context, private val host: PanelHost) : Panel(context) {
    private val settings = Settings.get(context)
    private val fromRow = UI.row(context)
    private val toRow = UI.row(context)
    private val resultView = TextView(context)
    private var source = settings.str(K.TR_SOURCE)
    private var target = settings.str(K.TR_TARGET)
    private var lastSource = ""
    private var usedSelection = false
    private var lastTranslation = ""
    private var requestId = 0
    private lateinit var consent: View

    init {
        val t = host.theme
        val root = UI.column(context)
        root.setPadding(context.dpi(6), context.dpi(4), context.dpi(6), 0)

        fun labelled(label: String, row: LinearLayout) {
            val line = UI.row(context)
            val l = UI.text(context, label, 12f, t.hint)
            l.minWidth = context.dpi(40)
            line.addView(l, LinearLayout.LayoutParams(UI.WRAP, UI.WRAP))
            line.addView(UI.hscroll(context, row), LinearLayout.LayoutParams(0, UI.MATCH, 1f))
            root.addView(line, LinearLayout.LayoutParams(UI.MATCH, context.dpi(40)))
        }
        labelled("From", fromRow)
        labelled("To", toRow)

        resultView.setTextColor(t.text)
        resultView.textSize = 15f
        resultView.gravity = Gravity.START or Gravity.TOP
        resultView.setPadding(context.dpi(10), context.dpi(8), context.dpi(10), context.dpi(8))
        resultView.background = UI.rounded(t.key, 10f, context)
        val scroll = ScrollView(context)
        scroll.addView(resultView, ViewGroup.LayoutParams(UI.MATCH, UI.WRAP))
        val lp = LinearLayout.LayoutParams(UI.MATCH, 0, 1f)
        lp.setMargins(0, context.dpi(4), 0, context.dpi(4))
        root.addView(scroll, lp)

        val actions = UI.row(context)
        consent = UI.chip(context, "Turn on", t, true, 13f) {
            settings.putBool(K.TR_ENABLED, true)
            refreshHint()
        }
        actions.addView(consent, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        actions.addView(UI.chip(context, "Translate", t, true, 13f) { doTranslate() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        actions.addView(UI.chip(context, "Replace", t, false, 13f) { replace() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        actions.addView(UI.chip(context, "Insert", t, false, 13f) { insert() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        actions.addView(UI.chip(context, "⇄", t, false, 15f) { swap() }, UI.lp(UI.WRAP, UI.WRAP, 0f, 2, context))
        root.addView(actions, LinearLayout.LayoutParams(UI.MATCH, context.dpi(42)))

        root.addView(panelBottomBar(context, host), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        rebuildChips()
        refreshHint()
    }

    override fun onShown() {
        source = settings.str(K.TR_SOURCE)
        target = settings.str(K.TR_TARGET)
        rebuildChips()
        refreshHint()
    }

    private fun refreshHint() {
        consent.visibility = if (settings.bool(K.TR_ENABLED)) View.GONE else View.VISIBLE
        resultView.text = when {
            !settings.bool(K.TR_ENABLED) ->
                "Translation is an online feature. When you tap Translate, only the text you are translating is sent to " +
                    "the service chosen in Settings → Translation (default: MyMemory, free, no account). Tap \"Turn on\" to allow this."
            host.isPrivateField() -> "Translation is disabled in password and private fields."
            else -> "Type or select some text, then tap Translate. Only the text you translate is sent."
        }
    }

    private fun rebuildChips() {
        val t = host.theme
        fromRow.removeAllViews()
        toRow.removeAllViews()
        for ((code, name) in SettingsRegistry.languageEntries) {
            val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
            lp.setMargins(context.dpi(2), context.dpi(3), context.dpi(2), context.dpi(3))
            fromRow.addView(UI.chip(context, name, t, code == source, 12f) {
                source = code
                settings.putStr(K.TR_SOURCE, code)
                rebuildChips()
            }, lp)
        }
        for ((code, name) in SettingsRegistry.targetLanguageEntries) {
            val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
            lp.setMargins(context.dpi(2), context.dpi(3), context.dpi(2), context.dpi(3))
            toRow.addView(UI.chip(context, name, t, code == target, 12f) {
                target = code
                settings.putStr(K.TR_TARGET, code)
                rebuildChips()
            }, lp)
        }
    }

    private fun swap() {
        if (source == "auto") {
            host.toast("Pick a specific 'From' language to swap")
            return
        }
        val s = source
        source = target
        target = s
        settings.putStr(K.TR_SOURCE, source)
        settings.putStr(K.TR_TARGET, target)
        rebuildChips()
    }

    private fun doTranslate() {
        if (host.isPrivateField()) {
            refreshHint()
            return
        }
        if (!settings.bool(K.TR_ENABLED)) {
            refreshHint()
            return
        }
        val selected = host.selectedText()
        val text = if (selected.isNotEmpty()) selected else host.textBeforeCursor(1000)
        if (text.isBlank()) {
            host.toast("Type or select some text first")
            return
        }
        usedSelection = selected.isNotEmpty()
        lastSource = text
        val id = ++requestId
        resultView.text = "Translating…"
        Http.async({ Translator.translate(settings, text, source, target) }) { r ->
            if (id != requestId) return@async
            r.onSuccess {
                lastTranslation = it
                resultView.text = it
            }.onFailure {
                lastTranslation = ""
                resultView.text = "Couldn't translate: ${com.tynote.tyboard.net.Translator.userMessage(it)}"
            }
        }
    }

    private fun replace() {
        if (lastTranslation.isEmpty()) {
            host.toast("Translate something first")
            return
        }
        if (usedSelection) host.insertText(lastTranslation) else host.replaceBeforeCursor(lastSource.length, lastTranslation)
        host.showKeyboard()
    }

    private fun insert() {
        if (lastTranslation.isEmpty()) {
            host.toast("Translate something first")
            return
        }
        host.insertText(lastTranslation)
        host.showKeyboard()
    }
}

/** Pulsing microphone orb that reacts to the speech level. */
class MicView(context: Context) : View(context) {
    var color = 0xFF5B5BF5.toInt()
    var onColor = 0xFFFFFFFF.toInt()
    var listening = false
        set(value) {
            field = value
            invalidate()
        }
    private var level = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setLevelDb(db: Float) {
        val target = ((db + 2f) / 12f).coerceIn(0f, 1f)
        level = level * 0.6f + target * 0.4f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val base = max(0f, minOf(width, height) / 2f - context.dp(10f))
        val core = base * 0.62f
        if (listening) {
            paint.style = Paint.Style.FILL
            paint.color = (color and 0x00FFFFFF) or 0x33000000
            canvas.drawCircle(cx, cy, core + (base - core) * (0.35f + level * 0.65f), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(cx, cy, core, paint)
        // microphone glyph
        paint.color = onColor
        val w = core * 0.34f
        val h = core * 0.62f
        canvas.drawRoundRect(cx - w / 2, cy - h / 2 - core * 0.08f, cx + w / 2, cy + h / 2 - core * 0.08f, w / 2, w / 2, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(2.4f)
        paint.strokeCap = Paint.Cap.ROUND
        val r = w * 0.95f
        canvas.drawArc(cx - r, cy - r - core * 0.1f, cx + r, cy + r - core * 0.1f + h * 0.15f, 20f, 140f, false, paint)
        canvas.drawLine(cx, cy + r + h * 0.05f - core * 0.05f, cx, cy + r + h * 0.28f, paint)
        canvas.drawLine(cx - w * 0.5f, cy + r + h * 0.28f, cx + w * 0.5f, cy + r + h * 0.28f, paint)
    }
}

class VoicePanel(
    context: Context,
    private val host: PanelHost,
    private val onToggle: () -> Unit
) : Panel(context) {
    private val settings = Settings.get(context)
    private val mic = MicView(context)
    private val status = TextView(context)
    private val partial = TextView(context)
    private val langRow = UI.row(context)

    init {
        val t = host.theme
        val root = UI.column(context)
        root.gravity = Gravity.CENTER_HORIZONTAL
        mic.color = t.accent
        mic.onColor = t.onAccent
        mic.setOnClickListener { onToggle() }
        root.addView(mic, LinearLayout.LayoutParams(0, 0).also {
            it.width = context.dpi(120)
            it.height = context.dpi(120)
            it.topMargin = context.dpi(4)
        })
        status.setTextColor(t.text)
        status.textSize = 14f
        status.gravity = Gravity.CENTER
        root.addView(status, LinearLayout.LayoutParams(UI.MATCH, UI.WRAP))
        partial.setTextColor(t.hint)
        partial.textSize = 13f
        partial.gravity = Gravity.CENTER
        partial.maxLines = 2
        partial.ellipsize = TextUtils.TruncateAt.END
        partial.setPadding(context.dpi(16), context.dpi(2), context.dpi(16), 0)
        root.addView(partial, LinearLayout.LayoutParams(UI.MATCH, UI.WRAP))

        val langScroll = UI.hscroll(context, langRow)
        val lp = LinearLayout.LayoutParams(UI.MATCH, context.dpi(40))
        lp.topMargin = context.dpi(4)
        root.addView(langScroll, lp)
        root.addView(View(context), LinearLayout.LayoutParams(UI.MATCH, 0, 1f))
        root.addView(panelBottomBar(context, host), LinearLayout.LayoutParams(UI.MATCH, context.dpi(46)))
        addView(root, FrameLayout.LayoutParams(UI.MATCH, UI.MATCH))
        rebuildLanguages()
        setStatus(VoiceInput.State.IDLE, "Tap the mic and start talking")
    }

    private fun rebuildLanguages() {
        val t = host.theme
        langRow.removeAllViews()
        val current = settings.str(K.VOICE_LANG)
        for ((code, name) in SettingsRegistry.voiceLanguageEntries) {
            val lp = LinearLayout.LayoutParams(UI.WRAP, UI.WRAP)
            lp.setMargins(context.dpi(3), context.dpi(3), context.dpi(3), context.dpi(3))
            langRow.addView(UI.chip(context, name, t, code == current, 12f) {
                settings.putStr(K.VOICE_LANG, code)
                rebuildLanguages()
            }, lp)
        }
    }

    fun setStatus(state: VoiceInput.State, message: String) {
        status.text = message
        mic.listening = state == VoiceInput.State.LISTENING
        if (state != VoiceInput.State.LISTENING) partial.text = ""
    }

    fun setPartial(text: String) {
        partial.text = text
    }

    fun setLevel(db: Float) = mic.setLevelDb(db)
}
