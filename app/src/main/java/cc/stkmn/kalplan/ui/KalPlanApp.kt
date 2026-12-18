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

private enum class MainSection(
    @StringRes val label: Int
) {
    REQUESTS(R.string.nav_requests),
    CALENDAR(R.string.nav_calendar),
    UNCLEAR(R.string.nav_unclear),
    SETTINGS(R.string.nav_settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KalPlanApp(vm: Dispatcher) {
    var section by rememberSaveable { mutableStateOf(MainSection.REQUESTS) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("KalPlan  /  " + stringResource(section.label)) })
        },
        bottomBar = {
            NavigationBar {
                MainSection.entries.forEach { item ->
                    NavigationBarItem(
                        enabled = !vm.busy,
                        selected = section == item,
                        onClick = { section = item },
                        icon = {
                            Icon(
                                imageVector = when (item) {
                                    MainSection.REQUESTS -> Icons.Outlined.Inbox
                                    MainSection.CALENDAR -> Icons.Outlined.CalendarMonth
                                    MainSection.UNCLEAR -> Icons.Outlined.HelpOutline
                                    MainSection.SETTINGS -> Icons.Outlined.Settings
                                },
                                contentDescription = null
                            )
                        },
                        label = { Text(stringResource(item.label)) }
                    )
                }
            }
        }
    ) { padding ->
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) vm.importFile(it)
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) vm.listCalendars() else vm.failed = true
        }
        var editorScroll by remember { mutableStateOf(0) }
        var archive by remember { mutableStateOf(false) }
        var filter by remember { mutableStateOf("") }
        LaunchedEffect(vm.focus,vm.ready) {
            val r=vm.reviews.find { it.letter.id==vm.focus }
            if(r!=null) {
                section=if(r.unclear) MainSection.UNCLEAR else MainSection.REQUESTS
                filter=""
                archive=r.letter.state.isNotEmpty()
                editorScroll++
            }
        }
        key(section, editorScroll) {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if(!vm.ready) { item { Text(if(vm.failed) T("Speicher gesperrt|Storage unavailable") else "…") }; return@LazyColumn }
                if(vm.notice.isNotBlank()) item { Text(vm.notice) }
                if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (vm.failed) item { Text(T("Aktion fehlgeschlagen. Eingabe, Zugriff oder Verbindung prüfen.|Action failed. Check input, permissions or connection."), color = MaterialTheme.colorScheme.error) }
                when (section) {
                    MainSection.REQUESTS, MainSection.UNCLEAR -> {
                        if (section == MainSection.REQUESTS) item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(modeName(vm.settings)+" · Europe/Berlin",
                                    style = MaterialTheme.typography.labelLarge)
                                if (vm.editor.body.isBlank() && vm.original==null) OutlinedButton({
                                    picker.launch(arrayOf("message/rfc822", "application/octet-stream"))
                                }, enabled = !vm.busy) { Text(T("EML öffnen · max. 2 MB|Open EML · max. 2 MB")) }
                                if (vm.editor.subject.isNotBlank() || vm.original!=null) OutlinedTextField(vm.editor.subject,
                                    { vm.editor = vm.editor.copy(subject = it.take(500)) },
                                    Modifier.fillMaxWidth(), enabled = !vm.busy, label = { Text(T("Betreff|Subject")) })
                                OutlinedTextField(vm.editor.body, { if (it.length <= 32000) vm.editor = vm.editor.copy(body = it) },
                                    Modifier.fillMaxWidth(), enabled = !vm.busy, minLines = 3, maxLines = 7,
                                    label = { Text(T("Mailtext einfügen oder korrigieren|Paste or correct email text")) })
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button({
                                        vm.analyse { archive=false; filter=""; section = if (it) MainSection.UNCLEAR else MainSection.REQUESTS }
                                    }, enabled = !vm.busy && vm.editor.body.isNotBlank()) { Text(T("Auswerten|Analyse")) }
                                    val example = T("Online-Termin per Zoom|Online meeting via Zoom")
                                    TextButton({
                                        val date = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(2)
                                        vm.editor = ExtractionInput("", "", "$example\n$date 09:00 - 10:30", Instant.now())
                                    }, enabled = !vm.busy && vm.editor.body.isBlank()) { Text(T("Beispiel|Example")) }
                                    TextButton({
                                        vm.clear()
                                        vm.editor = ExtractionInput("", "", "", Instant.now())
                                    }, enabled = !vm.busy) { Text(T("Leeren|Clear")) }
                                }
                            }
                        }
                        item {
                            Row {
                                TextButton({ archive=!archive }) { Text(if(archive) T("Offen|Open") else T("Verlauf|History")) }
                                TextButton({ vm.demo() },enabled=!vm.busy){ Text("Demo") }
                                TextButton({ vm.sync() },enabled=!vm.busy && vm.book.accounts.isNotEmpty()){ Text(T("Abrufen|Sync")) }
                            }
                            Field(T("Suche|Search"),filter){ filter=it }
                        }
                        val list=vm.reviews.filter { r -> r.unclear==(section==MainSection.UNCLEAR) &&
                            (r.letter.state.isNotEmpty()==archive || r.letter.state=="pending") &&
                            (r.source.combined+r.source.sender+r.result.labels.joinToString()).contains(filter,true)
                        }.sortedByDescending { it.letter.id==vm.focus }
                        item { Text((if(archive) T("Verlauf|History") else T("Offen|Open"))+" · "+list.size,style=MaterialTheme.typography.titleLarge) }
                        items(list,key={it.letter.id}) { r ->
                            ReviewCard(r,vm) {
                                vm.editor=r.source
                                vm.original=r.letter
                                section=MainSection.REQUESTS
                                editorScroll++
                            }
                        }
                    }
                    MainSection.CALENDAR -> {
                        item {
                            Text(T("Nur freigegebene Felder lesen. Reservierungen sind vorläufig.|Only authorised fields are read. Holds are tentative."))
                            Button({permission.launch(android.Manifest.permission.READ_CALENDAR)},enabled=!vm.busy){ Text(T("Kalender laden|Load calendars")) }
                        }
                        items(vm.calendars){ cal -> CalendarChoice(vm,cal.id,cal.displayName) }
                        item { Text(T("Zeitachse|Timeline"),style=MaterialTheme.typography.titleLarge) }
                        val slots=vm.reviews.filter { it.letter.state.isEmpty() || it.letter.reserved.isNotBlank() }
                            .flatMap { r -> r.result.candidates.mapIndexedNotNull { i,c ->
                                if(c.start!=null && (r.letter.reserved.isEmpty() || (if(r.letter.lockedStart!=null) 0 else r.letter.choice)==i)) r to c else null
                            } }.sortedBy { it.second.start }
                        items(slots){ (r,c) ->
                            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=if(r.letter.reserved.isBlank())
                                MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha=0.55f))) {
                                Column(Modifier.padding(14.dp)) {
                                    if(r.letter.reserved.isNotBlank()) Text(T("Reserviert · vorläufig|Tentative hold"))
                                    Text(r.letter.subject)
                                    Slot(c,vm,r)
                                }
                            }
                        }
                    }
                    MainSection.SETTINGS -> item { Preferences(vm) }
                }
            }
        }
    }
}

internal fun T(pair:String)=if(java.util.Locale.getDefault().language=="de") pair.substringBefore('|') else pair.substringAfter('|')
internal fun modeName(s:Settings)=when {
    s.simulation -> T("Simulation · kein Versand|Simulation · no sending")
    s.test.isNotBlank() -> T("Testversand|Test delivery")+" · "+s.test
    else -> T("Echter Versand|Live delivery")
}
internal val fmt=DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm").withZone(berlin)
