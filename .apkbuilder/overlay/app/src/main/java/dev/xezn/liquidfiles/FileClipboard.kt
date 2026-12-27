package dev.xezn.liquidfiles

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** الملف المنسوخ أو المقصوص، ينتظر اللصق */
object FileClipboard {
    var source by mutableStateOf<File?>(null)
        private set
    private var cut = false
    private var directory = false
    var busy by mutableStateOf(false)
        private set
    /** يتغير بعد كل لصق حتى تتحدث القائمة */
    var revision by mutableIntStateOf(0)
        private set
    private val scope = MainScope()

    fun set(file: File, isDir: Boolean, move: Boolean) {
        if (busy) return
        source = file
        cut = move
        directory = isDir
    }

    fun clear() {
        if (!busy) source = null
    }

    fun paste(context: Context, folder: String?) {
        val file = source ?: return
        val app = context.applicationContext
        fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        if (busy) return
        if (folder == null) return toast("افتح المجلد اللي تريد تلصق بيه")
        if (Archive.isInside(folder) && (!Archive.canRemove(folder) || isRestricted(folder))) return toast("ما يمكن اللصق هنا")
        val move = cut
        val isDir = directory
        busy = true
        scope.launch {
            runCatching { withPassword { withContext(Dispatchers.IO) { transfer(app, file, isDir, folder, move) } } }
                .onSuccess {
                    source = null
                    toast(if (move) "تم النقل" else "تم اللصق")
                }
                .onFailure {
                    if (it is CancellationException) source = file
                    else toast(it.message ?: "فشل اللصق")
                }
            busy = false
            revision++
        }
    }

    private fun transfer(context: Context, source: File, isDir: Boolean, folder: String, move: Boolean) {
        val from = source.path
        check(folder != from && !folder.startsWith("$from/") && !folder.startsWith("$from!")) { "ما يمكن لصق الشي داخل نفسه" }
        // القص ولصق بنفس المكان: ما يصير شي
        if (move && source.parent == folder) return
        val srcInside = Archive.isInside(from)
        val srcShell = !srcInside && isRestricted(from)
        val dstInside = Archive.isInside(folder)
        val dstShell = !dstInside && isRestricted(folder)
        check(ShizukuAccess.ready || !(srcShell || dstShell)) { "هذا المكان يحتاج شيزوكو" }
        val stage = File(context.cacheDir, "paste")
        stage.deleteRecursively()
        stage.mkdirs()
        try {
            val local = when {
                srcInside -> File(stage, source.name).also { Archive.export(context, from, isDir, it) }
                srcShell -> File(stage, source.name).also { pull(from, isDir, it) }
                else -> source.also { check(it.exists()) { "الملف الأصلي ما موجود" } }
            }
            // ما نكتب فوق شي موجود: name (1).ext
            val taken: Set<String> = when {
                dstInside -> Archive.list(context, folder).map { it.name }.toSet()
                dstShell -> ShizukuAccess.listAll(folder).map { it.name }.toSet()
                else -> File(folder).list().orEmpty().toSet()
            }
            var name = source.name
            val dot = if (isDir) -1 else name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 1
            while (name in taken) name = "$base (${i++})$ext"
            val out = File(folder, name)
            when {
                dstInside -> Archive.add(context, folder, local, name)
                dstShell -> try {
                    push(local, out.path)
                } catch (e: Throwable) {
                    ShizukuAccess.delete(out.path)
                    throw e
                }
                else -> {
                    if (move && !srcInside && !srcShell && local.renameTo(out)) return
                    try {
                        local.copyRecursively(out)
                    } catch (e: Throwable) {
                        out.deleteRecursively()
                        throw e
                    }
                }
            }
            // الأصل ينحذف بس بعد ما يكتمل النسخ
            if (move) when {
                srcInside -> Archive.delete(context, from)
                srcShell -> ShizukuAccess.delete(from)
                else -> check(source.deleteRecursively()) { "انلصق، بس تعذّر حذف الأصل" }
            }
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun pull(path: String, isDir: Boolean, out: File) {
        if (!isDir) return ShizukuAccess.copy(File(path), out)
        check(out.mkdirs()) { "تعذّرت الكتابة" }
        ShizukuAccess.listAll(path).forEach { pull("$path/${it.name}", it.isDir, File(out, it.name)) }
    }

    private fun push(source: File, target: String) {
        if (!source.isDirectory) return ShizukuAccess.write(source, target)
        ShizukuAccess.mkdir(target)
        checkNotNull(source.listFiles()) { "تعذّرت القراءة" }.forEach { push(it, "$target/${it.name}") }
    }
}
