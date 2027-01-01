package com.example.tracereader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View

private const val TAG_BG = 0xFFC8D0DA.toInt()
private const val TAG_INK = 0xFF000000.toInt()
private const val TAG_ON = 0xFF22A447.toInt()
private const val TAG_DIM = 0xFF8A909A.toInt()

private fun tagPath(left: Float, w: Float, h: Float, cut: Float): Path = Path().apply {
    moveTo(left + cut, 0f)
    lineTo(left + w, 0f)
    lineTo(left + w, h)
    lineTo(left + cut, h)
    lineTo(left, h - cut)
    lineTo(left, cut)
    close()
}

// The view fills its window. The tag is drawn at topPx on the right edge.
// Collapsed: a thin sliver. Expanded: the full tag.
class SideTag(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val visibleW = 14f * density
    private val expandedW = 150f * density
    private val tagH = 56f * density
    private val gearZone = 50f * density

    var expanded = false
        set(value) {
            field = value
            invalidate()
        }

    var highlightOn = false
        set(value) {
            field = value
            invalidate()
        }

    var topPx = 0f
        set(value) {
            field = value
            invalidate()
        }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TAG_BG }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TAG_INK
        strokeWidth = 2f * density
    }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TAG_BG }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSize = 22f * density
    }

    init {
        contentDescription = "Highlight and settings"
    }

    // True if (x, y), in window coordinates, lands on the tag
    // Vertical offset of the tag inside the window: the window itself when collapsed,
    // or topPx when the window covers the full screen
    private fun tagTop(): Float = if (expanded) topPx else 0f

    // True if (x, y), in window coordinates, lands on the tag
    // True if x, in window coordinates, is on the gear part of the open tag
    
    
    fun isInsideTag(x: Float, y: Float): Boolean {
        val left = width - (if (expanded) expandedW else visibleW)
        val top = tagTop()
        return x >= left && y >= top && y <= top + tagH
    }
    fun isOnGear(x: Float): Boolean = x >= width - gearZone
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val tagW = if (expanded) expandedW else visibleW
        val left = w - tagW
        val cut = if (expanded) tagH * 0.25f else visibleW * 0.9f

        canvas.save()
        canvas.translate(0f, tagTop())
        canvas.drawPath(tagPath(left, tagW, tagH, cut), bgPaint)
        if (expanded) {
            // "play": green when highlighting is on, dimmed when off
            textPaint.color = if (highlightOn) TAG_ON else TAG_DIM
            val fm = textPaint.fontMetrics
            val baseline = tagH / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText("play", left + 16f * density, baseline, textPaint)

            // Divider and gear
            val zoneLeft = w - gearZone
            canvas.drawLine(zoneLeft, tagH * 0.25f, zoneLeft, tagH * 0.75f, inkPaint)
            drawGear(canvas, zoneLeft + gearZone / 2f, tagH / 2f, tagH * 0.25f)
        }
        canvas.restore()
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
}
