package com.tynote.tyboard.data

/** All preference keys in one place. */
object K {
    // Typing
    const val AUTOCORRECT = "autocorrect"
    const val SUGGESTIONS = "suggestions"
    const val NEXT_WORD = "next_word"
    const val SWIPE = "swipe_typing"
    const val AUTO_CAP = "auto_cap"
    const val DOUBLE_SPACE = "double_space_period"
    const val NUMBER_ROW = "number_row"
    const val KEY_PREVIEW = "key_preview"
    const val LONG_PRESS_DELAY = "long_press_delay"
    const val TEXT_SHORTCUTS = "text_shortcuts"
    const val LEARN_WORDS = "learn_words"

    // Appearance
    const val THEME = "theme"
    const val MODE = "appearance_mode"
    const val KEY_STYLE = "key_style"
    const val KEY_CORNER = "key_corner"
    const val KEY_BORDER = "key_border"
    const val KEY_OPACITY = "key_opacity"
    const val FONT = "font"
    const val TEXT_SCALE = "text_scale"
    const val USE_CUSTOM = "use_custom_colors"
    const val CUSTOM_BG = "custom_bg"
    const val CUSTOM_KEY = "custom_key"
    const val CUSTOM_TEXT = "custom_text"
    const val CUSTOM_ACCENT = "custom_accent"
    const val BG_IMAGE = "bg_image_enabled"
    const val BG_VERSION = "bg_image_version"
    const val BG_DIM = "bg_dim"

    // Feedback
    const val SOUND = "sound"
    const val SOUND_VOLUME = "sound_volume"
    const val HAPTIC = "haptic"
    const val HAPTIC_STRENGTH = "haptic_strength"

    // Layout
    const val LAYOUT_MODE = "layout_mode"
    const val HEIGHT = "keyboard_height"
    const val FLOAT_SCALE = "float_scale"
    const val FLOAT_OFFSET = "float_offset"
    const val ONE_HAND_SCALE = "one_hand_scale"

    // Languages
    const val ENABLED_LANGS = "enabled_languages"
    const val CURRENT_LANG = "current_language"

    // Voice
    const val VOICE_LANG = "voice_language"
    const val VOICE_PREFER_OFFLINE = "voice_prefer_offline"

    // Translation
    const val TR_ENABLED = "translate_enabled"
    const val TR_PROVIDER = "translate_provider"
    const val TR_LIBRE_URL = "translate_libre_url"
    const val TR_LIBRE_KEY = "translate_libre_key"
    const val TR_SOURCE = "translate_source"
    const val TR_TARGET = "translate_target"
    const val TR_LIVE = "translate_live"

    // GIF
    const val GIF_ENABLED = "gif_enabled"
    const val GIPHY_KEY = "giphy_key"

    // Clipboard
    const val CLIP_ENABLED = "clip_enabled"
    const val CLIP_MAX = "clip_max"
    const val CLIP_SKIP_SENSITIVE = "clip_skip_sensitive"
    const val CLIP_EXPIRE_HOURS = "clip_expire_hours"

    // Privacy
    const val INCOGNITO = "incognito"

    // Toolbar / misc
    const val TOOLBAR = "toolbar_items_v2"
    const val RECENT_FEATURES = "recent_features"
    const val RECENT_SETTINGS = "recent_settings"
    const val ONBOARDED = "onboarded"

    // Theme / layout store
    const val STORE_URL = "store_url"
    const val STORE_FAVS = "store_favorites"
    const val STORE_RECENT = "store_recent"
    const val APPLIED_PACK = "applied_pack"
}

enum class SType { SWITCH, LIST, SLIDER, TEXT, SECRET }

enum class Screen(val title: String, val icon: String, val blurb: String) {
    TYPING("Typing & correction", "⌨️", "Auto-correct, suggestions, swipe typing"),
    APPEARANCE("Appearance", "🎨", "Mode, key style, fonts, text size"),
    FEEDBACK("Sound & haptics", "🔔", "Key sounds, volume, vibration"),
    LAYOUT("Layout & size", "📐", "Height, one-handed and floating modes"),
    LANGUAGES("Languages", "🌍", "Keyboard layouts"),
    VOICE("Voice input", "🎤", "Speech-to-text language"),
    TRANSLATION("Translation", "🌐", "Online translation (opt-in)"),
    GIF("GIFs & stickers", "🎞️", "GIF search (opt-in)"),
    CLIPBOARD("Clipboard", "📋", "History, limits, sensitive content"),
    PRIVACY("Privacy", "🔒", "Incognito mode, data controls")
}

data class SettingDef(
    val key: String,
    val type: SType,
    val screen: Screen,
    val title: String,
    val summary: String,
    val defBool: Boolean = false,
    val defInt: Int = 0,
    val defStr: String = "",
    val min: Int = 0,
    val max: Int = 100,
    /** value to label pairs for LIST settings */
    val entries: List<Pair<String, String>> = emptyList(),
    val keywords: String = ""
)

object SettingsRegistry {

    private fun sw(key: String, screen: Screen, title: String, summary: String, def: Boolean, kw: String = "") =
        SettingDef(key, SType.SWITCH, screen, title, summary, defBool = def, keywords = kw)

    private fun slider(key: String, screen: Screen, title: String, summary: String, def: Int, min: Int, max: Int, kw: String = "") =
        SettingDef(key, SType.SLIDER, screen, title, summary, defInt = def, min = min, max = max, keywords = kw)

    private fun list(key: String, screen: Screen, title: String, summary: String, def: String, entries: List<Pair<String, String>>, kw: String = "") =
        SettingDef(key, SType.LIST, screen, title, summary, defStr = def, entries = entries, keywords = kw)

    private fun text(key: String, screen: Screen, title: String, summary: String, def: String = "", secret: Boolean = false, kw: String = "") =
        SettingDef(key, if (secret) SType.SECRET else SType.TEXT, screen, title, summary, defStr = def, keywords = kw)

    val languageEntries = listOf(
        "auto" to "Auto-detect",
        "en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
        "pt" to "Portuguese", "nl" to "Dutch", "ru" to "Russian", "tr" to "Turkish", "ar" to "Arabic",
        "ur" to "Urdu", "hi" to "Hindi", "bn" to "Bengali", "fa" to "Persian", "zh" to "Chinese",
        "ja" to "Japanese", "ko" to "Korean", "id" to "Indonesian", "ms" to "Malay", "th" to "Thai",
        "vi" to "Vietnamese", "pl" to "Polish", "uk" to "Ukrainian", "sv" to "Swedish", "el" to "Greek"
    )

    val targetLanguageEntries = languageEntries.filter { it.first != "auto" }

    val voiceLanguageEntries = listOf(
        "" to "System default",
        "en-US" to "English (US)", "en-GB" to "English (UK)", "en-IN" to "English (India)",
        "es-ES" to "Spanish (Spain)", "es-MX" to "Spanish (Mexico)", "fr-FR" to "French",
        "de-DE" to "German", "it-IT" to "Italian", "pt-BR" to "Portuguese (Brazil)",
        "ru-RU" to "Russian", "tr-TR" to "Turkish", "ar-SA" to "Arabic", "ur-PK" to "Urdu",
        "hi-IN" to "Hindi", "bn-BD" to "Bengali", "zh-CN" to "Chinese (Mandarin)",
        "ja-JP" to "Japanese", "ko-KR" to "Korean", "id-ID" to "Indonesian"
    )

    val all: List<SettingDef> = listOf(
        // Typing
        sw(K.AUTOCORRECT, Screen.TYPING, "Auto-correction", "Fix typos automatically when you press space", true, "spelling typo fix"),
        sw(K.SUGGESTIONS, Screen.TYPING, "Word suggestions", "Show suggestions above the keyboard", true, "predict completion"),
        sw(K.NEXT_WORD, Screen.TYPING, "Next-word prediction", "Suggest the next word after you finish one", true, "predictive"),
        sw(K.SWIPE, Screen.TYPING, "Swipe typing", "Slide your finger across letters to type a word", true, "gesture glide"),
        sw(K.AUTO_CAP, Screen.TYPING, "Auto-capitalization", "Capitalize the first letter of sentences", true, "shift uppercase"),
        sw(K.DOUBLE_SPACE, Screen.TYPING, "Double-space period", "Double-tap space to insert a period", true, "full stop"),
        sw(K.NUMBER_ROW, Screen.TYPING, "Number row", "Always show a row of digits", true, "digits numbers"),
        sw(K.KEY_PREVIEW, Screen.TYPING, "Key preview popup", "Show a magnified letter when you press a key", true, "bubble"),
        slider(K.LONG_PRESS_DELAY, Screen.TYPING, "Long-press delay (ms)", "How long to hold a key for alternate characters", 350, 150, 700, "hold accents"),
        sw(K.TEXT_SHORTCUTS, Screen.TYPING, "Text shortcuts", "Expand shortcuts such as omw into full phrases", true, "snippets expansion abbreviations"),
        sw(K.LEARN_WORDS, Screen.TYPING, "Learn new words", "Remember words you type often (stored encrypted on this device)", true, "personal dictionary learning"),

        // Appearance
        list(K.MODE, Screen.APPEARANCE, "Light / dark mode", "Follow the system or force a mode", "system",
            listOf("system" to "Follow system", "light" to "Light", "dark" to "Dark"), "theme night day"),
        list(K.KEY_STYLE, Screen.APPEARANCE, "Key style", "How keys are drawn", "raised",
            listOf("raised" to "Raised", "flat" to "Flat", "outlined" to "Outlined"), "shape"),
        slider(K.KEY_CORNER, Screen.APPEARANCE, "Key corner radius", "Roundness of keys (dp)", 8, 0, 20, "round shape"),
        sw(K.KEY_BORDER, Screen.APPEARANCE, "Key borders", "Draw a thin border around each key", false, "outline stroke"),
        slider(K.KEY_OPACITY, Screen.APPEARANCE, "Key opacity", "Lower this to let a background image show through", 100, 30, 100, "transparent translucent"),
        list(K.FONT, Screen.APPEARANCE, "Key font", "Typeface used on keys", "sans",
            listOf("sans" to "Sans", "medium" to "Sans medium", "condensed" to "Condensed", "serif" to "Serif", "mono" to "Monospace", "casual" to "Casual"), "typeface"),
        slider(K.TEXT_SCALE, Screen.APPEARANCE, "Key text size", "Size of the letters on keys (%)", 100, 70, 140, "font size"),
        text(K.STORE_URL, Screen.APPEARANCE, "Theme store address", "Advanced: a different https:// address that serves a store index (leave empty for the official Tyboard store)", "", kw = "download community themes online"),
        slider(K.BG_DIM, Screen.APPEARANCE, "Background image dimming", "Darken a custom background so keys stay readable (%)", 25, 0, 80, "wallpaper picture"),

        // Feedback
        sw(K.SOUND, Screen.FEEDBACK, "Key press sound", "Play a click when you type", false, "click audio"),
        slider(K.SOUND_VOLUME, Screen.FEEDBACK, "Sound volume", "Loudness of key sounds (%)", 50, 5, 100, "loud"),
        sw(K.HAPTIC, Screen.FEEDBACK, "Haptic feedback", "Vibrate lightly on each key press", true, "vibration vibrate"),
        slider(K.HAPTIC_STRENGTH, Screen.FEEDBACK, "Vibration length (ms)", "How long each tap vibrates", 12, 4, 40, "strength"),

        // Layout
        list(K.LAYOUT_MODE, Screen.LAYOUT, "Keyboard mode", "Normal, one-handed or floating-style", "normal",
            listOf("normal" to "Normal", "one_left" to "One-handed (left)", "one_right" to "One-handed (right)", "floating" to "Floating (draggable)"), "one handed float compact"),
        slider(K.HEIGHT, Screen.LAYOUT, "Keyboard height", "Scale the height of the keys (%)", 100, 75, 135, "size tall short"),
        slider(K.ONE_HAND_SCALE, Screen.LAYOUT, "One-handed width", "Width of the one-handed keyboard (% of screen)", 80, 60, 95, "narrow"),
        slider(K.FLOAT_SCALE, Screen.LAYOUT, "Floating width", "Width of the floating keyboard (% of screen)", 78, 55, 95, "narrow"),

        // Voice
        list(K.VOICE_LANG, Screen.VOICE, "Voice input language", "Language used for speech recognition", "", voiceLanguageEntries, "speech dictation microphone"),
        sw(K.VOICE_PREFER_OFFLINE, Screen.VOICE, "Prefer on-device recognition", "Ask the speech service to work offline when it can (falls back to online if no language pack)", false, "privacy offline"),

        // Translation
        sw(K.TR_ENABLED, Screen.TRANSLATION, "Enable online translation", "Sends the text you choose to translate to the translation service below", false, "translate consent online"),
        list(K.TR_PROVIDER, Screen.TRANSLATION, "Translation service", "MyMemory is free and needs no key", "mymemory",
            listOf("mymemory" to "MyMemory (free, no key)", "libre" to "LibreTranslate (your own server)"), "api provider"),
        text(K.TR_LIBRE_URL, Screen.TRANSLATION, "LibreTranslate server URL", "Example: https://libretranslate.example.com", "", kw = "api endpoint"),
        text(K.TR_LIBRE_KEY, Screen.TRANSLATION, "LibreTranslate API key", "Optional, stored on this device", "", secret = true, kw = "api token"),
        list(K.TR_SOURCE, Screen.TRANSLATION, "Translate from", "Source language", "auto", languageEntries, "language"),
        list(K.TR_TARGET, Screen.TRANSLATION, "Translate to", "Target language", "es", targetLanguageEntries, "language"),
        sw(K.TR_LIVE, Screen.TRANSLATION, "Translate while typing", "Show a live translation in the suggestion bar", false, "live realtime"),

        // GIF
        sw(K.GIF_ENABLED, Screen.GIF, "Enable GIF search", "Sends your GIF search words to Giphy", false, "giphy consent online stickers"),
        text(K.GIPHY_KEY, Screen.GIF, "Giphy API key", "Free key from developers.giphy.com", "", secret = true, kw = "api token"),

        // Clipboard
        sw(K.CLIP_ENABLED, Screen.CLIPBOARD, "Clipboard history", "Keep a list of things you copy", true, "copied paste"),
        slider(K.CLIP_MAX, Screen.CLIPBOARD, "History size", "Maximum number of clips to keep", 30, 5, 100, "limit items"),
        sw(K.CLIP_SKIP_SENSITIVE, Screen.CLIPBOARD, "Skip sensitive content", "Never store passwords, card numbers or one-time codes", true, "secure password otp card"),
        slider(K.CLIP_EXPIRE_HOURS, Screen.CLIPBOARD, "Auto-delete after (hours)", "Unpinned clips are removed after this time (0 = never)", 24, 0, 168, "expire"),

        // Privacy
        sw(K.INCOGNITO, Screen.PRIVACY, "Incognito mode", "Don't learn words or save clipboard while on", false, "private")
    )

    val byKey: Map<String, SettingDef> = all.associateBy { it.key }

    val bySettingScreen: Map<Screen, List<SettingDef>> = all.groupBy { it.screen }

    /** Simple case-insensitive search across title, summary and keywords. */
    fun search(query: String): List<SettingDef> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val parts = q.split(" ").filter { it.isNotEmpty() }
        return all.filter { d ->
            val hay = (d.title + " " + d.summary + " " + d.keywords + " " + d.screen.title).lowercase()
            parts.all { hay.contains(it) }
        }
    }
}
