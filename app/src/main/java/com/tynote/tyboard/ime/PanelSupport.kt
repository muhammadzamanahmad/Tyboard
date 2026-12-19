package com.tynote.tyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.tynote.tyboard.dp
import com.tynote.tyboard.dpi
import com.tynote.tyboard.withAlpha

/** What a panel can ask of the keyboard service. */
interface PanelHost {
    val theme: KeyboardTheme
    fun insertText(text: String)
    fun deleteBackward()
    fun showKeyboard()
    fun startEmojiSearch()
    fun startGifSearch()
    /** Capture typed text in the top bar (used for editing and searching). */
    fun startCapture(label: String, initial: String, onDone: (String) -> Unit)
    fun sendKey(keyCode: Int, meta: Int = 0)
    fun contextAction(id: Int)
    fun textBeforeCursor(max: Int): String
    fun selectedText(): String
    fun replaceBeforeCursor(length: Int, replacement: String)
    fun commitContent(uri: Uri, mime: String, description: String, fallbackText: String): Boolean
    fun supportsImages(): Boolean
    fun toast(message: String)
    fun openSettings()
    /** Opens a screen of the Tyboard settings app, e.g. "store" or "toolbar". */
    fun openScreen(dest: String)
    fun isPrivateField(): Boolean
}

abstract class Panel(context: Context) : FrameLayout(context) {
    open fun applyTheme(theme: KeyboardTheme) {}
    open fun onShown() {}
    open fun onHidden() {}
}

object UI {
    fun rounded(color: Int, radiusDp: Float, context: Context, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dp(radiusDp)
            setColor(color)
            if (strokeColor != null) setStroke(context.dpi(1), strokeColor)
        }

    fun ripple(base: android.graphics.drawable.Drawable, rippleColor: Int): android.graphics.drawable.Drawable =
        RippleDrawable(ColorStateList.valueOf(rippleColor), base, null)

    fun text(context: Context, s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            includeFontPadding = false
        }

    /** A tappable rounded label used for tabs, chips and small buttons. */
    fun chip(context: Context, label: String, theme: KeyboardTheme, selected: Boolean, sizeSp: Float = 14f, onClick: () -> Unit): TextView =
        text(context, label, sizeSp, if (selected) theme.onAccent else theme.text).apply {
            val padH = context.dpi(12)
            val padV = context.dpi(7)
            setPadding(padH, padV, padH, padV)
            minHeight = context.dpi(34)
            minWidth = context.dpi(40)
            background = ripple(
                rounded(if (selected) theme.accent else theme.key, 18f, context),
                theme.accent.withAlpha(90)
            )
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun hscroll(context: Context, inner: LinearLayout): HorizontalScrollView =
        HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(inner, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

    fun row(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun lp(w: Int, h: Int, weight: Float = 0f, margin: Int = 0, context: Context? = null): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h, weight)
        if (margin != 0 && context != null) {
            val m = context.dpi(margin)
            p.setMargins(m, m, m, m)
        }
        return p
    }

    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun transparent(): Int = Color.TRANSPARENT
}

/** Toolbar buttons shown above the keyboard. */
data class ToolbarItem(val id: String, val icon: String, val label: String)

object ToolbarItems {
    val all: List<ToolbarItem> = listOf(
        ToolbarItem("theme", "🎨", "Theme"),
        ToolbarItem("sticker", "🏷️", "Sticker"),
        ToolbarItem("gif", "GIF", "GIF"),
        ToolbarItem("emoji", "😀", "Emoji"),
        ToolbarItem("onehand", "🤚", "One-handed"),
        ToolbarItem("edit", "✎", "Text editing"),
        ToolbarItem("numpad", "123", "Number pad"),
        ToolbarItem("floating", "🪟", "Floating"),
        ToolbarItem("incognito", "🕶️", "Incognito"),
        ToolbarItem("clipboard", "📋", "Clipboard"),
        ToolbarItem("translate", "🌐", "Translate"),
        ToolbarItem("voice", "🎤", "Voice typing"),
        ToolbarItem("settings", "⚙️", "Settings")
    )

    fun byId(id: String): ToolbarItem? = all.firstOrNull { it.id == id }
}
