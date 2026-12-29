package com.backscreen.wallpaper.wallpaper

import android.content.Context
import android.os.BatteryManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.backscreen.wallpaper.MainActivity
import com.backscreen.wallpaper.R
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(AndroidJUnit4::class)
class ClockBatteryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun level(value: Int) {
        val battery = context.getSystemService(BatteryManager::class.java)!!
        shadowOf(battery).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, value)
    }

    private fun lines(clock: ClockLayer): List<String> {
        val box = clock.getChildAt(0) as LinearLayout
        return (0 until box.childCount).map { (box.getChildAt(it) as TextView).text.toString() }
    }

    @Test
    fun onlyTheDateChangesAndUnavailableLevelsDisappear() {
        val clock = ClockLayer(context)
        for (style in ClockStyle.entries) {
            clock.settings = ClockSettings(style)
            val original = lines(clock)
            val date = if (style == ClockStyle.SERIF) 0 else original.lastIndex
            assertFalse(original.any { it.contains('%') })
            level(0)
            clock.settings = clock.settings.copy(showBattery = true)
            for (value in listOf(0, 57, 100, Int.MIN_VALUE, 101)) {
                level(value)
                clock.updateTime()
                val expected = original.toMutableList()
                if (value in 0..100) expected[date] += " · " + context.getString(R.string.percent, value)
                assertEquals(style.name, expected, lines(clock))
            }
        }
    }

    @Test
    fun toggleUpdatesPreviewImmediatelyAndSurvivesRecreation() {
        ShadowDisplayManager.addDisplay("w976dp-h596dp-land-mdpi")
        WallpaperSettings.setShowClock(context, true)
        level(72)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                val toggle = it.findViewById<MaterialSwitch>(R.id.clockBattery)
                assertFalse(toggle.isChecked)
                toggle.performClick()
                assertTrue(lines(it.findViewById(R.id.clock)).any { line -> line.endsWith("72%") })
            }
            scenario.recreate()
            scenario.onActivity {
                assertTrue(it.findViewById<MaterialSwitch>(R.id.clockBattery).isChecked)
                it.findViewById<View>(R.id.clockBattery).performClick()
                assertFalse(WallpaperSettings.clockSettings(context).showBattery)
                assertFalse(lines(it.findViewById(R.id.clock)).any { line -> line.contains('%') })
            }
        }
    }
}
