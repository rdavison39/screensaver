package ca.thedavisons.screensaver

import android.view.View
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvSettingsShellInstrumentedTest {
    @Test fun categoriesRetainControlsAndShowOnlySelectedPage() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val changes=mutableListOf<Int>()
            val shell=TvSettingsShell(instrumentation.targetContext) { changes.add(it) }
            val pages=(0..7).map { index -> shell.page(index,"Description") }
            val button=Button(instrumentation.targetContext).apply { text="Unchanged value" }
            pages[2].addView(button)
            shell.finish()
            assertEquals(View.VISIBLE,(pages[0].parent as View).visibility)
            for(i in 1..7) assertEquals(View.GONE,(pages[i].parent as View).visibility)
            for(i in 0..7) {
                shell.select(i,false)
                pages.forEachIndexed { index, page -> assertEquals(if(index==i) View.VISIBLE else View.GONE,(page.parent as View).visibility) }
            }
            shell.select(2,false)
            assertEquals("Unchanged value",button.text.toString())
            assertEquals(2,changes.last())
        }
    }
    @Test fun keepsSelectedCategoryDuringUpdatesAndExposesStartButton() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            var launched=false
            val shell=TvSettingsShell(instrumentation.targetContext) { }
            val pages=(0..7).map { index -> shell.page(index,"Description") }
            shell.finish(7,0)
            shell.addStartButton { launched=true }
            for(i in 0..7) {
                shell.select(i,false)
                shell.preservePage { pages[i].addView(Button(instrumentation.targetContext).apply { text="Updated" }) }
                assertEquals(i,shell.selectedCategory())
                assertEquals(View.VISIBLE,(pages[i].parent as View).visibility)
            }
            val matches=ArrayList<View>()
            shell.findViewsWithText(matches,"Start ScreenSaver",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            assertEquals(1,matches.size)
            matches.single().performClick()
            assertTrue(launched)
            assertEquals(7,shell.selectedCategory())
        }
    }
}
