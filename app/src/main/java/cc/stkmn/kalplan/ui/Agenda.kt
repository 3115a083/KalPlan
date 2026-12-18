package cc.stkmn.kalplan.ui

import android.content.*
import android.provider.CalendarContract.*
import android.location.Geocoder
import cc.stkmn.kalplan.infrastructure.calendar.AndroidCalendarReader
import cc.stkmn.kalplan.domain.port.*
import cc.stkmn.kalplan.domain.model.*
import java.time.*
import kotlinx.coroutines.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import kotlin.math.*

internal val berlin=ZoneId.of("Europe/Berlin")
internal suspend fun agenda(ctx:Context,s:Settings,c:AppointmentCandidate,route:Boolean=false):List<CalendarEventRef> {
    val start=requireNotNull(c.start)
    val day=start.atZone(berlin).toLocalDate().atStartOfDay(berlin)
    val from=minOf(day.toInstant(),start.minusSeconds(max(s.threshold,s.buffer)*60L))
    val to=maxOf(day.plusDays(1).toInstant(),requireNotNull(c.end).plusSeconds(s.buffer*60L))
    require(s.selected.isNotEmpty())
    require(AndroidCalendarReader(ctx).calendars().map { it.id }.containsAll(s.selected))
    return s.selected.flatMap { id ->
        val p=s.visibility[id]?:Privacy()
        val fields=buildSet {
            if(p.title) add(Instances.TITLE)
            if(p.location || (route && p.route)) add(Instances.EVENT_LOCATION)
            if(p.details) add(Instances.DESCRIPTION)
        }
        AndroidCalendarReader(ctx,fields).events(from,to,setOf(id))
    }.filter { it.busyStatus!=CalendarBusyStatus.FREE }.sortedBy { it.start }
}
internal fun overlaps(c:AppointmentCandidate,events:List<CalendarEventRef>,buffer:Int):Boolean =
    events.any { it.start<requireNotNull(c.end).plusSeconds(60L*buffer) && it.end>requireNotNull(c.start).minusSeconds(60L*buffer) }

internal fun reserve(ctx:Context,id:String,title:String,description:String,c:AppointmentCandidate):String {
    val values=ContentValues().apply {
        put(Events.CALENDAR_ID,id.toLong())
        put(Events.TITLE,title)
        put(Events.DESCRIPTION,description)
        put(Events.DTSTART,requireNotNull(c.start).toEpochMilli())
        put(Events.DTEND,requireNotNull(c.end).toEpochMilli())
        put(Events.EVENT_TIMEZONE,berlin.id)
        put(Events.STATUS,Events.STATUS_TENTATIVE)
        put(Events.AVAILABILITY,Events.AVAILABILITY_BUSY)
    }
    return requireNotNull(ctx.contentResolver.insert(Events.CONTENT_URI,values)?.lastPathSegment)
}
internal data class Journey(val km:Double,val minutes:Double,val minimum:Double=minutes)
internal fun rough(a:Pair<Double,Double>,b:Pair<Double,Double>):Journey {
    val e=cc.stkmn.kalplan.domain.proximity.ApproximateTravelEstimator().estimate(GeoPoint(a.first,a.second),GeoPoint(b.first,b.second))
    return Journey(e.straightLineKm,e.estimatedMinutesMax.toDouble(),e.estimatedMinutesMin.toDouble())
}
internal fun coords(raw:String):Pair<Double,Double>? {
    val p=raw.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    return if(p.size==2 && p[0] in -90.0..90.0 && p[1] in -180.0..180.0) p[0] to p[1] else null
}
internal suspend fun route(ctx:Context,origin:String,dest:String,online:Boolean):Journey=withContext(Dispatchers.IO) {
    val places=Vault.read(ctx).settings.places.lines()
    fun local(value:String):Pair<Double,Double>? {
        coords(value)?.let { return it }
        return places.mapNotNull { line ->
            val key=line.substringBefore(';').trim()
            if(key.isNotBlank() && Regex("(?<![\\p{L}0-9])"+Regex.escape(key)+"(?![\\p{L}0-9])",RegexOption.IGNORE_CASE).containsMatchIn(value))
                coords(line.substringAfter(';')) else null
        }.distinct().singleOrNull()
    }
    if(!online) return@withContext rough(requireNotNull(local(origin)),requireNotNull(local(dest)))
    Vault.edit(ctx){ b ->
        val today=LocalDate.now().toString()
        val used=if(today==b.routeDay) b.calls else 0
        require(used<b.settings.limit)
        b.copy(routeDay=today,calls=used+1)
    }
    fun locate(value:String):Pair<Double,Double> {
        require(value.isNotBlank())
        return local(value) ?: requireNotNull(Geocoder(ctx).getFromLocationName(value,1)?.firstOrNull()).let { it.latitude to it.longitude }
    }
    val a=locate(origin)
    val b=locate(dest)
    val url="https://router.project-osrm.org/route/v1/driving/"+a.second+","+a.first+";"+b.second+","+b.first+"?overview=false"
    val conn=URL(url).openConnection() as HttpsURLConnection
    try {
        conn.setRequestProperty("User-Agent","KalPlan/0.3 (github.com/3115a083/KalPlan)")
        conn.connectTimeout=10000
        conn.readTimeout=12000
        conn.instanceFollowRedirects=false
        require(conn.responseCode==200)
        val data=conn.inputStream.bufferedReader().use { it.readText() }
        val obj=JSONObject(data).getJSONArray("routes").getJSONObject(0)
        Journey(obj.getDouble("distance")/1000,ceil(obj.getDouble("duration")/60))
    } finally { conn.disconnect() }
}
