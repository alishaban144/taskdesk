package dev.taskdesk.mobile

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.taskdesk.mobile.push.postNotification
import org.junit.After
import org.junit.Before
import org.junit.Test

/** The demo on a fresh English emulator. Deliver the data locally, then tap Taskdesk's notification in Android. */
class NotificationTapTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val phone = UiDevice.getInstance(instrumentation)

    @Before fun setup() {
        check(SavedServers.list(context).isEmpty() && Pairing.load(context)?.isDemo != false) {
            "Run on an unpaired emulator"
        }
        Demo.reset()
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @After fun closeShade() {
        if (Pairing.load(context)?.isDemo == true) {
            phone.executeShellCommand("cmd statusbar collapse")
            context.getSystemService(NotificationManager::class.java).cancelAll()
        }
    }

    private fun screen(text: String) = checkNotNull(phone.wait(Until.findObject(By.pkg(context.packageName).text(text)), 15_000)) {
        "Expected '$text' on screen"
    }

    private fun launch(vararg extras: Pair<String, String>) {
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("demo", true)
            for ((key, value) in extras) putExtra(key, value)
        })
    }

    private fun tap(title: String, vararg extras: Pair<String, String>, background: Boolean = false) {
        postNotification(context, mapOf("title" to title, "body" to "Taskdesk demo", *extras))
        if (background) phone.pressHome()
        phone.openNotification()
        val row = By.pkg("com.android.systemui").text(title)
        // While the shade expands, Android can replace the heads-up view with the list row.
        check(phone.wait(Until.hasObject(row), 15_000)) { "Notification '$title' did not appear" }
        phone.waitForIdle()
        try {
            checkNotNull(phone.wait(Until.findObject(row), 5_000)).click()
        } catch (_: StaleObjectException) {
            checkNotNull(phone.wait(Until.findObject(row), 5_000)).click()
        }
    }

    @Test fun tapFromSettingsThenSwitchTasks() {
        launch("open" to "devices")
        screen("Add environment")
        tap("Choose a region", "taskId" to "t1", background = true)
        screen("EU · Frankfurt")
        tap("Choose a language", "taskId" to "t3")
        screen("Which languages first?")
        // The original launch opened Settings. Recreating the activity must not replay it.
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single().recreate()
        }
        instrumentation.waitForIdleSync()
        phone.waitForIdle()
        screen("Which languages first?")
        phone.pressBack()
        screen("Flows")
    }

    @Test fun cancelledTapLeavesTheDraftAlone() {
        launch()
        checkNotNull(phone.wait(Until.findObject(By.desc("New task in Launch")), 15_000)).click()
        val editor = By.pkg(context.packageName).clazz("android.widget.EditText")
        val field = checkNotNull(phone.wait(Until.findObject(editor), 10_000))
        field.click()
        field.text = "Keep this draft"
        screen("Keep this draft")
        tap("A question", "taskId" to "t1")
        screen("Cancel").click()
        screen("Keep this draft")
        tap("Another question", "taskId" to "t3")
        screen("Open").click()
        screen("Which languages first?")
    }

    @Test fun oldNotificationChecksTheTaskOutsideTheActiveList() {
        launch("open" to "devices")
        screen("Add environment")
        Demo.handle("/api/tasks/t2/archive", "POST", "{}")
        tap("An older task", "taskId" to "t2")
        screen("Register for VAT")
        screen("Unarchive")
        tap("No longer available", "taskId" to "missing")
        screen("This task is no longer available.")
        screen("Flows")
    }

    @Test fun removedServerIsIgnoredAndAReminderReachesTheBoard() {
        launch("taskId" to "t1")
        screen("EU · Frankfurt")
        tap("Old server", "sid" to "removed", "taskId" to "t3")
        screen("EU · Frankfurt")
        launch("open" to "devices")
        screen("Add environment")
        tap("Reminder", "open" to "todos")
        screen("Wait for the VAT ID letter from the tax office")
    }

    @Test fun sameTaskIdOnAnotherServerSwitchesBeforeOpening() {
        // A second entry backed by the local demo. Both servers know t1.
        val other = SavedServers.add(context, Pairing.demo.copy(port = 5273))
        try {
            launch("taskId" to "t1")
            screen("EU · Frankfurt")
            launch("open" to "devices")
            screen("Add environment")
            tap("Other server", "sid" to other, "taskId" to "t1")
            screen("EU · Frankfurt")
            check(SavedServers.current(context) == other)
        } finally {
            SavedServers.setCurrent(context, SavedServers.DEMO)
            SavedServers.remove(context, other)
        }
    }
}
