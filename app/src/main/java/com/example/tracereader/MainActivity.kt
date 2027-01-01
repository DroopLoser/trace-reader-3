package com.example.tracereader

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var settings: SettingsStore
    private lateinit var renderer: HighlightRenderer
    private lateinit var preview: PreviewView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        renderer = HighlightRenderer(this, settings)

        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        fun header(t: String): TextView = TextView(this).apply {
            text = t
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(24), 0, dp(4))
        }

        fun chanceRow(name: String, initial: Int, save: (Int) -> Unit): LinearLayout {
            val label = TextView(this).apply {
                text = "$name: $initial%"
                textSize = 13f
            }
            val bar = SeekBar(this).apply {
                max = 100
                progress = initial
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                        label.text = "$name: $value%"
                        if (fromUser) save(value)
                    }

                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label)
                addView(bar)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(48), dp(20), dp(32))
        }

        // Service status
        status = TextView(this).apply { textSize = 15f }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "1. Turn on Trace Reader under Accessibility.\n" +
                "2. Tick the apps where highlighting should work.\n\n" +
                "On Android 13+/14+, sideloaded APKs need App Info, then ⋮, then " +
                "Allow restricted settings, before you can turn on Accessibility."
            textSize = 13f
        })
        root.addView(Button(this).apply {
            text = "Open accessibility settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        // Style and color
        root.addView(header("Style & color"))
        preview = PreviewView(this, renderer)
        root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        val styles = HighlightStyle.values()
        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                styles.map { it.label }
            )
            setSelection(styles.indexOf(settings.style))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (styles[position] != settings.style) {
                        settings.style = styles[position]
                        refreshPreview()
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        })

        root.addView(Button(this).apply {
            text = "Pick color"
            setOnClickListener {
                ColorPickerDialog(this@MainActivity, settings.highlightColor) { picked ->
                    settings.highlightColor = picked
                    refreshPreview()
                }.show()
            }
        })

        root.addView(Button(this).apply {
            text = "Random color"
            setOnClickListener {
                settings.highlightColor = SettingsStore.randomHighlightColor()
                refreshPreview()
            }
        })

        root.addView(Switch(this).apply {
            text = "New random color for every word"
            isChecked = settings.allRandomizer
            setOnCheckedChangeListener { _, on -> settings.allRandomizer = on }
        })

        // Gesture behavior
        root.addView(header("Gestures"))
        root.addView(CheckBox(this).apply {
            text = "Tap through to open links & buttons"
            isChecked = settings.replayTaps
            setOnCheckedChangeListener { _, on -> settings.replayTaps = on }
        })
        root.addView(CheckBox(this).apply {
            text = "Swipe up/down to scroll"
            isChecked = settings.replaySwipes
            setOnCheckedChangeListener { _, on -> settings.replaySwipes = on }
        })
        root.addView(CheckBox(this).apply {
            text = "Highlight the word above the finger"
            isChecked = settings.highlightAbove
            setOnCheckedChangeListener { _, on -> settings.highlightAbove = on }
        })

                // Feedback
        // Feedback
        root.addView(header("Feedback"))
        root.addView(Switch(this).apply {
            text = "Vibrate on each word"
            isChecked = settings.vibrateOnWord
            setOnCheckedChangeListener { _, on -> settings.vibrateOnWord = on }
        })
        root.addView(chanceRow("Vibration chance", settings.vibrateChance) { settings.vibrateChance = it })
        root.addView(Switch(this).apply {
            text = "Sound on each word"
            isChecked = settings.soundOnWord
            setOnCheckedChangeListener { _, on -> settings.soundOnWord = on }
        })
        root.addView(chanceRow("Sound chance", settings.soundChance) { settings.soundChance = it })

        val soundTypes = SoundType.values()
        root.addView(TextView(this).apply { text = "Sound"; textSize = 13f; setPadding(0, dp(8), 0, 0) })
        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                soundTypes.map { it.label }
            )
            setSelection(soundTypes.indexOf(settings.soundType))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (soundTypes[position] != settings.soundType) settings.soundType = soundTypes[position]
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        })

        // Reading apps
        root.addView(header("Reading apps"))
        val selected = HashSet(settings.readingApps)
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
            .forEach { (pkg, label) ->
                root.addView(CheckBox(this).apply {
                    text = "$label\n$pkg"
                    isChecked = pkg in selected
                    setOnCheckedChangeListener { _, on ->
                        if (on) selected.add(pkg) else selected.remove(pkg)
                        settings.readingApps = selected
                    }
                })
            }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onDestroy() {
        renderer.release()
        super.onDestroy()
    }

    private fun refreshPreview() {
        renderer.reload()
        preview.invalidate()
    }

    private fun updateStatus() {
        val me = ComponentName(this, ReaderAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val on = enabled.split(':').any { it.equals(me, ignoreCase = true) }
        status.text = if (on) {
            "Service: ON"
        } else {
            "Service: OFF. Turn on Trace Reader under Accessibility."
        }
    }
}

// Sample words drawn with the same renderer the overlay uses
private class PreviewView(context: Context, private val renderer: HighlightRenderer) : View(context) {

    private val density = resources.displayMetrics.density
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1D1A15.toInt()
        textSize = 15f * density
    }
    private val rect = RectF()
    private val words = listOf("Trace", "Reader", "Highlight")

    override fun onDraw(canvas: Canvas) {
        var x = 16f * density
        val h = text.textSize * 2f
        val cy = height / 2f
        for (word in words) {
            val w = text.measureText(word) + 20f * density
            rect.set(x, cy - h / 2f, x + w, cy + h / 2f)
            renderer.draw(canvas, rect)
            canvas.drawText(word, x + 10f * density, cy + text.textSize / 3f, text)
            x += w + 10f * density
        }
    }
}
