package ca.thedavisons.screensaver

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Presentation only. Categories retain their views and do not save preferences. */
internal class TvSettingsShell(context: Context, private val changed: (Int) -> Unit) : LinearLayout(context) {
    private val names = listOf("Overview", "Photo source", "Smart Rotation", "Playback", "Immich connection", "Remote & email", "Diagnostics", "Background Music", "Video playback", "System overview & health", "Help & visual guide")
    private val header = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val nav = mutableListOf<Button>()
    private val pages = linkedMapOf<Int, ScrollView>()
    private val body = FrameLayout(context)
    private val footer = LinearLayout(context).apply { orientation = VERTICAL }
    private val backgroundColor = Color.rgb(16,23,34)
    private val panelColor = Color.rgb(27,38,53)
    private val muted = Color.rgb(170,185,203)
    private val primary = Color.rgb(239,245,252)
    private val accent = Color.rgb(151,199,255)
    private var current = 0
    private var ready = false
    private var handledBack = false
    private var rebuilding = false
    private var startButton: Button? = null
    private var openPanel: View? = null
    private var returnFocus: View? = null
    private var dismissPanel: (() -> Unit)? = null
    private val pageBack = mutableMapOf<Int, (View?) -> Boolean>()
    private var notice: TextView? = null
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(backgroundColor)
        setPadding(dp(24), dp(14), dp(24), dp(12))
        header.addView(label("ScreenSaver", 26f, primary, true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(label("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})  ·  SPRINT_010_BUILD_001", 13f, muted))
        addView(header)
        val divider = View(context).apply { setBackgroundColor(Color.rgb(52,67,84)) }
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT,dp(1)).apply { topMargin=dp(9); bottomMargin=dp(9) })
        val main = LinearLayout(context).apply { orientation = HORIZONTAL }
        val sidebar = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0,0,dp(12),0) }
        names.forEachIndexed { index, name ->
            val b = Button(context).apply {
                id = View.generateViewId()
                text = "${(index + 1).toString().padStart(2, '0')}   $name"
                contentDescription = name
                setOnClickListener { select(index, true) }
                setOnFocusChangeListener { _, focused -> if (focused && ready && !rebuilding) select(index, false) }
            }
            nav.add(b); sidebar.addView(b); style(b)
        }
        nav.forEachIndexed { i,b ->
            b.nextFocusUpId=nav[(i-1).coerceAtLeast(0)].id
            b.nextFocusDownId=nav[(i+1).coerceAtMost(nav.lastIndex)].id
            b.nextFocusLeftId=b.id
        }
        sidebar.addView(label("↑ ↓ Choose category\n→ Enter settings\n← Return to categories",12f,muted).apply { setPadding(dp(8),dp(8),0,0) })
        // Relative widths leave the right pane large enough for TV text and horizontal choices.
        val sidebarScroll=ScrollView(context).apply { isFillViewport=true; isFocusable=false; addView(sidebar) }
        main.addView(sidebarScroll, LayoutParams(0,LayoutParams.MATCH_PARENT, 0.29f))
        main.addView(body, LayoutParams(0,LayoutParams.MATCH_PARENT,0.71f))
        addView(main,LayoutParams(LayoutParams.MATCH_PARENT,0,1f))
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
    }

    fun addStartButton(start: () -> Unit) {
        val button=Button(context).apply { id=View.generateViewId(); text="▶  Start ScreenSaver"; contentDescription="Start ScreenSaver"; setOnClickListener { start() } }
        startButton=button
        nav.first().nextFocusUpId=button.id
        button.nextFocusDownId=nav[current].id
        header.addView(button,LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT).apply { marginStart=dp(12) }); style(button)
        button.background=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),shape(Color.rgb(35,118,77),Color.rgb(172,243,201),3))
            addState(intArrayOf(),shape(Color.rgb(30,94,65)))
        }
    }
    fun preservePage(action: ()->Unit) {
        val category=current; val position=scrollPosition(); val focused=findFocus()
        rebuilding=true
        try { action() } finally { rebuilding=false }
        if(current!=category) select(category,false)
        if(focused!=null && focused.isAttachedToWindow && focused.isFocusable && focused.isShown) focused.requestFocus()
        else if(nav.any { it===findFocus() } && findFocus()!==nav[category]) focusCategory()
        pages[category]?.post { if(current==category) pages[category]?.scrollTo(0,position) }
    }
    fun selectedCategory()=current
    fun onPageBack(index: Int, handle: (View?) -> Boolean) { pageBack[index] = handle }
    fun scrollPosition()=pages[current]?.scrollY ?: 0
    fun restoreCategory(index:Int, scroll:Int=0) {
        select(index,false); pages[current]?.post { pages[current]?.scrollTo(0,scroll) }
    }
    fun page(index: Int, description: String): LinearLayout {
        val scroll=ScrollView(context).apply { isFillViewport=true; isFocusable=false; visibility=GONE; clipToPadding=false }
        val panel=LinearLayout(context).apply { orientation=VERTICAL; setPadding(dp(12),dp(3),dp(10),dp(14)) }
        panel.addView(label(names[index],26f,primary,true))
        panel.addView(label(description,15f,muted).apply { setPadding(0,dp(4),0,dp(12)) })
        scroll.addView(panel)
        body.addView(scroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        pages[index]=scroll
        return panel
    }

    fun heading(parent: LinearLayout, text: String) {
        parent.addView(label(text,18f,accent,true).apply { setPadding(0,dp(14),0,dp(5)) })
    }
    fun note(parent: LinearLayout, text: String): TextView = label(text,14f,muted).apply {
        setPadding(0,dp(8),0,dp(8)); parent.addView(this)
    }
    fun metricRow(parent: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation=HORIZONTAL; parent.addView(this,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
    }
    fun metric(parent: LinearLayout, title: String): TextView {
        val card=LinearLayout(context).apply {
            orientation=VERTICAL; setPadding(dp(14),dp(8),dp(14),dp(8)); background=shape(panelColor)
        }
        card.addView(label(title,13f,muted))
        val value=label("—",22f,primary,true)
        card.addView(value)
        val horizontal=parent.orientation==HORIZONTAL
        parent.addView(card,LayoutParams(if(horizontal) 0 else LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT,if(horizontal) 1f else 0f).apply { bottomMargin=dp(6); if(horizontal) marginEnd=dp(6) })
        return value
    }
    fun setInlineAction(view: View) { footer.addView(view) }

    fun inlineNotice(text: String) {
        val target = notice ?: note(footer, "").also { notice = it }
        target.visibility = VISIBLE
        target.text = text
        target.postDelayed({ if (target.text == text) target.visibility = GONE },4500L)
    }

    fun openInlinePanel(panel: LinearLayout, dismiss: () -> Unit) {
        val opener = findFocus()
        dismissPanel?.invoke()
        val content = pages[current]?.getChildAt(0) as? LinearLayout ?: return
        var anchor = opener
        while (anchor?.parent is View && anchor.parent !== content) anchor = anchor.parent as View
        val at = if (anchor == null) -1 else content.indexOfChild(anchor)
        content.addView(panel, if (at < 0) 2.coerceAtMost(content.childCount) else at+1)
        openPanel = panel
        returnFocus = opener
        dismissPanel = dismiss
        val focusable = ArrayList<View>()
        panel.addFocusables(focusable,View.FOCUS_FORWARD)
        focusable.firstOrNull()?.requestFocus()
    }

    fun closeInlinePanel(panel: LinearLayout) {
        if (openPanel !== panel) return
        dismissPanel = null
        openPanel = null
        (panel.parent as? ViewGroup)?.removeView(panel)
        returnFocus?.requestFocus()
        returnFocus = null
    }

    fun setStatus(text: TextView) {
        style(text)
        text.maxLines=2
        text.ellipsize=android.text.TextUtils.TruncateAt.END
        text.setPadding(dp(8),dp(5),dp(8),0)
        footer.addView(text)
    }
    fun finish(initialCategory:Int=0, initialScroll:Int=0) {
        pages.values.forEach { style(it) }
        ready=true
        select(initialCategory.coerceIn(0,names.lastIndex),false)
        post { focusCategory(); pages[current]?.scrollTo(0,initialScroll) }
    }
    fun select(index: Int, enter: Boolean) {
        if (!pages.containsKey(index)) return
        val different=current!=index
        if (different) dismissPanel?.invoke()
        current=index
        startButton?.nextFocusDownId=nav[index].id
        pages.forEach { (i,view) -> view.visibility=if(i==index) VISIBLE else GONE }
        nav.forEachIndexed { i, b -> b.isSelected=i==index }
        if(different || !enter) changed(index)
        if(enter) pages[index]?.post { if (firstControl()?.requestFocus() != true) focusCategory() }
    }
    fun focusCategory() { nav[current].requestFocus() }
    private fun firstControl(): View? {
        val candidates=ArrayList<View>()
        pages[current]?.addFocusables(candidates, View.FOCUS_FORWARD)
        return candidates.firstOrNull { it is Button || it is CheckBox || it is EditText }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode==KeyEvent.KEYCODE_BACK && event.action==KeyEvent.ACTION_UP && handledBack) {
            handledBack=false; return true
        }
        if(event.action==KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && dismissPanel != null) {
                dismissPanel?.invoke()
                handledBack = true
                return true
            }
            val focused=findFocus()
            if (event.keyCode == KeyEvent.KEYCODE_BACK && pageBack[current]?.invoke(focused) == true) {
                handledBack = true
                return true
            }
            if(nav.any { it === focused } && event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT) {
                firstControl()?.requestFocus(); return true
            }
            // Respect horizontal button rows and text cursor navigation before returning to sidebar.
            if(focused!=null && nav.none { it === focused } && focused !is EditText && event.keyCode==KeyEvent.KEYCODE_DPAD_LEFT) {
                val next=focused.focusSearch(View.FOCUS_LEFT)
                if(next==null || nav.any { it === next }) { focusCategory(); return true }
            }
            if(event.keyCode==KeyEvent.KEYCODE_BACK && focused!=null && nav.none { it === focused } && focused !is EditText) {
                handledBack=true; focusCategory(); return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
    private fun label(text: String, size: Float, color: Int, bold: Boolean=false)=TextView(context).apply {
        this.text=text; textSize=size; setTextColor(color); if(bold) setTypeface(typeface,Typeface.BOLD)
        tag="tv-label"
    }
    private fun shape(fill: Int, stroke: Int=Color.TRANSPARENT, width: Int=0)=GradientDrawable().apply {
        setColor(fill); cornerRadius=dp(8).toFloat(); if(width>0) setStroke(dp(width),stroke)
    }
    private fun states(): StateListDrawable=StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled),shape(Color.rgb(35,43,56)))
        addState(intArrayOf(android.R.attr.state_focused),shape(Color.rgb(41,71,106),accent,3))
        addState(intArrayOf(android.R.attr.state_pressed),shape(Color.rgb(41,71,106),accent,2))
        addState(intArrayOf(android.R.attr.state_selected),shape(Color.rgb(41,71,106),Color.rgb(87,125,167),1))
        addState(intArrayOf(),shape(panelColor))
    }
    fun style(view: View) {
        if (view.tag == "tv-custom-style") return
        when(view) {
            is CheckBox -> {
                view.setTextColor(primary); view.textSize=16f
                view.buttonTintList=ColorStateList.valueOf(accent); view.background=states()
                view.minHeight=dp(44); view.setPadding(dp(10),dp(4),dp(10),dp(4)); view.isFocusable=true
            }
            is Button -> {
                view.setAllCaps(false); view.setTextColor(primary); view.textSize=15f
                view.gravity=Gravity.CENTER_VERTICAL or Gravity.START
                view.backgroundTintList=null; view.background=states(); view.stateListAnimator=null
                view.minHeight=dp(42); view.minimumHeight=dp(42); view.minWidth=0; view.minimumWidth=0
                view.setPadding(dp(12),dp(7),dp(12),dp(7)); view.isFocusable=true
            }
            is EditText -> {
                view.setTextColor(primary); view.setHintTextColor(muted); view.textSize=16f
                view.backgroundTintList=null; view.background=states(); view.setPadding(dp(12),dp(7),dp(12),dp(7)); view.minHeight=dp(44)
            }
            is TextView -> if(view.tag!="tv-label") { view.setTextColor(muted); view.textSize=15f }
        }
        if(view is Button || view is EditText) {
            (view.layoutParams as? LayoutParams)?.let { lp ->
                lp.bottomMargin=dp(5)
                if((view.parent as? LinearLayout)?.orientation==HORIZONTAL) lp.marginEnd=dp(5)
                view.layoutParams=lp
            }
        }
        if(view is ViewGroup) for(i in 0 until view.childCount) style(view.getChildAt(i))
    }
}
