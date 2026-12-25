package dev.xezn.liquidfiles

import android.content.Context
import android.webkit.WebResourceResponse
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.*

/** صور الإنترنت تنحفظ بالكاش، وتنحمل قبل ما تنعرض الصفحة */
object WebCache {
    private val link = Regex("""https?://[^\s"'`<>()\\]+""")
    private val skip = Regex("""\.(js|mjs|css|woff2?|ttf|otf|html?)(\?|$)""")

    fun get(context: Context, url: String): WebResourceResponse? {
        return runCatching {
            val dir = File(context.cacheDir, "webimg").apply { mkdirs() }
            val key = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
            val data = File(dir, key)
            val type = File(dir, "$key.type")
            if (!data.exists() || !type.exists()) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Mobile Safari/537.36")
                c.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                val mime = c.contentType?.substringBefore(';').orEmpty()
                if (c.responseCode != 200 || !mime.startsWith("image/")) {
                    c.disconnect()
                    return null
                }
                val part = File.createTempFile("part", "", dir)
                c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
                type.writeText(mime)
                part.renameTo(data)
            }
            WebResourceResponse(type.readText(), null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), data.inputStream())
        }.getOrNull()
    }

    suspend fun prefetch(context: Context, html: String) {
        val urls = link.findAll(html).map { it.value.replace("&amp;", "&").trimEnd(',', ';') }
            .filterNot { skip.containsMatchIn(it) }.distinct().take(80).toList()
        val scope = CoroutineScope(Dispatchers.IO)
        val jobs = urls.map { scope.launch { get(context, it)?.data?.close() } }
        // ما ننتظر أكثر من 20 ثانية، والباقي يكمل بالخلفية
        withTimeoutOrNull(20_000) { jobs.joinAll() }
    }
}
