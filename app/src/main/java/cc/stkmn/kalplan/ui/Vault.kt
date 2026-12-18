package cc.stkmn.kalplan.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import cc.stkmn.kalplan.extraction.*

@Serializable internal data class Account(
    val id:String = UUID.randomUUID().toString(), val user:String="", val host:String="",
    val folders:String="INBOX", val smtp:String="", val port:Int=465,
    val secret:String="", val signature:String="", val oauth:String="", val client:String="",
    val provider:String="Microsoft", val accept:String="", val duration:Int=0,
    val rules:List<ExtractorRule> = emptyList()
)
@Serializable internal data class Letter(
    val id:String=UUID.randomUUID().toString(), val account:String="", val folder:String="",
    val sender:String="", val subject:String="", val body:String="", val received:Long=System.currentTimeMillis(),
    val uri:String="", val lockedStart:Long?=null, val lockedEnd:Long?=null, val messageId:String="", val draft:String="", val state:String="", val choice:Int=0,
    val files:List<String> = emptyList(), val reserved:String="", val decision:String=""
) {
    fun input()=ExtractionInput(sender,subject,body,Instant.ofEpochMilli(received))
}
@Serializable internal data class Privacy(val title:Boolean=false,val location:Boolean=false,val details:Boolean=false,val route:Boolean=false)
@Serializable internal data class Settings(
    val yes:String="", val no:String="", val test:String="", val simulation:Boolean=true,
    val minutes:Int=60, val preferred:String="", val tags:String="", val rate:Double=0.0,
    val step:Int=15, val travelRate:Double=0.0, val flat:Double=0.0, val kmRate:Double=0.0,
    val interval:Int=0, val days:String="1234567", val pause:String="", val notifications:Boolean=false,
    val home:String="", val limit:Int=5, val threshold:Int=120, val attachment:Int=1,
    val maxSize:Int=8192, val places:String="", val filter:String="", val retention:Int=30, val description:String="", val buffer:Int=0,
    val visibility:Map<String,Privacy> = emptyMap(), val selected:Set<String> = emptySet(),
    val target:String="", val accent:String="", val localRules:List<ExtractorRule> = emptyList()
)
@Serializable internal data class Book(
    val accounts:List<Account> = emptyList(), val letters:List<Letter> = emptyList(),
    val settings:Settings=Settings(), val seen:List<String> = emptyList(),
    val last:Long=0, val errors:Int=0, val routeDay:String="", val calls:Int=0
)

internal object Vault {
    val flow=MutableStateFlow<Book?>(null)
    private val lock=Mutex()
    private const val alias="kalplan-v1"
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private fun key(create:Boolean):SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias,null) as? SecretKey)?.let { return it }
        check(create)
        val generator=KeyGenerator.getInstance("AES","AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        return generator.generateKey()
    }
    suspend fun read(ctx:Context):Book = access(ctx,null)
    suspend fun edit(ctx:Context,change:(Book)->Book):Book = access(ctx,change)
    private suspend fun access(ctx:Context,change:((Book)->Book)?):Book = withContext(Dispatchers.IO) {
        lock.withLock {
            val file=AtomicFile(File(ctx.noBackupFilesDir,"dispatcher.v1"))
            val current=flow.value ?: if (file.baseFile.exists() || File(file.baseFile.path+".bak").exists()) {
                val data=file.readFully()
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,data,0,12))
                json.decodeFromString<Book>(cipher.doFinal(data,12,data.size-12).decodeToString())
            } else Book()
            val next=change?.invoke(current) ?: current
            if (next!=current) {
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE,key(!file.baseFile.exists()))
                val payload=cipher.doFinal(json.encodeToString(next).encodeToByteArray())
                val out=file.startWrite()
                try {
                    out.write(cipher.iv)
                    out.write(payload)
                    file.finishWrite(out)
                } catch(e:Exception) { file.failWrite(out); throw e }
            }
            flow.value=next
            next
        }
    }
}

internal fun Book.replace(letter:Letter)=copy(letters=listOf(letter)+letters.filterNot { it.id==letter.id })
internal fun Book.modify(id:String, change:(Letter)->Letter):Book {
    require(letters.any { it.id==id })
    return copy(letters=letters.map { if(it.id==id) change(it) else it })
}
