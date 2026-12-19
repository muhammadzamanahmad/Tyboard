package com.tynote.tyboard.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PointF
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.tynote.tyboard.MainActivity
import com.tynote.tyboard.data.ClipboardStore
import com.tynote.tyboard.data.EmojiStore
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.data.ShortcutStore
import com.tynote.tyboard.data.UserDictionary
import com.tynote.tyboard.dp
import com.tynote.tyboard.dpi
import com.tynote.tyboard.engine.Pt
import com.tynote.tyboard.engine.SuggestionEngine
import com.tynote.tyboard.engine.SwipeDecoder
import com.tynote.tyboard.engine.WordDictionary
import com.tynote.tyboard.net.Http
import com.tynote.tyboard.net.Translator
import com.tynote.tyboard.voice.PermissionActivity
import com.tynote.tyboard.voice.VoiceInput

/**
 * The Tyboard input method. It owns the typing state (composing word, shift, page) and wires the
 * key view, suggestion bar and feature panels to the editor through the [InputConnection].
 */
class TyboardService : InputMethodService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val main = Handler(Looper.getMainLooper())

    private lateinit var settings: Settings
    private lateinit var userDict: UserDictionary
    private lateinit var corrections: com.tynote.tyboard.data.CorrectionStore
    private lateinit var shortcuts: ShortcutStore
    private lateinit var clipStore: ClipboardStore
    private lateinit var emojiStore: EmojiStore
    private lateinit var keyClick: KeyClick
    private lateinit var haptics: Haptics

    // views
    private var root: LinearLayout? = null
    private lateinit var floatHandle: TextView
    private lateinit var body: LinearLayout
    private lateinit var sideLeft: LinearLayout
    private lateinit var sideRight: LinearLayout
    private lateinit var area: LinearLayout
    private lateinit var navSpacer: View
    private lateinit var topBar: TopBar
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboard: KeyboardView
    private val panels = HashMap<String, Panel>()
    private var activePanel: String? = null
    private var navInset = 0

    private var kbTheme: KeyboardTheme = Themes.build(Themes.presets[0], false)
    private var layoutDef: LayoutDef = Layouts.english
    private var page = Page.LETTERS

    // typing state
    private var editor: EditorInfo? = null
    private val composing = StringBuilder()
    private var prevWord: String? = null
    private var prevWord2: String? = null
    private var lastSpaceTime = 0L
    private var lastOwnEdit = 0L
    private var swipePending = false
    private var privateField = false
    private var composingEnabled = true
    private var suggestionsAllowed = true

    // engines
    private val engines = HashMap<String, SuggestionEngine>()
    private val decoders = HashMap<String, SwipeDecoder>()
    private val loading = HashSet<String>()

    // capture (search / edit) state
    private enum class CaptureKind { EMOJI, GIF, TEXT }

    private class Capture(val kind: CaptureKind, val label: String, val buffer: StringBuilder, val onDone: (String) -> Unit)

    private var capture: Capture? = null
    private val emojiCategories by lazy { EmojiData.categories() }

    // voice
    private var voice: VoiceInput? = null
    private var voiceCaps = false

    // live translation
    private var liveTranslation: String? = null
    private var liveSource = ""
    private var liveRequest = 0
    private val liveRunnable = Runnable { requestLiveTranslation() }

    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var currentBackground: android.graphics.Bitmap? = null

    // ---- lifecycle -----------------------------------------------------------------------------
    override fun onCreate() {
        super.onCreate()
        settings = Settings.get(this)
        userDict = UserDictionary(this)
        corrections = com.tynote.tyboard.data.CorrectionStore(this)
        shortcuts = ShortcutStore(this)
        clipStore = ClipboardStore(this)
        emojiStore = EmojiStore(settings)
        keyClick = KeyClick(this)
        haptics = Haptics(this)
        layoutDef = Layouts.byId(settings.str(K.CURRENT_LANG, "en"))
        settings.register(this)
        registerClipboard()
        loadEngine(layoutDef)
    }

    override fun onDestroy() {
        settings.unregister(this)
        clipListener?.let { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(it) }
        voice?.destroy()
        keyClick.release()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (root != null) {
            applyTheme()
            applyLayoutMode()
            rebuildKeys()
        }
    }

    override fun onCreateInputView(): View {
        buildViews()
        applyTheme()
        applyKeyboardConfig()
        applyLayoutMode()
        refreshToolbar()
        rebuildKeys()
        return root!!
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editor = info
        analyseEditor(info)
        if (!restarting) {
            composing.setLength(0)
            prevWord = null
            prevWord2 = null
            swipePending = false
            userDict.reload()
            shortcuts.reload()
            clipStore.reload()
            syncUserWords()
            showKeyboard()
        }
        // Numeric fields start on the symbols page.
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        page = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) {
            Page.NUMPAD
        } else if (cls == InputType.TYPE_CLASS_DATETIME) {
            Page.SYMBOLS
        } else {
            Page.LETTERS
        }
        rebuildKeys()
        keyboard.shiftState = ShiftState.OFF
        updateShift()
        refreshSuggestions()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        currentInputConnection?.finishComposingText()
        composing.setLength(0)
        swipePending = false
        capture = null
        main.removeCallbacks(liveRunnable)
        liveTranslation = null
        if (engines.isNotEmpty() && settings.incognito) engines.values.forEach { it.forgetSession() }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        voice?.stop()
        if (root != null) showKeyboard()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (lastFix != null && SystemClock.uptimeMillis() - lastOwnEdit > 300) lastFix = null
        if (composing.isNotEmpty() && SystemClock.uptimeMillis() - lastOwnEdit > 300) {
            if (newSelStart != candidatesEnd || newSelEnd != candidatesEnd) {
                composing.setLength(0)
                swipePending = false
                currentInputConnection?.finishComposingText()
                refreshSuggestions()
            }
        }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        if (root == null || key == null) return
        main.post {
            when (key) {
                K.THEME, K.MODE, K.KEY_STYLE, K.KEY_CORNER, K.KEY_BORDER, K.KEY_OPACITY, K.FONT, K.TEXT_SCALE,
                K.USE_CUSTOM, K.CUSTOM_BG, K.CUSTOM_KEY, K.CUSTOM_TEXT, K.CUSTOM_ACCENT, K.BG_IMAGE, K.BG_DIM, K.BG_VERSION -> {
                    applyTheme()
                    applyKeyboardConfig()
                }
                K.LAYOUT_MODE, K.HEIGHT, K.FLOAT_SCALE, K.ONE_HAND_SCALE -> {
                    applyKeyboardConfig()
                    applyLayoutMode()
                }
                K.NUMBER_ROW, K.ENABLED_LANGS -> rebuildKeys()
                K.CURRENT_LANG -> {
                    layoutDef = Layouts.byId(settings.str(K.CURRENT_LANG, "en"))
                    loadEngine(layoutDef)
                    rebuildKeys()
                }
                K.TOOLBAR -> refreshToolbar()
                K.INCOGNITO -> refreshSuggestions()
                K.FLOAT_OFFSET, K.RECENT_FEATURES, K.RECENT_SETTINGS -> Unit
                else -> applyKeyboardConfig()
            }
        }
    }

    // ---- view construction -----------------------------------------------------------------------
    private fun buildViews() {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.clipChildren = false
        r.clipToPadding = false

        floatHandle = TextView(this)
        floatHandle.text = "━━━━"
        floatHandle.gravity = Gravity.CENTER
        floatHandle.textSize = 12f
        floatHandle.visibility = View.GONE
        setupDrag(floatHandle)

        body = LinearLayout(this)
        body.orientation = LinearLayout.HORIZONTAL
        body.clipChildren = false
        body.clipToPadding = false

        sideLeft = buildSide(true)
        sideRight = buildSide(false)

        area = LinearLayout(this)
        area.orientation = LinearLayout.VERTICAL
        area.clipChildren = false
        area.clipToPadding = false

        topBar = TopBar(this)
        topBar.onExpand = {
            if (activePanel == "features" || activePanel == "toolbaredit") showKeyboard() else openPanel("features")
        }
        keyboard = KeyboardView(this)
        keyboard.listener = keyListener
        panelHost = FrameLayout(this)
        panelHost.clipChildren = false
        panelHost.clipToPadding = false
        panelHost.addView(keyboard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        area.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(46)))
        area.addView(panelHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(sideLeft, LinearLayout.LayoutParams(dpi(40), ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(area, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(sideRight, LinearLayout.LayoutParams(dpi(40), ViewGroup.LayoutParams.MATCH_PARENT))

        navSpacer = View(this)

        r.addView(floatHandle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(18)))
        r.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(navSpacer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))

        if (Build.VERSION.SDK_INT >= 35) {
            ViewCompat.setOnApplyWindowInsetsListener(r) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                if (bars.bottom != navInset) {
                    navInset = bars.bottom
                    navSpacer.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, navInset)
                }
                insets
            }
        }
        root = r
    }

    private fun buildSide(isLeft: Boolean): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.visibility = View.GONE
        // "move to the other side" and "back to full width"
        val move = TextView(this)
        move.text = if (isLeft) "⇤" else "⇥"
        move.textSize = 20f
        move.gravity = Gravity.CENTER
        move.setOnClickListener {
            settings.putStr(K.LAYOUT_MODE, if (isLeft) "one_left" else "one_right")
        }
        val full = TextView(this)
        full.text = "⤢"
        full.textSize = 20f
        full.gravity = Gravity.CENTER
        full.setOnClickListener { settings.putStr(K.LAYOUT_MODE, "normal") }
        col.addView(move, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(full, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    private fun setupDrag(handle: View) {
        var lastX = 0f
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> lastX = e.rawX
                MotionEvent.ACTION_MOVE -> {
                    val sw = resources.displayMetrics.widthPixels
                    val areaW = area.width
                    val room = ((sw - areaW) / 2f).coerceAtLeast(1f)
                    val dx = e.rawX - lastX
                    lastX = e.rawX
                    val next = (area.translationX + dx).coerceIn(-room, room)
                    area.translationX = next
                }
                MotionEvent.ACTION_UP -> {
                    val sw = resources.displayMetrics.widthPixels
                    val room = ((sw - area.width) / 2f).coerceAtLeast(1f)
                    settings.putInt(K.FLOAT_OFFSET, (area.translationX / room * 100f).toInt())
                }
            }
            true
        }
    }

    // ---- theme / configuration -------------------------------------------------------------------
    private fun applyTheme() {
        if (root == null) return
        kbTheme = Themes.resolve(this, settings)
        keyboard.theme = kbTheme
        topBar.theme = kbTheme
        area.setBackgroundColor(kbTheme.background)
        navSpacer.setBackgroundColor(kbTheme.background)
        sideLeft.setBackgroundColor(kbTheme.strip)
        sideRight.setBackgroundColor(kbTheme.strip)
        for (i in 0 until sideLeft.childCount) (sideLeft.getChildAt(i) as? TextView)?.setTextColor(kbTheme.text)
        for (i in 0 until sideRight.childCount) (sideRight.getChildAt(i) as? TextView)?.setTextColor(kbTheme.text)
        floatHandle.setTextColor(kbTheme.hint)
        floatHandle.setBackgroundColor(kbTheme.strip)
        try {
            if (Build.VERSION.SDK_INT < 35) window?.window?.navigationBarColor = kbTheme.background
        } catch (e: Exception) {
            // cosmetic only
        }
        // Panels are rebuilt lazily with the new colours.
        if (activePanel != null) {
            val id = activePanel!!
            clearPanels()
            showPanel(id)
        } else {
            clearPanels()
        }
        if (settings.bool(K.BG_IMAGE, false)) {
            Thread {
                val bmp = BackgroundImage.load(this)
                main.post {
                    currentBackground = bmp
                    if (root != null) keyboard.bgBitmap = bmp
                }
            }.start()
        } else {
            keyboard.bgBitmap = null
        }
        refreshToolbar()
    }

    private fun applyKeyboardConfig() {
        if (root == null) return
        keyboard.heightScale = settings.int(K.HEIGHT) / 100f
        keyboard.textScale = settings.int(K.TEXT_SCALE) / 100f
        keyboard.cornerDp = settings.int(K.KEY_CORNER).toFloat()
        keyboard.keyStyle = settings.str(K.KEY_STYLE)
        keyboard.keyBorder = settings.bool(K.KEY_BORDER)
        keyboard.keyOpacity = settings.int(K.KEY_OPACITY)
        keyboard.typeface = Themes.typeface(settings.str(K.FONT))
        keyboard.showPreview = settings.bool(K.KEY_PREVIEW)
        keyboard.longPressDelay = settings.int(K.LONG_PRESS_DELAY).toLong()
        keyboard.swipeEnabled = settings.bool(K.SWIPE)
        keyboard.bgDim = settings.int(K.BG_DIM)
        if (settings.bool(K.SOUND)) keyClick.ensure()
        if (activePanel != null) {
            panelHost.layoutParams = panelHost.layoutParams
        }
    }

    private fun applyLayoutMode() {
        if (root == null) return
        val sw = resources.displayMetrics.widthPixels
        val mode = settings.str(K.LAYOUT_MODE)
        val sideW = dpi(40)
        val areaLp = area.layoutParams as LinearLayout.LayoutParams
        when (mode) {
            "one_left", "one_right" -> {
                val total = (sw * settings.int(K.ONE_HAND_SCALE) / 100f).toInt()
                areaLp.width = total - sideW
                areaLp.weight = 0f
                if (mode == "one_left") {
                    sideLeft.visibility = View.GONE
                    sideRight.visibility = View.VISIBLE
                    body.gravity = Gravity.START
                } else {
                    sideLeft.visibility = View.VISIBLE
                    sideRight.visibility = View.GONE
                    body.gravity = Gravity.END
                }
                floatHandle.visibility = View.GONE
                area.translationX = 0f
            }
            "floating" -> {
                val w = (sw * settings.int(K.FLOAT_SCALE) / 100f).toInt()
                areaLp.width = w
                areaLp.weight = 0f
                sideLeft.visibility = View.GONE
                sideRight.visibility = View.GONE
                body.gravity = Gravity.CENTER_HORIZONTAL
                floatHandle.visibility = View.VISIBLE
                val room = ((sw - w) / 2f).coerceAtLeast(0f)
                area.translationX = settings.int(K.FLOAT_OFFSET, 0) / 100f * room
            }
            else -> {
                areaLp.width = 0
                areaLp.weight = 1f
                sideLeft.visibility = View.GONE
                sideRight.visibility = View.GONE
                body.gravity = Gravity.START
                floatHandle.visibility = View.GONE
                area.translationX = 0f
            }
        }
        area.layoutParams = areaLp
        body.requestLayout()
        if (activePanel != null) {
            val p = panels[activePanel!!]
            p?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight())
        }
    }

    private fun refreshToolbar() {
        if (root == null) return
        val ids = settings.csv(K.TOOLBAR, Settings.DEFAULT_TOOLBAR)
        val items = ids.mapNotNull { ToolbarItems.byId(it) }
        topBar.setToolbar(items) { onToolbarItem(it) }
    }

    private fun enabledLayouts(): List<LayoutDef> {
        val ids = settings.csv(K.ENABLED_LANGS, "en")
        val list = ids.mapNotNull { id -> Layouts.all.firstOrNull { it.id == id } }
        return if (list.isEmpty()) listOf(Layouts.english) else list
    }

    private fun enterLabel(): String? {
        val info = editor ?: return null
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        if (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return null
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEARCH -> "⌕"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
            else -> null
        }
    }

    private fun rebuildKeys() {
        if (root == null) return
        val enabled = enabledLayouts()
        if (enabled.none { it.id == layoutDef.id }) {
            layoutDef = enabled[0]
            loadEngine(layoutDef)
        }
        val rows = Layouts.rows(layoutDef, page, settings.bool(K.NUMBER_ROW), enterLabel(), enabled.size > 1)
        keyboard.spaceLabel = layoutDef.name
        keyboard.setRows(rows, page)
    }

    private fun panelHeight(): Int = keyboard.heightForRows(5)

    // ---- editor analysis -------------------------------------------------------------------------
    private fun analyseEditor(info: EditorInfo) {
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val isPassword = (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val noLearning = info.imeOptions and EditorInfoCompat.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        privateField = isPassword || noLearning
        val noSuggestions = info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        val skipVariation = variation == InputType.TYPE_TEXT_VARIATION_URI ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_FILTER
        composingEnabled = cls == InputType.TYPE_CLASS_TEXT && !isPassword && !noSuggestions && !skipVariation
        suggestionsAllowed = composingEnabled
    }

    // ---- engines ---------------------------------------------------------------------------------
    private fun loadEngine(def: LayoutDef) {
        synchronized(engines) {
            if (def.dictId.isEmpty() || engines.containsKey(def.dictId) || !loading.add(def.dictId)) return
        }
        Thread {
            try {
                val dict = WordDictionary.parse(assets.open("dict_${def.dictId}.txt").bufferedReader().use { it.readText() })
                val bigrams = try {
                    SuggestionEngine.parseBigrams(assets.open("bigrams_${def.dictId}.txt").bufferedReader().use { it.readText() })
                } catch (e: Exception) {
                    emptyMap()
                }
                val eng = SuggestionEngine(dict, bigrams)
                eng.userWords = userDict.confirmedWords().toMap()
                eng.preferred = corrections.preferred()
                eng.kept = keptWords
                synchronized(engines) {
                    engines[def.dictId] = eng
                    decoders[def.dictId] = SwipeDecoder(dict)
                    loading.remove(def.dictId)
                }
                main.post { refreshSuggestions() }
            } catch (e: Exception) {
                synchronized(engines) { loading.remove(def.dictId) }
            }
        }.start()
    }

    private fun engine(): SuggestionEngine? = synchronized(engines) { engines[layoutDef.dictId] }

    private fun syncUserWords() {
        val map = userDict.confirmedWords().toMap()
        val pref = corrections.preferred()
        synchronized(engines) {
            engines.values.forEach {
                it.userWords = map
                it.preferred = pref
                it.kept = keptWords
            }
        }
    }

    // ---- undo of automatic corrections ----------------------------------------------------------------
    /** The most recent automatic correction, kept until the next keystroke so it can be undone. */
    private class Fix(val typed: String, val fixed: String)

    private var lastFix: Fix? = null

    /** Words the user restored this session: never corrected again until the keyboard restarts. */
    private var keptWords: Set<String> = emptySet()

    /** The user typed on after a correction: they accepted it, so remember that preference. */
    private fun acceptFix() {
        val f = lastFix ?: return
        lastFix = null
        if (settings.bool(K.LEARN_WORDS) && !settings.incognito && !privateField) {
            corrections.record(f.typed, f.fixed)
            syncUserWords()
        }
    }

    /** Puts the original word back (used by backspace right after a correction and by the restore suggestion). */
    private fun revertFix(persist: Boolean, recompose: Boolean): Boolean {
        val f = lastFix ?: return false
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(f.fixed.length + 1, 0)?.toString() ?: return false
        val sep = if (before.length == f.fixed.length + 1) before.last() else return false
        if (before.dropLast(1) != f.fixed || !(sep == ' ' || !sep.isLetterOrDigit())) {
            lastFix = null
            return false
        }
        ic.deleteSurroundingText(f.fixed.length + 1, 0)
        keptWords = keptWords + f.typed.lowercase()
        if (persist && !settings.incognito && !privateField) {
            userDict.add(f.typed)
        }
        lastFix = null
        syncUserWords()
        markEdit()
        if (recompose && composingEnabled) {
            composing.setLength(0)
            composing.append(f.typed)
            ic.setComposingText(composing, 1)
            prevWord = prevWord2
            prevWord2 = null
        } else {
            ic.commitText(f.typed + sep, 1)
            prevWord = f.typed
        }
        updateShift()
        refreshSuggestions()
        return true
    }

    // ---- key listener ------------------------------------------------------------------------------
    private val keyListener = object : KeyboardView.Listener {
        override fun onKeyDown(key: Key) {
            if (settings.bool(K.HAPTIC)) haptics.tap(settings.int(K.HAPTIC_STRENGTH))
            if (settings.bool(K.SOUND)) {
                keyClick.ensure()
                val v = settings.int(K.SOUND_VOLUME) / 100f
                val rate = when (key.code) {
                    Codes.SPACE, Codes.ENTER -> 0.8f
                    Codes.DELETE -> 0.9f
                    else -> 1f
                }
                keyClick.play(v, rate)
            }
        }

        override fun onText(text: String, fromPopup: Boolean) = handleText(text)

        override fun onCode(code: Int) {
            when (code) {
                Codes.DELETE -> handleDelete()
                Codes.SPACE -> handleSpace()
                Codes.ENTER -> handleEnter()
                Codes.SYMBOLS -> switchPage(Page.SYMBOLS)
                Codes.SYMBOLS2 -> switchPage(Page.SYMBOLS2)
                Codes.NUMPAD -> switchPage(Page.NUMPAD)
                Codes.LETTERS -> switchPage(Page.LETTERS)
                Codes.LANGUAGE -> nextLanguage()
                Codes.EMOJI -> openPanel("emoji")
            }
        }

        override fun onLongPressCode(code: Int): Boolean {
            return when (code) {
                Codes.EMOJI -> {
                    openPanel("clipboard")
                    true
                }
                Codes.LANGUAGE -> {
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showInputMethodPicker()
                    true
                }
                Codes.SPACE -> {
                    nextLanguage()
                    true
                }
                else -> false
            }
        }

        override fun onCursorMove(steps: Int) {
            finishComposing(false)
            val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
            lastOwnEdit = SystemClock.uptimeMillis()
            prevWord = null
            refreshSuggestions()
        }

        override fun onSwipe(path: List<PointF>) = handleSwipe(path)
    }

    private fun switchPage(p: Page) {
        page = p
        rebuildKeys()
    }

    private fun nextLanguage() {
        val enabled = enabledLayouts()
        if (enabled.size < 2) {
            toast("Add more languages in Tyboard settings → Languages")
            return
        }
        finishComposing(false)
        val i = enabled.indexOfFirst { it.id == layoutDef.id }
        layoutDef = enabled[(i + 1) % enabled.size]
        settings.putStr(K.CURRENT_LANG, layoutDef.id)
        loadEngine(layoutDef)
        rebuildKeys()
        refreshSuggestions()
    }

    // ---- text handling -----------------------------------------------------------------------------
    private fun markEdit() {
        lastOwnEdit = SystemClock.uptimeMillis()
    }

    private fun handleText(text: String) {
        val cap = capture
        if (cap != null) {
            cap.buffer.append(text)
            captureChanged()
            return
        }
        val ic = currentInputConnection ?: return
        markEdit()
        acceptFix()
        if (swipePending) {
            finishComposing(false)
            ic.commitText(" ", 1)
            swipePending = false
        }
        val first = text[0]
        val wordChar = first.isLetter() || (first == '\'' && composing.isNotEmpty())
        if (wordChar && composingEnabled) {
            composing.append(text)
            ic.setComposingText(composing, 1)
            refreshSuggestions()
            updateShiftSoon()
            return
        }
        val isPunct = text.length == 1 && ".,!?;:)\"".contains(first)
        finishComposing(isPunct)
        ic.commitText(text, 1)
        if (!first.isLetterOrDigit()) {
            // sentence punctuation ends the "previous word" context
            if (isPunct) {
                prevWord2 = null
                prevWord = null
            }
        }
        updateShift()
        refreshSuggestions()
    }

    private fun handleSpace() {
        val cap = capture
        if (cap != null) {
            cap.buffer.append(' ')
            captureChanged()
            return
        }
        val ic = currentInputConnection ?: return
        markEdit()
        val now = SystemClock.uptimeMillis()

        if (swipePending) {
            finishComposing(false)
            ic.commitText(" ", 1)
            swipePending = false
            lastSpaceTime = now
            updateShift()
            refreshSuggestions()
            return
        }

        // Text shortcuts (omw -> On my way!)
        if (settings.bool(K.TEXT_SHORTCUTS) && !privateField) {
            val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
            val token = before.takeLastWhile { !it.isWhitespace() }
            if (token.isNotEmpty()) {
                val expansion = shortcuts.expansionFor(token)
                if (expansion != null) {
                    ic.finishComposingText()
                    composing.setLength(0)
                    ic.deleteSurroundingText(token.length, 0)
                    ic.commitText("$expansion ", 1)
                    prevWord = null
                    prevWord2 = null
                    lastSpaceTime = now
                    updateShift()
                    refreshSuggestions()
                    return
                }
            }
        }

        // Double space -> ". "
        if (settings.bool(K.DOUBLE_SPACE) && composing.isEmpty() && !privateField && now - lastSpaceTime < 600) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || before[0] == ')')) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceTime = 0
                prevWord = null
                prevWord2 = null
                updateShift()
                refreshSuggestions()
                return
            }
        }

        finishComposing(true)
        ic.commitText(" ", 1)
        lastSpaceTime = now
        updateShift()
        refreshSuggestions()
    }

    private fun handleDelete() {
        val cap = capture
        if (cap != null) {
            if (cap.buffer.isNotEmpty()) cap.buffer.setLength(cap.buffer.length - 1)
            captureChanged()
            return
        }
        val ic = currentInputConnection ?: return
        markEdit()
        if (swipePending) {
            composing.setLength(0)
            ic.commitText("", 1)
            swipePending = false
            refreshSuggestions()
            return
        }
        if (composing.isEmpty() && lastFix != null && revertFix(persist = false, recompose = true)) return
        if (composing.isNotEmpty()) {
            composing.setLength(composing.length - 1)
            if (composing.isEmpty()) ic.commitText("", 1) else ic.setComposingText(composing, 1)
            refreshSuggestions()
            updateShiftSoon()
            return
        }
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        prevWord = null
        prevWord2 = null
        updateShiftSoon()
        refreshSuggestions()
    }

    private fun handleEnter() {
        val cap = capture
        if (cap != null) {
            endCapture(true)
            return
        }
        val ic = currentInputConnection ?: return
        markEdit()
        acceptFix()
        finishComposing(true)
        swipePending = false
        val info = editor
        if (info != null) {
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            val noAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
            val multiline = info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            if (!noAction && !multiline && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(action)
                prevWord = null
                prevWord2 = null
                return
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        prevWord = null
        prevWord2 = null
        updateShift()
        refreshSuggestions()
    }

    /** Commits the word being composed, optionally applying auto-correction. Returns the final text. */
    private fun finishComposing(autocorrect: Boolean): String? {
        if (composing.isEmpty()) return null
        val ic = currentInputConnection
        val typed = composing.toString()
        var word = typed
        val eng = engine()
        if (autocorrect && eng != null && settings.bool(K.AUTOCORRECT) && composingEnabled && !swipePending) {
            eng.autocorrection(typed, prevWord, prevWord2)?.let { word = it }
        }
        if (ic != null) ic.commitText(word, 1)
        composing.setLength(0)
        markEdit()
        lastFix = if (autocorrect && word.lowercase() != typed.lowercase()) Fix(typed, word) else null
        rememberWord(word, typed)
        return word
    }

    private fun rememberWord(word: String, typed: String) {
        val eng = engine()
        val canLearn = settings.bool(K.LEARN_WORDS) && !settings.incognito && !privateField
        if (canLearn && eng != null && word == typed && !eng.dict.contains(word) && word.length >= 2) {
            userDict.learn(word)
            syncUserWords()
        }
        if (canLearn && eng != null) prevWord?.let { eng.learnPair(it, word, prevWord2) }
        prevWord2 = prevWord
        prevWord = word
    }

    // ---- swipe typing ------------------------------------------------------------------------------
    private fun handleSwipe(path: List<PointF>) {
        val ic = currentInputConnection ?: return
        if (capture != null || !settings.bool(K.SWIPE)) return
        val dec = synchronized(engines) { decoders[layoutDef.dictId] }
        val eng = engine()
        if (dec == null || eng == null) {
            toast("Dictionary is still loading, try again in a moment")
            return
        }
        val centers = keyboard.letterCenters().mapValues { Pt(it.value.x, it.value.y) }
        val trace = path.map { Pt(it.x, it.y) }
        val results = dec.decode(trace, centers, keyboard.keyWidthPx(), eng.userWords.keys)
        if (results.isEmpty()) return
        markEdit()

        // A word typed so far ends here; swipes always start a new word.
        finishComposing(true)
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        if (before.isNotEmpty() && !before[0].isWhitespace() && !"([{\"'".contains(before[0])) ic.commitText(" ", 1)

        val shift = keyboard.shiftState
        val styled = results.map {
            when (shift) {
                ShiftState.CAPS -> it.uppercase()
                ShiftState.ON -> it.replaceFirstChar { c -> c.uppercase() }
                ShiftState.OFF -> it
            }
        }
        if (composingEnabled) {
            composing.setLength(0)
            composing.append(styled[0])
            ic.setComposingText(composing, 1)
            swipePending = true
            showSuggestionStrip(styled, 0)
        } else {
            ic.commitText(styled[0] + " ", 1)
            prevWord2 = prevWord
            prevWord = styled[0].lowercase()
        }
        updateShiftSoon()
    }

    // ---- suggestions -------------------------------------------------------------------------------
    private fun refreshSuggestions() {
        if (root == null) return
        if (capture != null) return
        if (!suggestionsAllowed) {
            showSuggestionStrip(emptyList(), 0)
            return
        }
        val eng = engine()
        if (composing.isNotEmpty() && !swipePending) {
            val typed = composing.toString()
            if (!settings.bool(K.SUGGESTIONS)) {
                showSuggestionStrip(emptyList(), 0)
            } else if (eng == null) {
                // The word list is still loading: never leave the bar blank.
                showSuggestionStrip(listOf(typed), 0)
            } else {
                var list = eng.suggest(typed, prevWord, prevWord2)
                var primary = 0
                if (settings.bool(K.AUTOCORRECT)) {
                    val fix = eng.autocorrection(typed, prevWord, prevWord2)
                    if (fix != null) {
                        if (!list.contains(fix)) list = listOf(typed, fix) + list.drop(1).take(1)
                        primary = list.indexOf(fix)
                    }
                }
                val emoji = emojiSuggestions(typed)
                if (emoji.isNotEmpty()) list = (list.take(if (list.size >= 3) 2 else list.size) + emoji.take(1)).distinct()
                showSuggestionStrip(list, primary)
            }
        } else if (composing.isEmpty()) {
            val fix = lastFix
            val next = if (eng != null && settings.bool(K.NEXT_WORD)) eng.nextWords(prevWord, prevWord2, if (fix != null) 2 else 3) else emptyList()
            if (fix != null) {
                // One tap restores exactly what was typed, before the correction.
                showSuggestionStrip(listOf("\u201C${fix.typed}\u201D") + next, -1)
            } else {
                showSuggestionStrip(next, -1)
            }
        }
        scheduleLiveTranslation()
    }

    /** Up to two emoji whose keyword is exactly the word being typed (e.g. "pizza" -> 🍕). */
    private fun emojiSuggestions(typed: String): List<String> {
        val w = typed.lowercase()
        if (w.length < 3) return emptyList()
        val out = ArrayList<String>(2)
        for (c in emojiCategories) for (e in c.emojis) {
            if (e.keywords.lowercase().split(" ").contains(w)) {
                out.add(EmojiTone.apply(e.char, emojiStore.skinTone))
                if (out.size >= 2) return out
            }
        }
        return out
    }

    private fun showSuggestionStrip(list: List<String>, primary: Int) {
        topBar.setSuggestions(list, primary, liveTranslation, { pickSuggestion(it) }, { applyLiveTranslation() })
    }

    private fun pickSuggestion(word: String) {
        val ic = currentInputConnection ?: return
        markEdit()
        if (word.length > 2 && word.first() == '\u201C' && word.last() == '\u201D') {
            if (lastFix != null) revertFix(persist = true, recompose = false)
            return
        }
        acceptFix()
        if (composing.isNotEmpty()) {
            val typed = composing.toString()
            composing.setLength(0)
            ic.commitText(word, 1)
            ic.commitText(" ", 1)
            swipePending = false
            val eng = engine()
            if (word.first().isLetter()) {
                if (word.lowercase() != typed.lowercase() && eng != null && !eng.isKnown(typed) &&
                    settings.bool(K.LEARN_WORDS) && !settings.incognito && !privateField
                ) {
                    corrections.record(typed, word)
                    syncUserWords()
                }
                rememberWord(word, if (word == typed) typed else "")
            } else {
                emojiStore.addRecent(word)
            }
        } else {
            val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
            if (before.isNotEmpty() && !before[0].isWhitespace()) ic.commitText(" ", 1)
            ic.commitText("$word ", 1)
            rememberWord(word, "")
        }
        lastSpaceTime = SystemClock.uptimeMillis()
        updateShift()
        refreshSuggestions()
    }

    // ---- auto-capitalisation -----------------------------------------------------------------------
    private fun updateShift() {
        if (!settings.bool(K.AUTO_CAP) || privateField || page != Page.LETTERS) return
        if (keyboard.shiftState == ShiftState.CAPS) return
        val info = editor ?: return
        val ic = currentInputConnection ?: return
        val caps = ic.getCursorCapsMode(info.inputType)
        keyboard.shiftState = if (caps != 0) ShiftState.ON else ShiftState.OFF
    }

    private fun updateShiftSoon() {
        main.postDelayed({ updateShift() }, 40)
    }

    // ---- capture mode (emoji search, GIF search, text editing) --------------------------------------
    private fun startCaptureInternal(kind: CaptureKind, label: String, initial: String, onDone: (String) -> Unit) {
        finishComposing(false)
        // Leave any panel so the keys are visible for typing.
        if (activePanel != null) hidePanelOnly()
        val c = Capture(kind, label, StringBuilder(initial), onDone)
        capture = c
        page = Page.LETTERS
        rebuildKeys()
        keyboard.shiftState = ShiftState.OFF
        if (kind == CaptureKind.EMOJI) {
            captureChanged()
        } else {
            topBar.showCapture(label, initial, { endCapture(true) }, { endCapture(false) })
        }
    }

    private fun captureChanged() {
        val c = capture ?: return
        when (c.kind) {
            CaptureKind.EMOJI -> {
                val query = c.buffer.toString()
                val found = EmojiData.search(emojiCategories, query).map { it.char }
                topBar.showResults(
                    "🔍 $query", found,
                    { e ->
                        val toned = EmojiTone.apply(EmojiTone.base(e), emojiStore.skinTone)
                        hostBridge.insertText(toned)
                        emojiStore.addRecent(toned)
                        endCapture(false)
                    },
                    { endCapture(false) }
                )
            }
            else -> topBar.setCaptureText(c.buffer.toString())
        }
    }

    private fun endCapture(commit: Boolean) {
        val c = capture ?: return
        capture = null
        topBar.endSpecial()
        if (commit) c.onDone(c.buffer.toString())
        refreshSuggestions()
    }

    // ---- panels ------------------------------------------------------------------------------------
    private fun onToolbarItem(item: ToolbarItem) {
        settings.pushRecent(K.RECENT_FEATURES, item.id, 6)
        topBar.closeToolbar()
        // Features that act on the keyboard itself (rather than open a panel) should return to typing.
        if (activePanel == "features" && item.id in setOf("onehand", "floating", "numpad", "incognito")) showKeyboard()
        when (item.id) {
            "sticker" -> {
                openPanel("gif")
                (panels["gif"] as? GifPanel)?.showStickers()
            }
            "emoji" -> openPanel("emoji")
            "clipboard" -> openPanel("clipboard")
            "voice" -> openPanel("voice")
            "translate" -> openPanel("translate")
            "gif" -> openPanel("gif")
            "edit" -> openPanel("edit")
            "numpad" -> switchPage(Page.NUMPAD)
            "settings" -> hostBridge.openSettings()
            "onehand" -> {
                val next = when (settings.str(K.LAYOUT_MODE)) {
                    "normal" -> "one_left"
                    "one_left" -> "one_right"
                    else -> "normal"
                }
                settings.putStr(K.LAYOUT_MODE, next)
            }
            "floating" -> settings.putStr(K.LAYOUT_MODE, if (settings.str(K.LAYOUT_MODE) == "floating") "normal" else "floating")
            "theme" -> openPanel("theme")
            "incognito" -> {
                val on = !settings.incognito
                settings.putBool(K.INCOGNITO, on)
                toast(if (on) "Incognito on: nothing is learned or saved" else "Incognito off")
            }
        }
    }

    private fun createPanel(id: String): Panel = when (id) {
        "emoji" -> EmojiPanel(this, hostBridge, emojiStore)
        "clipboard" -> ClipboardPanel(this, hostBridge, clipStore)
        "gif" -> GifPanel(this, hostBridge)
        "translate" -> TranslatePanel(this, hostBridge)
        "voice" -> VoicePanel(this, hostBridge) { toggleVoice() }
        "features" -> FeaturesPanel(this, hostBridge, { onToolbarItem(it) }, { openPanel("toolbaredit") })
        "theme" -> ThemePanel(this, hostBridge)
        "toolbaredit" -> ToolbarEditPanel(this, hostBridge)
        else -> EditPanel(this, hostBridge)
    }

    private fun openPanel(id: String) {
        finishComposing(false)
        swipePending = false
        if (capture != null) {
            capture = null
            topBar.endSpecial()
        }
        showPanel(id)
        if (id == "voice") startVoice()
    }

    private fun showPanel(id: String) {
        if (root == null) return
        hidePanelOnly()
        val p = panels.getOrPut(id) { createPanel(id).also { it.setBackgroundColor(kbTheme.background) } }
        if (p.parent != null) (p.parent as ViewGroup).removeView(p)
        keyboard.visibility = View.GONE
        panelHost.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight()))
        activePanel = id
        topBar.expanded = id == "features" || id == "toolbaredit"
        p.onShown()
    }

    private fun hidePanelOnly() {
        val id = activePanel ?: run {
            keyboard.visibility = View.VISIBLE
            return
        }
        panels[id]?.let {
            it.onHidden()
            panelHost.removeView(it)
        }
        if (id == "voice") voice?.stop()
        activePanel = null
        topBar.expanded = false
        keyboard.visibility = View.VISIBLE
    }

    private fun clearPanels() {
        for ((_, p) in panels) {
            if (p.parent != null) (p.parent as ViewGroup).removeView(p)
        }
        panels.clear()
    }

    private fun showKeyboard() {
        if (root == null) return
        if (capture != null) {
            capture = null
            topBar.endSpecial()
        }
        hidePanelOnly()
        keyboard.visibility = View.VISIBLE
        refreshSuggestions()
    }

    // ---- voice -------------------------------------------------------------------------------------
    private fun toggleVoice() {
        val v = voice
        if (v != null && v.isActive) v.stop() else startVoice()
    }

    private fun startVoice() {
        if (privateField) {
            toast("Voice typing is off in password fields")
            return
        }
        if (!PermissionActivity.hasMic(this)) {
            PermissionActivity.onResult = { granted ->
                main.post {
                    PermissionActivity.onResult = null
                    if (granted) startVoice() else (panels["voice"] as? VoicePanel)?.setStatus(
                        VoiceInput.State.ERROR, "Microphone permission denied. You can allow it in Android settings → Apps → Tyboard."
                    )
                }
            }
            PermissionActivity.request(this)
            (panels["voice"] as? VoicePanel)?.setStatus(VoiceInput.State.IDLE, "Allow microphone access, then tap the mic")
            return
        }
        val vi = voice ?: VoiceInput(this, voiceCallback).also { voice = it }
        val info = editor
        voiceCaps = info != null && (currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0) != 0
        val locale = settings.str(K.VOICE_LANG).ifEmpty { layoutDef.speechLocale }
        vi.start(locale, settings.bool(K.VOICE_PREFER_OFFLINE))
    }

    private val voiceCallback = object : VoiceInput.Callback {
        override fun onPartial(text: String) {
            currentInputConnection?.setComposingText(text, 1)
            markEdit()
            (panels["voice"] as? VoicePanel)?.setPartial(text)
        }

        override fun onFinal(text: String) {
            val ic = currentInputConnection ?: return
            var t = text
            if (voiceCaps && t.isNotEmpty()) t = t.replaceFirstChar { it.uppercase() }
            ic.commitText("$t ", 1)
            markEdit()
            voiceCaps = false
            (panels["voice"] as? VoicePanel)?.setPartial("")
        }

        override fun onState(state: VoiceInput.State, message: String) {
            (panels["voice"] as? VoicePanel)?.setStatus(state, message)
        }

        override fun onLevel(rmsDb: Float) {
            (panels["voice"] as? VoicePanel)?.setLevel(rmsDb)
        }
    }

    // ---- live translation ----------------------------------------------------------------------------
    private fun scheduleLiveTranslation() {
        main.removeCallbacks(liveRunnable)
        if (!settings.bool(K.TR_LIVE) || !settings.bool(K.TR_ENABLED) || privateField) {
            if (liveTranslation != null) {
                liveTranslation = null
            }
            return
        }
        main.postDelayed(liveRunnable, 800)
    }

    private fun requestLiveTranslation() {
        if (privateField || capture != null || activePanel != null) return
        val ic = currentInputConnection ?: return
        val text = (ic.getTextBeforeCursor(240, 0)?.toString() ?: "").trim()
        if (text.length < 3) {
            liveTranslation = null
            refreshStripOnly()
            return
        }
        liveSource = text
        val id = ++liveRequest
        Http.async({ Translator.translate(settings, text, settings.str(K.TR_SOURCE), settings.str(K.TR_TARGET)) }) { r ->
            if (id != liveRequest) return@async
            liveTranslation = r.getOrNull()
            refreshStripOnly()
        }
    }

    private fun refreshStripOnly() {
        val eng = engine()
        val list = when {
            eng == null -> emptyList()
            composing.isNotEmpty() -> eng.suggest(composing.toString(), prevWord, prevWord2)
            settings.bool(K.NEXT_WORD) -> eng.nextWords(prevWord, prevWord2)
            else -> emptyList()
        }
        showSuggestionStrip(list, if (composing.isNotEmpty()) 0 else -1)
    }

    private fun applyLiveTranslation() {
        val t = liveTranslation ?: return
        val ic = currentInputConnection ?: return
        finishComposing(false)
        val current = ic.getTextBeforeCursor(240, 0)?.toString() ?: ""
        val len = if (current.trim() == liveSource) current.length else liveSource.length
        ic.deleteSurroundingText(len, 0)
        ic.commitText(t, 1)
        liveTranslation = null
        prevWord = null
        prevWord2 = null
        markEdit()
        refreshSuggestions()
    }

    // ---- clipboard watcher ---------------------------------------------------------------------------
    private fun registerClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val l = ClipboardManager.OnPrimaryClipChangedListener {
            try {
                val clip = cm.primaryClip ?: return@OnPrimaryClipChangedListener
                if (clip.itemCount == 0) return@OnPrimaryClipChangedListener
                val desc = clip.description
                if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) {
                    return@OnPrimaryClipChangedListener
                }
                val sensitive = desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
                val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return@OnPrimaryClipChangedListener
                clipStore.addCopied(text, sensitive)
            } catch (e: Exception) {
                // clipboard access can be denied by the system; ignore
            }
        }
        cm.addPrimaryClipChangedListener(l)
        clipListener = l
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    // ---- bridge used by the panels ---------------------------------------------------------------------
    private val hostBridge = object : PanelHost {
        override val theme: KeyboardTheme get() = kbTheme

        override fun insertText(text: String) {
            val ic = currentInputConnection ?: return
            finishComposing(false)
            ic.commitText(text, 1)
            markEdit()
            prevWord = null
            prevWord2 = null
            updateShift()
        }

        override fun deleteBackward() {
            val ic = currentInputConnection ?: return
            markEdit()
            val sel = ic.getSelectedText(0)
            if (!sel.isNullOrEmpty()) ic.commitText("", 1) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }

        override fun showKeyboard() = this@TyboardService.showKeyboard()

        override fun startEmojiSearch() = startCaptureInternal(CaptureKind.EMOJI, "Emoji", "") { }

        override fun startGifSearch() = startCaptureInternal(CaptureKind.GIF, "GIF search", "") { q ->
            if (q.isNotBlank()) {
                showPanel("gif")
                (panels["gif"] as? GifPanel)?.runSearch(q.trim())
            }
        }

        override fun startCapture(label: String, initial: String, onDone: (String) -> Unit) {
            val back = activePanel
            startCaptureInternal(CaptureKind.TEXT, label, initial) { text ->
                onDone(text)
                if (back != null) showPanel(back)
            }
        }

        override fun sendKey(keyCode: Int, meta: Int) {
            val ic = currentInputConnection ?: return
            finishComposing(false)
            val now = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
            markEdit()
        }

        override fun contextAction(id: Int) {
            currentInputConnection?.performContextMenuAction(id)
            markEdit()
        }

        override fun textBeforeCursor(max: Int): String = currentInputConnection?.getTextBeforeCursor(max, 0)?.toString() ?: ""

        override fun selectedText(): String = currentInputConnection?.getSelectedText(0)?.toString() ?: ""

        override fun replaceBeforeCursor(length: Int, replacement: String) {
            val ic = currentInputConnection ?: return
            finishComposing(false)
            ic.deleteSurroundingText(length, 0)
            ic.commitText(replacement, 1)
            markEdit()
        }

        override fun commitContent(uri: Uri, mime: String, description: String, fallbackText: String): Boolean {
            val ic = currentInputConnection
            val info = editor
            if (ic != null && info != null) {
                val supported = EditorInfoCompat.getContentMimeTypes(info)
                if (supported.any { ClipDescription.compareMimeTypes(mime, it) }) {
                    val content = InputContentInfoCompat(uri, ClipDescription(description, arrayOf(mime)), null)
                    var flags = 0
                    if (Build.VERSION.SDK_INT >= 25) {
                        flags = flags or InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
                    } else {
                        grantUriPermission(info.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    if (InputConnectionCompat.commitContent(ic, info, content, flags, null)) return true
                }
            }
            insertText(fallbackText)
            toast("This app can't receive images, so a text version was inserted")
            return false
        }

        override fun supportsImages(): Boolean {
            val info = editor ?: return false
            return EditorInfoCompat.getContentMimeTypes(info).isNotEmpty()
        }

        override fun toast(message: String) = this@TyboardService.toast(message)

        override fun openScreen(dest: String) {
            val i = Intent(this@TyboardService, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            i.putExtra("screen", dest)
            startActivity(i)
        }

        override fun openSettings() {
            val i = Intent(this@TyboardService, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        }

        override fun isPrivateField(): Boolean = privateField
    }
}
