package ca.thedavisons.screensaver

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

internal class InlineSettingsPanel private constructor(private val shell: TvSettingsShell, private val body: LinearLayout) {
    private var closed: (() -> Unit)? = null
    private var messageView: TextView? = null
    val isShowing get() = body.parent != null
    fun setOnDismissListener(listener: () -> Unit) { closed = listener }
    fun setMessage(message: String) { messageView?.text = message }
    fun show() { if (!isShowing) shell.openInlinePanel(body,::dismiss) }
    fun dismiss() {
        if (!isShowing) return
        shell.closeInlinePanel(body)
        closed?.invoke()
    }

    class Builder(private val context: Context) {
        private var title = ""
        private var message: String? = null
        private var custom: View? = null
        private var items: Array<out CharSequence> = emptyArray()
        private var itemClick: ((InlineSettingsPanel, Int) -> Unit)? = null
        private var toggles: BooleanArray? = null
        private var onToggle: ((InlineSettingsPanel, Int, Boolean) -> Unit)? = null
        private var selected = -1
        private var positive: Pair<String, ((InlineSettingsPanel, Int) -> Unit)?>? = null
        private var negative: Pair<String, ((InlineSettingsPanel, Int) -> Unit)?>? = null

        fun setTitle(value: String) = apply { title = value }
        fun setMessage(value: String) = apply { message = value }
        fun setView(view: View) = apply { custom = view }
        fun setItems(values: Array<out CharSequence>, action: (InlineSettingsPanel, Int) -> Unit) = apply {
            items = values
            itemClick = { b,i -> b.dismiss(); action(b,i) }
        }
        fun setSingleChoiceItems(values: Array<out CharSequence>, current: Int, action: (InlineSettingsPanel, Int) -> Unit) = apply {
            items = values; selected = current; itemClick = action
        }
        fun setMultiChoiceItems(values: Array<out CharSequence>, checked: BooleanArray,
            action: (InlineSettingsPanel, Int, Boolean) -> Unit) = apply {
            items = values; toggles = checked; onToggle = action
        }
        fun setPositiveButton(label: String, action: ((InlineSettingsPanel, Int) -> Unit)?) = apply { positive = label to action }
        fun setNegativeButton(label: String, action: ((InlineSettingsPanel, Int) -> Unit)?) = apply { negative = label to action }

        fun create(): InlineSettingsPanel {
            val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext?.takeUnless { base -> it === base } }
                .filterIsInstance<Activity>().first()
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val shell = (0 until root.childCount).map(root::getChildAt).filterIsInstance<TvSettingsShell>().first()
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xff1e3045.toInt())
            }
            val panel = InlineSettingsPanel(shell,card)
            shell.heading(card,title)
            message?.let { panel.messageView = shell.note(card,it) }
            custom?.let(card::addView)
            items.forEachIndexed { i, value ->
                if (toggles != null) card.addView(CheckBox(context).apply {
                    text = value
                    isChecked = toggles?.getOrNull(i) == true
                    setOnCheckedChangeListener { _, checked -> onToggle?.invoke(panel,i,checked) }
                }) else card.addView(Button(context).apply {
                    text = if (selected == i) "${value}  •  Current" else value
                    setOnClickListener { itemClick?.invoke(panel,i) }
                })
            }
            fun addAction(value: Pair<String, ((InlineSettingsPanel, Int) -> Unit)?>, index: Int) {
                card.addView(Button(context).apply {
                    text = value.first
                    setOnClickListener { panel.dismiss(); value.second?.invoke(panel,index) }
                })
            }
            negative?.let { addAction(it,-2) }
            positive?.let { addAction(it,-1) }
            if (negative == null && positive == null) addAction("Back" to null,-2)
            shell.style(card)
            return panel
        }

        fun show() = create().also(InlineSettingsPanel::show)
    }
}
