package app.amaan.family

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.amaan.family.child.HomeMode
import app.amaan.family.core.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeModeTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun offByDefault_onAfterEnable_offAfterDisable() {
        Prefs.init(ctx)
        assertFalse(HomeMode.isOn(ctx))
        HomeMode.enable(ctx)
        assertTrue(HomeMode.isOn(ctx))
        HomeMode.disable(ctx)
        assertFalse(HomeMode.isOn(ctx))
    }

    @Test fun homeIntentFindsChildScreenOnceEnabled() {
        HomeMode.enable(ctx)
        val homes = ctx.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).map { it.activityInfo.name }
        assertEquals(true, homes.any { it.endsWith("HomeActivity") })
        HomeMode.disable(ctx)
    }
}
