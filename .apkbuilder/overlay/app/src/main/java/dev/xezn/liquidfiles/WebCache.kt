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

    private fun sha(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun dir(context: Context) = File(context.filesDir, "webimg").apply { mkdirs() }

    /** علامة إن صور هذا الملف تحملت قبل */
    private fun mark(context: Context, page: File) = File(dir(context), sha("${page.path}|${page.lastModified()}|${page.length()}") + ".done")

    fun ready(context: Context, page: File) = mark(context, page).exists()

    /** false = خطأ شبكة، نعيد المحاولة بعدين */
    private fun fetch(context: Context, url: String): Boolean {
        return runCatching {
        val key = sha(url)
        val data = File(dir(context), key)
        val no = File(dir(context), "$key.no")
        if (data.exists() || no.exists()) return true
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Mobile Safari/537.36")
        c.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
        val code = c.responseCode
        val mime = c.contentType?.substringBefore(';').orEmpty()
        if (code != 200 || !mime.startsWith("image/")) {
            c.disconnect()
            // مو صورة: ما نطلبه مرة ثانية
            if (code == 200) no.createNewFile()
            return true
        }
        val part = File.createTempFile("part", "", dir(context))
        c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        File(dir(context), "$key.type").writeText(mime)
        part.renameTo(data)
        }.getOrDefault(false)
    }

    fun get(context: Context, url: String): WebResourceResponse? = runCatching {
        fetch(context, url)
        val key = sha(url)
        val data = File(dir(context), key)
        if (!data.exists()) null
        else WebResourceResponse(
            File(dir(context), "$key.type").readText(), null, 200, "OK",
            mapOf("Access-Control-Allow-Origin" to "*"), data.inputStream(),
        )
    }.getOrNull()

    suspend fun prefetch(context: Context, page: File, html: String) {
        val urls = link.findAll(html).map { it.value.replace("&amp;", "&").trimEnd(',', ';') }
            .filterNot { skip.containsMatchIn(it) }.distinct().take(80).toList()
        val scope = CoroutineScope(Dispatchers.IO)
        val jobs = urls.map { scope.async { fetch(context, it) } }
        // ما ننتظر أكثر من 20 ثانية، والباقي يكمل بالخلفية
        val results = withTimeoutOrNull(20_000) { jobs.awaitAll() }
        // إذا ماكو نت أبداً ما نعلّم الملف، حتى يحاول المرة الجاية
        val offline = urls.isNotEmpty() && urls.none { File(dir(context), sha(it)).exists() } && results?.all { it } != true
        if (!offline) mark(context, page).createNewFile()
    }
}
