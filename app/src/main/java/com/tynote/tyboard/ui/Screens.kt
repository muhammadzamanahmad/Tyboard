package com.tynote.tyboard.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.google.android.material.materialswitch.MaterialSwitch
import com.tynote.tyboard.MainActivity
import com.tynote.tyboard.data.ClipboardStore
import com.tynote.tyboard.data.EmojiStore
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Screen
import com.tynote.tyboard.data.SType
import com.tynote.tyboard.data.SettingDef
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.data.SettingsRegistry
import com.tynote.tyboard.data.ShortcutStore
import com.tynote.tyboard.data.UserDictionary
import com.tynote.tyboard.dpi
import com.tynote.tyboard.ime.BackgroundImage
import com.tynote.tyboard.ime.Layouts
import com.tynote.tyboard.ime.ToolbarItems
import com.tynote.tyboard.ime.Themes

/** Shared helpers for all settings fragments. */
abstract class BaseScreen : Fragment() {
    protected lateinit var settings: Settings
    protected lateinit var content: LinearLayout
    protected var scroll: ScrollView? = null

    abstract val screenTitle: String

    /** Called once after [content] exists. */
    abstract fun build()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        settings = Settings.get(ctx)
        val sv = ScrollView(ctx)
        sv.isFillViewport = true
        content = Ui.vertical(ctx)
        content.setPadding(ctx.dpi(16), ctx.dpi(8), ctx.dpi(16), ctx.dpi(32))
        sv.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll = sv
        build()
        return sv
    }

    override fun onResume() {
        super.onResume()
        (activity as? MainActivity)?.setScreenTitle(screenTitle)
    }

    override fun onDestroyView() {
        scroll = null
        super.onDestroyView()
    }

    protected fun add(v: View, top: Int = 12) {
        content.addView(v, Ui.lp(top = top, context = requireContext()))
    }

    protected fun toast(s: String) = Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show()
}

// ---------------------------------------------------------------------------------------------
// Dashboard
// ---------------------------------------------------------------------------------------------

class DashboardFragment : BaseScreen() {
    override val screenTitle = "Tyboard"
    private lateinit var statusText: TextView
    private lateinit var enableBtn: View
    private lateinit var pickBtn: View
    private lateinit var results: LinearLayout
    private lateinit var recents: LinearLayout

    private data class Entry(val title: String, val summary: String, val dest: String, val key: String?)

    private fun extraEntries(): List<Entry> = listOf(
        Entry("Themes & colours", "Presets, custom colours, background image", "themes", null),
        Entry("Theme & layout store", "Download, preview and install themes and layouts", "store", null),
        Entry("Personal dictionary", "Words you added or the keyboard learned", "dictionary", null),
        Entry("Text shortcuts", "Expand short triggers into phrases", "shortcuts", null),
        Entry("Customize toolbar", "Choose and reorder toolbar buttons", "toolbar", null),
        Entry("About & privacy", "Permissions, online services, version", "about", null)
    )

    override fun build() {
        val ctx = requireContext()

        // Setup card
        val setup = Ui.card(ctx)
        setup.addView(Ui.title(ctx, "Set up Tyboard", 20f))
        statusText = Ui.body(ctx, "")
        setup.addView(statusText, Ui.lp(top = 6, context = ctx))
        enableBtn = Ui.button(ctx, "1  Enable Tyboard") {
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        setup.addView(enableBtn, Ui.lp(top = 10, context = ctx))
        pickBtn = Ui.button(ctx, "2  Switch to Tyboard") {
            val imm = ctx.getSystemService(InputMethodManager::class.java)
            imm?.showInputMethodPicker()
        }
        setup.addView(pickBtn, Ui.lp(top = 6, context = ctx))
        val tryIt = Ui.input(ctx, "3  Tap here and try typing")
        setup.addView(tryIt, Ui.lp(top = 10, context = ctx))
        add(setup, 8)

        // Search
        val search = Ui.input(ctx, "Search settings (e.g. vibration, dark, clipboard)")
        add(search, 16)
        results = Ui.vertical(ctx)
        add(results, 4)
        Ui.onTextChanged(search) { q -> showResults(q) }

        // Recently used
        recents = Ui.vertical(ctx)
        add(recents, 8)

        // Sections
        add(Ui.title(ctx, "Settings"), 20)
        for (s in Screen.values()) {
            add(row("${s.icon}  ${s.title}", s.blurb) { (activity as MainActivity).navigate("screen:${s.name}", null) }, 8)
        }
        add(Ui.title(ctx, "More"), 20)
        for (e in extraEntries()) {
            add(row(e.title, e.summary) { (activity as MainActivity).navigate(e.dest, null) }, 8)
        }
        add(row("Reset all settings", "Restore every setting to its default (your dictionary and clips are kept)") {
            Ui.confirm(ctx, "Reset all settings?", "Themes, toolbar, sounds and all other options go back to their defaults.", "Reset") {
                settings.resetAll()
                toast("Settings reset")
                refreshRecents()
            }
        }, 8)
    }

    private fun row(title: String, summary: String, onClick: () -> Unit): View {
        val ctx = requireContext()
        val card = Ui.card(ctx)
        card.addView(Ui.title(ctx, title, 16f))
        card.addView(Ui.body(ctx, summary, 13f), Ui.lp(top = 2, context = ctx))
        card.isClickable = true
        card.isFocusable = true
        card.setOnClickListener { onClick() }
        return card
    }

    private fun showResults(q: String) {
        val ctx = requireContext()
        results.removeAllViews()
        if (q.isBlank()) return
        val lower = q.trim().lowercase()
        val found = ArrayList<Entry>()
        for (d in SettingsRegistry.search(q)) found.add(Entry(d.title, d.screen.title + " · " + d.summary, "screen:${d.screen.name}", d.key))
        for (e in extraEntries()) if ((e.title + " " + e.summary).lowercase().contains(lower)) found.add(e)
        if (found.isEmpty()) {
            results.addView(Ui.body(ctx, "No settings match \"$q\"."))
            return
        }
        for (e in found.take(12)) {
            results.addView(row(e.title, e.summary) {
                if (e.key != null) settings.pushRecent(K.RECENT_SETTINGS, e.key)
                (activity as MainActivity).navigate(e.dest, e.key)
            }, Ui.lp(top = 6, context = ctx))
        }
    }

    private fun refreshRecents() {
        val ctx = requireContext()
        recents.removeAllViews()
        val keys = settings.csv(K.RECENT_SETTINGS, "").mapNotNull { SettingsRegistry.byKey[it] }
        val feats = settings.csv(K.RECENT_FEATURES, "").mapNotNull { ToolbarItems.byId(it) }
        if (keys.isEmpty() && feats.isEmpty()) return
        recents.addView(Ui.title(ctx, "Recently used"))
        if (feats.isNotEmpty()) {
            recents.addView(
                Ui.body(ctx, "Features: " + feats.joinToString("  ·  ") { it.icon + " " + it.label }),
                Ui.lp(top = 4, context = ctx)
            )
        }
        for (d in keys.take(4)) {
            recents.addView(row(d.title, d.screen.title) {
                (activity as MainActivity).navigate("screen:${d.screen.name}", d.key)
            }, Ui.lp(top = 6, context = ctx))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshRecents()
    }

    private fun refreshStatus() {
        val ctx = requireContext()
        val imm = ctx.getSystemService(InputMethodManager::class.java)
        val enabled = imm?.enabledInputMethodList?.any { it.packageName == ctx.packageName } == true
        val current = android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val active = current.startsWith(ctx.packageName + "/")
        statusText.text = when {
            active -> "Tyboard is your active keyboard. You're all set."
            enabled -> "Tyboard is enabled. Switch to it to start typing."
            else -> "Tyboard isn't enabled yet. Turn it on in Android's keyboard settings, then switch to it."
        }
        enableBtn.alpha = if (enabled) 0.5f else 1f
        pickBtn.alpha = if (enabled) 1f else 0.5f
    }
}

// ---------------------------------------------------------------------------------------------
// Preference screens, driven by SettingsRegistry
// ---------------------------------------------------------------------------------------------

class PrefScreenFragment : BaseScreen() {
    private val screen: Screen
        get() = Screen.valueOf(requireArguments().getString(ARG_SCREEN) ?: Screen.TYPING.name)
    private val focusKey: String?
        get() = arguments?.getString(ARG_FOCUS)

    override val screenTitle: String get() = screen.title

    private val rows = HashMap<String, View>()
    private val deps = mapOf(
        K.SOUND_VOLUME to K.SOUND, K.HAPTIC_STRENGTH to K.HAPTIC,
        K.GIPHY_KEY to K.GIF_ENABLED,
        K.TR_PROVIDER to K.TR_ENABLED, K.TR_LIBRE_URL to K.TR_ENABLED, K.TR_LIBRE_KEY to K.TR_ENABLED,
        K.TR_SOURCE to K.TR_ENABLED, K.TR_TARGET to K.TR_ENABLED, K.TR_LIVE to K.TR_ENABLED,
        K.CLIP_MAX to K.CLIP_ENABLED, K.CLIP_SKIP_SENSITIVE to K.CLIP_ENABLED, K.CLIP_EXPIRE_HOURS to K.CLIP_ENABLED
    )

    override fun build() {
        val ctx = requireContext()
        val s = screen
        when (s) {
            Screen.TRANSLATION -> add(
                notice(
                    "Translation is the one feature that uses the internet. When you tap Translate (or turn on " +
                        "\"Translate while typing\"), only the text you are translating is sent to the service you choose " +
                        "(MyMemory, or your own LibreTranslate server). It is off until you enable it here. " +
                        "Never use it for passwords or private data. MyMemory's free tier has a daily character limit."
                ), 8
            )
            Screen.GIF -> add(
                notice(
                    "GIF search needs a free Giphy API key (developers.giphy.com). When enabled, your search words " +
                        "are sent to Giphy and images are downloaded from Giphy's servers. Giphy's free beta keys are rate-limited. " +
                        "Emoji and normal typing never use the internet."
                ), 8
            )
            Screen.VOICE -> add(
                notice(
                    "Voice input uses Android's built-in speech recognizer. Depending on your device and language it may " +
                        "send audio to Google's speech service. Turn on on-device recognition below to prefer offline packs " +
                        "(download them in Android settings). Tyboard itself never records or stores audio."
                ), 8
            )
            Screen.CLIPBOARD -> add(
                notice("Clips are stored encrypted on this device only. Passwords, card numbers and one-time codes are skipped when the option below is on."), 8
            )
            else -> {}
        }

        if (s == Screen.LANGUAGES) buildLanguages()

        for (d in SettingsRegistry.bySettingScreen[s].orEmpty()) {
            val v = buildRow(d)
            rows[d.key] = v
            add(v, 10)
        }
        refreshDeps()

        if (s == Screen.APPEARANCE) {
            add(Ui.button(ctx, "Themes, colours & background image") { (activity as MainActivity).navigate("themes", null) }, 16)
        }
        if (s == Screen.LAYOUT) {
            add(Ui.button(ctx, "Customize toolbar") { (activity as MainActivity).navigate("toolbar", null) }, 16)
        }
        if (s == Screen.TYPING) {
            add(Ui.button(ctx, "Personal dictionary", false) { (activity as MainActivity).navigate("dictionary", null) }, 16)
            add(Ui.button(ctx, "Text shortcuts", false) { (activity as MainActivity).navigate("shortcuts", null) }, 8)
        }
        if (s == Screen.PRIVACY) buildPrivacy()

        val fk = focusKey
        if (fk != null) {
            rows[fk]?.let { target ->
                target.background = Ui.rounded(Ui.primary(ctx) and 0x00FFFFFF or 0x33000000, 18f, ctx)
                scroll?.post { scroll?.smoothScrollTo(0, (target.top - ctx.dpi(16)).coerceAtLeast(0)) }
            }
        }
    }

    private fun notice(text: String): View {
        val ctx = requireContext()
        val c = Ui.card(ctx)
        c.addView(Ui.body(ctx, text, 13f))
        return c
    }

    private fun refreshDeps() {
        for ((child, parent) in deps) {
            val v = rows[child] ?: continue
            val on = settings.bool(parent)
            v.alpha = if (on) 1f else 0.45f
            setEnabledDeep(v, on)
        }
    }

    private fun setEnabledDeep(v: View, on: Boolean) {
        v.isEnabled = on
        if (v is ViewGroup) for (i in 0 until v.childCount) setEnabledDeep(v.getChildAt(i), on)
    }

    private fun buildRow(d: SettingDef): View {
        val ctx = requireContext()
        val card = Ui.card(ctx)
        when (d.type) {
            SType.SWITCH -> {
                val line = Ui.horizontal(ctx)
                val texts = Ui.vertical(ctx)
                texts.addView(Ui.title(ctx, d.title, 16f))
                texts.addView(Ui.body(ctx, d.summary, 13f), Ui.lp(top = 2, context = ctx))
                line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val sw = MaterialSwitch(ctx)
                sw.isChecked = settings.bool(d.key)
                sw.setOnCheckedChangeListener { _, checked ->
                    settings.putBool(d.key, checked)
                    settings.pushRecent(K.RECENT_SETTINGS, d.key)
                    refreshDeps()
                }
                line.addView(sw)
                card.addView(line)
                card.setOnClickListener { if (card.isEnabled) sw.toggle() }
            }
            SType.SLIDER -> {
                val head = Ui.horizontal(ctx)
                head.addView(Ui.title(ctx, d.title, 16f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val value = TextView(ctx)
                value.setTextColor(Ui.primary(ctx))
                head.addView(value)
                card.addView(head)
                card.addView(Ui.body(ctx, d.summary, 13f), Ui.lp(top = 2, context = ctx))
                val bar = SeekBar(ctx)
                bar.max = d.max - d.min
                val cur = settings.int(d.key).coerceIn(d.min, d.max)
                bar.progress = cur - d.min
                value.text = cur.toString()
                bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        value.text = (progress + d.min).toString()
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        settings.putInt(d.key, (seekBar?.progress ?: 0) + d.min)
                        settings.pushRecent(K.RECENT_SETTINGS, d.key)
                    }
                })
                card.addView(bar, Ui.lp(top = 4, context = ctx))
            }
            SType.LIST -> {
                card.addView(Ui.title(ctx, d.title, 16f))
                card.addView(Ui.body(ctx, d.summary, 13f), Ui.lp(top = 2, context = ctx))
                val valueView = TextView(ctx)
                valueView.setTextColor(Ui.primary(ctx))
                valueView.textSize = 14f
                fun label(): String = d.entries.firstOrNull { it.first == settings.str(d.key) }?.second ?: settings.str(d.key)
                valueView.text = label()
                card.addView(valueView, Ui.lp(top = 6, context = ctx))
                card.setOnClickListener {
                    if (!card.isEnabled) return@setOnClickListener
                    val cur = d.entries.indexOfFirst { it.first == settings.str(d.key) }
                    AlertDialog.Builder(ctx)
                        .setTitle(d.title)
                        .setSingleChoiceItems(d.entries.map { it.second }.toTypedArray(), cur) { dlg, which ->
                            settings.putStr(d.key, d.entries[which].first)
                            settings.pushRecent(K.RECENT_SETTINGS, d.key)
                            valueView.text = label()
                            dlg.dismiss()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            SType.TEXT, SType.SECRET -> {
                val secret = d.type == SType.SECRET
                card.addView(Ui.title(ctx, d.title, 16f))
                card.addView(Ui.body(ctx, d.summary, 13f), Ui.lp(top = 2, context = ctx))
                val valueView = TextView(ctx)
                valueView.setTextColor(Ui.primary(ctx))
                valueView.textSize = 14f
                fun shown(): String {
                    val v = settings.str(d.key)
                    return if (v.isEmpty()) "Not set" else if (secret) "••••••••" else v
                }
                valueView.text = shown()
                card.addView(valueView, Ui.lp(top = 6, context = ctx))
                card.setOnClickListener {
                    if (!card.isEnabled) return@setOnClickListener
                    val input = Ui.input(ctx, d.title)
                    input.setText(settings.str(d.key))
                    if (secret) input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    val box = LinearLayout(ctx)
                    box.setPadding(ctx.dpi(24), ctx.dpi(8), ctx.dpi(24), 0)
                    box.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    AlertDialog.Builder(ctx)
                        .setTitle(d.title)
                        .setView(box)
                        .setPositiveButton("Save") { _, _ ->
                            settings.putStr(d.key, input.text.toString().trim())
                            valueView.text = shown()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }
        card.isClickable = true
        return card
    }

    private fun buildLanguages() {
        val ctx = requireContext()
        add(Ui.body(ctx, "Turn on the layouts you want. Use the globe key on the keyboard (or long-press space) to switch between them. English is always available as a fallback."), 8)
        val enabled = settings.csv(K.ENABLED_LANGS, "en").toMutableSet()
        for (l in Layouts.all) {
            val card = Ui.card(ctx)
            val line = Ui.horizontal(ctx)
            line.addView(Ui.title(ctx, l.name, 16f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = MaterialSwitch(ctx)
            sw.isChecked = enabled.contains(l.id)
            sw.setOnCheckedChangeListener { b, checked ->
                if (checked) enabled.add(l.id) else enabled.remove(l.id)
                if (enabled.isEmpty()) {
                    enabled.add("en")
                    toast("At least one layout must stay on")
                    b.isChecked = l.id == "en"
                }
                val ordered = Layouts.all.map { it.id }.filter { enabled.contains(it) }
                settings.putStr(K.ENABLED_LANGS, ordered.joinToString(","))
            }
            line.addView(sw)
            card.addView(line)
            add(card, 8)
        }
    }

    private fun buildPrivacy() {
        val ctx = requireContext()
        add(
            notice(
                "Tyboard never records passwords or what you type in password, email-address-hidden or other secure fields: " +
                    "suggestions, learning and clipboard capture are switched off there. There are no analytics, no keystroke logs " +
                    "and no accounts. The only network features are Translation and GIF search, and only when you turn them on."
            ), 16
        )
        add(Ui.title(ctx, "Erase data"), 20)
        add(Ui.button(ctx, "Clear clipboard history", false) {
            Ui.confirm(ctx, "Clear clipboard history?", "Pinned clips are removed too.", "Clear") {
                ClipboardStore(ctx).clear(true)
                toast("Clipboard cleared")
            }
        }, 8)
        add(Ui.button(ctx, "Clear recent emoji", false) {
            EmojiStore(settings).clearRecents()
            toast("Recent emoji cleared")
        }, 6)
        add(Ui.button(ctx, "Clear personal dictionary", false) {
            Ui.confirm(ctx, "Clear personal dictionary?", "All learned and added words will be deleted.", "Clear") {
                UserDictionary(ctx).clear()
                com.tynote.tyboard.data.CorrectionStore(ctx).clear()
                toast("Dictionary cleared")
            }
        }, 6)
        add(Ui.button(ctx, "Clear text shortcuts", false) {
            Ui.confirm(ctx, "Clear text shortcuts?", "All shortcuts, including the defaults, will be deleted.", "Clear") {
                ShortcutStore(ctx).clear()
                toast("Shortcuts cleared")
            }
        }, 6)
        add(Ui.button(ctx, "Erase everything Tyboard stored") {
            Ui.confirm(ctx, "Erase all data?", "Clipboard, dictionary, shortcuts, recents and your background image will be deleted. Settings are kept.", "Erase") {
                ClipboardStore(ctx).clear(true)
                EmojiStore(settings).clearRecents()
                settings.remove("emoji_favorites")
                UserDictionary(ctx).clear()
                com.tynote.tyboard.data.CorrectionStore(ctx).clear()
                ShortcutStore(ctx).clear()
                BackgroundImage.delete(ctx)
                settings.putBool(K.BG_IMAGE, false)
                settings.remove(K.RECENT_SETTINGS)
                settings.remove(K.RECENT_FEATURES)
                toast("All data erased")
            }
        }, 12)
    }

    companion object {
        private const val ARG_SCREEN = "screen"
        private const val ARG_FOCUS = "focus"

        fun create(screen: Screen, focusKey: String?): PrefScreenFragment = PrefScreenFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_SCREEN, screen.name)
                if (focusKey != null) putString(ARG_FOCUS, focusKey)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Themes
// ---------------------------------------------------------------------------------------------

class ThemeFragment : BaseScreen() {
    override val screenTitle = "Themes & colours"
    private lateinit var preview: ThemePreviewView
    private lateinit var swatches: LinearLayout
    private lateinit var customBox: LinearLayout

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val ctx = requireContext()
            if (BackgroundImage.save(ctx, uri)) {
                settings.putBool(K.BG_IMAGE, true)
                settings.putInt(K.BG_VERSION, settings.int(K.BG_VERSION, 0) + 1)
                toast("Background set")
            } else {
                toast("Couldn't read that image")
            }
        }
    }

    override fun build() {
        val ctx = requireContext()
        preview = ThemePreviewView(ctx)
        add(preview, 8)

        add(Ui.title(ctx, "Theme"), 16)
        swatches = Ui.vertical(ctx)
        add(swatches, 8)
        buildSwatches()

        add(Ui.button(ctx, "Browse the theme & layout store") { (activity as MainActivity).navigate("store", null) }, 12)
        add(Ui.title(ctx, "Light / dark"), 20)
        val modes = listOf("system" to "Follow system", "light" to "Light", "dark" to "Dark")
        val modeRow = Ui.horizontal(ctx)
        for ((id, label) in modes) {
            val b = Ui.button(ctx, label, settings.str(K.MODE) == id) {
                settings.putStr(K.MODE, id)
                rebuildAll()
            }
            modeRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        add(modeRow, 8)

        add(Ui.title(ctx, "Custom colours"), 20)
        val sw = MaterialSwitch(ctx)
        sw.text = "Use my own colours"
        sw.isChecked = settings.bool(K.USE_CUSTOM, false)
        sw.setOnCheckedChangeListener { _, c ->
            settings.putBool(K.USE_CUSTOM, c)
            refreshPreview()
            customBox.alpha = if (c) 1f else 0.5f
        }
        add(sw, 8)
        customBox = Ui.vertical(ctx)
        val defs = listOf(
            Triple("Background", K.CUSTOM_BG, 0xFF1F2030.toInt()),
            Triple("Keys", K.CUSTOM_KEY, 0xFF2D2F45.toInt()),
            Triple("Text", K.CUSTOM_TEXT, 0xFFFFFFFF.toInt()),
            Triple("Accent", K.CUSTOM_ACCENT, 0xFF5B5BF5.toInt())
        )
        for ((label, key, def) in defs) {
            val b = Ui.button(ctx, "$label colour…", false) {
                Ui.pickColor(ctx, label, settings.int(key, def)) { c ->
                    settings.putInt(key, c)
                    settings.putBool(K.USE_CUSTOM, true)
                    sw.isChecked = true
                    refreshPreview()
                }
            }
            customBox.addView(b, Ui.lp(top = 6, context = ctx))
        }
        customBox.alpha = if (sw.isChecked) 1f else 0.5f
        add(customBox, 4)

        add(Ui.title(ctx, "Background image"), 20)
        add(Ui.body(ctx, "Pick a photo from your device. It is copied into Tyboard's private storage and never uploaded. Lower \"Key opacity\" in Appearance to let it show through."), 4)
        add(Ui.button(ctx, "Choose image…") { pickImage.launch("image/*") }, 8)
        add(Ui.button(ctx, "Remove image", false) {
            BackgroundImage.delete(ctx)
            settings.putBool(K.BG_IMAGE, false)
            settings.putInt(K.BG_VERSION, settings.int(K.BG_VERSION, 0) + 1)
            toast("Background removed")
        }, 6)
        refreshPreview()
    }

    private fun rebuildAll() {
        buildSwatches()
        refreshPreview()
        // Refresh mode button fills by recreating the fragment content.
        content.removeAllViews()
        build()
    }

    private fun buildSwatches() {
        val ctx = requireContext()
        swatches.removeAllViews()
        val current = settings.str(K.THEME, "indigo")
        val perRow = 5
        Themes.presets.chunked(perRow).forEach { chunk ->
            val line = Ui.horizontal(ctx)
            for (p in chunk) {
                val cell = Ui.vertical(ctx)
                cell.gravity = Gravity.CENTER
                val dot = View(ctx)
                val sel = p.id == current
                val d = Ui.rounded(p.accent, 24f, ctx)
                if (sel) d.setStroke(ctx.dpi(3), Ui.onSurface(ctx))
                dot.background = d
                cell.addView(dot, LinearLayout.LayoutParams(ctx.dpi(44), ctx.dpi(44)))
                val name = TextView(ctx)
                name.text = p.name
                name.textSize = 11f
                name.gravity = Gravity.CENTER
                name.setTextColor(Ui.onSurfaceVariant(ctx))
                cell.addView(name)
                cell.setPadding(0, ctx.dpi(6), 0, ctx.dpi(6))
                cell.setOnClickListener {
                    settings.putStr(K.THEME, p.id)
                    settings.putBool(K.USE_CUSTOM, false)
                    buildSwatches()
                    refreshPreview()
                }
                line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            swatches.addView(line)
        }
    }

    private fun refreshPreview() {
        val ctx = requireContext()
        preview.corner = settings.int(K.KEY_CORNER).toFloat()
        preview.style = settings.str(K.KEY_STYLE)
        preview.border = settings.bool(K.KEY_BORDER)
        preview.opacity = settings.int(K.KEY_OPACITY)
        preview.font = Themes.typeface(settings.str(K.FONT))
        preview.theme = Themes.resolve(ctx, settings)
        preview.invalidate()
    }
}

// ---------------------------------------------------------------------------------------------
// Personal dictionary
// ---------------------------------------------------------------------------------------------

class DictionaryFragment : BaseScreen() {
    override val screenTitle = "Personal dictionary"
    private lateinit var dict: UserDictionary
    private lateinit var list: LinearLayout
    private var filter = ""

    override fun build() {
        val ctx = requireContext()
        dict = UserDictionary(ctx)
        add(Ui.body(ctx, "Words here are never auto-corrected and appear in suggestions. They're stored encrypted on this device only."), 8)
        val input = Ui.input(ctx, "Add a word or name")
        add(input, 12)
        add(Ui.button(ctx, "Add word") {
            val w = input.text.toString().trim()
            if (w.isEmpty() || w.contains(" ")) {
                toast("Enter a single word")
            } else {
                dict.add(w)
                input.setText("")
                refresh()
            }
        }, 6)
        val search = Ui.input(ctx, "Filter words")
        add(search, 16)
        Ui.onTextChanged(search) {
            filter = it.trim().lowercase()
            refresh()
        }
        list = Ui.vertical(ctx)
        add(list, 8)
        add(Ui.button(ctx, "Clear all words", false) {
            Ui.confirm(ctx, "Clear dictionary?", "All words will be deleted.", "Clear") {
                dict.clear()
                refresh()
            }
        }, 16)
        refresh()
    }

    private fun refresh() {
        val ctx = requireContext()
        list.removeAllViews()
        val words = dict.all().filter { filter.isEmpty() || it.first.lowercase().contains(filter) }
        if (words.isEmpty()) {
            list.addView(Ui.body(ctx, if (filter.isEmpty()) "No words yet. Words you type repeatedly are added automatically." else "No matches."))
            return
        }
        for ((w, _) in words.take(300)) {
            val line = Ui.horizontal(ctx)
            line.setPadding(0, ctx.dpi(2), 0, ctx.dpi(2))
            val t = TextView(ctx)
            t.text = w
            t.textSize = 16f
            t.setTextColor(Ui.onSurface(ctx))
            line.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(Ui.button(ctx, "Remove", false) {
                dict.remove(w)
                refresh()
            })
            list.addView(line)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text shortcuts
// ---------------------------------------------------------------------------------------------

class ShortcutsFragment : BaseScreen() {
    override val screenTitle = "Text shortcuts"
    private lateinit var store: ShortcutStore
    private lateinit var list: LinearLayout

    override fun build() {
        val ctx = requireContext()
        store = ShortcutStore(ctx)
        add(Ui.body(ctx, "Type a shortcut followed by space and it expands into the full phrase. Example: omw → On my way!"), 8)
        val trig = Ui.input(ctx, "Shortcut (no spaces)")
        val exp = Ui.input(ctx, "Expands to", multiline = true)
        add(trig, 12)
        add(exp, 6)
        add(Ui.button(ctx, "Save shortcut") {
            val t = trig.text.toString().trim()
            val e = exp.text.toString()
            if (t.isEmpty() || t.contains(" ") || e.isBlank()) {
                toast("Enter a shortcut without spaces and its expansion")
            } else {
                store.put(t, e)
                trig.setText("")
                exp.setText("")
                refresh()
            }
        }, 8)
        list = Ui.vertical(ctx)
        add(list, 16)
        refresh()
    }

    private fun refresh() {
        val ctx = requireContext()
        list.removeAllViews()
        val items = store.all().sortedBy { it.first.lowercase() }
        if (items.isEmpty()) {
            list.addView(Ui.body(ctx, "No shortcuts yet."))
            return
        }
        for ((t, e) in items) {
            val card = Ui.card(ctx)
            val line = Ui.horizontal(ctx)
            val texts = Ui.vertical(ctx)
            texts.addView(Ui.title(ctx, t, 16f))
            texts.addView(Ui.body(ctx, e, 13f))
            line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(Ui.button(ctx, "Delete", false) {
                store.remove(t)
                refresh()
            })
            card.addView(line)
            list.addView(card, Ui.lp(top = 8, context = ctx))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Toolbar customisation
// ---------------------------------------------------------------------------------------------

class ToolbarFragment : BaseScreen() {
    override val screenTitle = "Customize toolbar"
    private lateinit var list: LinearLayout
    private val order = ArrayList<String>()
    private val enabled = HashSet<String>()

    override fun build() {
        val ctx = requireContext()
        add(Ui.body(ctx, "Tick up to five tools for the top bar of the keyboard (the row above the keys; the grid button at its left opens every tool) and use the arrows to reorder them. You can also edit it from the keyboard with the pencil button in the feature panel."), 8)
        load()
        list = Ui.vertical(ctx)
        add(list, 12)
        add(Ui.button(ctx, "Reset to default", false) {
            settings.putStr(K.TOOLBAR, Settings.DEFAULT_TOOLBAR)
            load()
            refresh()
        }, 16)
        refresh()
    }

    private fun load() {
        order.clear()
        enabled.clear()
        val cur = settings.csv(K.TOOLBAR, Settings.DEFAULT_TOOLBAR).filter { ToolbarItems.byId(it) != null }
        order.addAll(cur)
        enabled.addAll(cur)
        for (it in ToolbarItems.all) if (!order.contains(it.id)) order.add(it.id)
    }

    private fun save() {
        settings.putStr(K.TOOLBAR, order.filter { enabled.contains(it) }.joinToString(","))
    }

    private fun refresh() {
        val ctx = requireContext()
        list.removeAllViews()
        order.forEachIndexed { idx, id ->
            val item = ToolbarItems.byId(id) ?: return@forEachIndexed
            val card = Ui.card(ctx)
            val line = Ui.horizontal(ctx)
            val cb = CheckBox(ctx)
            cb.isChecked = enabled.contains(id)
            cb.setOnCheckedChangeListener { _, c ->
                if (c) enabled.add(id) else enabled.remove(id)
                save()
            }
            line.addView(cb)
            val label = TextView(ctx)
            label.text = item.icon + "  " + item.label
            label.textSize = 16f
            label.setTextColor(Ui.onSurface(ctx))
            line.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val up = Ui.button(ctx, "↑", false) {
                if (idx > 0) {
                    order.removeAt(idx)
                    order.add(idx - 1, id)
                    save()
                    refresh()
                }
            }
            val down = Ui.button(ctx, "↓", false) {
                if (idx < order.size - 1) {
                    order.removeAt(idx)
                    order.add(idx + 1, id)
                    save()
                    refresh()
                }
            }
            up.minWidth = ctx.dpi(48)
            down.minWidth = ctx.dpi(48)
            line.addView(up, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            line.addView(down, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(line)
            list.addView(card, Ui.lp(top = 6, context = ctx))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// About
// ---------------------------------------------------------------------------------------------

class AboutFragment : BaseScreen() {
    override val screenTitle = "About & privacy"

    override fun build() {
        val ctx = requireContext()
        val version = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        add(Ui.title(ctx, "Tyboard $version", 22f), 8)
        add(Ui.body(ctx, "A private, customizable keyboard by Tynote."), 4)

        section(
            "What stays on your device",
            "Normal typing, auto-correct, suggestions, swipe typing, emoji, clipboard history, your dictionary and shortcuts all work offline. " +
                "Dictionary, shortcuts and clipboard are encrypted with a key held in Android's keystore. " +
                "Tyboard does not log keystrokes, has no analytics or ads, and switches learning, suggestions and clipboard capture off in password and other secure fields."
        )
        section(
            "Permissions",
            "• Microphone — only when you tap the mic for voice typing; Android asks first.\n" +
                "• Internet — only for Translation and GIF search, both off until you enable them.\n" +
                "• Vibrate — for key haptics."
        )
        section(
            "Online services (opt-in)",
            "• Translation: the text you translate is sent to MyMemory (free, rate-limited) or to a LibreTranslate server you configure.\n" +
                "• GIFs: search words go to Giphy, which needs your own free API key.\n" +
                "• Voice: Android's speech service may process audio on Google's servers unless an offline language pack is used."
        )
        section(
            "Known limits",
            "Android keyboards can't float freely above other apps, so floating mode is a narrower, draggable keyboard. " +
                "Prediction and swipe typing use a compact built-in word list, so they're less accurate than large cloud-trained keyboards."
        )
        add(Ui.button(ctx, "Open Android keyboard settings", false) {
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        }, 16)
    }

    private fun section(title: String, body: String) {
        val ctx = requireContext()
        val c = Ui.card(ctx)
        c.addView(Ui.title(ctx, title, 16f))
        c.addView(Ui.body(ctx, body, 13f), Ui.lp(top = 4, context = ctx))
        add(c, 12)
    }
}
