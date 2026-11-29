package com.hopla.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ReplayTest {
    private val x = Xtream("http://host:8080", "bob", "s3cret")

    @Test fun archiveDaysReadFromPanelAndKeptInCache() {
        val live = parseLive("""[{"stream_id":7,"name":"TF1","category_id":"2","tv_archive":1,"tv_archive_duration":"3"},
            {"stream_id":8,"name":"M6","category_id":"2","tv_archive":"0"}]""".reader(), mapOf("2" to "FR"), x, "ts")
        assertEquals(listOf(3, 0), live.map { it.archive })
        val out = java.io.ByteArrayOutputStream()
        writeCatalog(Catalog(live), out, x.secret)
        assertEquals(live, readCatalog(java.io.ByteArrayInputStream(out.toByteArray()), x.secret)!!.live)
    }

    @Test fun timeshiftAddressInServerTime() {
        val ch = Channel("TF1", "FR", x.live(7, "ts"), archive = 3)
        val start = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = TimeZone.getTimeZone("UTC") }.parse("2026-11-29 19:00")!!.time
        assertEquals("http://host:8080/timeshift/bob/s3cret/90/2026-11-29:20-00/7.ts", x.timeshift(ch, start, 90, "Europe/Paris"))
        assertNull(x.timeshift(Channel("M3U", "", "http://other/stream"), start, 90, ""))
    }

    @Test fun serverZoneFromAccount() {
        assertEquals("Europe/Paris", parseAccount("""{"user_info":{"auth":1},"server_info":{"timezone":"Europe/Paris"}}""")!!.zone)
    }
}

class GuideTest {
    private fun p(from: Int, to: Int) = Programme(from * 60_000L, to * 60_000L, "p$from", "")

    @Test fun halfHourRoundsDown() {
        assertEquals(30 * 60_000L, halfHour(59 * 60_000L))
        assertEquals(0L, halfHour(29 * 60_000L))
    }

    @Test fun pickAtPrefersAiringThenNext() {
        val row = listOf(p(0, 30), p(30, 90), p(120, 150))
        assertEquals(p(30, 90), pickAt(row, 45 * 60_000L))
        assertEquals(p(120, 150), pickAt(row, 100 * 60_000L)) // a gap: the next one
        assertEquals(p(120, 150), pickAt(row, 200 * 60_000L)) // past the end: the last one
        assertNull(pickAt(emptyList(), 0))
    }

    @Test fun durationReadsLikeATv() {
        assertEquals("40 min", duration(40))
        assertEquals("1 h 05", duration(65))
    }
}

class RemoteTest {
    @Test fun seekSpeedsUpWhileHeld() {
        assertEquals(10_000L, seekStep(0, forward = false))
        assertEquals(30_000L, seekStep(0, forward = true))
        assertTrue(seekStep(40, true) > seekStep(15, true) && seekStep(15, true) > seekStep(5, true))
    }

    @Test fun lettersStartWhereTheirTitlesStart() {
        assertEquals('E', letterOf("Écosse"))
        assertEquals('#', letterOf("24 heures"))
        assertEquals(listOf('#' to 0, 'A' to 1, 'B' to 3), letterStarts(listOf("1917", "Alien", "Avatar", "Batman")))
    }

    @Test fun digitsFromRemoteKeys() {
        assertEquals('7', digitOf(androidx.compose.ui.input.key.Key.Seven))
        assertEquals('0', digitOf(androidx.compose.ui.input.key.Key.NumPad0))
        assertNull(digitOf(androidx.compose.ui.input.key.Key.DirectionUp))
    }
}
