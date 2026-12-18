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

import kotlinx.coroutines.flow.*
import net.openid.appauth.*
import android.content.Intent
import android.app.NotificationManager

internal class Dispatcher(app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("appearance", 0)
    var theme by mutableStateOf(ThemeChoice.entries.firstOrNull {
        it.name == preferences.getString("theme", null)
    } ?: ThemeChoice.MATERIAL_YOU)
    fun choose(choice: ThemeChoice) {
        theme = choice
        preferences.edit().putString("theme", choice.name).apply()
    }
    val ctx=app
    var book by mutableStateOf(Book())
    val settings get()=book.settings
    var reviews by mutableStateOf(listOf<Review>())
    var editor by mutableStateOf(ExtractionInput("", "", "", Instant.now()))
    var original by mutableStateOf<Letter?>(null)
    var calendars by mutableStateOf(listOf<CalendarRef>())
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var checked by mutableStateOf<AppointmentCandidate?>(null)
    var schedule by mutableStateOf(listOf<CalendarEventRef>())
    var focus by mutableStateOf("")
    var suggested by mutableStateOf("")
    var authAccount:Account?=null
    var authState:String?=null
    var authService:AuthorizationService?=null
    var notice by mutableStateOf("")
    var debug by mutableStateOf(false)
    var routeResult by mutableStateOf<Journey?>(null)
    var routeId by mutableStateOf("")
    private var cache=emptyMap<Letter,Review>()
    init {
        viewModelScope.launch {
            try {
                Vault.read(ctx)
                Vault.flow.filterNotNull().collect { b ->
                    val old=if(book.settings==b.settings && book.accounts==b.accounts) cache else emptyMap()
                    val rows=withContext(Dispatchers.Default) {
                        b.letters.map { l -> old[l] ?: runCatching { assess(l,b) }.getOrElse {
                            Review(l,ExtractionResult(null,emptyMap(),emptyList(),emptyList(),emptyList()),0,"","")
                        } }.sortedByDescending { it.score }
                    }
                    cache=rows.associateBy { it.letter }
                    book=b
                    reviews=rows
                    ready=true
                    withContext(Dispatchers.IO){ Panel.refresh(ctx,b) }
                }
            } catch(e:CancellationException){ throw e } catch(_:Exception){ failed=true }
        }
        if(ctx.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)==0) listCalendars()
    }
    fun focusIntent(intent:Intent) {
        focus=intent.getStringExtra("focus").orEmpty()
        suggested=intent.getStringExtra("decision").orEmpty()
        if(focus.isNotEmpty()) ctx.getSystemService(NotificationManager::class.java).cancel(focus.hashCode())
    }
    fun execute(action:suspend ()->Unit) {
        if(busy) return
        busy=true
        failed=false
        notice=""
        viewModelScope.launch {
            try { action() }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ failed=true }
            finally { busy=false }
        }
    }
    fun save(s:Settings)=execute {
        require(s.minutes in 1..1440 && s.step in 1..1440 && (s.interval==0 || s.interval in 5..1440))
        require(s.days.matches(Regex("[1-7]{1,7}")) && s.limit in 0..50 && s.retention in 1..365 && s.buffer in 0..720 && s.threshold in 0..1440)
        if(s.pause.isNotBlank()) LocalDate.parse(s.pause)
        if(debug) require(s.simulation || s.test.isNotBlank())
        if(s.test.isNotBlank()) address(s.test)
        require(listOf(s.rate,s.travelRate,s.flat,s.kmRate).all { it.isFinite() && it>=0 })
        checked=null
        Vault.edit(ctx){ it.copy(settings=s) }
        Sync.schedule(ctx,s)
        notice="✓"
    }
    fun saveAccount(a:Account)=execute {
        a.validate()
        Vault.edit(ctx){ b -> b.copy(accounts=b.accounts.filterNot { it.id==a.id }+a) }
        notice="✓"
    }
    fun finishOAuth(intent:Intent?)=execute {
        val response=requireNotNull(AuthorizationResponse.fromIntent(requireNotNull(intent)))
        val a=requireNotNull(authAccount)
        require(authState!=null && authState==response.state && response.request.clientId==a.client)
        authState=null
        val updated=a.copy(oauth=OAuth.exchange(ctx,response),secret="")
        updated.validate()
        Vault.edit(ctx){ b -> b.copy(accounts=b.accounts.filterNot { it.id==a.id }+updated) }
        authAccount=null
        notice="✓"
    }
    override fun onCleared(){ authService?.dispose() }
    fun sync()=execute {
        failed=Sync.run(ctx,true)>0
        if(!failed) notice="✓"
    }
    fun demo()=execute {
        val date=LocalDate.now(berlin).plusDays(3)
        val demo=listOf(
            Letter(sender="team@example.invalid",subject="Zoom",body="Datum: $date\nZeit: 09:00 bis 10:30\nOrt: Online per Zoom"),
            Letter(sender="praxis@example.invalid",subject="Praxis",body="Datum: $date\nZeit: 10:00 bis 11:00\nOrt: Berlin"),
            Letter(sender="office@example.invalid",subject="Workshop",body="$date 14:00 oder "+date.plusDays(2)+" 16:00"),
            Letter(sender="office@example.invalid",subject="Meeting",body="Termin nach Absprache"))
        Vault.edit(ctx){ it.copy(letters=demo+it.letters) }
    }
    fun analyse(done:(Boolean)->Unit)=execute {
        val input=editor
        require(input.combined.length in 1..32000)
        val l=(original?:Letter(received=System.currentTimeMillis())).copy(body=input.body,subject=input.subject,choice=0)
        val review=withContext(Dispatchers.Default){ assess(l,book) }
        Vault.edit(ctx){ b ->
            require(b.letters.none { it.id==l.id && it.state.isNotBlank() })
            b.replace(l)
        }
        clear()
        checked=null
        focus=l.id
        done(review.unclear)
    }
    fun clear(){
        original=null
        editor=ExtractionInput("","","",Instant.now())
    }
    fun listCalendars()=execute {
        checked=null
        calendars=AndroidCalendarReader(ctx).calendars()
    }
    fun ghosts(except:String):List<CalendarEventRef> = reviews.mapNotNull { r ->
        val l=r.letter
        if(l.id==except || l.reserved.isBlank()) return@mapNotNull null
        val c=r.result.candidates.getOrNull(l.choice)?:return@mapNotNull null
        CalendarEventRef(l.id,"local",c.start?:return@mapNotNull null,c.end?:return@mapNotNull null,
            "[Reserviert]",null,null,false,CalendarBusyStatus.BUSY)
    }
    fun check(c:AppointmentCandidate,id:String)=execute {
        checked=null
        val events=if(settings.selected.isEmpty()) emptyList() else agenda(ctx,settings,c)
        schedule=(events+ghosts(id).filter { it.start.atZone(berlin).toLocalDate()==c.start?.atZone(berlin)?.toLocalDate() }).sortedBy { it.start }
        checked=c
    }
    fun change(id:String,update:(Letter)->Letter)=execute {
        Vault.edit(ctx){ it.modify(id,update) }
    }
    fun deliver(l:Letter,account:Account?,to:String,c:AppointmentCandidate?)=execute {
        val s=settings
        val test=s.test.isNotBlank()
        require(!debug || s.simulation || test)
        require(l.draft.isNotBlank() && l.state.isEmpty())
        val accept=l.decision=="yes"
        if(accept) require(c?.start!=null && c.end!=null && c.end>c.start)
        suspend fun recheck() {
            if(c==null) { require(!accept); return }
            if(!s.simulation) require(s.selected.isNotEmpty())
            val events=if(s.selected.isEmpty()) emptyList() else agenda(ctx,s,c)
            if(accept) require(!overlaps(c,events+ghosts(l.id),s.buffer))
        }
        recheck()
        Vault.edit(ctx){ b ->
            require(b.settings==s)
            b.modify(l.id){ old ->
                require(old.state.isEmpty() && old.body==l.body)
                l.copy(state="pending")
            }
        }
        if(!s.simulation) {
            require(account!=null && account.id==l.account)
            transmit(ctx,account,l,to,test){ recheck() }
        }
        Vault.edit(ctx){ b -> b.modify(l.id){ it.copy(state=when {
            s.simulation -> "simulated"
            test -> "test"
            else -> "sent"
        }) } }
        notice="✓"
    }
    fun reservation(l:Letter,c:AppointmentCandidate,title:String,description:String)=execute {
        val s=settings
        require(l.decision=="yes" && l.state in setOf("sent","test","simulated") && title.isNotBlank())
        val real=l.state=="sent" && !s.simulation && s.test.isBlank()
        if(real) require(s.target in s.selected && !overlaps(c,agenda(ctx,s,c),s.buffer))
        Vault.edit(ctx){ b -> b.modify(l.id){ require(it.reserved.isEmpty()); it.copy(reserved="pending") } }
        val id=if(real) withContext(Dispatchers.IO){ reserve(ctx,s.target,title,description,c) } else "local"
        Vault.edit(ctx){ b -> b.modify(l.id){ it.copy(reserved=id) } }
        checked=null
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
        val l=withContext(Dispatchers.Default){ message.letter() }
        editor=l.input()
        original=l
    }

}
