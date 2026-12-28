package dev.xezn.liquidfiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** ملف جاي من تطبيق ثاني عن طريق "فتح بواسطة" */
object Incoming {
    var uri by mutableStateOf<Uri?>(null)

    fun take(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) uri = intent.data
    }

    /** المسار الحقيقي إذا نكدر نقراه، وإلا نسخة بالكاش */
    fun resolve(context: Context, uri: Uri): File {
        val direct = if (uri.scheme == "file") File(uri.path!!) else runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { File(Os.readlink("/proc/self/fd/${it.fd}")) }
        }.getOrNull()
        val name = (if (uri.scheme == "file") direct?.name else runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment).orEmpty().substringAfterLast('/').trimEnd('!')
            .takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "file"
        val real = direct?.takeIf { it.isFile && it.canRead() && it.path.startsWith(storageRoot.path + "/") }
        val file = real ?: File(context.cacheDir, "incoming").let { dir ->
            dir.mkdirs()
            File(dir, name).also { out ->
                context.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
        if (Archive.isArchive(file.name)) return file
        // أرشيف باسم غريب: نعرفه من أول بايتاته وننطيه الصيغة الصحيحة
        val head = ByteArray(6)
        file.inputStream().use { it.read(head) }
        val hex = head.joinToString("") { "%02x".format(it) }
        val ext = when {
            hex.startsWith("504b0304") -> "zip"
            hex.startsWith("377abcaf271c") -> "7z"
            hex.startsWith("526172211a07") -> "rar"
            hex.startsWith("1f8b") -> "gz"
            hex.startsWith("fd377a585a00") -> "xz"
            hex.startsWith("425a68") -> "bz2"
            else -> return file
        }
        val dir = File(context.cacheDir, "incoming").apply { mkdirs() }
        return file.copyTo(File(dir, "${file.name}.$ext"), overwrite = true)
    }
}
