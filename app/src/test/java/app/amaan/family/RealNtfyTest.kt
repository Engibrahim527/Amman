package app.amaan.family

import androidx.test.core.app.ApplicationProvider
import app.amaan.family.child.RelayListener
import app.amaan.family.core.ChildDevice
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.PairedParent
import app.amaan.family.core.Prefs
import app.amaan.family.core.Relay
import app.amaan.family.parent.ParentClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Same as RelayTest but against the real ntfy.sh. Runs only with AMAAN_REAL_NTFY=1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RealNtfyTest {
    @Test fun lockAndUnlockThroughRealNtfy() = runBlocking {
        assumeTrue(System.getenv("AMAAN_REAL_NTFY") == "1")
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs.init(ctx); Prefs.role = Prefs.ROLE_CHILD; Prefs.deviceName = "test"; Prefs.setPin("1234")
        Relay.base = "https://ntfy.sh"
        val secret = Crypto.newSecret()
        Prefs.parents = listOf(PairedParent("rk", "Dad", secret))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        RelayListener(ctx, scope).start()
        Thread.sleep(3_000)
        val child = ChildDevice("rc", "test", listOf("127.0.0.1"), 1, "rk", secret)
        val t0 = System.currentTimeMillis()
        val a = ParentClient.command(child, Command(Command.LOCK))
        val t1 = System.currentTimeMillis()
        val b = ParentClient.command(child, Command(Command.UNLOCK))
        val t2 = System.currentTimeMillis()
        val apps = ParentClient.apps(child)
        println("REAL NTFY: lock ${t1 - t0} ms, unlock ${t2 - t1} ms, apps ok=${apps.ok}")
        assertTrue(a.status!!.locked); assertTrue(!b.status!!.locked)
        scope.cancel()
    }
}
