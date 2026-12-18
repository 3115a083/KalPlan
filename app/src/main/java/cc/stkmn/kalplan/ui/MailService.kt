package cc.stkmn.kalplan.ui

import android.content.Context
import android.net.Uri
import android.text.Html
import cc.stkmn.kalplan.domain.port.*
import cc.stkmn.kalplan.infrastructure.mail.*
import jakarta.mail.*
import jakarta.mail.internet.*
import kotlinx.coroutines.*
import net.openid.appauth.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.Date

internal object OAuth {
    fun request(a:Account):AuthorizationRequest {
        require(a.client.matches(Regex("[A-Za-z0-9._-]{8,180}")))
        val ms=a.provider=="Microsoft"
        require(ms)
        val base="https://login.microsoftonline.com/common/oauth2/v2.0/"
        val config=AuthorizationServiceConfiguration(
            Uri.parse(if(ms) base+"authorize" else "https://accounts.google.com/o/oauth2/v2/auth"),
            Uri.parse(if(ms) base+"token" else "https://oauth2.googleapis.com/token"))
        val redirect="cc.stkmn.kalplan:/oauth"
        return AuthorizationRequest.Builder(config,a.client,ResponseTypeValues.CODE,Uri.parse(redirect))
            .setScope(if(ms) "offline_access https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send" else "https://mail.google.com/")
            .setLoginHint(a.user).build()
    }
    suspend fun exchange(ctx:Context,response:AuthorizationResponse):String {
        val service=AuthorizationService(ctx)
        try {
            return suspendCancellableCoroutine { cont ->
                service.performTokenRequest(response.createTokenExchangeRequest()) { token,ex ->
                    if(token==null) cont.resumeWithException(IllegalStateException())
                    else cont.resume(AuthState(response,token,ex).jsonSerializeString())
                }
            }
        } finally { service.dispose() }
    }
    suspend fun token(ctx:Context,a:Account):String {
        if(a.oauth.isBlank()) return a.secret
        val state=AuthState.jsonDeserialize(a.oauth)
        val service=AuthorizationService(ctx)
        try {
            val result=suspendCancellableCoroutine<String> { cont ->
                state.performActionWithFreshTokens(service) { value,_,_ ->
                    if(value==null) cont.resumeWithException(IllegalStateException())
                    else cont.resume(value)
                }
            }
            val fresh=state.jsonSerializeString()
            if(fresh!=a.oauth) Vault.edit(ctx){ b -> b.copy(accounts=b.accounts.map {
                if(it.id==a.id && it.oauth==a.oauth) it.copy(oauth=fresh) else it
            }) }
            return result
        } finally { service.dispose() }
    }
}

internal fun Account.mode()=if(oauth.isBlank()) MailAuthMode.PASSWORD else MailAuthMode.XOAUTH2
internal fun Account.server()=MailServerConfig(smtp,port,if(port==465) MailTlsMode.IMPLICIT_TLS else MailTlsMode.STARTTLS,mode())
internal fun Account.validate() {
    val hostPattern=Regex("[a-zA-Z0-9.-]{1,253}")
    require(host.matches(hostPattern) && smtp.matches(hostPattern) && port in listOf(465,587))
    require(user==address(user).address && folders.isNotBlank())
    require(folders.split(';').size<=10 && (secret.isNotBlank() || oauth.isNotBlank()))
    if(oauth.isNotBlank()) require(
        (provider=="Microsoft" && host=="outlook.office365.com" && smtp=="smtp.office365.com") ||
        (provider=="Google" && host=="imap.gmail.com" && smtp=="smtp.gmail.com"))
}
internal fun address(raw:String):InternetAddress {
    require(raw.none { it.isISOControl() })
    return InternetAddress.parse(raw,true).single().also { require(!it.isGroup); it.validate() }
}
internal suspend fun Account.reader(ctx:Context):AngusMailReader {
    validate()
    val key=OAuth.token(ctx,this)
    val config=MailAccountRuntimeConfig(id,user,MailServerConfig(host,993,MailTlsMode.IMPLICIT_TLS,mode()),server())
    return AngusMailReader(object:MailAccountConfigProvider {
        override suspend fun account(accountId:String)=config
    },object:MailCredentialProvider {
        override suspend fun credential(accountId:String,authMode:MailAuthMode)=key
    })
}
internal fun MailMessageSnapshot.letter(account:String="",folder:String=""):Letter {
    val body=plainText ?: Html.fromHtml(htmlText.orEmpty().replace(Regex("(?i)</t[dh]>")," ")
        .replace(Regex("(?i)</tr>"),"<br>"),Html.FROM_HTML_MODE_COMPACT).toString()
    require(body.isNotBlank() && body.length+envelope.subject.length<=32000)
    return Letter(id=if(account.isEmpty()) java.util.UUID.randomUUID().toString() else envelope.stableId,
        account=account,folder=folder,sender=envelope.sender,subject=envelope.subject,body=body,
        received=envelope.receivedAt.toEpochMilli(),messageId=envelope.messageId.orEmpty(),
        files=attachments.map { listOf(it.fileName.orEmpty(),it.mimeType,it.sizeBytes?:0,it.inline).joinToString(" · ") })
}

internal suspend fun transmit(ctx:Context,account:Account,letter:Letter,expected:String,test:Boolean,checkCalendar:suspend ()->Unit) {
    account.validate()
    val secret=OAuth.token(ctx,account)
    withContext(Dispatchers.IO) {
        val session=AngusSessionFactory.smtp(account.server())
        val transport=session.getTransport("smtp")
        try {
            transport.connect(account.smtp,account.port,account.user,secret)
            val book=Vault.read(ctx)
            require(test==book.settings.test.isNotBlank())
            val destination=if(test) book.settings.test else letter.sender
            require(!book.settings.simulation && destination==expected && letter.draft.isNotBlank())
            require(book.letters.single { it.id==letter.id }.state=="pending")
            val target=address(destination)
            val message=MimeMessage(session).apply {
                setFrom(address(account.user))
                setRecipient(Message.RecipientType.TO,target)
                setSubject(if(test) "[KalPlan Test]" else "Re: "+letter.subject.filterNot { it.isISOControl() },"UTF-8")
                if(!test && letter.messageId.matches(Regex("<[^<>\\s]{1,500}>"))) {
                    setHeader("In-Reply-To",letter.messageId)
                    setHeader("References",letter.messageId)
                }
                sentDate=Date()
                setText(letter.draft,"UTF-8")
                saveChanges()
            }
            checkCalendar()
            transport.sendMessage(message,arrayOf<Address>(target))
        } finally { runCatching { transport.close() } }
    }
}
