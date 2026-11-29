package app.sugarlicious.complications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarComplicationActionTest {
    @Test fun `date uses the system calendar activity instead of the app launcher`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val calendar = ComponentName("test.system.calendar", "test.system.calendar.MainActivity")
        val activity =
            ActivityInfo().apply {
                packageName = calendar.packageName
                name = calendar.className
                exported = true
                applicationInfo =
                    ApplicationInfo().apply {
                        packageName = calendar.packageName
                        flags = ApplicationInfo.FLAG_SYSTEM
                    }
            }
        val manager = Shadows.shadowOf(context.packageManager)
        manager.addOrUpdateActivity(activity)
        manager.addIntentFilterForActivity(
            calendar,
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_APP_CALENDAR)
            },
        )
        val action = calendarComplicationAction(context, 1_000L)
        assertNotNull(action)
        assertEquals(calendar, Shadows.shadowOf(action!!).savedIntent.component)
    }
}
