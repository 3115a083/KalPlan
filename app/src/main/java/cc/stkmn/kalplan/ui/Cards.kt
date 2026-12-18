package cc.stkmn.kalplan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cc.stkmn.kalplan.R

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import cc.stkmn.kalplan.domain.model.*
import cc.stkmn.kalplan.extraction.*
import cc.stkmn.kalplan.ui.theme.ThemeChoice
import java.time.*
import java.time.format.DateTimeFormatter

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import android.content.Intent
import android.net.Uri
import net.openid.appauth.AuthorizationService
import java.util.Locale

internal fun template(raw:String,l:Letter,c:AppointmentCandidate?)=Regex("""\{(subject|place|date|body)\}""").replace(raw) {
    when(it.groupValues[1]){
        "subject" -> l.subject
        "place" -> c?.locationText.orEmpty()
        "date" -> c?.start?.let { time->fmt.format(time) }.orEmpty()
        else -> l.body
    }
}
@Composable internal fun ReviewCard(r:Review,vm:Dispatcher,edit:()->Unit) {
    val l=r.letter
    var expanded by remember(vm.focus){mutableStateOf(vm.focus==l.id)}
    val s=vm.settings
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(l.subject.ifBlank { l.body.lineSequence().first().take(80) },style=MaterialTheme.typography.titleLarge)
            if(l.sender.isNotBlank()) Text(l.sender)
            Text(T("Priorität |Priority ")+r.score+" · "+fmt.format(Instant.ofEpochMilli(l.received)),style=MaterialTheme.typography.labelLarge)
            if(r.result.labels.isNotEmpty()) Text(r.result.labels.joinToString(" · "){it.name})
            if(l.state.isNotEmpty()) Text(when(l.state){
                "later" -> T("Später|Later")
                "sent" -> T("Antwort gesendet|Reply sent")
                "simulated" -> T("Simuliert|Simulated")
                "test" -> T("An Testadresse gesendet|Sent to test address")
                "pending" -> T("Versandstatus unklar. Gesendet-Ordner prüfen.|Delivery uncertain. Check Sent folder.")
                else -> T("Erledigt|Done")
            },color=MaterialTheme.colorScheme.primary)
            if(r.unclear) Text(T("Manuell prüfen|Review required"),color=MaterialTheme.colorScheme.error)
            if(r.result.issues.any { it.code=="quoted" }) Text(T("Zitate ausgelassen|Quotes excluded"))
            if(r.result.issues.any { it.code=="date_order" }) Text(T("Tag und Monat prüfen|Check day and month"))
            if(r.result.candidates.isEmpty()) Text(T("Kein Datum erkannt|No date detected"))
            r.result.candidates.take(if(expanded) 40 else 2).forEach { Slot(it,vm,r) }
            TextButton({expanded=!expanded}){Text(if(expanded) T("Schließen|Close") else T("Details und Antwort|Details and reply"))}
            if(expanded) {
                Text(r.reason)
                r.result.fields.values.forEach { Text(it.key+" · "+it.value+" · "+(it.evidence.confidence*100).toInt()+"%") }
                androidx.compose.foundation.text.selection.SelectionContainer {Text(l.body)}
                if(s.attachment!=0) l.files.forEachIndexed { index,info ->
                    val bytes=info.split(" · ").dropLast(1).lastOrNull()?.toLongOrNull()?:0
                    if(s.attachment==2 || (!info.endsWith("true") && !info.contains("logo",true) && info.contains(s.filter,true) && bytes<=s.maxSize*1024L)) {
                        TextButton({ vm.openAttachment(l,index) },enabled=!vm.busy){Text(T("Extern öffnen · |Open externally · ")+info)}
                    }
                }
                if(l.state=="pending") Text(T("Keine automatische Wiederholung. Vor dem erneuten Öffnen prüfen, ob eine Antwort gesendet wurde.|No automatic retry. Check whether a reply was sent before reopening."))
                if(l.state.isEmpty()){
                    ProfileEditor(vm,r)
                    TextButton(edit,enabled=!vm.busy && vm.editor.body.isBlank()){Text(T("Mail korrigieren|Correct email"))}
                    JourneyEditor(vm,r)
                    Reply(vm,r)
                    TextButton({vm.change(l.id){it.copy(state="done")}},enabled=!vm.busy){Text(T("Lokal erledigt|Mark done locally"))}
                } else {
                    Text(l.draft)
                    if(l.state=="pending") {
                        var reset by remember { mutableStateOf(false) }
                        Flag(T("Geprüft, keine Zustellung erfolgt|Checked, no delivery occurred"),reset){reset=it}
                        if(reset) OutlinedButton({vm.change(l.id){it.copy(state="",lockedStart=null,lockedEnd=null)}}){Text(T("Entwurf wieder öffnen|Reopen draft"))}
                    }
                    if(l.state in listOf("done","later","simulated","test") && l.reserved!="pending")
                        TextButton({vm.change(l.id){it.copy(state="",reserved="",lockedStart=null,lockedEnd=null)}}){Text(T("Wieder öffnen|Reopen"))}
                    if(l.decision=="yes" && l.state in setOf("sent","test","simulated")) Hold(vm,r)
                }
                if(l.state!="pending" && l.reserved.isBlank()) {
                    var erase by remember { mutableStateOf(false) }
                    TextButton({erase=true},enabled=!vm.busy){Text(T("Lokal entfernen|Remove locally"))}
                    if(erase) AlertDialog(onDismissRequest={erase=false},
                        title={Text(T("Lokale Kopie und Entwurf entfernen?|Remove local copy and draft?"))},
                        text={Text(T("Die Originalmail bleibt erhalten.|The original email is retained."))},
                        confirmButton={TextButton({vm.execute {
                            Vault.edit(vm.ctx){ b -> b.copy(letters=b.letters.filterNot { it.id==l.id }) }
                            if(vm.original?.id==l.id) vm.clear()
                        }}){Text(T("Entfernen|Remove"))}},dismissButton={TextButton({erase=false}){Text(T("Abbrechen|Cancel"))}})
                }
                if(vm.failed) Text(T("Aktion fehlgeschlagen. Konflikte, Berechtigung und Verbindung prüfen.|Action failed. Check conflicts, permissions and connection."),color=MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable internal fun Slot(c:AppointmentCandidate,vm:Dispatcher,r:Review) {
    val start=c.start
    val end=c.end
    HorizontalDivider()
    if(start==null || end==null || end<=start){
        Text(c.localDate.toString()+" · "+T("Zeit prüfen|Check time"));return
    }
    val s=vm.settings
    val minutes=Duration.between(start,end).toMinutes()
    Text(fmt.format(start)+" – "+end.atZone(berlin).toLocalTime(),style=MaterialTheme.typography.titleMedium)
    Text("$minutes min · "+(c.confidence*100).toInt()+"%"+if("assumed" in c.warnings) T(" · angenommen · | · assumed · ")+r.fallback else "")
    if("year_inferred" in c.warnings || "explicit_year_suspicious" in c.warnings) Text(T("Jahr prüfen|Check year"))
    Text(if(c.mode==AppointmentMode.ONLINE) "Online · "+s.home else (c.locationText.orEmpty()+" · "+T("Fahrzeit prüfen|Check travel time")))
    val j=vm.routeResult?.takeIf { vm.routeId==r.letter.id }
    val e=estimate(s,minutes,j?.minutes?:0.0,j?.km?:0.0)
    if(e.total>0) Text(T("Schätzung · Arbeit, Fahrt, Strecke und Pauschale|Estimate · labour, travel, distance and fee")+"\n"+
        "%.2f + %.2f + %.2f = %.2f €".format(e.labour,e.travel,e.distance,e.total))
    OutlinedButton({vm.check(c,r.letter.id)},enabled=!vm.busy){Text(T("Belegung prüfen|Check availability"))}
    if(vm.checked==c) {
        val conflict=overlaps(c,vm.schedule,s.buffer)
        Text(when{
            conflict -> T("Konflikt oder zu wenig Puffer|Conflict or insufficient buffer")
            s.selected.isEmpty() -> T("Nur lokale Reservierungen geprüft|Only local holds checked")
            c.mode==AppointmentMode.ONLINE -> T("Zeitlich machbar|Time available")
            else -> T("Möglicherweise machbar|Possibly feasible")
        },color=if(conflict) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        vm.schedule.forEach { event ->
            Text(listOfNotNull(fmt.format(event.start)+" – "+fmt.format(event.end),event.title,event.location,event.description).joinToString(" · "))
        }
    }
}

@Composable private fun JourneyEditor(vm:Dispatcher,r:Review) {
    var show by remember { mutableStateOf(false) }
    TextButton({show=!show}){Text(T("Fahrzeit berechnen|Estimate travel"))}
    if(!show) return
    val c=r.result.candidates.firstOrNull()
    val s=vm.settings
    var origin by remember {mutableStateOf("")}
    var dest by remember {mutableStateOf(if(c?.mode==AppointmentMode.ONLINE)s.home else c?.locationText.orEmpty())}
    Field(T("Start, sonst vorheriger Termin oder Standardort|Origin, blank for previous event or home base"),origin){origin=it}
    Field(T("Ziel|Destination"),dest){dest=it}
    Text(T("Offline mit Koordinaten wie 52.52,13.40. Online sendet Adressen an den Geräte-Geocoder und Koordinaten an OSRM. © OpenStreetMap-Mitwirkende.|Offline with coordinates like 52.52,13.40. Online sends addresses to device geocoder and coordinates to OSRM. © OpenStreetMap contributors."))
    fun compute(online:Boolean)=vm.execute {
        vm.routeResult=null
        val prev=if(origin.isBlank() && c?.start!=null && s.selected.isNotEmpty())
            agenda(vm.ctx,s,c,true).filter { it.end<=c.start && it.end>=c.start.minusSeconds(s.threshold*60L) }.maxByOrNull { it.end }?.location else null
        vm.routeResult=route(vm.ctx,origin.ifBlank { prev?:s.home },dest,online)
        vm.routeId=r.letter.id
    }
    Row {
        TextButton({compute(false)},enabled=!vm.busy){Text("Offline")}
        TextButton({compute(true)},enabled=!vm.busy){Text("OSRM · "+vm.book.calls+"/"+s.limit)}
    }
    if(vm.routeId==r.letter.id) vm.routeResult?.let { Text("%.1f km · %.0f–%.0f min".format(it.km,it.minimum,it.minutes)) }
}

@Composable private fun ProfileEditor(vm:Dispatcher,r:Review) {
    var show by remember {mutableStateOf(false)}
    TextButton({show=!show}){Text(T("Erkennung trainieren|Configure extraction"))}
    if(!show) return
    val a=vm.book.accounts.find { it.id==r.letter.account }
    val rules=a?.rules?:vm.settings.localRules
    Text(a?.user?:T("Alle lokalen Importe|All local imports"))
    fun save(items:List<ExtractorRule>){
        if(a==null) vm.save(vm.settings.copy(localRules=items)) else vm.saveAccount(a.copy(rules=items))
    }
    rules.forEach { rule -> TextButton({save(rules-rule)}){Text(rule.semantic.name+" · "+rule.sampleLabel.orEmpty()+" ×")} }
    val fields=listOf(SemanticField.DATE,SemanticField.TIME,SemanticField.END_TIME,SemanticField.DURATION,SemanticField.LOCATION,SemanticField.ONLINE_OR_LOCATION)
    var selected by remember { mutableStateOf<SemanticField?>(null) }
    fields.forEach { f -> TextButton({selected=f}) { Text((if(f==selected)"✓ " else "")+f.name.replace('_',' ')) } }
    selected?.let { f ->
        Text(T("Passende Zeile für das Feld wählen|Choose a matching line for this field"))
        GuidedRuleFactory.candidates(r.source).take(30).forEach { candidate ->
            TextButton({
                val rule=GuidedRuleFactory.extractor(candidate,f.name.lowercase(),f,true)
                save(rules.filterNot { it.semantic==f }+rule)
                selected=null
            }){Text(candidate.sourceLine.take(130))}
        }
    }
}

@Composable private fun Reply(vm:Dispatcher,r:Review) {
    val l=r.letter
    val s=vm.settings
    val account=vm.book.accounts.find { it.id==l.account }
    var choice by remember(l.id){ mutableIntStateOf(l.choice) }
    val c=r.result.candidates.getOrNull(choice)
    var draft by remember(l.id){mutableStateOf(l.draft)}
    var decision by remember(l.id){mutableStateOf(l.decision)}
    var stage by remember(l,s,c){mutableIntStateOf(0)}
    val recipient=s.test.ifBlank { l.sender }
    val possible=s.simulation || (account!=null && recipient.isNotBlank() && s.selected.isNotEmpty())
    if(r.result.candidates.size>1) r.result.candidates.take(40).forEachIndexed { index,slot ->
        Flag(slot.start?.let { fmt.format(it) }?:slot.localDate.toString(),choice==index){choice=index;decision="";draft=""}
    }
    fun compose(pick:String){
        decision=pick
        val body=if(pick=="yes") account?.accept.orEmpty().ifBlank {s.yes}.ifBlank {
            T("Vielen Dank. Ich kann den Termin am {date} übernehmen.|Thank you. I can accept the appointment on {date}.")
        } else s.no.ifBlank { T("Leider bin ich zu diesem Zeitpunkt verhindert.|Unfortunately I am unavailable at that time.") }
        draft=template(body,l,c)+"\n\n"+account?.signature.orEmpty()
    }
    if(vm.focus==l.id && vm.suggested.isNotBlank()) Text(if(vm.suggested=="yes") T("Zusage prüfen|Review acceptance") else T("Absage prüfen|Review decline"))
    Row {
        TextButton({compose("yes")},enabled=c?.start!=null && c.end!=null && c.end>c.start){Text(T("Zusage|Accept"))}
        TextButton({compose("no")}){Text(T("Absage|Decline"))}
    }
    TextButton({decision="manual";draft=l.draft}){Text(T("Frei antworten|Custom reply"))}
    if(decision.isBlank()) return
    Text(modeName(s))
    Field(if(decision=="yes") T("Zusage|Acceptance") else if(decision=="no") T("Absage|Decline") else T("Antwort|Reply"),draft,lines=4){draft=it}
    val prepared=l.copy(draft=draft,choice=choice,decision=decision)
    TextButton({vm.change(l.id){prepared}},enabled=!vm.busy){Text(T("Entwurf speichern|Save draft"))}
    if(!possible) Text(T("Für Versand sind eine Kontomail und ein Kalender nötig.|Delivery requires an account email and a calendar."))
    Button({stage=1},enabled=possible && !vm.busy && draft.isNotBlank()){Text(T("Antwort prüfen|Review reply"))}
    if(stage>0) AlertDialog(onDismissRequest={stage=0},
        title={Text(if(stage==1) T("1/2 · Empfänger prüfen|1/2 · Check recipient") else T("2/2 · Verbindlich bestätigen|2/2 · Confirm action"))},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(modeName(s))
            Text(account?.user.orEmpty()+" → "+recipient)
            Text(l.subject)
            c?.start?.let {Text(fmt.format(it)+" · Europe/Berlin")}
            Text(draft)
        }},
        confirmButton={TextButton({
            if(stage==1) stage=2 else {
                stage=0
                vm.focus=l.id
                vm.deliver(prepared,account,recipient,c?.takeIf { it.start!=null && it.end!=null })
            }
        }){Text(if(stage==1) T("Weiter|Next") else if(s.simulation) T("Simulieren|Simulate") else T("Jetzt senden|Send now"))}},
        dismissButton={TextButton({stage=0}){Text(T("Abbrechen|Cancel"))}})
}

@Composable private fun Hold(vm:Dispatcher,r:Review) {
    val l=r.letter
    val s=vm.settings
    val c=r.result.candidates.getOrNull(if(l.lockedStart!=null)0 else l.choice)?:return
    if(l.reserved.isNotBlank()){
        Text(if(l.reserved=="pending") T("Reservierung unklar. Kalender kontrollieren.|Hold uncertain. Check calendar.") else T("Vorläufig reserviert|Tentative hold"))
        return
    }
    val real=l.state=="sent" && !s.simulation && s.test.isBlank()
    var title by remember { mutableStateOf("[Reserviert] "+l.subject.take(100)) }
    var note by remember {mutableStateOf(template(s.description,l,c))}
    var confirm by remember {mutableStateOf(false)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ if(it)confirm=true else vm.failed=true }
    Field(T("Titel|Title"),title){title=it}
    TextButton({note=l.body}){Text(T("Mailtext übernehmen|Use email text"))}
    Field(T("Beschreibung bearbeiten|Edit description"),note,lines=3){note=it}
    val name=if(real)vm.calendars.find {it.id==s.target}?.displayName.orEmpty() else T("Nur lokal|Local only")
    Button({if(real)permission.launch(android.Manifest.permission.WRITE_CALENDAR) else confirm=true},enabled=!vm.busy && name.isNotEmpty()){
        Text(T("Reservieren|Place hold")+" · "+name)
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(name)},text={Text(title+"\n"+fmt.format(c.start)+"\n"+note,Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={TextButton({confirm=false;vm.reservation(l,c,title,note)}){Text(T("Reservieren|Place hold"))}},
        dismissButton={TextButton({confirm=false}){Text(T("Abbrechen|Cancel"))}})
}
