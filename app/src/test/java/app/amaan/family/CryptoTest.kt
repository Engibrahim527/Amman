package app.amaan.family

import app.amaan.family.core.Crypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.fail
import org.junit.Test

class CryptoTest {
    @Test fun roundTrip() {
        val key = Crypto.newSecret()
        val msg = """{"op":"command","cmd":{"type":"lock"}} أمان"""
        val enc = Crypto.encrypt(key, msg)
        assertNotEquals(msg, enc)
        assertEquals(msg, Crypto.decrypt(key, enc))
        assertNotEquals(enc, Crypto.encrypt(key, msg)) // fresh IV every time
    }

    @Test fun wrongKeyRejected() {
        val enc = Crypto.encrypt(Crypto.newSecret(), "lock")
        try { Crypto.decrypt(Crypto.newSecret(), enc); fail() } catch (_: Exception) {}
    }

    @Test fun tamperingRejected() {
        val key = Crypto.newSecret()
        val raw = Crypto.unb64(Crypto.encrypt(key, "unlock"))
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 1).toByte()
        try { Crypto.decrypt(key, Crypto.b64(raw)); fail() } catch (_: Exception) {}
    }

    @Test fun codeIsSixDigits() {
        repeat(200) { val c = Crypto.code6(); assertEquals(6, c.length); c.toInt() }
    }
}
