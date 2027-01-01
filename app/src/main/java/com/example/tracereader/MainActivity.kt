package com.example.tracereader

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

private val BG = Color.parseColor("#F2F4F7")
private val CARD = Color.WHITE
private val INK = Color.parseColor("#1D1A15")
private val MUTED = Color.parseColor("#6B7280")
private val LINE = Color.parseColor("#E5E7EB")
private val ACCENT = Color.parseColor("#22A447")
private val ACCENT_SOFT = Color.parseColor("#E7F6EC")
private val WARN = Color.parseColor("#B45309")
private val CHIP = Color.parseColor("#EEF0F3")

class MainActivity : Activity() {

    private lateinit var settings: SettingsStore
    private lateinit var renderer: HighlightRenderer
    private lateinit var preview: PreviewView
    private lateinit var status: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        renderer = HighlightRenderer(this, settings)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(48), dp(20), dp(32))
        }

        // Title
        root.addView(TextView(this).apply {
            text = "ReaDHD"
            textSize = 30f
            setTextColor(INK)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        root.addView(TextView(this).apply {
            text = "Fidget highlighting for reading apps"
            textSize = 14f
            setTextColor(MUTED)
        }, matchWrap(0, 4))

        // Service status
        root.addView(heading("Service"))
        val serviceCard = card()
        status = TextView(this).apply { textSize = 15f }
        serviceCard.addView(status, matchWrap(8, 8))
        serviceCard.addView(button("Open accessibility settings", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, matchWrap(0, 4))
        serviceCard.addView(TextView(this).apply {
            text = "On Android 13+/14+, sideloaded apps need App Info, then ⋮, then " +
                "Allow restricted settings, before you can turn on Accessibility."
            textSize = 12f
            setTextColor(MUTED)
        }, matchWrap(8, 4))
        root.addView(serviceCard, matchWrap(0, 4))

        // Appearance
        root.addView(heading("Appearance"))
        val look = card()
        preview = PreviewView(this, renderer)
        look.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        val styles = HighlightStyle.values()
        look.addView(row("Style", spinner(styles.map { it.label }, styles.indexOf(settings.style)) { i ->
            if (styles[i] != settings.style) {
                settings.style = styles[i]
                refreshPreview()
            }
        }))
        look.addView(rule())
        look.addView(row("Random colour for every word", toggle(settings.allRandomizer) { on ->
            settings.allRandomizer = on
        }))
        look.addView(rule())
        look.addView(button("Pick colour", primary = false) {
            ColorPickerDialog(this, settings.highlightColor) { picked ->
                settings.highlightColor = picked
                refreshPreview()
            }.show()
        }, matchWrap(8, 4))
        look.addView(button("Random colour", primary = false) {
            settings.highlightColor = SettingsStore.randomHighlightColor()
            refreshPreview()
        }, matchWrap(4, 4))
        root.addView(look, matchWrap(0, 4))

        // Gestures
        root.addView(heading("Gestures"))
        val gestures = card()
        gestures.addView(row("Tap through to open links and buttons",
            toggle(settings.replayTaps) { settings.replayTaps = it }))
        gestures.addView(rule())
        gestures.addView(row("Swipe up and down to scroll",
            toggle(settings.replaySwipes) { settings.replaySwipes = it }))
        gestures.addView(rule())
        gestures.addView(row("Highlight the word above the finger",
            toggle(settings.highlightAbove) { settings.highlightAbove = it }))
        root.addView(gestures, matchWrap(0, 4))

        // Feedback
        root.addView(heading("Feedback"))
        val feedback = card()
        feedback.addView(row("Vibrate on each word",
            toggle(settings.vibrateOnWord) { settings.vibrateOnWord = it }))
        feedback.addView(chanceRow("Vibration chance", settings.vibrateChance) { settings.vibrateChance = it })
        feedback.addView(rule())
        feedback.addView(row("Sound on each word",
            toggle(settings.soundOnWord) { settings.soundOnWord = it }))
        feedback.addView(chanceRow("Sound chance", settings.soundChance) { settings.soundChance = it })
        val sounds = SoundType.values()
        feedback.addView(row("Sound", spinner(sounds.map { it.label }, sounds.indexOf(settings.soundType)) { i ->
            if (sounds[i] != settings.soundType) settings.soundType = sounds[i]
        }))
        root.addView(feedback, matchWrap(0, 4))

        // Reading apps
        root.addView(heading("Reading apps"))
        val apps = card()
        apps.addView(TextView(this).apply {
            text = "Tap an app to turn highlighting on or off in it."
            textSize = 13f
            setTextColor(MUTED)
        }, matchWrap(4, 8))
        appGrid(apps)
        root.addView(apps, matchWrap(0, 4))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(BG)
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onDestroy() {
        renderer.release()
        super.onDestroy()
    }

    // ---- Building blocks ----

    private fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeWidth: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            if (stroke != 0) setStroke(dp(strokeWidth), stroke)
        }

    private fun matchWrap(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    private fun heading(title: String): TextView = TextView(this).apply {
        text = title.uppercase()
        textSize = 12f
        setTextColor(MUTED)
        letterSpacing = 0.08f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(4), dp(22), 0, dp(8))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(6), dp(16), dp(10))
        background = rounded(CARD, 18f)
    }

    private fun rule(): View = View(this).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun row(title: String, control: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, dp(10))
        addView(TextView(this@MainActivity).apply {
            text = title
            textSize = 15f
            setTextColor(INK)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(control)
    }

    private fun toggle(checked: Boolean, onChange: (Boolean) -> Unit): Switch = Switch(this).apply {
        isChecked = checked
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    private fun spinner(items: List<String>, selected: Int, onPick: (Int) -> Unit): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                onPick(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) Color.WHITE else INK)
        background = rounded(if (primary) ACCENT else CHIP, 12f)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnClickListener { onClick() }
    }

    private fun chanceRow(title: String, initial: Int, save: (Int) -> Unit): LinearLayout {
        val label = TextView(this).apply {
            text = "$title  $initial%"
            textSize = 13f
            setTextColor(MUTED)
        }
        val bar = SeekBar(this).apply {
            max = 100
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    label.text = "$title  $value%"
                    if (fromUser) save(value)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(8))
            addView(label)
            addView(bar)
        }
    }

    // ---- App grid: tap an icon to select it ----

    private fun appGrid(parent: LinearLayout) {
        val selected = HashSet(settings.readingApps)
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }

        apps.chunked(4).forEach { chunk ->
            val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (pkg, name) ->
                rowView.addView(appTile(pkg, name, selected))
            }
            // Empty slots keep the last row the same width as the others
            repeat(4 - chunk.size) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
            }
            parent.addView(rowView)
        }
    }

    private fun appTile(pkg: String, name: String, selected: MutableSet<String>): LinearLayout {
        val icon = try {
            packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            null
        }

        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
        }

        val img = ImageView(this).apply {
            setImageDrawable(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        tile.addView(img, LinearLayout.LayoutParams(dp(46), dp(46)))

        val lbl = TextView(this).apply {
            text = name
            textSize = 11f
            setTextColor(INK)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        tile.addView(lbl, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        fun paint(on: Boolean) {
            tile.background = if (on) {
                rounded(ACCENT_SOFT, 14f, ACCENT, 2f)
            } else {
                rounded(CARD, 14f)
            }
            lbl.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }

        paint(pkg in selected)
        tile.setOnClickListener {
            val on = pkg !in selected
            if (on) selected.add(pkg) else selected.remove(pkg)
            settings.readingApps = selected
            paint(on)
        }
        return tile
    }

    // ---- Status and preview ----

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
            "● ReaDHD is on"
        } else {
            "ReaDHD is off. Turn it on under Accessibility."
        }
        status.setTextColor(if (on) ACCENT else WARN)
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
