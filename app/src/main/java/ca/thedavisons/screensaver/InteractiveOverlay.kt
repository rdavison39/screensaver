package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Remote-operated panel; DreamService owns all selection and key handling. */
internal class InteractiveOverlay(private val context: Context, private val root: FrameLayout) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(root.context).apply {
        text = value; textSize = size; setTextColor(Color.WHITE)
        if (bold) setTypeface(null, Typeface.BOLD)
    }
    private val label = text("Ⅱ PAUSED", 16f, true).apply {
        setBackgroundColor(0xd9212930.toInt()); setPadding(dp(12), dp(7), dp(12), dp(7)); visibility = View.GONE
    }
    private val outline = View(context).apply {
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.TRANSPARENT); setStroke(dp(3), Color.WHITE)
        }; visibility = View.GONE
    }
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
        setBackgroundColor(0xf0192129.toInt()); visibility = View.GONE
    }
    private val title = text("", 22f, true)
    private val details = text("", 16f)
    private val scroll = ScrollView(context).apply { isFocusable = false; addView(details) }
    private val actions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val actionScroll = ScrollView(context).apply { isFocusable = false; addView(actions) }
    private val hint = text("", 13f)
    private val notice = text("", 14f).apply { setTextColor(0xffb5d9ed.toInt()) }
    init {
        root.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8),dp(8),dp(8),dp(8)) })
        val width = (context.resources.displayMetrics.widthPixels * .40f).toInt().coerceAtLeast(dp(280))
        root.addView(outline, FrameLayout.LayoutParams(0,0,Gravity.TOP or Gravity.LEFT))
        root.addView(panel, FrameLayout.LayoutParams(width, -1, Gravity.END).apply { setMargins(dp(8),dp(8),dp(8),dp(8)) })
        panel.addView(title)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(actionScroll, LinearLayout.LayoutParams(-1, -2))
        panel.addView(notice)
        panel.addView(hint)
    }
    fun paused(value: Boolean) { label.visibility = if (value) View.VISIBLE else View.GONE }
    fun hide() { panel.visibility = View.GONE; highlight(null) }
    fun highlight(rect: android.graphics.RectF?) {
        if (rect == null || rect.width() <= 0 || rect.height() <= 0) { outline.visibility = View.GONE; return }
        outline.layoutParams = FrameLayout.LayoutParams(rect.width().toInt(), rect.height().toInt(), Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = rect.left.toInt() - root.paddingLeft
            topMargin = rect.top.toInt() - root.paddingTop
        }
        outline.visibility = View.VISIBLE
    }
    fun show(heading: String, body: String, choices: List<String>, focus: Int, footer: String, message: String = "") {
        panel.visibility = View.VISIBLE; title.text = heading
        if (details.text.toString() != body) { details.text = body; scroll.scrollTo(0,0) }
        actionScroll.layoutParams = if (choices.size > 4) LinearLayout.LayoutParams(-1, 0, 3f) else LinearLayout.LayoutParams(-1, -2)
        actions.removeAllViews()
        choices.forEachIndexed { i, value ->
            actions.addView(text(value, 16f, i == focus).apply {
                setPadding(dp(9), dp(6), dp(9), dp(6)); setBackgroundColor(if (i == focus) 0xffeaf0f5.toInt() else 0xff303c46.toInt())
                if (i == focus) setTextColor(0xff192129.toInt())
            }, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(3) })
        }
        actionScroll.post {
            actions.getChildAt(focus)?.let { child ->
                if (child.top < actionScroll.scrollY) actionScroll.scrollTo(0, child.top)
                else if (child.bottom > actionScroll.scrollY + actionScroll.height)
                    actionScroll.scrollTo(0, (child.bottom - actionScroll.height).coerceAtLeast(0))
            }
        }
        hint.text = footer; notice.text = message; notice.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
    }
    fun scrollDetails(direction: Int) { scroll.smoothScrollBy(0, dp(100) * direction) }
}
