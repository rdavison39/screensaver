package ca.thedavisons.screensaver

import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import ca.thedavisons.screensaver.immich.ImmichSettingsStore

internal object RotationControls {
    fun read(context:Context):SmartSettings {
        val p=ImmichSettingsStore.discoveryPreferences(context)
        return SmartSettings(p.getInt("event_cooldown",8).coerceIn(0,40),
            p.getInt("event_frequency",10).coerceIn(1,25),p.getInt("duplicate_window",256).coerceIn(32,512))
    }

    fun create(context:Context, onChange:(Boolean)->Unit):LinearLayout {
        val p=ImmichSettingsStore.discoveryPreferences(context)
        val panel=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        val options=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        val advanced=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
        fun button(parent:LinearLayout, action:()->Unit)=Button(context).also {
            parent.addView(it); it.setOnClickListener { action() }
        }
        fun label():String = if (p.getBoolean("smart_rotation",false)) "Smart Rotation"
            else if (ImmichSettingsStore.loadSlideshowSettings(context).shuffle) "Standard shuffle" else "Fixed order"
        lateinit var mode:Button
        lateinit var preset:TextView
        val choices=mutableListOf<Button>()
        val presets=listOf(SmartSettings(4,20,256),SmartSettings(),SmartSettings(19,5,256))
        lateinit var cooldown:Button
        lateinit var frequency:Button
        lateinit var duplicates:Button
        fun update() {
            val settings=read(context)
            mode.text="Rotation mode: "+label()
            options.visibility=if(p.getBoolean("smart_rotation",false)) View.VISIBLE else View.GONE
            val name=when(settings) {
                SmartSettings(4,20,256)->"Low"
                SmartSettings()->"Balanced"
                SmartSettings(19,5,256)->"High"
                else->"Custom"
            }
            preset.text="Diversity preset: "+name
            choices.forEachIndexed { index, choice -> choice.isSelected=settings==presets[index] }
            cooldown.text="Event cooldown: "+settings.cooldown+" photographs"
            frequency.text="Maximum from one event: "+settings.frequency+" per 100"
            duplicates.text="Similarity avoidance: "+settings.similarity+" photographs"
        }
        fun save(settings:SmartSettings) {
            p.edit().putInt("event_cooldown",settings.cooldown).putInt("event_frequency",settings.frequency)
                .putInt("duplicate_window",settings.similarity).apply()
            update()
        }
        mode=button(panel) {
            val modes=arrayOf("Fixed order","Standard shuffle","Smart Rotation")
            AlertDialog.Builder(context).setTitle("Rotation mode").setSingleChoiceItems(modes,modes.indexOf(label())) { d,i ->
                val previous=ImmichSettingsStore.loadSlideshowSettings(context)
                ImmichSettingsStore.saveSlideshowSettings(context,previous.copy(shuffle=i!=0))
                p.edit().putBoolean("smart_rotation",i==2).apply()
                onChange(i!=0)
                update()
                d.dismiss()
            }.setNegativeButton("Cancel",null).show()
        }
        panel.addView(options)
        preset=TextView(context).apply { textSize=17f }
        options.addView(preset)
        val choiceRow=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL }
        options.addView(choiceRow)
        listOf("Low","Balanced","High").forEachIndexed { index, name ->
            choices+=button(choiceRow) { save(presets[index]) }.apply {
                text=name
                layoutParams=LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f)
            }
        }
        button(options) {
            advanced.visibility=if(advanced.visibility==View.VISIBLE) View.GONE else View.VISIBLE
        }.text="Advanced diversity settings"
        options.addView(advanced)
        fun numbers(title:String, range:IntRange, selected:Int, saveValue:(Int)->Unit) {
            var value=selected
            val content=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
            val counter=TextView(context).apply { text=value.toString(); gravity=android.view.Gravity.CENTER }
            val row=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER }
            val steps=if(range.last-range.first>100) listOf(-32,-1,1,32) else listOf(-5,-1,1,5)
            content.addView(counter)
            content.addView(row)
            for(step in steps) button(row) {
                value=(value+step).coerceIn(range)
                counter.text=value.toString()
            }.text=if(step>0) "+$step" else step.toString()
            AlertDialog.Builder(context).setTitle(title).setView(content)
                .setPositiveButton("Save") { _,_ -> saveValue(value) }.setNegativeButton("Cancel",null).show()
        }
        cooldown=button(advanced) { val s=read(context); numbers("Event cooldown",0..40,s.cooldown) { save(s.copy(cooldown=it)) } }
        frequency=button(advanced) { val s=read(context); numbers("Same event per 100",1..25,s.frequency) { save(s.copy(frequency=it)) } }
        duplicates=button(advanced) { val s=read(context); numbers("Similarity window",32..512,s.similarity) { save(s.copy(similarity=it)) } }
        button(advanced) { save(SmartSettings()) }.text="Restore recommended defaults"
        update()
        return panel
    }
}
