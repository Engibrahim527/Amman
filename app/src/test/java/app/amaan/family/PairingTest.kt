package app.amaan.family

import androidx.test.core.app.ApplicationProvider
import app.amaan.family.child.ChildServer
import app.amaan.family.core.ChildDevice
import app.amaan.family.core.Command
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.parent.ParentClient
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PairingTest {
    private lateinit var server: ChildServer

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs.init(ctx)
        Prefs.role = Prefs.ROLE_CHILD
        Prefs.deviceName = "مرتضى"
        Prefs.setPin("1234")
        server = ChildServer(ctx) {}
        server.start(5_000, false)
    }

    @After fun tearDown() = server.stop()

    @Test fun pairWithCorrectCode() = runBlocking {
        val code = Prefs.pairCode
        val r = ParentClient.pair("127.0.0.1", Proto.PORT, code)
        println("pair response: $r")
        assertTrue(r.ok)
        assertEquals("مرتضى", r.name)

        val child = ChildDevice(r.childId, r.name, listOf("127.0.0.1"), Proto.PORT, r.keyId, r.secret)
        val s = ParentClient.command(child, Command(Command.LOCK))
        assertTrue(s.status!!.locked)
    }

    /** Some keyboards on phones set to Arabic type ٠١٢٣٤٥٦٧٨٩ instead of 0123456789. */
    @Test fun pairWithArabicIndicDigits() = runBlocking {
        val arabic = Prefs.pairCode.map { '\u0660' + (it - '0') }.joinToString("")
        val r = ParentClient.pair("127.0.0.1", Proto.PORT, arabic, "s1")
        assertTrue(r.toString(), r.ok)
    }

    /** First reply lost -> parent taps "Link" again with the same code: must still succeed. */
    @Test fun retryAfterLostReplySucceeds() = runBlocking {
        val code = Prefs.pairCode
        val first = ParentClient.pair("127.0.0.1", Proto.PORT, code, "same-session")
        val retry = ParentClient.pair("127.0.0.1", Proto.PORT, code, "same-session")
        assertTrue(retry.ok)
        assertEquals(first.secret, retry.secret)
        assertEquals(1, Prefs.parents.size)
    }

    /** Someone else reusing an already-used code gets a clear "used" answer, not access. */
    @Test fun usedCodeRejectedForOtherPhone() = runBlocking {
        val code = Prefs.pairCode
        assertTrue(ParentClient.pair("127.0.0.1", Proto.PORT, code, "phone-a").ok)
        val other = ParentClient.pair("127.0.0.1", Proto.PORT, code, "phone-b")
        assertEquals("used", other.error)
    }

    @Test fun wrongCodeRejected() = runBlocking {
        val wrong = ((Prefs.pairCode.toInt() + 1) % 1_000_000).toString().padStart(6, '1')
        assertEquals("code", ParentClient.pair("127.0.0.1", Proto.PORT, wrong, "x").error)
    }

    /** The parent finds the child by asking each Wi-Fi address "are you Amaan?". */
    @Test fun helloIdentifiesChildPhone() {
        val c = java.net.URL("http://127.0.0.1:${Proto.PORT}/hello").openConnection() as java.net.HttpURLConnection
        val h = Prefs.json.decodeFromString<app.amaan.family.core.Hello>(c.inputStream.bufferedReader().readText())
        assertEquals("amaan", h.app)
        assertEquals("مرتضى", h.name)
        assertEquals(Prefs.childId, h.id)
    }
}
