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

@Composable internal fun Field(label:String,value:String,secret:Boolean=false,lines:Int=1,onChange:(String)->Unit) {
    OutlinedTextField(value,{ onChange(it.take(if(lines>1) 8000 else 512)) },Modifier.fillMaxWidth(),
        singleLine=lines==1,minLines=lines,maxLines=if(lines==1) 1 else 8,label={Text(label)},
        visualTransformation=if(secret) PasswordVisualTransformation() else VisualTransformation.None)
}
@Composable internal fun Flag(label:String,checked:Boolean,set:(Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically){ Checkbox(checked,set); Text(label) }
}
@Composable private fun NumberField(label:String,n:Number,decimal:Boolean=false,change:(Double)->Unit) {
    var value by remember { mutableStateOf(n.toString()) }
    OutlinedTextField(value,{ raw ->
        if(raw.length<=8 && raw.all { it.isDigit() || decimal && it in ".," }) {
            value=raw
            raw.replace(',','.').ifEmpty { "0" }.toDoubleOrNull()?.let(change)
        }
    },label={Text(label)},singleLine=true,modifier=Modifier.fillMaxWidth())
}
@Composable internal fun CalendarChoice(vm:Dispatcher,id:String,name:String) {
    val s=vm.settings
    val p=s.visibility[id]?:Privacy()
    fun save(v:Privacy)=vm.save(s.copy(visibility=s.visibility+(id to v)))
    Column {
        Flag(name,id in s.selected){ vm.save(s.copy(selected=if(it) s.selected+id else s.selected-id,
            target=if(!it && s.target==id) "" else s.target)) }
        if(id in s.selected) Column(Modifier.padding(start=16.dp)) {
            Flag(T("Titel|Title"),p.title){save(p.copy(title=it))}
            Flag(T("Ort|Location"),p.location){save(p.copy(location=it))}
            Flag(T("Beschreibung|Description"),p.details){save(p.copy(details=it))}
            Flag(T("Verborgenen Ort für manuelle Route erlauben|Allow hidden location for manual routing"),p.route){save(p.copy(route=it))}
            Flag(T("Ziel für Reservierungen|Hold calendar"),s.target==id){ vm.save(s.copy(target=if(it)id else "")) }
        }
    }
}

@Composable internal fun Preferences(vm:Dispatcher) {
    val ctx=LocalContext.current
    var tab by remember { mutableIntStateOf(-1) }
    var s by remember(vm.settings) { mutableStateOf(vm.settings) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ s=s.copy(notifications=it) }
    val sections=listOf(T("Konten|Accounts"),T("Abruf und Datenschutz|Sync and privacy"),T("Antworten und Versand|Replies and delivery"),
        T("Priorität und Wert|Priority and cost"),T("Fahrzeit und Kalender|Travel and calendar"),T("Darstellung|Appearance"))
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(modeName(vm.settings),style=MaterialTheme.typography.titleMedium)
        sections.forEachIndexed { index,title ->
            OutlinedButton({tab=if(tab==index) -1 else index},Modifier.fillMaxWidth()){Text(title)}
            if(tab==index) {
                when(index) {
                    0 -> Accounts(vm)
                    1 -> {
                        Text(T("0 manuell, ab 5 Minuten nach Möglichkeit, ab 15 periodisch. Maximal 30 aktuelle Mails je Ordner.|0 manual, 5+ best effort, 15+ periodic. Up to 30 recent emails per folder."))
                        NumberField(T("Intervall in Minuten|Interval in minutes"),s.interval){ s=s.copy(interval=it.toInt()) }
                        Field(T("Wochentage 1 Mo bis 7 So|Weekdays 1 Mon to 7 Sun"),s.days){s=s.copy(days=it)}
                        Field(T("Pause bis einschließlich JJJJ-MM-TT|Pause through YYYY-MM-DD"),s.pause){s=s.copy(pause=it)}
                        Flag(T("Benachrichtigungen|Notifications"),s.notifications){
                            if(it && android.os.Build.VERSION.SDK_INT>=33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            else s=s.copy(notifications=it)
                        }
                        NumberField(T("Erledigte Mails ab Empfang in Tagen|Completed mail retention days since receipt"),s.retention){s=s.copy(retention=it.toInt())}
                        Text(T("Anhänge|Attachments"))
                        listOf(T("Ignorieren|Ignore"),T("Relevant|Relevant"),T("Alle|All")).forEachIndexed { i,name ->
                            Flag(name,s.attachment==i){ s=s.copy(attachment=i) }
                        }
                        NumberField(T("Relevante Anhänge bis KiB|Relevant attachments up to KiB"),s.maxSize){s=s.copy(maxSize=it.toInt())}
                        Text(T("Extern öffnen für PDF, Text, JPEG und PNG bis 8 MiB. Temporäre Kopie im privaten Cache.|External viewing for PDF, text, JPEG and PNG up to 8 MiB. Temporary copy in private cache."))
                        Field(T("Dateiname oder MIME enthält|Filename or MIME contains"),s.filter){s=s.copy(filter=it)}
                        Text(T("Letzter Abruf|Last sync")+" · "+if(vm.book.last==0L) "–" else fmt.format(Instant.ofEpochMilli(vm.book.last))+" · "+T("Fehler|Errors")+" "+vm.book.errors)
                    }
                    2 -> {
                        Text(T("Variablen {date} {subject} {place}. Standard ist Simulation. Ohne Testadresse geht eine echte Mail an den Absender.|Variables {date} {subject} {place}. Simulation is default. Without a test address a real email goes to the sender."))
                        Field(T("Zusage|Acceptance"),s.yes,lines=3){s=s.copy(yes=it)}
                        Field(T("Absage|Decline"),s.no,lines=3){s=s.copy(no=it)}
                        Flag(T("Nur simulieren|Simulation only"),s.simulation){s=s.copy(simulation=it)}
                        Field(T("Testadresse für SMTP|SMTP test address"),s.test){s=s.copy(test=it.trim())}
                        Text(modeName(s),color=MaterialTheme.colorScheme.error)
                    }
                    3 -> {
                        Field(T("Bevorzugte Absender oder Domains getrennt mit ;|Preferred senders or domains separated by ;"),s.preferred){s=s.copy(preferred=it)}
                        Text(T("Je Zeile Begriff;Punkte;Minuten. Plus verbindet Bedingungen. Beispiel Praxis+Berlin;30;90|One term;points;minutes per line. Plus combines conditions. Example Clinic+Berlin;30;90"))
                        Field("Labels",s.tags,lines=3){s=s.copy(tags=it)}
                        NumberField(T("Standarddauer min|Default duration min"),s.minutes){s=s.copy(minutes=it.toInt())}
                        NumberField("€/h",s.rate,true){s=s.copy(rate=it)}
                        NumberField(T("Abrechnungsschritt min|Billing step min"),s.step){s=s.copy(step=it.toInt())}
                        NumberField(T("Fahrt €/h|Travel €/h"),s.travelRate,true){s=s.copy(travelRate=it)}
                        NumberField("€/km",s.kmRate,true){s=s.copy(kmRate=it)}
                        NumberField(T("Pauschale €|Flat fee €"),s.flat,true){s=s.copy(flat=it)}
                    }
                    4 -> {
                        Field(T("Offline-Orte je Zeile PLZ oder Ort;Breite,Länge|Offline places per line postcode or city;latitude,longitude"),s.places,lines=3){s=s.copy(places=it)}
                        Field(T("Standardort|Home base"),s.home){s=s.copy(home=it)}
                        NumberField(T("Vorheriger Termin bis min|Previous appointment within min"),s.threshold){s=s.copy(threshold=it.toInt())}
                        NumberField(T("Zeitpuffer min|Buffer min"),s.buffer){s=s.copy(buffer=it.toInt())}
                        NumberField(T("Maximale Online-Routen pro Tag 0 bis 50|Daily online routes 0 to 50"),s.limit){s=s.copy(limit=it.toInt())}
                        Text(T("Reservierungsbeschreibung. Leer für keine Inhalte. {subject} {date} {place} {body}|Hold description. Leave empty for privacy. {subject} {date} {place} {body}"))
                        Field(T("Vorlage|Template"),s.description,lines=2){s=s.copy(description=it)}
                    }
                    5 -> {
                        ThemeChoice.entries.forEach { t -> Flag(t.name.replace('_',' '),vm.theme==t){vm.choose(t)} }
                        Field(T("Primärfarbe als Hex RGB|Primary colour in hex RGB"),s.accent){s=s.copy(accent=it.filter { c-> c in "0123456789abcdefABCDEF" }.take(6))}
                    }
                }
                if(index!=0) Button({vm.save(s)},enabled=!vm.busy){Text(T("Speichern|Save"))}
                if(vm.failed) Text(T("Eingaben oder Verbindung prüfen|Check input or connection"),color=MaterialTheme.colorScheme.error)
                if(vm.notice.isNotBlank()) Text(vm.notice)
            }
        }
        HorizontalDivider()
        Text("KalPlan "+cc.stkmn.kalplan.BuildConfig.VERSION_NAME)
        TextButton({ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/3115a083/KalPlan/releases")))}){ Text(T("GitHub · Updates prüfen|GitHub · Check updates")) }
        var taps by remember { mutableIntStateOf(0) }
        var last by remember { mutableLongStateOf(0) }
        TextButton({
            val now=android.os.SystemClock.elapsedRealtime()
            taps=if(now-last<700) taps+1 else 1
            last=now
            if(taps==5){vm.debug=!vm.debug;taps=0;if(vm.debug)vm.save(vm.settings.copy(simulation=true))}
        }){Text("Vibecoded with ❤️")}
        if(vm.debug) {
            val report="KalPlan "+cc.stkmn.kalplan.BuildConfig.VERSION_NAME+" · API "+android.os.Build.VERSION.SDK_INT+
                " · accounts="+vm.book.accounts.size+" · requests="+vm.reviews.size+" · unclear="+vm.reviews.count { it.unclear }+" · errors="+vm.book.errors
            androidx.compose.foundation.text.selection.SelectionContainer { Text(report) }
            TextButton({ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("KalPlan",report))}) {Text(T("Diagnose kopieren|Copy diagnostics"))}
        }
    }
}

@Composable private fun Accounts(vm:Dispatcher) {
    var a by remember { mutableStateOf(Account()) }
    var editing by remember { mutableStateOf(false) }
    val ctx=LocalContext.current
    val auth=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.finishOAuth(it.data)
        editing=false
    }
    vm.book.accounts.forEach { account ->
        TextButton({a=account;editing=true}){ Text(account.user+" · "+account.folders) }
    }
    OutlinedButton({a=Account();editing=true}){Text(T("Konto hinzufügen|Add account"))}
    if(!editing) return
    val existing=vm.book.accounts.any { it.id==a.id }
    if(!existing) {
        Field(T("E-Mail-Adresse|Email address"),a.user){a=a.copy(user=it.trim())}
        Field("IMAP · TLS 993",a.host){a=a.copy(host=it.trim())}
        Field("SMTP",a.smtp){a=a.copy(smtp=it.trim())}
        Flag("STARTTLS 587",a.port==587){a=a.copy(port=if(it)587 else 465)}
        Text(if(a.port==465) "TLS 465" else "STARTTLS 587")
    } else Text(a.user+" · "+a.host+" · "+a.smtp)
    Field(T("Ordner getrennt mit ;|Folders separated by ;"),a.folders){a=a.copy(folders=it)}
    Field(T("Signatur|Signature"),a.signature,lines=2){a=a.copy(signature=it)}
    Field(T("Eigene Zusage|Custom acceptance"),a.accept,lines=2){a=a.copy(accept=it)}
    key(a.id) { NumberField(T("Profildauer min, 0 automatisch|Profile minutes, 0 auto"),a.duration){a=a.copy(duration=it.toInt())} }
    if(a.oauth.isEmpty()) Field(T("App-Passwort|App password"),a.secret,true){a=a.copy(secret=it)}
    Text(T("Zugangsdaten werden lokal verschlüsselt gespeichert. Nur vertrauenswürdige Server verwenden.|Credentials are encrypted locally. Only use trusted servers."))
    Button({vm.saveAccount(a)},enabled=!vm.busy){Text(T("Konto speichern|Save account"))}
    if(!existing || a.oauth.isNotBlank()) {
        Text("Microsoft OAuth · cc.stkmn.kalplan:/oauth")
        Field("Microsoft Client ID",a.client){a=a.copy(client=it.trim())}
        OutlinedButton({
            runCatching {
                val account=a.copy(host="outlook.office365.com",smtp="smtp.office365.com",port=587,secret="",provider="Microsoft")
                val request=OAuth.request(account)
                vm.authAccount=account
                vm.authState=request.state
                vm.authService?.dispose()
                val service=AuthorizationService(ctx)
                vm.authService=service
                auth.launch(service.getAuthorizationRequestIntent(request))
            }.onFailure { vm.failed=true }
        },enabled=!vm.busy && a.user.isNotBlank() && a.client.isNotBlank()){Text("Microsoft Login")}
    }
    if(existing) {
        var confirm by remember(a.id){ mutableStateOf(false) }
        TextButton({confirm=true}){Text(T("Konto lokal entfernen|Remove local account"))}
        if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(T("Konto und lokale Mails entfernen?|Remove account and local emails?"))},
            confirmButton={TextButton({
                val id=a.id
                vm.execute {
                    Vault.edit(ctx){ b -> b.copy(accounts=b.accounts.filterNot { it.id==id },letters=b.letters.filterNot { it.account==id }) }
                    if(vm.original?.account==id) vm.clear()
                }
                editing=false
                a=Account()
            }){Text(T("Entfernen|Remove"))}},dismissButton={TextButton({confirm=false}){Text(T("Abbrechen|Cancel"))}})
    }
}
