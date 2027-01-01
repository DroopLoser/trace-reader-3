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

// Chamfered shape. The right edge sits on the screen edge.
private fun tagPath(left: Float, w: Float, h: Float, cut: Float): Path = Path().apply {
    moveTo(left + cut, 0f)
    lineTo(left + w, 0f)
    lineTo(left + w, h)
    lineTo(left + cut, h)
    lineTo(left, h - cut)
    lineTo(left, cut)
    close()
}

// One view for both states. Collapsed, only the rightmost sliver is drawn.
// Expanded, the whole tag is drawn. The window grows leftward from the same edge.
class SideTag(context: Context) : View(context) {

    // Visible width of the collapsed sliver, in dp. Increase it to show more of the tab.
    private val visibleDp = 14f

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

    private val density = resources.displayMetrics.density
    private val visibleW = visibleDp * density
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

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val tagW = if (expanded) w else visibleW
        val left = w - tagW
        val cut = if (expanded) h * 0.25f else visibleW * 0.9f
        canvas.drawPath(tagPath(left, tagW, h, cut), bgPaint)
        if (!expanded) return

        // "play": green when highlighting is on, dimmed when off
        textPaint.color = if (highlightOn) TAG_ON else TAG_DIM
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText("play", left + 16f * density, baseline, textPaint)

        // Divider and gear
        val gearZone = 50f * density
        val zoneLeft = w - gearZone
        canvas.drawLine(zoneLeft, h * 0.25f, zoneLeft, h * 0.75f, inkPaint)
        drawGear(canvas, zoneLeft + gearZone / 2f, h / 2f, h * 0.25f)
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
