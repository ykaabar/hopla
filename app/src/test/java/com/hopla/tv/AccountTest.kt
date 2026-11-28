package com.hopla.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun readsTheEndDateInSecondsAsStringOrNumber() {
        assertEquals(1_893_456_000_000L, parseAccount("""{"user_info":{"auth":1,"exp_date":"1893456000","max_connections":"2"}}""")!!.expires)
        assertEquals(1_893_456_000_000L, parseAccount("""{"user_info":{"auth":1,"exp_date":1893456000}}""")!!.expires)
        assertEquals(2, parseAccount("""{"user_info":{"max_connections":"2"}}""")!!.maxConnections)
    }

    @Test fun unlimitedAccountsHaveNoEndDate() {
        listOf("null", "\"null\"", "\"\"", "0", "\"0\"").forEach {
            assertNull(it, parseAccount("""{"user_info":{"auth":1,"exp_date":$it}}""")!!.expires)
        }
        assertNull(parseAccount("""{"user_info":{"auth":1}}""")!!.expires)
        assertEquals("Abonnement sans date de fin", Account(null, 1, false).label(now))
        assertFalse(Account(null, 1, false).endingSoon(now))
    }

    @Test fun noUserInfoIsNoAccount() {
        assertNull(parseAccount("""{"server_info":{}}"""))
    }

    @Test fun warnsInTheLastWeekAndOnceOver() {
        assertFalse(Account(now + 30 * day, 1, false).endingSoon(now))
        assertTrue(Account(now + 7 * day, 1, false).endingSoon(now))
        assertTrue(Account(now - day, 1, false).endingSoon(now))
    }

    @Test fun labelSaysHowLongIsLeft() {
        assertTrue(Account(now + 5 * day + 1000, 1, false).label(now).endsWith("(encore 5 jours)"))
        assertEquals("Abonnement : se termine demain", Account(now + day + 1000, 1, false).label(now))
        assertEquals("Abonnement : se termine aujourd'hui", Account(now + 1000, 1, false).label(now))
        assertTrue(Account(now - 2 * day, 1, false).label(now).startsWith("Abonnement terminé le "))
        assertFalse(Account(now + 90 * day, 1, false).label(now).contains("encore"))
    }
}
