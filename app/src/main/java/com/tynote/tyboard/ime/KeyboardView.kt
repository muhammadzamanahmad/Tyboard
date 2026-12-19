package com.tynote.tyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import com.tynote.tyboard.blend
import com.tynote.tyboard.dp
import com.tynote.tyboard.withAlpha
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class ShiftState { OFF, ON, CAPS }

/**
 * Canvas-drawn keyboard. Handles multi-touch typing, long-press alternates, key repeat on delete,
 * space-bar cursor dragging, shift / caps lock and the swipe-typing trail.
 */
@SuppressLint("ClickableViewAccessibility")
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKeyDown(key: Key)
        fun onText(text: String, fromPopup: Boolean)
        fun onCode(code: Int)
        /** Return true if the long press was consumed. */
        fun onLongPressCode(code: Int): Boolean
        fun onCursorMove(steps: Int)
        fun onSwipe(path: List<PointF>)
    }

    var listener: Listener? = null

    var theme: KeyboardTheme = Themes.build(Themes.presets[0], false)
        set(value) {
            field = value
            invalidate()
        }

    // ---- appearance configuration ------------------------------------------------------------
    var heightScale = 1f
        set(value) {
            field = value
            requestLayout()
            layoutCells()
            invalidate()
        }
    var textScale = 1f
    var cornerDp = 8f
    var keyStyle = "raised"
    var keyBorder = false
    var keyOpacity = 100
    var typeface: Typeface = Typeface.SANS_SERIF
        set(value) {
            field = value
            textPaint.typeface = value
            invalidate()
        }
    var showPreview = true
    var longPressDelay = 350L
    var swipeEnabled = true
    var spaceLabel = ""
    var bgDim = 25
    var bgBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    var shiftState = ShiftState.OFF
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var page = Page.LETTERS
        private set

    // ---- geometry ------------------------------------------------------------------------------
    private class Cell(val key: Key, val row: Int) {
        var l = 0f
        var t = 0f
        var r = 0f
        var b = 0f
        val cx: Float get() = (l + r) / 2f
        val cy: Float get() = (t + b) / 2f
        fun contains(x: Float, y: Float) = x >= l && x < r && y >= t && y < b
    }

    private var rows: List<List<Key>> = emptyList()
    private val cells = ArrayList<Cell>()

    private val baseRowDp = 52f
    private val rowHeightPx: Float get() = context.dp(baseRowDp) * heightScale
    private val hPad: Float get() = context.dp(3f)
    private val vPad: Float get() = context.dp(4f)

    /** How far previews may draw above the view (the suggestion strip sits there). */
    private val overflowPx: Float get() = context.dp(44f)

    fun setRows(newRows: List<List<Key>>, newPage: Page) {
        rows = newRows
        page = newPage
        requestLayout()
        layoutCells()
        clearTouchState()
        invalidate()
    }

    fun preferredHeightPx(): Int = (rowHeightPx * max(rows.size, 4) + vPad * 2).toInt()

    fun heightForRows(n: Int): Int = (rowHeightPx * n + vPad * 2).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (rowHeightPx * rows.size + vPad * 2).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutCells()
    }

    private fun layoutCells() {
        cells.clear()
        if (width == 0 || rows.isEmpty()) return
        val availW = width - 2 * hPad
        val rh = rowHeightPx
        for ((ri, row) in rows.withIndex()) {
            val total = row.sumOf { it.weight.toDouble() }.toFloat()
            var x = hPad
            for (k in row) {
                val w = availW * k.weight / total
                val c = Cell(k, ri)
                c.l = x
                c.r = x + w
                c.t = vPad + ri * rh
                c.b = c.t + rh
                cells.add(c)
                x += w
            }
        }
    }

    /** Centres of all letter keys, used by the swipe decoder. */
    fun letterCenters(): Map<Char, PointF> {
        val out = HashMap<Char, PointF>()
        for (c in cells) if (c.key.isLetter) out[c.key.label[0]] = PointF(c.cx, c.cy)
        return out
    }

    fun keyWidthPx(): Float = cells.firstOrNull { it.key.isLetter }?.let { it.r - it.l } ?: (width / 10f)

    // ---- drawing -------------------------------------------------------------------------------
    private val bgPaint = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.SANS_SERIF
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private val srcRect = Rect()
    private val dstRect = Rect()

    override fun onDraw(canvas: Canvas) {
        drawBackground(canvas)
        val pressed = HashSet<Cell>()
        for (i in 0 until ptrs.size()) pressed.add(ptrs.valueAt(i).cell)
        for (c in cells) {
            if (c.key.code == Codes.NONE) continue
            drawKey(canvas, c, pressed.contains(c))
        }
        drawTrail(canvas)
        drawPreviewAndPopups(canvas)
    }

    private fun drawBackground(canvas: Canvas) {
        val bmp = bgBitmap
        if (bmp != null && !bmp.isRecycled) {
            val vw = width.toFloat()
            val vh = height.toFloat()
            val scale = max(vw / bmp.width, vh / bmp.height)
            val sw = (vw / scale).toInt()
            val sh = (vh / scale).toInt()
            val sx = (bmp.width - sw) / 2
            val sy = (bmp.height - sh) / 2
            srcRect.set(sx, sy, sx + sw, sy + sh)
            dstRect.set(0, 0, width, height)
            canvas.drawBitmap(bmp, srcRect, dstRect, null)
            if (bgDim > 0) {
                bgPaint.color = 0xFF000000.toInt().withAlpha(bgDim * 255 / 100)
                canvas.drawRect(0f, 0f, vw, vh, bgPaint)
            }
        } else {
            bgPaint.color = theme.background
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }
    }

    private fun drawKey(canvas: Canvas, c: Cell, pressed: Boolean) {
        val k = c.key
        val gx = context.dp(2.5f)
        val gy = context.dp(3.5f)
        rect.set(c.l + gx, c.t + gy, c.r - gx, c.b - gy)
        val radius = if (c.key.pill) rect.height() / 2f else context.dp(cornerDp)

        val accentKey = k.code == Codes.ENTER
        val shiftOn = k.code == Codes.SHIFT && shiftState != ShiftState.OFF
        val fill = when {
            pressed -> theme.keyPressed
            accentKey -> theme.accent
            shiftOn -> blend(theme.special, theme.accent, if (shiftState == ShiftState.CAPS) 0.9f else 0.55f)
            k.special -> theme.special
            else -> theme.key
        }
        val alpha = 255 * keyOpacity / 100
        val outlined = keyStyle == "outlined"

        if (keyStyle == "raised" && !pressed) {
            keyPaint.style = Paint.Style.FILL
            keyPaint.color = 0xFF000000.toInt().withAlpha(if (theme.dark) 90 * keyOpacity / 100 else 45 * keyOpacity / 100)
            canvas.drawRoundRect(rect.left, rect.top + context.dp(1.5f), rect.right, rect.bottom + context.dp(1.5f), radius, radius, keyPaint)
        }
        keyPaint.style = Paint.Style.FILL
        keyPaint.color = if (outlined && !pressed && !accentKey && !shiftOn) fill.withAlpha(min(alpha, 60)) else fill.withAlpha(alpha)
        canvas.drawRoundRect(rect, radius, radius, keyPaint)
        if (keyBorder || outlined) {
            keyPaint.style = Paint.Style.STROKE
            keyPaint.strokeWidth = context.dp(if (outlined) 1.4f else 1f)
            keyPaint.color = if (outlined) theme.accent.withAlpha(170) else theme.hint.withAlpha(140)
            canvas.drawRoundRect(rect, radius, radius, keyPaint)
            keyPaint.style = Paint.Style.FILL
        }

        val fg = if (accentKey) theme.onAccent else theme.text
        val rowH = rowHeightPx
        when (k.code) {
            Codes.SHIFT -> drawShiftIcon(canvas, rect.centerX(), rect.centerY(), rowH * 0.17f, fg, shiftOn, shiftState == ShiftState.CAPS)
            Codes.DELETE -> drawDeleteIcon(canvas, rect.centerX(), rect.centerY(), rowH * 0.17f, fg)
            Codes.ENTER -> {
                if (k.label == "↵") drawEnterIcon(canvas, rect.centerX(), rect.centerY(), rowH * 0.16f, fg)
                else if (k.label == "⌕") drawSearchIcon(canvas, rect.centerX(), rect.centerY(), rowH * 0.15f, fg)
                else drawLabel(canvas, k.label, rect, rowH * 0.27f, fg)
            }
            Codes.SPACE -> if (spaceLabel.isNotEmpty()) drawLabel(canvas, spaceLabel, rect, rowH * 0.24f, theme.hint)
            else -> {
                val multi = k.label.codePointCount(0, k.label.length) > 1
                val text = if (shiftState != ShiftState.OFF && k.isLetter) k.label.uppercase() else k.label
                val size = if (multi) rowH * 0.27f else if (k.special) rowH * 0.34f else rowH * 0.40f * textScale
                drawLabel(canvas, text, rect, size, fg)
                if (k.hint != null && page == Page.LETTERS) {
                    textPaint.textSize = rowH * 0.2f
                    textPaint.color = theme.hint
                    canvas.drawText(k.hint, rect.right - context.dp(8f), rect.top + rowH * 0.27f, textPaint)
                }
            }
        }
    }

    private fun drawLabel(canvas: Canvas, text: String, r: RectF, size: Float, color: Int) {
        textPaint.textSize = size
        textPaint.color = color
        val fm = textPaint.fontMetrics
        canvas.drawText(text, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawShiftIcon(c: Canvas, cx: Float, cy: Float, s: Float, color: Int, filled: Boolean, caps: Boolean) {
        path.reset()
        path.moveTo(cx, cy - s)
        path.lineTo(cx + s, cy)
        path.lineTo(cx + s * 0.45f, cy)
        path.lineTo(cx + s * 0.45f, cy + s * 0.9f)
        path.lineTo(cx - s * 0.45f, cy + s * 0.9f)
        path.lineTo(cx - s * 0.45f, cy)
        path.lineTo(cx - s, cy)
        path.close()
        iconPaint.color = color
        iconPaint.strokeWidth = context.dp(1.8f)
        iconPaint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        c.drawPath(path, iconPaint)
        if (caps) c.drawLine(cx - s * 0.45f, cy + s * 1.35f, cx + s * 0.45f, cy + s * 1.35f, iconPaint)
    }

    private fun drawDeleteIcon(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        path.reset()
        path.moveTo(cx - s * 1.3f, cy)
        path.lineTo(cx - s * 0.5f, cy - s * 0.85f)
        path.lineTo(cx + s * 1.2f, cy - s * 0.85f)
        path.lineTo(cx + s * 1.2f, cy + s * 0.85f)
        path.lineTo(cx - s * 0.5f, cy + s * 0.85f)
        path.close()
        iconPaint.color = color
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = context.dp(1.8f)
        c.drawPath(path, iconPaint)
        val d = s * 0.38f
        val mx = cx + s * 0.3f
        c.drawLine(mx - d, cy - d, mx + d, cy + d, iconPaint)
        c.drawLine(mx - d, cy + d, mx + d, cy - d, iconPaint)
    }

    private fun drawSearchIcon(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        iconPaint.color = color
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = context.dp(2.2f)
        iconPaint.strokeCap = Paint.Cap.ROUND
        c.drawCircle(cx - s * 0.2f, cy - s * 0.2f, s * 0.85f, iconPaint)
        c.drawLine(cx + s * 0.42f, cy + s * 0.42f, cx + s * 1.1f, cy + s * 1.1f, iconPaint)
    }

    private fun drawEnterIcon(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        iconPaint.color = color
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = context.dp(2f)
        path.reset()
        path.moveTo(cx + s, cy - s * 0.8f)
        path.lineTo(cx + s, cy + s * 0.2f)
        path.lineTo(cx - s, cy + s * 0.2f)
        c.drawPath(path, iconPaint)
        path.reset()
        path.moveTo(cx - s * 0.35f, cy - s * 0.35f)
        path.lineTo(cx - s, cy + s * 0.2f)
        path.lineTo(cx - s * 0.35f, cy + s * 0.75f)
        c.drawPath(path, iconPaint)
    }

    private fun drawTrail(canvas: Canvas) {
        for (i in 0 until ptrs.size()) {
            val p = ptrs.valueAt(i)
            if (!p.gesture || p.trail.size < 2) continue
            path.reset()
            path.moveTo(p.trail[0].x, p.trail[0].y)
            for (j in 1 until p.trail.size) path.lineTo(p.trail[j].x, p.trail[j].y)
            trailPaint.color = theme.accent.withAlpha(200)
            trailPaint.strokeWidth = context.dp(5f)
            canvas.drawPath(path, trailPaint)
        }
    }

    // Preview bubble / long-press popup ---------------------------------------------------------
    private fun popupGeometry(p: Ptr, items: List<String>): FloatArray {
        val n = items.size
        val itemW = min(context.dp(46f), (width - 2 * hPad) / n)
        val total = itemW * n
        var left = p.cell.cx - total / 2f
        left = left.coerceIn(hPad, max(hPad, width - hPad - total))
        val h = rowHeightPx * 1.05f
        val top = max(p.cell.t - h - context.dp(4f), -overflowPx)
        return floatArrayOf(left, top, itemW, h)
    }

    private fun drawPreviewAndPopups(canvas: Canvas) {
        for (i in 0 until ptrs.size()) {
            val p = ptrs.valueAt(i)
            val items = p.popupItems
            if (items != null) {
                val g = popupGeometry(p, items)
                val radius = context.dp(10f)
                rect.set(g[0], g[1], g[0] + g[2] * items.size, g[1] + g[3])
                keyPaint.style = Paint.Style.FILL
                keyPaint.color = 0xFF000000.toInt().withAlpha(70)
                canvas.drawRoundRect(rect.left, rect.top + context.dp(2f), rect.right, rect.bottom + context.dp(2f), radius, radius, keyPaint)
                keyPaint.color = theme.bubble
                canvas.drawRoundRect(rect, radius, radius, keyPaint)
                for ((idx, item) in items.withIndex()) {
                    val ir = RectF(g[0] + idx * g[2], g[1], g[0] + (idx + 1) * g[2], g[1] + g[3])
                    if (idx == p.popupIndex) {
                        keyPaint.color = theme.accent
                        val inset = context.dp(3f)
                        canvas.drawRoundRect(ir.left + inset, ir.top + inset, ir.right - inset, ir.bottom - inset, radius, radius, keyPaint)
                    }
                    drawLabel(canvas, item, ir, rowHeightPx * 0.42f, if (idx == p.popupIndex) theme.onAccent else theme.text)
                }
            } else if (showPreview && p.preview && !p.gesture) {
                val label = if (shiftState != ShiftState.OFF && p.cell.key.isLetter) p.cell.key.label.uppercase() else p.cell.key.label
                val w = max(p.cell.r - p.cell.l, context.dp(46f)) * 1.1f
                val h = rowHeightPx * 1.1f
                val left = (p.cell.cx - w / 2f).coerceIn(0f, max(0f, width - w))
                val top = max(p.cell.t - h + context.dp(6f), -overflowPx)
                rect.set(left, top, left + w, top + h)
                val radius = context.dp(10f)
                keyPaint.style = Paint.Style.FILL
                keyPaint.color = 0xFF000000.toInt().withAlpha(70)
                canvas.drawRoundRect(rect.left, rect.top + context.dp(2f), rect.right, rect.bottom + context.dp(2f), radius, radius, keyPaint)
                keyPaint.color = theme.bubble
                canvas.drawRoundRect(rect, radius, radius, keyPaint)
                drawLabel(canvas, label, rect, rowHeightPx * 0.55f * textScale, theme.text)
            }
        }
    }

    // ---- touch handling -------------------------------------------------------------------------
    private inner class Ptr(val id: Int, val cell: Cell, val downX: Float, val downY: Float) {
        var gesture = false
        var preview = false
        val trail = ArrayList<PointF>()
        var popupItems: List<String>? = null
        var popupIndex = 0
        var longFired = false
        var spaceCursor = false
        var lastCursorX = downX
        var repeat: Runnable? = null
        var longPress: Runnable? = null
        var repeatCount = 0
    }

    private val ptrs = SparseArray<Ptr>()
    private var lastShiftTap = 0L

    private fun findCell(x: Float, y: Float): Cell? {
        var best: Cell? = null
        var bestD = Float.MAX_VALUE
        for (c in cells) {
            if (c.key.code == Codes.NONE) continue
            if (c.contains(x, y)) return c
            val d = hypot(c.cx - x, c.cy - y)
            if (d < bestD) {
                bestD = d
                best = c
            }
        }
        return best
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                handleDown(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) handleMove(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                handleUp(e.getPointerId(i))
            }
            MotionEvent.ACTION_CANCEL -> clearTouchState()
        }
        return true
    }

    private fun handleDown(id: Int, x: Float, y: Float) {
        val cell = findCell(x, y) ?: return
        val key = cell.key
        val p = Ptr(id, cell, x, y)
        ptrs.put(id, p)
        listener?.onKeyDown(key)

        if (key.code == Codes.DELETE) {
            listener?.onCode(Codes.DELETE)
            startRepeat(p)
        } else {
            p.preview = key.isChar && showPreview && page == Page.LETTERS || (key.isChar && showPreview && key.label.length == 1)
            if (key.isLetter && swipeEnabled && page == Page.LETTERS) p.trail.add(PointF(x, y))
            val wantsLong = key.popups.isNotEmpty() ||
                key.code == Codes.SHIFT || key.code == Codes.SPACE ||
                key.code == Codes.LANGUAGE || key.code == Codes.EMOJI
            if (wantsLong) {
                val r = Runnable { fireLongPress(p) }
                p.longPress = r
                postDelayed(r, longPressDelay)
            }
        }
        invalidate()
    }

    private fun fireLongPress(p: Ptr) {
        if (ptrs.get(p.id) !== p || p.gesture || p.spaceCursor) return
        val key = p.cell.key
        when {
            key.popups.isNotEmpty() -> {
                val upper = shiftState != ShiftState.OFF
                p.popupItems = key.popups.map { if (upper) it.uppercase() else it }
                p.popupIndex = 0
                p.preview = false
                p.longFired = true
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            }
            key.code == Codes.SHIFT -> {
                shiftState = ShiftState.CAPS
                p.longFired = true
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            }
            else -> {
                if (listener?.onLongPressCode(key.code) == true) {
                    p.longFired = true
                    p.preview = false
                }
            }
        }
        invalidate()
    }

    private fun startRepeat(p: Ptr) {
        val r = object : Runnable {
            override fun run() {
                if (ptrs.get(p.id) !== p) return
                listener?.onCode(Codes.DELETE)
                p.repeatCount++
                val delay = when {
                    p.repeatCount < 6 -> 90L
                    p.repeatCount < 20 -> 55L
                    else -> 32L
                }
                postDelayed(this, delay)
            }
        }
        p.repeat = r
        postDelayed(r, 380L)
    }

    private fun handleMove(id: Int, x: Float, y: Float) {
        val p = ptrs.get(id) ?: return
        val key = p.cell.key

        val items = p.popupItems
        if (items != null) {
            val g = popupGeometry(p, items)
            val idx = ((x - g[0]) / g[2]).toInt().coerceIn(0, items.size - 1)
            if (idx != p.popupIndex) {
                p.popupIndex = idx
                invalidate()
            }
            return
        }

        if (key.code == Codes.SPACE) {
            val dx = x - p.lastCursorX
            if (!p.spaceCursor && abs(x - p.downX) > context.dp(18f)) {
                p.spaceCursor = true
                p.lastCursorX = x
                cancelLongPress(p)
                return
            }
            if (p.spaceCursor) {
                val step = context.dp(12f)
                if (abs(dx) >= step) {
                    val n = (dx / step).toInt()
                    listener?.onCursorMove(n)
                    p.lastCursorX += n * step
                }
            }
            return
        }

        if (key.isLetter && swipeEnabled && page == Page.LETTERS && !p.longFired) {
            if (p.trail.size < 600) p.trail.add(PointF(x, y))
            if (!p.gesture && hypot(x - p.downX, y - p.downY) > (p.cell.r - p.cell.l) * 0.9f) {
                p.gesture = true
                p.preview = false
                cancelLongPress(p)
            }
            if (p.gesture) invalidate()
        }
    }

    private fun handleUp(id: Int) {
        val p = ptrs.get(id) ?: return
        cancelTimers(p)
        ptrs.remove(id)
        val key = p.cell.key
        val items = p.popupItems
        when {
            items != null -> {
                listener?.onText(items[p.popupIndex], true)
                if (shiftState == ShiftState.ON) shiftState = ShiftState.OFF
            }
            p.gesture -> {
                if (p.trail.size >= 4) listener?.onSwipe(ArrayList(p.trail))
                if (shiftState == ShiftState.ON) shiftState = ShiftState.OFF
            }
            p.spaceCursor || p.longFired -> Unit
            else -> performKey(key)
        }
        invalidate()
    }

    private fun performKey(key: Key) {
        when (key.code) {
            Codes.NONE, Codes.DELETE -> Unit
            Codes.SHIFT -> {
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.CAPS -> ShiftState.OFF
                    shiftState == ShiftState.ON && now - lastShiftTap < 350 -> ShiftState.CAPS
                    shiftState == ShiftState.ON -> ShiftState.OFF
                    else -> ShiftState.ON
                }
                lastShiftTap = now
            }
            Codes.SYMBOLS, Codes.LETTERS, Codes.SYMBOLS2, Codes.ENTER, Codes.EMOJI, Codes.LANGUAGE, Codes.SPACE ->
                listener?.onCode(key.code)
            else -> {
                val text = if (shiftState != ShiftState.OFF && key.isLetter) key.label.uppercase() else key.label
                listener?.onText(text, false)
                if (shiftState == ShiftState.ON) shiftState = ShiftState.OFF
            }
        }
    }

    private fun cancelLongPress(p: Ptr) {
        p.longPress?.let { removeCallbacks(it) }
        p.longPress = null
    }

    private fun cancelTimers(p: Ptr) {
        cancelLongPress(p)
        p.repeat?.let { removeCallbacks(it) }
        p.repeat = null
    }

    private fun clearTouchState() {
        for (i in 0 until ptrs.size()) cancelTimers(ptrs.valueAt(i))
        ptrs.clear()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        clearTouchState()
        super.onDetachedFromWindow()
    }
}
