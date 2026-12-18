package cc.stkmn.kalplan.ui

import android.content.Context
import android.net.Uri
import cc.stkmn.kalplan.application.RequestFactory
import cc.stkmn.kalplan.data.AppData
import cc.stkmn.kalplan.data.StoredRequest
import cc.stkmn.kalplan.extraction.MailTextNormalizer
import cc.stkmn.kalplan.infrastructure.mail.MimeTextExtractor
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties
import java.util.UUID

internal suspend fun readLocalRequest(context: Context, uri: Uri?, text: String, data: AppData): StoredRequest =
    withContext(Dispatchers.IO) {
        var subject = ""
        var sender = ""
        var received = System.currentTimeMillis()
        val body = if (uri == null) text else {
            require(uri.scheme == "content")
            val input = requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                val bytes = ByteArray(2097153)
                var size = 0
                while (size < bytes.size) {
                    val count = stream.read(bytes, size, bytes.size - size)
                    if (count <= 0) break
                    size += count
                }
                require(size in 1 until bytes.size) { "EML: max. 2 MiB" }
                bytes.inputStream(0, size)
            }
            val mime = MimeMessage(Session.getInstance(Properties()), input)
            val content = MimeTextExtractor().extract(mime)
            sender = mime.from?.firstOrNull()?.toString().orEmpty().take(500)
            subject = mime.subject.orEmpty().take(500)
            received = mime.sentDate?.time ?: received
            content.plainText ?: MailTextNormalizer().htmlToText(content.htmlText.orEmpty())
        }
        require(body.isNotBlank()) { "Kein Mailtext / Empty email" }
        RequestFactory.create("local-" + UUID.randomUUID(), sender, subject, body, received, data)
            .copy(demo = true, subject = subject.ifBlank { body.trim().lineSequence().first().take(90) })
    }
