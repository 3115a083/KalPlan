package cc.stkmn.kalplan.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.platform.testTag
import androidx.work.WorkInfo
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cc.stkmn.kalplan.BuildConfig
import cc.stkmn.kalplan.R
import cc.stkmn.kalplan.application.*
import cc.stkmn.kalplan.data.*
import cc.stkmn.kalplan.domain.policy.PlanningPolicy
import cc.stkmn.kalplan.infrastructure.reply.ReplyPolicy
import cc.stkmn.kalplan.infrastructure.sync.SyncScheduler
import cc.stkmn.kalplan.infrastructure.widget.RequestSurfaces
import cc.stkmn.kalplan.ui.theme.*
import kotlinx.coroutines.launch
import java.time.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KalPlanApp(deepLink: Pair<String?, String?> = null to null) {
    val context = LocalContext.current
    val repository = remember { AppRepository.get(context) }
    val state by repository.data.collectAsState()
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf("REQUESTS") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var replyAction by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var settingsFocus by rememberSaveable { mutableStateOf(0) }
    val planner = remember { Planner(context, repository) }
    val sectionState = rememberSaveableStateHolder()
    val manualWork by remember(context) { SyncScheduler.manualStates(context) }.collectAsState(initial = emptyList())
    val refreshPending = manualWork.any { !it.state.isFinished }
    val refreshRunning = manualWork.any { it.state == WorkInfo.State.RUNNING }
    fun refresh() {
        if (ready && !busy && !refreshPending) SyncScheduler.manual(context)
    }
    fun run(action: suspend () -> Unit) {
        if (busy || !ready) return
        scope.launch {
            busy = true
            try { action(); RequestSurfaces.updateWidgets(context) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.javaClass.simpleName + ": " + (if (e is IllegalArgumentException) e.message?.take(120).orEmpty() else "Die Aktion ist fehlgeschlagen / Action failed") }
            finally { busy = false }
        }
    }
    var localEditor by remember { mutableStateOf(false) }
    var localText by remember { mutableStateOf("") }
    fun importLocal(uri: Uri?, text: String) {
        run {
            val item = readLocalRequest(context, uri, text, repository.data.value)
            repository.update { it.copy(requests = listOf(item) + it.requests) }
            localEditor = false
            localText = ""
            section = "REQUESTS"
            search = ""
            showHistory = false
            replyAction = null
            selected = item.id
        }
    }
    val localFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ready && !busy) importLocal(uri, "")
    }
    LaunchedEffect(Unit) {
        try { repository.load(); ready = true; SyncScheduler.configure(context, repository.data.value.settings.syncMinutes); RequestSurfaces.updateWidgets(context) }
        catch (_: Exception) { error = "Lokaler Datenspeicher konnte nicht geöffnet werden. Vorhandene Daten bleiben erhalten. / Cannot open local storage. Existing data is preserved." }
    }
    LaunchedEffect(deepLink, ready) {
        if (ready && deepLink.first != null && state.requests.any { it.id == deepLink.first }) {
            selected = deepLink.first; replyAction = deepLink.second?.takeIf { it == "accept" || it == "decline" }
        }
    }
    val theme = runCatching { ThemeChoice.valueOf(state.settings.theme) }.getOrDefault(ThemeChoice.KALPLAN)
    val dark = when (state.settings.themeMode) { "LIGHT" -> false; "DARK" -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalAppLanguage provides state.settings.language) {
    KalPlanTheme(choice = theme, darkTheme = dark, primaryHex = state.settings.primaryHex) {
        val request = state.requests.firstOrNull { it.id == selected }
        BackHandler(selected != null || section == "SWIPE") {
            when {
                replyAction != null -> replyAction = null
                selected != null -> selected = null
                else -> section = "REQUESTS"
            }
        }
        Scaffold(
            topBar = {
                TopAppBar(title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                        Icon(painter = androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.padding(5.dp))
                    }
                    Text(if (selected == null) "KalPlan" else tr("Terminanfrage", "Appointment request"), fontWeight = FontWeight.Bold)
                } }, navigationIcon = {
                    if (selected != null) IconButton(onClick = { replyAction = null; selected = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, tr("Zurück", "Back")) }
                }, actions = {
                    if (selected == null) {
                        IconButton(enabled = ready && section != "SWIPE", onClick = { section = "SWIPE"; showHistory = false }) {
                            Icon(Icons.Outlined.Swipe, tr("Swipe-Ansicht", "Swipe view"))
                        }
                        IconButton(enabled = ready && !busy && !refreshPending, onClick = { refresh(); Toast.makeText(context, "Sync angefordert / Sync requested", Toast.LENGTH_SHORT).show() }) { Icon(Icons.Outlined.Sync, tr("Synchronisieren", "Sync")) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, tr("Menü", "Menu")) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(enabled = ready && !busy, text = { Text(tr("Mailtext einfügen", "Paste email text")) },
                                leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) }, onClick = { menu = false; localEditor = true })
                            DropdownMenuItem(enabled = ready && !busy, text = { Text(tr("EML lokal öffnen", "Open local EML")) },
                                leadingIcon = { Icon(Icons.Outlined.AttachFile, null) }, onClick = {
                                    menu = false
                                    localFile.launch(arrayOf("message/rfc822", "application/octet-stream"))
                                })
                            if (state.settings.debug) DropdownMenuItem(enabled = ready && !busy, text = { Text(tr("Testfälle laden", "Load samples")) },
                                onClick = { menu = false; section = "REQUESTS"; search = ""; showHistory = false; run { generateDebugCases(context, repository) } })
                            DropdownMenuItem(text = { Text(if (showHistory) tr("Offene Anfragen", "Pending requests") else tr("Verlauf anzeigen", "Show history")) }, onClick = { showHistory = !showHistory; section = "REQUESTS"; menu = false })
                        }
                    }
                })
            },
            bottomBar = {
                if (selected == null && section != "SWIPE") NavigationBar {
                    listOf("REQUESTS", "CALENDAR", "UNCLEAR", "SETTINGS").forEach { item ->
                        NavigationBarItem(selected = section == item, onClick = { section = item },
                            icon = { Icon(when (item) { "CALENDAR" -> Icons.Outlined.CalendarMonth; "UNCLEAR" -> Icons.Outlined.HelpOutline; "SETTINGS" -> Icons.Outlined.Settings; else -> Icons.Outlined.Inbox }, null) },
                            label = { Text(when (item) { "CALENDAR" -> tr("Kalender", "Calendar"); "UNCLEAR" -> tr("Unklar", "Unclear"); "SETTINGS" -> tr("Einstellungen", "Settings"); else -> tr("Anfragen", "Requests") }) })
                    }
                }
            },
            floatingActionButton = { }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (busy || !ready && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (ready) {
                    if (request != null) {
                        RequestDetail(request, state, repository, planner, busy, replyAction,
                            onAction = { replyAction = it }, onRun = ::run, onClose = { selected = null; replyAction = null }, onSetupMail = { selected = null; replyAction = null; settingsFocus++; section = "SETTINGS" })
                    } else when (section) {
                        "SETTINGS" -> key(settingsFocus) { SettingsScreen(state, repository, busy, ::run, focusMail = settingsFocus > 0) }
                        "CALENDAR" -> CalendarScreen(state, repository, planner, onOpen = { selected = it })
                        "SWIPE" -> sectionState.SaveableStateProvider("SWIPE") { SwipeScreen(state, planner, onOpen = { selected = it }, onAction = { id, action -> selected = id; replyAction = action },
                            onLater = { id -> run { repository.request(id) { it.copy(status = "LATER") } } }, onUnclear = { id -> run { repository.request(id) { it.copy(status = "UNCLEAR", unclear = true) } } }, onClose = { section = "REQUESTS" }) }
                        else -> {
                            StableTextField(search, { search = it }, label = { Text(tr("Suchen", "Search")) }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true)
                            val requests = state.requests.filter {
                                (if (showHistory) !it.pending else it.pending) && (section != "UNCLEAR" || it.unclear) &&
                                    (search.isBlank() || (it.subject + it.sender + it.labels.joinToString()).contains(search, true))
                            }.sortedByDescending { PlanningPolicy.priority(it, state.settings).score }
                            if (refreshPending) Text(
                                if (refreshRunning) tr("Anfragen werden aktualisiert …", "Updating requests…") else tr("Aktualisierung eingeplant. Wartet auf Verbindung oder nächsten Versuch.", "Update queued. Waiting for a connection or retry."),
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("manual-sync-status"), style = MaterialTheme.typography.bodySmall)
                            PullToRefreshBox(isRefreshing = refreshPending, onRefresh = ::refresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(Modifier.fillMaxSize().testTag("request-list"), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 90.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item { Text(if (showHistory) tr("Verlauf", "History") else if (section == "UNCLEAR") tr("Angaben prüfen", "Review details") else tr("Deine Anfragen", "Your requests"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                                if (requests.isEmpty()) item {
                                    Card { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(tr("Hier ist noch Platz für deine Planung.", "Ready for your next appointment."), style = MaterialTheme.typography.titleMedium)
                                        Text(tr("Richte ein Mailkonto ein. KalPlan verarbeitet eingehende Anfragen automatisch.", "Set up an email account. KalPlan processes incoming requests automatically."))
                                        Button(onClick = { settingsFocus++; section = "SETTINGS" }) { Text(tr("Nachricht einrichten", "Set up email")) }
                                    } }
                                }
                                items(requests, key = { it.id }) { r -> RequestCard(r, state, planner, onClick = { selected = r.id }) }
                            }
                            }
                        }
                    }
                }
            }
        }
        if (localEditor) AlertDialog(
            onDismissRequest = { if (!busy) localEditor = false },
            title = { Text(tr("Mailtext einfügen", "Paste email text")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Lokale Testanfrage ohne Versand und Kalendereintrag.", "Local test request without delivery or calendar writes."))
                OutlinedTextField(localText, { if (it.length <= 32000) localText = it }, enabled = !busy,
                    label = { Text(tr("Mailtext", "Email text")) }, minLines = 4, maxLines = 8)
            } },
            confirmButton = { Button(enabled = !busy && localText.isNotBlank(), onClick = { importLocal(null, localText) }) { Text(tr("Auswerten", "Analyse")) } },
            dismissButton = { TextButton(enabled = !busy, onClick = { localText = ""; localEditor = false }) { Text(tr("Abbrechen", "Cancel")) } }
        )
        error?.let { message -> AlertDialog(onDismissRequest = { error = null }, title = { Text(tr("Aktion prüfen", "Check action")) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }) }
    }
    }
}

@Composable
fun StatusPill(status: String) {
    val dark = LocalKalPlanDarkTheme.current
    val color = when (status) {
        "FEASIBLE" -> if (dark) Color(0xFF7AE4AF) else Color(0xFF12653B)
        "CONFLICT" -> if (dark) Color(0xFFFF9CB2) else Color(0xFFAC2445)
        "POSSIBLE" -> if (dark) Color(0xFFFFD17D) else Color(0xFF835500)
        else -> MaterialTheme.colorScheme.primary
    }
    val background = color.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surface)
    Surface(color = background, contentColor = readableContentColor(color, background), shape = RoundedCornerShape(10.dp)) {
        Text(statusText(status), modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}
@Composable
fun RequestCard(request: StoredRequest, state: AppData, planner: Planner, onClick: () -> Unit) {
    val settings = state.settings
    var assessment by remember(request.id) { mutableStateOf<Assessment?>(null) }
    LaunchedEffect(request, settings, state.calendars, state.requests, state.lastSyncMillis) { assessment = runCatching { planner.assess(request) }.getOrNull() }
    val priority = PlanningPolicy.priority(request, settings)
    val status = if (request.pending) if (request.unclear) "UNKNOWN" else assessment?.status ?: "UNKNOWN" else request.status
    val border = when(status) { "FEASIBLE" -> Color(0xFF40BD88); "CONFLICT" -> Color(0xFFEE5378); "POSSIBLE" -> Color(0xFFF4B54B); else -> MaterialTheme.colorScheme.primary }
    Card(onClick = onClick, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(border))
            Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    if (priority.score !in 45..64) PriorityMark(priority.score) else Spacer(Modifier.width(1.dp))
                    StatusPill(status)
                }
                Text(appointmentTime(request.candidate ?: request.candidates.firstOrNull()), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(request.subject, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                LabelChips(request.labels, settings.labels)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AppointmentKindIcon(request.candidate?.location, request.candidate?.mode, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (request.candidate?.mode == "ONLINE") tr("Online", "Online") else request.candidate?.location.orEmpty().ifBlank { request.sender }, maxLines = 1, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    if (settings.value.enabled && request.candidate != null) Text("≈ " + String.format(androidx.compose.ui.platform.LocalConfiguration.current.locales[0], "%.2f €", PlanningPolicy.value(request.candidate!!, request.travelMinutes, request.distanceKm, PlanningPolicy.valueSettings(request, settings)).totalCents / 100.0), fontWeight = FontWeight.SemiBold)
                }
                if (priority.stale) Text(tr("Veraltet. Weiterhin bearbeitbar.", "Stale. Still available for review."), style = MaterialTheme.typography.labelSmall)
                if (request.demo) Text(tr("Beispiel, Versand gesperrt", "Sample, sending disabled"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable fun PriorityMark(score: Int) {
    val mark = when { score >= 80 -> "⇈"; score >= 65 -> "↑"; score >= 45 -> "—"; score >= 30 -> "↓"; else -> "⇊" }
    val description = when { score >= 80 -> tr("Deutlich erhöht", "Much higher"); score >= 65 -> tr("Erhöht", "Higher"); score >= 45 -> tr("Neutral", "Neutral"); score >= 30 -> tr("Niedriger", "Lower"); else -> tr("Deutlich niedriger", "Much lower") }
    Surface(modifier = Modifier.semantics { contentDescription = description }, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Text(mark, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun LabelChips(labels: List<String>, policies: List<LabelPolicy>, max: Int = Int.MAX_VALUE) {
    if (labels.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.take(max).forEach { label ->
            val color = policies.firstOrNull { it.name == label }?.colorHex?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
                ?.let { Color(android.graphics.Color.parseColor("#$it")) } ?: MaterialTheme.colorScheme.secondary
            val background = color.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.surface)
            Surface(shape = RoundedCornerShape(8.dp), color = background, border = BorderStroke(1.dp, color.copy(alpha = 0.45f))) {
                Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = readableContentColor(color, background), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (labels.size > max) Text("+${labels.size - max}", style = MaterialTheme.typography.labelMedium)
    }
}
