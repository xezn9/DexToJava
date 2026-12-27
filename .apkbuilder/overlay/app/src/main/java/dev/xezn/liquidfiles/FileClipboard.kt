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

/** ملف أو مجلد بالحافظة */
class ClipItem(val file: File, val isDir: Boolean)

/** الملفات المنسوخة أو المقصوصة، تنتظر اللصق */
object FileClipboard {
    var items by mutableStateOf(emptyList<ClipItem>())
        private set
    private var cut = false
    var busy by mutableStateOf(false)
        private set
    /** يتغير بعد كل لصق حتى تتحدث القائمة */
    var revision by mutableIntStateOf(0)
        private set
    private val scope = MainScope()

    fun set(file: File, isDir: Boolean, move: Boolean) = set(listOf(ClipItem(file, isDir)), move)

    fun set(files: List<ClipItem>, move: Boolean) {
        if (busy) return
        items = files
        cut = move
    }

    fun clear() {
        if (!busy) items = emptyList()
    }

    /** المجلد اللي بيه نفس الاسم وينتظر قرار المستخدم */
    var conflict by mutableStateOf<String?>(null)
    var conflictName by mutableStateOf("")
        private set

    fun paste(context: Context, folder: String?, replace: Boolean? = null) {
        val pending = items
        if (pending.isEmpty()) return
        val app = context.applicationContext
        fun toast(text: String) = GlassToast.show(text)
        if (busy) return
        if (folder == null) return toast("افتح المجلد اللي تريد تلصق بيه")
        if (Archive.isInside(folder) && (!Archive.canRemove(folder) || isRestricted(folder))) return toast("ما يمكن اللصق هنا")
        val move = cut
        busy = true
        scope.launch {
            if (replace == null) {
                val taken = runCatching { withPassword { withContext(Dispatchers.IO) { names(app, folder) } } }.getOrNull().orEmpty()
                val clash = pending.filter { it.file.path != File(folder, it.file.name).path && it.file.name in taken }
                if (clash.isNotEmpty()) {
                    busy = false
                    conflictName = clash.first().file.name + if (clash.size > 1) " +${clash.size - 1}" else ""
                    conflict = folder
                    return@launch
                }
            }
            // عنصر عنصر، واللي ما ينلصق يبقى بالحافظة
            var left = pending
            var error: String? = null
            for (item in pending) {
                val same = item.file.path == File(folder, item.file.name).path
                val result = runCatching {
                    withPassword {
                        withContext(Dispatchers.IO) {
                            transfer(app, item.file, item.isDir, folder, move, replace == true && !same)
                        }
                    }
                }
                val failure = result.exceptionOrNull()
                if (failure == null) {
                    left = left - item
                    continue
                }
                if (failure is CancellationException) break
                error = failure.message ?: "فشل اللصق"
            }
            items = left
            if (error != null) toast(error) else if (left.isEmpty()) toast(if (move) "تم النقل" else "تم اللصق")
            busy = false
            revision++
        }
    }

    /** يحدّث القائمة المفتوحة */
    fun touch() { revision++ }

    internal fun names(context: Context, folder: String): Set<String> = when {
        Archive.isInside(folder) -> Archive.list(context, folder).map { it.name }.toSet()
        isRestricted(folder) -> ShizukuAccess.listAll(folder).map { it.name }.toSet()
        else -> File(folder).list().orEmpty().toSet()
    }

    private fun transfer(context: Context, source: File, isDir: Boolean, folder: String, move: Boolean, replace: Boolean) {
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
            val taken = names(context, folder)
            val old = File(folder, source.name)
            val overwrite = replace && source.name in taken
            if (overwrite) {
                check(!from.startsWith(old.path + "/") && !from.startsWith(old.path + "!")) { "الأصل موجود داخل الشي اللي تريد تستبدله" }
                // بالأرشيف وAndroid/data ننحذف القديم أولاً، وبالمجلد العادي بعد ما تكتمل النسخة
                if (dstInside) Archive.delete(context, old.path)
                if (dstShell) ShizukuAccess.delete(old.path)
            }
            var name = source.name
            val dot = if (isDir) -1 else name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 1
            while (name in taken && !(overwrite && (dstInside || dstShell))) name = "$base (${i++})$ext"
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
                    val moved = move && !srcInside && !srcShell && local.renameTo(out)
                    if (!moved) try {
                        local.copyRecursively(out)
                    } catch (e: Throwable) {
                        out.deleteRecursively()
                        throw e
                    }
                    if (overwrite) check(old.deleteRecursively() && out.renameTo(old)) { "تعذّر الاستبدال" }
                    if (moved) return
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
