package dev.xezn.liquidfiles

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import org.apache.commons.compress.archivers.sevenz.SevenZFile

/**
 * الأرشيف يتصفح كأنه مجلد: ‎"/…/app.apk!/res/layout"
 * الجزء المنتهي بـ ‎! هو ملف مضغوط، وبعده المسار اللي بداخله (ويشتغل حتى لأرشيف داخل أرشيف).
 */
object Archive {
    private val types = setOf("zip", "apk", "7z", "jar", "aar", "apks", "xapk", "apkm")

    class Item(val name: String, val isDir: Boolean, val size: Long, val time: Long)

    private class Raw(val path: String, val original: String, val isDir: Boolean, val size: Long, val time: Long)

    fun isArchive(name: String) = name.substringAfterLast('.', "").lowercase() in types

    private fun isMark(segment: String) = segment.endsWith("!") && isArchive(segment.dropLast(1))

    fun isInside(path: String) = path.split('/').any(::isMark)

    /** يرجع الأرشيف الحقيقي (أو نسخته بالكاش) والمسار اللي بداخله */
    private fun resolve(context: Context, path: String): Pair<File, String> {
        var archive: File? = null
        val inner = mutableListOf<String>()
        var real = ""
        for ((i, segment) in path.split('/').withIndex()) {
            val mark = isMark(segment)
            val name = if (mark) segment.dropLast(1) else segment
            val current = archive
            if (current == null) {
                real = if (i == 0) name else "$real/$name"
                if (mark) archive = readable(context, File(real))
            } else {
                inner += name
                if (mark) {
                    archive = extractEntry(context, current, inner.joinToString("/"))
                    inner.clear()
                }
            }
        }
        return checkNotNull(archive) to inner.joinToString("/")
    }

    /** ملفات Android/data تنسخ للكاش عن طريق شيزوكو */
    private fun readable(context: Context, file: File): File {
        if (file.canRead()) return file
        val target = slot(context, "shizuku:${file.path}", file.name)
        target.delete()
        ShizukuAccess.copy(file, target)
        return target
    }

    private fun slot(context: Context, key: String, name: String): File {
        require(name.isNotEmpty() && name != "." && name != "..") { "اسم غير صالح" }
        val dir = File(context.cacheDir, "archive/" + Integer.toHexString(key.hashCode()))
        dir.mkdirs()
        return File(dir, name)
    }

    // نتجاهل المسارات اللي بيها .. حتى ما يطلع شي خارج الأرشيف
    private fun clean(name: String): String? {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        return if (parts.isEmpty() || ".." in parts) null else parts.joinToString("/")
    }

    private fun sevenZ(file: File) = SevenZFile.builder().setFile(file).get()

    private fun entries(file: File): List<Raw> = if (file.extension.equals("7z", true)) {
        sevenZ(file).use { seven ->
            seven.entries.mapNotNull {
                val path = clean(it.name) ?: return@mapNotNull null
                val time = if (it.hasLastModifiedDate) it.lastModifiedDate.time else file.lastModified()
                Raw(path, it.name, it.isDirectory, it.size, time)
            }
        }
    } else {
        ZipFile(file).use { zip ->
            zip.entries().asSequence().mapNotNull {
                val path = clean(it.name) ?: return@mapNotNull null
                Raw(path, it.name, it.isDirectory, it.size, it.time)
            }.toList()
        }
    }

    /** محتويات مجلد داخل الأرشيف */
    fun list(context: Context, path: String): List<Item> {
        val (archive, inner) = resolve(context, path)
        val prefix = if (inner.isEmpty()) "" else "$inner/"
        val items = LinkedHashMap<String, Item>()
        for (entry in entries(archive)) {
            if (!entry.path.startsWith(prefix)) continue
            val rest = entry.path.removePrefix(prefix)
            val name = rest.substringBefore('/')
            // أغلب ملفات APK ما بيها مدخلات للمجلدات، فنستنتجها من المسارات
            val isDir = entry.isDir || '/' in rest
            if (isDir) items[name] = Item(name, true, 0, entry.time)
            else items.getOrPut(name) { Item(name, false, entry.size, entry.time) }
        }
        return items.values.toList()
    }

    /** يطلع ملف من داخل الأرشيف للكاش ويرجع النسخة */
    fun extract(context: Context, path: String): File {
        val (archive, inner) = resolve(context, path)
        return extractEntry(context, archive, inner)
    }

    @Synchronized
    private fun extractEntry(context: Context, archive: File, inner: String): File {
        val key = "${archive.path}:${archive.lastModified()}:${archive.length()}:$inner"
        val target = slot(context, key, inner.substringAfterLast('/'))
        if (target.exists()) return target
        val temp = File(target.parentFile, ".part")
        fun write(input: InputStream) = input.use { source -> temp.outputStream().use { source.copyTo(it) } }
        if (archive.extension.equals("7z", true)) {
            sevenZ(archive).use { seven ->
                val entry = seven.entries.first { !it.isDirectory && clean(it.name) == inner }
                write(seven.getInputStream(entry))
            }
        } else {
            ZipFile(archive).use { zip ->
                val entry = zip.entries().asSequence().first { !it.isDirectory && clean(it.name) == inner }
                write(zip.getInputStream(entry))
            }
        }
        check(temp.renameTo(target)) { "تعذّر الاستخراج" }
        return target
    }
}
