package cc.stkmn.kalplan.extraction

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ReviewParserTest {
    private fun parse(text: String) = ReviewParser().extract(
        ExtractionInput("", "", text, Instant.parse("2026-12-01T10:00:00Z"))
    )

    @Test fun englishFallback() {
        val slot = parse("January 12, 2027 at 3 pm").candidates.single()
        assertEquals(15, slot.localStartTime?.hour)
        assertEquals(12, slot.localDate?.dayOfMonth)
    }

    @Test fun quotedReply() {
        val result = parse("Nein danke\nOn Monday Alice wrote:\n05.01.2027 10:00")
        assertTrue(result.candidates.isEmpty())
        assertTrue(result.issues.any { it.code == "quoted" })
    }

    @Test fun ambiguousDayAndMonth() {
        assertTrue(parse("04/05/2027 10:00").issues.any { it.code == "date_order" })
    }

    @Test fun streetNameIsNotDuration() {
        assertNull(FlexibleTemporalParser().parseDurationMinutes("12 Hauptstraße"))
    }
}
