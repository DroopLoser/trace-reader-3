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

// The view fills its window. The tag sits on the right edge, at topPx when expanded.
class SideTag(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val visibleW = 14f * density
    private val tagH = 56f * density
    private val pad = 16f * density
    // Equal spacing: play | gap | divider | gap | gear
    private val gap = 12f * density
    private val gearR = tagH * 0.25f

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

    private fun textWidth(): Float = textPaint.measureText("play")

    // Padding, word, gap, divider, gap, gear, padding
    private fun expandedWidth(): Float = pad + textWidth() + gap + gap + 2f * gearR + pad

    private fun tagWidth(): Float = if (expanded) expandedWidth() else visibleW

    private fun tagTop(): Float = if (expanded) topPx else 0f

    // Positions measured from the tag's left edge
    private fun dividerX(left: Float): Float = left + pad + textWidth() + gap

    private fun gearCx(left: Float): Float = dividerX(left) + gap + gearR

    // True if (x, y), in window coordinates, lands on the tag
    fun isInsideTag(x: Float, y: Float): Boolean {
        val left = width - tagWidth()
        val top = tagTop()
        return x >= left && y >= top && y <= top + tagH
    }

    // True if x, in window coordinates, is on the gear side of the divider
    fun isOnGear(x: Float): Boolean {
        val left = width - tagWidth()
        return x >= dividerX(left)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val tagW = tagWidth()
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
            canvas.drawText("play", left + pad, baseline, textPaint)

            // Divider and gear, each one gap apart
            val dx = dividerX(left)
            canvas.drawLine(dx, tagH * 0.25f, dx, tagH * 0.75f, inkPaint)
            drawGear(canvas, gearCx(left), tagH / 2f, gearR)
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
