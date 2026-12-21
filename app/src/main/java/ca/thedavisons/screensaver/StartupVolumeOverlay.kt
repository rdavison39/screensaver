package ca.thedavisons.screensaver

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Temporary TV-sized status card. It does not pause or intercept the slideshow. */
internal class StartupVolumeOverlay(private val parent: FrameLayout) {
    private val density = parent.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density + 0.5f).toInt()
    private var card: LinearLayout? = null
    private var currentText: TextView? = null
    private var targetText: TextView? = null
    private var meter: VolumeMeter? = null

    fun update(progress: StartupVolumeProgress?) {
        if (progress == null) {
            if (card != null) Log.i("ScreenSaverVolume", "OverlayDismissed")
            card?.let(parent::removeView)
            card = null
            currentText = null
            targetText = null
            meter = null
            return
        }
        if (card == null) {
            createCard()
            Log.i("ScreenSaverVolume", "OverlayShown target=${progress.target} current=${progress.current} min=${progress.minimum} max=${progress.maximum}")
        }
        targetText?.text = progress.target.toString()
        currentText?.text = progress.current.toString()
        meter?.progress = progress
        Log.i("ScreenSaverVolume", "OverlayUpdated target=${progress.target} current=${progress.current}")
        card?.contentDescription = "Adjusting volume. Target ${progress.target}. Current ${progress.current}."
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(parent.context).apply {
        this.text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun createCard() {
        val surface = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(24), dp(30), dp(28))
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 39, 58))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(2), Color.rgb(63, 204, 217))
            }
            elevation = dp(12).toFloat()
            isClickable = false
            isFocusable = false
        }
        val icon = ImageView(parent.context).apply {
            setImageResource(android.R.drawable.ic_lock_silent_mode_off)
            setColorFilter(Color.rgb(107, 226, 230))
            contentDescription = "Volume speaker"
        }
        surface.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
        surface.addView(text("Adjusting volume", 30f, Color.WHITE, true))
        surface.addView(text("Please stand by...", 22f, Color.rgb(205, 222, 232)).apply {
            setPadding(0, dp(6), 0, dp(18))
        })

        val values = LinearLayout(parent.context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val targetColumn = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        targetColumn.addView(text("TARGET", 17f, Color.rgb(156, 214, 220), true))
        targetText = text("", 49f, Color.WHITE, true).also { targetColumn.addView(it) }
        val currentColumn = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        currentColumn.addView(text("CURRENT", 17f, Color.rgb(156, 214, 220), true))
        currentText = text("", 49f, Color.WHITE, true).also { currentColumn.addView(it) }
        values.addView(targetColumn, LinearLayout.LayoutParams(0, -2, 1f))
        values.addView(text("←", 46f, Color.rgb(107, 226, 230)), LinearLayout.LayoutParams(dp(72), -2))
        values.addView(currentColumn, LinearLayout.LayoutParams(0, -2, 1f))
        surface.addView(values, LinearLayout.LayoutParams(-1, -2))
        meter = VolumeMeter(parent).also {
            surface.addView(it, LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(16) })
        }
        parent.addView(surface, FrameLayout.LayoutParams(dp(540), -2, Gravity.CENTER))
        card = surface
    }

    private class VolumeMeter(parent: View) : View(parent.context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var progress: StartupVolumeProgress? = null
            set(value) { field = value; invalidate() }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val data = progress ?: return
            val h = height.toFloat()
            val left = h / 2f
            val right = width - left
            if (right <= left) return
            paint.color = Color.rgb(67, 90, 107)
            canvas.drawRoundRect(left, h * .32f, right, h * .68f, h * .18f, h * .18f, paint)
            val currentX = left + (right - left) * data.currentFraction
            paint.color = if (data.current <= data.target) Color.rgb(87, 219, 155) else Color.rgb(255, 193, 83)
            canvas.drawRoundRect(left, h * .32f, currentX.coerceAtLeast(left), h * .68f, h * .18f, h * .18f, paint)
            val targetX = left + (right - left) * data.targetFraction
            paint.color = Color.WHITE
            canvas.drawRoundRect(targetX - 3f, h * .16f, targetX + 3f, h * .84f, 3f, 3f, paint)
        }
    }
}
