package com.fujimonitor.app

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppShellTest {
    @Test fun source_picker_is_visible() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        onView(withText("Fuji Monitor")).check(matches(isDisplayed()))
        onView(withText("Wi‑Fi")).check(matches(isDisplayed()))
        onView(withText("HDMI / UVC")).check(matches(isDisplayed()))
        onView(withText("Demo")).check(matches(isDisplayed()))
    }
}
