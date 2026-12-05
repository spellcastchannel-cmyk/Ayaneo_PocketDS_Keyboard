package com.vibecoded.bottomkeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.SparseArray
import android.util.SparseBooleanArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

private class Palette(
    val bg: Int,
    val key: Int,
    val special: Int,
    val pressed: Int,
    val text: Int,
    val accent: Int,
    val accentText: Int,
    val popup: Int
)

private val LightPalette = Palette(
    bg = Color.parseColor("#D3D7DE"),
    key = Color.parseColor("#FFFFFF"),
    special = Color.parseColor("#B7BDC8"),
    pressed = Color.parseColor("#8E98AB"),
    text = Color.parseColor("#14171C"),
    accent = Color.parseColor("#2F6BFF"),
    accentText = Color.parseColor("#FFFFFF"),
    popup = Color.parseColor("#FFFFFF")
)

private val DarkPalette = Palette(
    bg = Color.parseColor("#121418"),
    key = Color.parseColor("#2A2E36"),
    special = Color.parseColor("#3B404A"),
    pressed = Color.parseColor("#5A6270"),
    text = Color.parseColor("#ECEEF2"),
    accent = Color.parseColor("#4F86FF"),
    accentText = Color.parseColor("#FFFFFF"),
    popup = Color.parseColor("#4A505C")
)

/**
 * A fully custom-drawn keyboard. It stretches to whatever size it is given, supports several
 * fingers at once, shows a pop-up over the pressed key and auto-repeats Backspace / arrows.
 *
 * It is "dumb": the service owns all state (layer, shift, ctrl, alt) and pushes it in via
 * [setState]; taps go back out through [Listener].
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        fun onKeyTapped(key: Key)
    }

    var listener: Listener? = null
    var hapticsEnabled: Boolean = true
    var previewEnabled: Boolean = true

    var dark: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var layer = Layer.LETTERS
    private var shift = ModState.OFF
    private var ctrl = ModState.OFF
    private var alt = ModState.OFF

    private class Placed(val key: Key, val rect: RectF)

    private var placed: List<Placed> = emptyList()
    private var layoutDirty = true
    private var gap = 0f

    // Touch tracking: pointer id -> key currently under that finger.
    private val pointers = SparseArray<Placed?>()
    private val firedOnDown = SparseBooleanArray()
    private var repeatPointerId = -1
    private var repeatKey: Key? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val popupRect = RectF()

    fun setState(layer: Layer, shift: ModState, ctrl: ModState, alt: ModState) {
        if (this.layer != layer) {
            this.layer = layer
            layoutDirty = true
        }
        this.shift = shift
        this.ctrl = ctrl
        this.alt = alt
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutDirty = true
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- layout

    private fun computeLayout() {
        layoutDirty = false
        pointers.clear()
        firedOnDown.clear()
        stopRepeat()
        gap = 4f * resources.displayMetrics.density

        val result = ArrayList<Placed>()
        val rows = KeyboardLayouts.rows(layer)
        if (width > 0 && height > 0) {
            val rowHeight = height.toFloat() / rows.size
            for ((r, row) in rows.withIndex()) {
                var total = 0f
                for (k in row) total += k.weight
                var x = 0f
                for (k in row) {
                    val w = width * k.weight / total
                    if (k.kind != KeyKind.SPACER) {
                        result.add(
                            Placed(
                                k,
                                RectF(
                                    x + gap / 2f,
                                    r * rowHeight + gap / 2f,
                                    x + w - gap / 2f,
                                    (r + 1) * rowHeight - gap / 2f
                                )
                            )
                        )
                    }
                    x += w
                }
            }
        }
        placed = result
    }

    /** Hit test with the gaps between keys counted as part of the key, so there are no dead zones. */
    private fun keyAt(x: Float, y: Float): Placed? {
        val slop = gap / 2f
        for (p in placed) {
            val r = p.rect
            if (x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop) {
                return p
            }
        }
        return null
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (layoutDirty) computeLayout()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val p = keyAt(e.getX(i), e.getY(i))
                pointers.put(id, p)
                if (p != null) {
                    if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (p.key.repeat) {
                        firedOnDown.put(id, true)
                        listener?.onKeyTapped(p.key)
                        startRepeat(id, p.key)
                    }
                }
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    val p = keyAt(e.getX(i), e.getY(i))
                    if (p !== pointers.get(id)) {
                        pointers.put(id, p)
                        if (repeatPointerId == id) stopRepeat()
                        invalidate()
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val alreadyFired = firedOnDown.get(id)
                val target = keyAt(e.getX(i), e.getY(i))
                pointers.remove(id)
                firedOnDown.delete(id)
                if (repeatPointerId == id) stopRepeat()
                // Keys fire on release, using whatever key the finger ended on (lets you slide to correct).
                if (!alreadyFired && target != null) listener?.onKeyTapped(target.key)
                invalidate()
            }

            MotionEvent.ACTION_CANCEL -> {
                pointers.clear()
                firedOnDown.clear()
                stopRepeat()
                invalidate()
            }
        }
        return true
    }

    private val repeatRunnable = object : Runnable {
        override fun run() {
            val k = repeatKey ?: return
            listener?.onKeyTapped(k)
            postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    private fun startRepeat(pointerId: Int, key: Key) {
        stopRepeat()
        repeatPointerId = pointerId
        repeatKey = key
        postDelayed(repeatRunnable, REPEAT_DELAY_MS)
    }

    private fun stopRepeat() {
        removeCallbacks(repeatRunnable)
        repeatKey = null
        repeatPointerId = -1
    }

    // ---------------------------------------------------------------- drawing

    private fun isDown(p: Placed): Boolean {
        for (i in 0 until pointers.size()) {
            if (pointers.valueAt(i) === p) return true
        }
        return false
    }

    private fun stateOf(k: Key): ModState = when (k.kind) {
        KeyKind.SHIFT -> shift
        KeyKind.CTRL -> ctrl
        KeyKind.ALT -> alt
        else -> ModState.OFF
    }

    private fun labelFor(k: Key): String {
        val isLetter = k.kind == KeyKind.CHAR && k.label.length == 1 && k.label[0].isLetter()
        return if (isLetter && shift != ModState.OFF) k.label.uppercase() else k.label
    }

    override fun onDraw(canvas: Canvas) {
        if (layoutDirty) computeLayout()
        val pal = if (dark) DarkPalette else LightPalette
        canvas.drawColor(pal.bg)

        val radius = gap * 2.2f
        for (p in placed) {
            val k = p.key
            val state = stateOf(k)
            val active = state != ModState.OFF
            val down = isDown(p)

            fillPaint.color = when {
                down -> pal.pressed
                active -> pal.accent
                k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE -> pal.key
                else -> pal.special
            }
            canvas.drawRoundRect(p.rect, radius, radius, fillPaint)

            val fg = if (active && !down) pal.accentText else pal.text
            if (k.icon != KeyIcon.NONE) {
                drawIcon(canvas, k.icon, p.rect, fg, state)
            } else if (k.label.isNotEmpty()) {
                drawLabel(canvas, labelFor(k), p.rect, fg)
                if (state == ModState.LOCK) {
                    // Small bar under the label = locked.
                    fillPaint.color = fg
                    val w = p.rect.width() * 0.22f
                    val y = p.rect.bottom - p.rect.height() * 0.16f
                    canvas.drawRoundRect(
                        p.rect.centerX() - w, y - gap / 2f, p.rect.centerX() + w, y + gap / 2f,
                        gap / 2f, gap / 2f, fillPaint
                    )
                }
            }
        }

        if (previewEnabled) {
            for (i in 0 until pointers.size()) {
                val p = pointers.valueAt(i) ?: continue
                if (p.key.kind == KeyKind.CHAR) drawPreview(canvas, p, pal)
            }
        }
    }

    private fun drawLabel(c: Canvas, label: String, r: RectF, color: Int) {
        textPaint.color = color
        val size = r.height() * (if (label.length == 1) 0.42f else 0.30f)
        textPaint.textSize = size
        val maxWidth = r.width() * 0.88f
        val measured = textPaint.measureText(label)
        if (measured > maxWidth) textPaint.textSize = size * maxWidth / measured
        val fm = textPaint.fontMetrics
        c.drawText(label, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawPreview(c: Canvas, p: Placed, pal: Palette) {
        val w = p.rect.width() * 1.4f
        val h = p.rect.height() * 1.25f
        val left = (p.rect.centerX() - w / 2f).coerceIn(0f, maxOf(0f, width - w))
        val top = maxOf(0f, p.rect.top - h - gap)
        popupRect.set(left, top, left + w, top + h)
        fillPaint.color = pal.popup
        c.drawRoundRect(popupRect, gap * 3f, gap * 3f, fillPaint)
        textPaint.color = pal.text
        textPaint.textSize = h * 0.55f
        val fm = textPaint.fontMetrics
        c.drawText(labelFor(p.key), popupRect.centerX(), popupRect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawIcon(c: Canvas, icon: KeyIcon, r: RectF, color: Int, state: ModState) {
        val cx = r.centerX()
        val cy = r.centerY()
        val s = minOf(r.height(), r.width()) * 0.2f // half-size unit of the glyph
        strokePaint.color = color
        strokePaint.strokeWidth = maxOf(2f, s * 0.24f)
        fillPaint.color = color

        when (icon) {
            KeyIcon.LEFT -> drawArrow(c, cx, cy, s, 180f)
            KeyIcon.RIGHT -> drawArrow(c, cx, cy, s, 0f)
            KeyIcon.UP -> drawArrow(c, cx, cy, s, 270f)
            KeyIcon.DOWN -> drawArrow(c, cx, cy, s, 90f)

            KeyIcon.BACKSPACE -> {
                path.reset()
                path.moveTo(cx - s * 1.3f, cy)
                path.lineTo(cx - s * 0.5f, cy - s * 0.8f)
                path.lineTo(cx + s * 1.2f, cy - s * 0.8f)
                path.lineTo(cx + s * 1.2f, cy + s * 0.8f)
                path.lineTo(cx - s * 0.5f, cy + s * 0.8f)
                path.close()
                c.drawPath(path, strokePaint)
                c.drawLine(cx - s * 0.1f, cy - s * 0.35f, cx + s * 0.7f, cy + s * 0.35f, strokePaint)
                c.drawLine(cx + s * 0.7f, cy - s * 0.35f, cx - s * 0.1f, cy + s * 0.35f, strokePaint)
            }

            KeyIcon.SHIFT -> {
                path.reset()
                path.moveTo(cx, cy - s * 1.1f)
                path.lineTo(cx + s, cy - s * 0.05f)
                path.lineTo(cx + s * 0.45f, cy - s * 0.05f)
                path.lineTo(cx + s * 0.45f, cy + s * 0.9f)
                path.lineTo(cx - s * 0.45f, cy + s * 0.9f)
                path.lineTo(cx - s * 0.45f, cy - s * 0.05f)
                path.lineTo(cx - s, cy - s * 0.05f)
                path.close()
                c.drawPath(path, if (state != ModState.OFF) fillPaint else strokePaint)
                if (state == ModState.LOCK) {
                    c.drawLine(cx - s * 0.45f, cy + s * 1.3f, cx + s * 0.45f, cy + s * 1.3f, strokePaint)
                }
            }

            KeyIcon.ENTER -> {
                path.reset()
                path.moveTo(cx + s * 1.1f, cy - s * 0.8f)
                path.lineTo(cx + s * 1.1f, cy + s * 0.2f)
                path.lineTo(cx - s * 0.9f, cy + s * 0.2f)
                c.drawPath(path, strokePaint)
                c.drawLine(cx - s * 0.9f, cy + s * 0.2f, cx - s * 0.2f, cy - s * 0.45f, strokePaint)
                c.drawLine(cx - s * 0.9f, cy + s * 0.2f, cx - s * 0.2f, cy + s * 0.85f, strokePaint)
            }

            KeyIcon.HIDE -> {
                path.reset()
                path.moveTo(cx - s, cy - s * 0.4f)
                path.lineTo(cx, cy + s * 0.5f)
                path.lineTo(cx + s, cy - s * 0.4f)
                c.drawPath(path, strokePaint)
            }

            KeyIcon.NONE -> Unit
        }
    }

    /** Draws a right-pointing arrow rotated by [degrees] around its centre. */
    private fun drawArrow(c: Canvas, cx: Float, cy: Float, s: Float, degrees: Float) {
        c.save()
        c.translate(cx, cy)
        c.rotate(degrees)
        c.drawLine(-s, 0f, s, 0f, strokePaint)
        c.drawLine(s, 0f, s * 0.35f, -s * 0.6f, strokePaint)
        c.drawLine(s, 0f, s * 0.35f, s * 0.6f, strokePaint)
        c.restore()
    }

    companion object {
        private const val REPEAT_DELAY_MS = 380L
        private const val REPEAT_INTERVAL_MS = 45L
    }
}
