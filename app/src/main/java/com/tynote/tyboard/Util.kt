package com.tynote.tyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density

fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.isSystemDark(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

/** Linear blend of two ARGB colors; t=0 gives [a], t=1 gives [b]. */
fun blend(a: Int, b: Int, t: Float): Int {
    val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt().coerceIn(0, 255)
    val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt().coerceIn(0, 255)
    val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt().coerceIn(0, 255)
    return Color.argb(255, r, g, bl)
}

fun Int.withAlpha(alpha: Int): Int = Color.argb(alpha.coerceIn(0, 255), Color.red(this), Color.green(this), Color.blue(this))

fun luminance(color: Int): Float =
    (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

/** Best readable text color (black or white) on top of [bg]. */
fun onColor(bg: Int): Int = if (luminance(bg) > 0.6f) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
