package cc.stkmn.kalplan.ui

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import cc.stkmn.kalplan.domain.port.*
import cc.stkmn.kalplan.domain.model.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class DispatchTest {
    private val request=Letter(id="A",account="account",body="Praxis Berlin 2027-01-04 10:00")
    private val options=Settings(tags="Praxis;20;45\nPraxis+Berlin;20;90")
    @Test fun labelTiePrefersLonger() {
        val result=assess(request,Book(settings=options))
        assertEquals(2,result.result.labels.size)
        val c=result.result.candidates.single()
        assertTrue("assumed" in c.warnings)
        assertEquals(90L,Duration.between(c.start,c.end).toMinutes())
    }
    @Test fun accountOverridesLabels(){
        val a=Account(id="account",duration=75)
        val c=assess(request,Book(accounts=listOf(a),settings=options)).result.candidates.single()
        assertEquals(75L,Duration.between(c.start,c.end).toMinutes())
    }
    @Test fun heldTimesAreStable(){
        val held=request.copy(lockedStart=1000,lockedEnd=61000,state="sent")
        val c=assess(held,Book(settings=options)).result.candidates.single()
        assertEquals(Instant.ofEpochMilli(61000),c.end)
    }
    @Test fun roundingAndTravel(){
        val s=Settings(step=15,rate=60.0,travelRate=30.0,flat=5.0,kmRate=0.5)
        assertEquals(100.0,estimate(s,61,30.0,10.0).total,0.001)
    }
    @Test fun vacationInclusive(){
        val s=Settings(days="12345",pause="2027-01-04")
        assertFalse(permitted(s,LocalDate.parse("2027-01-04")))
        assertTrue(permitted(s,LocalDate.parse("2027-01-05")))
        assertFalse(permitted(s,LocalDate.parse("2027-01-09")))
    }
    @Test fun adjacentNeedsBuffer(){
        val c=assess(request,Book()).result.candidates.single()
        val end=requireNotNull(c.end)
        val events=listOf(CalendarEventRef("a","b",end,end.plusSeconds(60),null,null,null,false,CalendarBusyStatus.BUSY))
        assertFalse(overlaps(c,events,0))
        assertTrue(overlaps(c,events,1))
    }
    @Test fun multipleRecipientsRejected(){
        assertTrue(runCatching { address("one@example.invalid,two@example.invalid") }.isFailure)
        assertTrue(runCatching { address("one@example.invalid\r\nBcc: other@example.invalid") }.isFailure)
    }
    @Test fun roundTrip(){
        val original=Book(letters=listOf(request),settings=options)
        assertEquals(original,Json.decodeFromString<Book>(Json.encodeToString(original)))
    }
}
