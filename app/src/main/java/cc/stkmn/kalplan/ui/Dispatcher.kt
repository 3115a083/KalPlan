package cc.stkmn.kalplan.ui

import android.app.Application
import android.net.Uri
import cc.stkmn.kalplan.ui.theme.ThemeChoice
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import java.util.Properties
import android.text.Html
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cc.stkmn.kalplan.domain.model.AppointmentCandidate
import cc.stkmn.kalplan.domain.port.*
import cc.stkmn.kalplan.extraction.*
import cc.stkmn.kalplan.infrastructure.calendar.AndroidCalendarReader
import cc.stkmn.kalplan.infrastructure.mail.*
import java.time.*
import kotlinx.coroutines.*

internal data class Review(val source: ExtractionInput, val result: ExtractionResult) {
    val unclear get() = result.candidates.size != 1 ||
        result.candidates.any { it.start == null || it.warnings.isNotEmpty() } ||
        result.issues.any { it.severity == IssueSeverity.NEEDS_REVIEW }
}

internal class Dispatcher(app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("appearance", 0)
    var theme by mutableStateOf(ThemeChoice.entries.firstOrNull {
        it.name == preferences.getString("theme", null)
    } ?: ThemeChoice.MATERIAL_YOU)
    fun choose(choice: ThemeChoice) {
        theme = choice
        preferences.edit().putString("theme", choice.name).apply()
    }
    val drafts = mutableStateMapOf<ExtractionInput, String>()
    private val reader = AndroidCalendarReader(app)
    private val parser = ReviewParser()
    var reviews by mutableStateOf(listOf<Review>())
    var editor by mutableStateOf(ExtractionInput("", "", "", Instant.now()))
    var editing by mutableStateOf<Review?>(null)
    var calendars by mutableStateOf(listOf<CalendarRef>())
    var selected by mutableStateOf(setOf<String>())
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var checked by mutableStateOf<AppointmentCandidate?>(null)
    var schedule by mutableStateOf(listOf<CalendarEventRef>())
    var host by mutableStateOf("")
    var username by mutableStateOf("")
    var folder by mutableStateOf("INBOX")
    var emptyFolder by mutableStateOf(false)
    var inbox by mutableStateOf(listOf<MailEnvelope>())
    private var connection: Pair<AngusMailReader, MailFolderRef>? = null

    private fun execute(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    fun analyse(done: (Boolean) -> Unit) = execute {
        val input = editor
        require(input.combined.length in 1..32000)
        val review = withContext(Dispatchers.Default) {
            Review(input, parser.extract(input))
        }
        reviews = (listOf(review) + reviews.filter { it !== editing && it.source != input }).take(50)
        editing?.let { previous ->
            drafts.remove(previous.source)?.let { drafts[input] = it }
        }
        drafts.keys.retainAll(reviews.map { it.source }.toSet())
        editing = null
        editor = ExtractionInput("", "", "", Instant.now())
        checked = null
        done(review.unclear)
    }

    fun listCalendars() = execute {
        checked = null
        selected = emptySet()
        calendars = emptyList()
        calendars = reader.calendars()
    }

    fun check(candidate: AppointmentCandidate) = execute {
        checked = null
        val start = requireNotNull(candidate.start)
        val day = start.atZone(ZoneId.of("Europe/Berlin")).toLocalDate()
        val midnight = day.atStartOfDay(ZoneId.of("Europe/Berlin"))
        require(selected.isNotEmpty())
        schedule = reader.events(midnight.toInstant(), maxOf(midnight.plusDays(1).toInstant(),
            candidate.end ?: start.plusSeconds(3600)), selected)
            .filter { it.busyStatus != CalendarBusyStatus.FREE }
        checked = candidate
    }

    fun disconnect() {
        connection = null
        emptyFolder = false
        inbox = emptyList()
    }

    fun connect(secret: String) = execute {
        disconnect()
        require(host.matches(Regex("[a-zA-Z0-9.-]{1,253}")))
        val server = MailServerConfig(host, 993, MailTlsMode.IMPLICIT_TLS, MailAuthMode.PASSWORD)
        val config = MailAccountRuntimeConfig("session", username, server, server)
        val mail = AngusMailReader(object : MailAccountConfigProvider {
            override suspend fun account(accountId: String) = config
        }, object : MailCredentialProvider {
            override suspend fun credential(accountId: String, authMode: MailAuthMode) = secret
        })
        val ref = MailFolderRef("session", folder)
        inbox = mail.listNewMessages(ref, null, 20).sortedByDescending { it.receivedAt }
        emptyFolder = inbox.isEmpty()
        if (inbox.isNotEmpty()) connection = mail to ref
    }

    fun importFile(uri: Uri) = execute {
        require(uri.scheme == "content")
        val message = withContext(Dispatchers.IO) {
            val bytes = requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use {
                val buffer = ByteArray(2_097_153)
                var size = 0
                while (size < buffer.size) {
                    val count = it.read(buffer, size, buffer.size - size)
                    if (count <= 0) break
                    size += count
                }
                require(size in 1 until buffer.size)
                buffer.inputStream(0, size)
            }
            val mime = MimeMessage(Session.getInstance(Properties()), bytes)
            val parts = MimeTextExtractor().extract(mime)
            val envelope = MailEnvelope("file", null, mime.from?.firstOrNull()?.toString().orEmpty(),
                mime.subject.orEmpty(), mime.sentDate?.toInstant() ?: Instant.now())
            MailMessageSnapshot(envelope, parts.plainText, parts.htmlText, parts.attachments)
        }
        loadEditor(message)
    }

    fun open(item: MailEnvelope, done: () -> Unit) = execute {
        val (mail, ref) = requireNotNull(connection)
        val message = mail.loadMessage(ref, item.stableId)
        loadEditor(message)
        done()
    }

    private suspend fun loadEditor(message: MailMessageSnapshot) {
        val item = message.envelope
        val body = withContext(Dispatchers.Default) {
            message.plainText ?: Html.fromHtml(message.htmlText.orEmpty()
                .replace(Regex("(?i)</t[dh]>"), " ")
                .replace(Regex("(?i)</tr>"), "<br>"), Html.FROM_HTML_MODE_COMPACT).toString()
        }
        val input = ExtractionInput(item.sender, item.subject, body, item.receivedAt)
        require(body.isNotBlank() && input.combined.length in 1..32000)
        editing = null
        editor = input
    }
}
