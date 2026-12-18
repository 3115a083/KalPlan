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
        key(section, editorScroll) {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (vm.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (vm.failed) item { Text(stringResource(R.string.dispatch_action_failed_check_input_permis), color = MaterialTheme.colorScheme.error) }
                when (section) {
                    MainSection.REQUESTS, MainSection.UNCLEAR -> {
                        if (section == MainSection.REQUESTS) item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.dispatch_local_test_no_sending_europe_ber),
                                    style = MaterialTheme.typography.labelLarge)
                                if (vm.editor.body.isBlank()) OutlinedButton({
                                    picker.launch(arrayOf("message/rfc822", "application/octet-stream"))
                                }, enabled = !vm.busy) { Text(stringResource(R.string.dispatch_open_eml_max_2_mb)) }
                                if (vm.editor.subject.isNotBlank()) OutlinedTextField(vm.editor.subject,
                                    { vm.editor = vm.editor.copy(subject = it.take(500)) },
                                    Modifier.fillMaxWidth(), enabled = !vm.busy, label = { Text(stringResource(R.string.dispatch_subject)) })
                                OutlinedTextField(vm.editor.body, { if (it.length <= 32000) vm.editor = vm.editor.copy(body = it) },
                                    Modifier.fillMaxWidth(), enabled = !vm.busy, minLines = 3, maxLines = 7,
                                    label = { Text(stringResource(R.string.dispatch_paste_or_correct_email_text)) })
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button({
                                        vm.analyse { section = if (it) MainSection.UNCLEAR else MainSection.REQUESTS }
                                    }, enabled = !vm.busy && vm.editor.body.isNotBlank()) { Text(stringResource(R.string.dispatch_analyse)) }
                                    val example = stringResource(R.string.dispatch_online_meeting_via_zoom)
                                    TextButton({
                                        val date = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(2)
                                        vm.editor = ExtractionInput("", "", "$example\n$date 09:00 - 10:30", Instant.now())
                                    }, enabled = !vm.busy && vm.editor.body.isBlank()) { Text(stringResource(R.string.dispatch_example)) }
                                    TextButton({
                                        vm.editing = null
                                        vm.editor = ExtractionInput("", "", "", Instant.now())
                                    }, enabled = !vm.busy) { Text(stringResource(R.string.dispatch_clear)) }
                                }
                            }
                        }
                        val list = vm.reviews.filter { it.unclear == (section == MainSection.UNCLEAR) }
                        item { Text(if (list.isEmpty()) stringResource(R.string.dispatch_no_requests_in_this_view)
                            else stringResource(R.string.dispatch_requests) + " · " + list.size, style = MaterialTheme.typography.titleMedium) }
                        items(list) { review ->
                            key(review) {
                                ReviewCard(review, vm) {
                                    vm.editor = review.source
                                    vm.editing = review
                                    section = MainSection.REQUESTS
                                    editorScroll++
                                }
                            }
                        }
                    }
                    MainSection.CALENDAR -> {
                        item { Text(stringResource(R.string.dispatch_select_calendars_for_availabilit)) }
                        item { Button({ permission.launch(android.Manifest.permission.READ_CALENDAR) }, enabled = !vm.busy) {
                            Text(stringResource(R.string.dispatch_load_calendars))
                        } }
                        items(vm.calendars) { cal ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(cal.id in vm.selected, { on ->
                                    vm.checked = null
                                    vm.selected = if (on) vm.selected + cal.id else vm.selected - cal.id
                                }, enabled = !vm.busy)
                                Text(cal.displayName)
                            }
                        }
                        item { Text(stringResource(R.string.dispatch_request_timeline), style = MaterialTheme.typography.titleLarge) }
                        items(vm.reviews.flatMap { it.result.candidates }.filter { it.start != null }.sortedBy { it.start }) {
                            Slot(it, vm)
                        }
                    }
                    MainSection.SETTINGS -> {
                        item { MailSettings(vm) }
                        item {
                            var show by remember { mutableStateOf(false) }
                            OutlinedButton({ show = true }) { Text(stringResource(R.string.dispatch_colour_scheme)) }
                            DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
                                ThemeChoice.entries.forEach { choice ->
                                    DropdownMenuItem(text = { Text(when (choice) {
                                        ThemeChoice.MATERIAL_YOU -> "Material You"
                                        ThemeChoice.KALPLAN -> "KalPlan"
                                        ThemeChoice.NEUTRAL_BUSINESS -> "Neutral Business"
                                        ThemeChoice.TURQUOISE -> stringResource(R.string.dispatch_turquoise)
                                        ThemeChoice.HIGH_CONTRAST -> stringResource(R.string.dispatch_high_contrast)
                                    }) }, onClick = { vm.choose(choice); show = false })
                                }
                            }
                        }
                        items(vm.inbox) { mail ->
                            OutlinedCard(onClick = { vm.open(mail) { section = MainSection.REQUESTS } },
                                enabled = !vm.busy && vm.editor.body.isBlank(), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(mail.subject, style = MaterialTheme.typography.titleMedium)
                                    Text(mail.sender)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(review: Review, vm: Dispatcher, edit: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(review.source.subject.ifBlank { review.source.body.lineSequence().first().take(80) },
                style = MaterialTheme.typography.titleMedium)
            if (review.source.sender.isNotBlank()) Text(review.source.sender)
            if (review.unclear) Text(stringResource(R.string.dispatch_review_required), color = MaterialTheme.colorScheme.error)
            if (review.result.issues.any { it.code == "quoted" }) Text(stringResource(R.string.dispatch_quoted_replies_excluded))
            if (review.result.issues.any { it.code == "date_order" }) Text(stringResource(R.string.dispatch_check_day_and_month))
            if (review.result.candidates.isEmpty()) Text(stringResource(R.string.dispatch_no_date_detected))
            review.result.candidates.forEach { Slot(it, vm) }
            TextButton({ expanded = !expanded }) { Text(if (expanded) stringResource(R.string.dispatch_close) else stringResource(R.string.dispatch_email_and_draft_reply)) }
            if (expanded) {
                Text(review.source.body)
                val draft = vm.drafts[review.source].orEmpty()
                val yes = stringResource(R.string.dispatch_thank_you_for_your_request_i_can)
                val no = stringResource(R.string.dispatch_unfortunately_i_am_unavailable_a)
                Row {
                    TextButton({ vm.drafts[review.source] = yes }) { Text(stringResource(R.string.dispatch_accept)) }
                    TextButton({ vm.drafts[review.source] = no }) { Text(stringResource(R.string.dispatch_decline)) }
                }
                OutlinedTextField(draft, { vm.drafts[review.source] = it.take(4000) }, label = { Text(stringResource(R.string.dispatch_simulation_only)) })
            }
            Row {
                TextButton(edit, enabled = !vm.busy && vm.editor.body.isBlank()) { Text(stringResource(R.string.dispatch_edit)) }
                TextButton({ vm.drafts.remove(review.source); vm.reviews = vm.reviews - review }, enabled = !vm.busy && vm.editing !== review) {
                    Text(stringResource(R.string.dispatch_remove_locally))
                }
            }
        }
    }
}

@Composable
private fun Slot(c: AppointmentCandidate, vm: Dispatcher) {
    val fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm").withZone(ZoneId.of("Europe/Berlin"))
    val start = c.start
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        if (start == null) {
            Text(c.localDate.toString() + " · " + stringResource(R.string.dispatch_time_missing))
        } else {
            val end = c.end ?: start.plusSeconds(3600)
            Text(fmt.format(start), style = MaterialTheme.typography.titleLarge)
            Text(if (c.end == null) stringResource(R.string.dispatch_60_min_assumed)
                else Duration.between(start, end).toMinutes().toString() + " min")
            Text(if (c.online == true) "Online" else listOfNotNull(c.locationText,
                stringResource(R.string.dispatch_travel_unchecked)).joinToString(" · "))
            if ("year_inferred" in c.warnings) Text(stringResource(R.string.dispatch_year_inferred))
            if ("explicit_year_suspicious" in c.warnings) Text(stringResource(R.string.dispatch_check_year))
            if (vm.selected.isEmpty()) Text(stringResource(R.string.dispatch_calendar_unchecked))
            else {
                OutlinedButton({ vm.check(c) }, enabled = !vm.busy && end > start) {
                    Text(stringResource(R.string.dispatch_check_availability))
                }
                if (vm.checked == c) {
                    val conflict = vm.schedule.any { it.start < end && it.end > start }
                    Text(if (conflict) stringResource(R.string.dispatch_time_conflict) else stringResource(R.string.dispatch_no_overlap_found),
                        color = if (conflict) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    vm.schedule.forEach {
                        Text(fmt.format(it.start) + " – " + fmt.format(it.end))
                    }
                }
            }
        }
    }
}

@Composable
private fun MailSettings(vm: Dispatcher) {
    var password by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("KalPlan 0.2 · IMAP / TLS · 993", style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.dispatch_test_accounts_only_read_only_acc))
        if (vm.emptyFolder) Text(stringResource(R.string.dispatch_folder_is_empty))
        if (vm.inbox.isEmpty()) {
            OutlinedTextField(vm.host, { vm.host = it.trim() }, singleLine = true,
                label = { Text("IMAP Server") }, enabled = !vm.busy)
            OutlinedTextField(vm.username, { vm.username = it.trim() }, singleLine = true,
                label = { Text(stringResource(R.string.dispatch_username)) }, enabled = !vm.busy)
            OutlinedTextField(password, { password = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(stringResource(R.string.dispatch_app_password)) }, enabled = !vm.busy)
            OutlinedTextField(vm.folder, { vm.folder = it }, singleLine = true,
                label = { Text(stringResource(R.string.dispatch_folder)) }, enabled = !vm.busy)
            Button({ vm.connect(password); password = "" }, enabled = !vm.busy &&
                listOf(vm.host, vm.username, password, vm.folder).all { it.isNotBlank() }) {
                Text(stringResource(R.string.dispatch_load_requests))
            }
        } else {
            Button({ vm.disconnect() }, enabled = !vm.busy) { Text(stringResource(R.string.dispatch_disconnect)) }
            if (vm.editor.body.isNotBlank()) Text(stringResource(R.string.dispatch_analyse_or_clear_the_current_ema))
        }
    }
}
