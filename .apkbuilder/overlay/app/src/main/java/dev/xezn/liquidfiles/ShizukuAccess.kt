package dev.xezn.liquidfiles

import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream
import rikka.shizuku.Shizuku

class ShellEntry(val name: String, val isDir: Boolean, val size: Long, val modified: Long)

object ShizukuAccess {
    private const val REQUEST = 1

    /** شيزوكو شغال والصلاحية ممنوحة */
    var ready by mutableStateOf(false)
        private set

    // ينادى من يشتغل شيزوكو، حتى لو اشتغل بعد فتح التطبيق
    private val received = Shizuku.OnBinderReceivedListener { connect() }
    private val dead = Shizuku.OnBinderDeadListener { ready = false }
    private val result = Shizuku.OnRequestPermissionResultListener { _, grant ->
        ready = grant == PackageManager.PERMISSION_GRANTED
    }

    fun start() {
        Shizuku.addRequestPermissionResultListener(result)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addBinderReceivedListenerSticky(received)
    }

    fun stop() {
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(result)
    }

    /** يطلب الصلاحية إذا ما ممنوحة. يرجع false إذا شيزوكو مو شغال. */
    fun connect(): Boolean {
        if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
        ready = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        if (!ready) Shizuku.requestPermission(REQUEST)
        return true
    }

    /** يشغّل أمر بصلاحيات شيزوكو. المسار يمر كمعامل أول حتى ما يتفسر كأمر. */
    private fun <T> run(script: String, path: String, read: (InputStream) -> T): T {
        // الدالة مخفية بمكتبة 13.1.5، فنوصلها بالـ reflection
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", script, "sh", path), null, null) as Process
        try {
            val output = process.inputStream.use(read)
            val error = process.errorStream.bufferedReader().use { it.readText() }
            check(process.waitFor() == 0) { error.trim() }
            return output
        } finally {
            process.destroy()
        }
    }

    private const val LIST = """cd "${'$'}1" || exit 1
set -- *
[ -e "${'$'}1" ] || exit 0
stat -c '%F|%s|%Y|%n' -- "${'$'}@"
"""

    fun list(path: String): List<ShellEntry> =
        run(LIST, path) { it.bufferedReader().readLines() }.mapNotNull { line ->
            val parts = line.split("|", limit = 4)
            if (parts.size < 4) return@mapNotNull null
            ShellEntry(parts[3], parts[0] == "directory", parts[1].toLong(), parts[2].toLong() * 1000)
        }

    fun copy(source: File, target: File) {
        run("cat \"\$1\"", source.path) { input -> target.outputStream().use { input.copyTo(it) } }
    }
}
