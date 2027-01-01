package com.example.tracereader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

// Colours from the reference design
private const val TAG_BG = 0xFFC8D0DA.toInt()
private const val TAG_INK = 0xFF000000.toInt()
private const val TAG_ON = 0xFF22A447.toInt()
private const val TAG_DIM = 0xFF8A909A.toInt()

// Left corners are cut diagonally. The right side stays flush with the screen edge.
private fun tagPath(w: Float, h: Float, cut: Float): Path = Path().apply {
    moveTo(cut, 0f)
    lineTo(w, 0f)
    lineTo(w, h)
    lineTo(cut, h)
    lineTo(0f, h - cut)
    lineTo(0f, cut)
    close()
}

// Narrow edge that peeks from the right side. Tap to open the menu.
class EdgeTab(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TAG_BG }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawPath(tagPath(w, h, minOf(w, h * 0.25f)), paint)
    }
}

// Expanded menu: "play" (highlight toggle) | divider | gear (settings)
class MenuTag(
    context: Context,
    private val onHighlight: () -> Unit,
    private val onSettings: () -> Unit
) : View(context) {

    var highlightOn = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TAG_BG }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSize = 22f * density
    }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TAG_INK
        strokeWidth = 2f * density
    }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TAG_BG }

    // Width of the area on the right that holds the divider and gear
    private fun gearZone(): Float = height * 0.9f

    init {
        contentDescription = "Highlight and settings"
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawPath(tagPath(w, h, h * 0.25f), bgPaint)

        // "play": green when highlighting is on, dimmed when off
        textPaint.color = if (highlightOn) TAG_ON else TAG_DIM
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText("play", 16f * density, baseline, textPaint)

        // Divider and gear on the right
        val zoneLeft = w - gearZone()
        canvas.drawLine(zoneLeft, h * 0.25f, zoneLeft, h * 0.75f, inkPaint)
        drawGear(canvas, zoneLeft + gearZone() / 2f, h / 2f, h * 0.25f)
    }

    // Eight rectangular teeth around a solid body, with a small hole in the middle
    private fun drawGear(canvas: Canvas, cx: Float, cy: Float, outer: Float) {
        val tooth = outer * 0.38f
        val toothW = outer * 0.34f
        for (i in 0 until 8) {
            canvas.save()
            canvas.rotate(i * 45f, cx, cy)
            canvas.drawRect(cx - toothW / 2f, cy - outer, cx + toothW / 2f, cy - outer + tooth, inkPaint)
            canvas.restore()
        }
        canvas.drawCircle(cx, cy, outer * 0.72f, inkPaint)
        canvas.drawCircle(cx, cy, outer * 0.3f, holePaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            if (e.x >= width - gearZone()) onSettings() else onHighlight()
        }
        return true
    }
}
