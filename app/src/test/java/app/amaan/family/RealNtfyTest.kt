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
        Relay.debug = { println("DBG ${System.currentTimeMillis() % 100000} $it") }
        val secret = Crypto.newSecret()
        Prefs.parents = listOf(PairedParent("rk", "Dad", secret))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val l = RelayListener(ctx, scope).also { it.start() }
        val w0 = System.currentTimeMillis()
        while (!l.connected && System.currentTimeMillis() - w0 < 30_000) Thread.sleep(100)
        println("STEP child connected=${l.connected} after ${System.currentTimeMillis() - w0} ms")
        val child = ChildDevice("rc", "test", listOf("127.0.0.1"), 1, "rk", secret)
        val t0 = System.currentTimeMillis()
        println("STEP lock"); val a = ParentClient.command(child, Command(Command.LOCK))
        val t1 = System.currentTimeMillis()
        val b = ParentClient.command(child, Command(Command.UNLOCK))
        val t2 = System.currentTimeMillis()
        println("STEP apps"); val apps = ParentClient.apps(child); println("STEP big")
        // A big command (many blocked apps) goes in several parts and must still work.
        val many = (1..300).map { "com.example.app" + Crypto.newId() }.toSet()
        val big = ParentClient.command(child, Command(Command.SET_RULES, blockedApps = many))
        assertTrue(big.status!!.rules.blockedApps.size == 300)
        println("REAL NTFY: lock ${t1 - t0} ms, unlock ${t2 - t1} ms, apps ok=${apps.ok}")
        assertTrue(a.status!!.locked); assertTrue(!b.status!!.locked)
        scope.cancel()
    }
}
