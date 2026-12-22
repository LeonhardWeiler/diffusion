package io.github.leonhardweiler.diffusion.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val packageUnderTest: String
    get() = InstrumentationRegistry.getArguments()
        .getString("androidx.benchmark.targetPackageName")
        ?: error("the plugin did not say which app is being profiled")

private const val IDLE_MS = 2_000L
private const val OPEN_MS = 5_000L

private const val VIEW = "View the note"
private val expandButton = By.desc("Open the large editor")
private val modeButton = By.desc(Pattern.compile("$VIEW|Edit the note"))

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(
        packageName = packageUnderTest,
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()

        device.waitForIdle(IDLE_MS)
        device.scrollTheList()

        device.openANote()
        device.readAndWrite()
        device.pressBack()
        device.waitForIdle(IDLE_MS)
    }

    private fun UiDevice.scrollTheList() {
        val list = findObject(By.scrollable(true)) ?: return

        // a swipe that starts on the title bar scrolls nothing
        list.setGestureMargins(displayWidth / 5, displayHeight / 4, displayWidth / 5, displayHeight / 5)
        repeat(2) {
            list.fling(Direction.UP)
            waitForIdle(IDLE_MS)
        }
        repeat(3) {
            list.fling(Direction.DOWN)
            waitForIdle(IDLE_MS)
        }
    }

    private fun UiDevice.openANote() {
        click(displayWidth / 2, displayHeight / 3)
        check(wait(Until.hasObject(expandButton), OPEN_MS)) { "no card opened" }
        waitForIdle(IDLE_MS)

        findObject(expandButton).click()
        check(wait(Until.hasObject(modeButton), OPEN_MS)) { "no note opened" }
    }

    private fun UiDevice.readAndWrite() {
        repeat(2) {
            findObject(modeButton).click()
            waitForIdle(IDLE_MS)

            if (hasObject(By.desc(VIEW))) {
                click(displayWidth / 2, displayHeight / 3)
                executeShellCommand("input text word")
                pressEnter()
                waitForIdle(IDLE_MS)
            }
        }
    }
}
