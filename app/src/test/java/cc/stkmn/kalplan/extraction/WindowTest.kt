package cc.stkmn.kalplan.extraction

import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowTest {
    private fun hours(raw: String) = FlexibleTemporalParser().parse(
        raw, reference = ZonedDateTime.parse("2026-12-01T10:00:00Z")
    ).candidates.map { it.startTime?.hour }

    @Test fun independentTimes() {
        assertEquals(listOf(9, 14), hours("04.01.2027 09:00 bis 10:00\n05.01.2027 14:30"))
    }

    @Test fun missingTimeIsNotCopied() {
        assertEquals(listOf(9, null), hours("04.01.2027 09:00\n05.01.2027"))
    }

    @Test fun sharedTime() {
        assertEquals(listOf(12, 12), hours("04.01.2027 oder 05.01.2027 um 12:00"))
    }
}
