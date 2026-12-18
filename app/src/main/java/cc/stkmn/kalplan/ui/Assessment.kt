package cc.stkmn.kalplan.ui

import cc.stkmn.kalplan.extraction.*
import cc.stkmn.kalplan.domain.model.*
import java.time.*
import kotlin.math.*

internal data class Review(val letter:Letter,val result:ExtractionResult,val score:Int,val reason:String,val fallback:String) {
    val source get()=letter.input()
    val unclear get()=result.candidates.size!=1 || result.candidates.any {
        it.start==null || it.warnings.any { w -> w!="assumed" } || it.end==null || it.end<=it.start
    } || result.issues.any { it.severity==IssueSeverity.NEEDS_REVIEW }
}

internal fun assess(l:Letter,b:Book):Review {
    val s=b.settings
    val a=b.accounts.find { it.id==l.account }
    val rules=a?.rules ?: s.localRules
    val profile=if(rules.isEmpty()) null else ExtractionProfile(id="guided",name="Guided",extractors=rules)
    val raw=ReviewParser().extract(l.input(),profile)
    val labels=s.tags.lines().mapNotNull { line ->
        val parts=line.split(';').map { it.trim() }
        val name=parts.first()
        if(name.isBlank() || !name.split('+').all { l.input().combined.contains(it,true) || l.sender.contains(it,true) }) null
        else RequestLabel(name,name,parts.getOrNull(1)?.toIntOrNull()?.coerceIn(-100,100)?:0,
            parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..1440 })
    }.distinctBy { it.id }.sortedWith(compareByDescending<RequestLabel> { it.priority }.thenByDescending { it.defaultDurationMinutes?:0 })
    val label=labels.firstOrNull { it.defaultDurationMinutes!=null }
    val override=a?.duration?.takeIf { it in 1..1440 }
    val minutes=override ?: label?.defaultDurationMinutes ?: s.minutes
    val slots=if(l.state.isNotBlank() && l.lockedStart!=null && l.lockedEnd!=null){
        val start=Instant.ofEpochMilli(l.lockedStart)
        val end=Instant.ofEpochMilli(l.lockedEnd)
        listOf(AppointmentCandidate(start,end,Duration.between(start,end).toMinutes().toInt(),null,null,1.0))
    } else raw.candidates.map { c ->
        if(c.start!=null && c.end==null) c.copy(end=c.start.plusSeconds(minutes*60L),warnings=c.warnings+"assumed")
        else c
    }
    val length=slots.firstOrNull()?.let { if(it.start!=null && it.end!=null) Duration.between(it.start,it.end).toMinutes() else 0 }?:0
    val sender=if(s.preferred.split(';').any { it.isNotBlank() && l.sender.contains(it.trim(),true) }) 20 else 0
    val age=((System.currentTimeMillis()-l.received)/3600000).coerceIn(0,48).toInt()/2
    val duration=(length/30).toInt().coerceIn(0,12)
    val confidence=((slots.firstOrNull()?.confidence?:0.0)*10).toInt()
    val points=labels.sumOf { it.priority }
    val score=points+sender+duration+confidence-age
    return Review(l,raw.copy(labels=labels,candidates=slots),score,
        "Labels $points · @ $sender · min $duration · % $confidence · h −$age",
        if(override!=null) "Profil" else label?.name?:"Standard")
}

internal data class Estimate(val labour:Double,val travel:Double,val distance:Double) {
    val total get()=labour+travel+distance
}
internal fun estimate(s:Settings,minutes:Long,drive:Double,km:Double):Estimate {
    val billed=ceil(minutes.toDouble()/s.step)*s.step
    return Estimate(billed*s.rate/60,drive*s.travelRate/60,km*s.kmRate+s.flat)
}
internal fun permitted(s:Settings,now:LocalDate):Boolean =
    now.dayOfWeek.value.toString() in s.days && (s.pause.isBlank() || now>LocalDate.parse(s.pause))
