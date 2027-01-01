package com.example.tracereader

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

class ColorPickerDialog(
    private val context: Context,
    initialColor: Int,
    private val onPicked: (Int) -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private val hsv = FloatArray(3).also { Color.colorToHSV(initialColor, it) }
    private val presets = intArrayOf(
        0xFFFFD23F.toInt(), 0xFF7BE495.toInt(), 0xFF6EC6FF.toInt(), 0xFFFF8FAB.toInt(),
        0xFFC3A6FF.toInt(), 0xFFFFA869.toInt(), 0xFF9BF6FF.toInt(), 0xFFFFF5A5.toInt()
    )

    private lateinit var preview: View
    private lateinit var hueBar: SeekBar
    private lateinit var satBar: SeekBar
    private lateinit var valBar: SeekBar

    fun show() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }

        preview = View(context).apply { background = swatch(current(), false) }
        root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        presets.toList().chunked(4).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { c ->
                val swatchView = View(context).apply {
                    background = swatch(c, true)
                    setOnClickListener {
                        Color.colorToHSV(c, hsv)
                        syncBars()
                        refresh()
                    }
                }
                row.addView(
                    swatchView,
                    LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                        setMargins(dp(4), dp(8), dp(4), dp(8))
                    }
                )
            }
            root.addView(row)
        }

        hueBar = bar(360, hsv[0].toInt()) { hsv[0] = it.toFloat(); refresh() }
        satBar = bar(100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f; refresh() }
        valBar = bar(100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f; refresh() }

        root.addView(label("Hue"))
        root.addView(hueBar)
        root.addView(label("Saturation"))
        root.addView(satBar)
        root.addView(label("Brightness"))
        root.addView(valBar)

        AlertDialog.Builder(context)
            .setTitle("Highlight color")
            .setView(root)
            .setPositiveButton("Save") { _, _ -> onPicked(current()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun current(): Int = Color.HSVToColor(hsv)

    private fun refresh() {
        preview.background = swatch(current(), false)
    }

    private fun syncBars() {
        hueBar.progress = hsv[0].toInt()
        satBar.progress = (hsv[1] * 100).toInt()
        valBar.progress = (hsv[2] * 100).toInt()
    }

    private fun swatch(c: Int, oval: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(c)
        }

    private fun bar(limit: Int, progress: Int, onChange: (Int) -> Unit): SeekBar =
        SeekBar(context).apply {
            max = limit
            this.progress = progress
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) onChange(value)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

    private fun label(t: String): TextView =
        TextView(context).apply {
            text = t
            setPadding(0, dp(8), 0, 0)
        }

    private fun dp(v: Int): Int = (v * density).toInt()
}
