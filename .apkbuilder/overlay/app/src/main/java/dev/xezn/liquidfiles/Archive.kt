package dev.xezn.liquidfiles

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import com.github.junrar.Archive as Rar
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile

/** الأرشيف بيه كلمة سر وما عدنا، أو اللي عدنا غلط */
class NeedPassword(val archive: String, val wrong: Boolean) : Exception("الأرشيف يحتاج كلمة سر")

/**
 * الأرشيف يتصفح كأنه مجلد: ‎"/…/app.apk!/res/layout"
 * الجزء المنتهي بـ ‎! هو ملف مضغوط، وبعده المسار اللي بداخله (ويشتغل حتى لأرشيف داخل أرشيف).
 * ملفات dex و arsc هم تنعامل كأرشيف.
 * تعديلات APK تنكتب بنسخة مؤقتة، والأصلي ما يتغير إلا بعد تأكيد الحفظ (commit).
 */
object Archive {
    private val types = setOf("zip", "apk", "7z", "jar", "aar", "apks", "xapk", "apkm", "dex", "arsc",
        "tar", "tgz", "tbz2", "txz", "gz", "bz2", "xz", "rar")

    /** كلمات السر بالذاكرة بس، حسب مسار الأرشيف */
    val passwords = ConcurrentHashMap<String, CharArray>()

    /** يزيد كل ما يتغير أرشيف حتى تتحدث القوائم */
    val revision = mutableIntStateOf(0)

    class Item(val name: String, val isDir: Boolean, val size: Long, val time: Long, val count: Int = 0)

    private class Raw(val path: String, val isDir: Boolean, val size: Long, val time: Long)

    /** أرشيف حقيقي على القرص + مفتاحه (مساره الظاهري) + المسار المطلوب بداخله */
    private class Layer(val file: File, val key: String, val inner: String)

    fun isArchive(name: String) = name.substringAfterLast('.', "").lowercase() in types

    private fun isMark(segment: String) = segment.endsWith("!") && isArchive(segment.dropLast(1))

    fun isInside(path: String) = path.split('/').any(::isMark)

    /** الحذف وإعادة التسمية بس بالأرشيفات العادية */
    fun canRemove(path: String): Boolean {
        val archive = path.split('/').lastOrNull(::isMark)?.dropLast(1) ?: return false
        return kind(File(archive)) in setOf("zip", "7z")
    }

    private fun kind(file: File): String {
        val name = file.name.lowercase()
        val ext = name.substringAfterLast('.')
        return when {
            ext in setOf("7z", "dex", "arsc", "rar", "tar", "tgz", "tbz2", "txz") -> if (ext.startsWith("t") ) "tar" else ext
            ext in setOf("gz", "bz2", "xz") -> if (name.endsWith(".tar.$ext")) "tar" else "single"
            else -> "zip"
        }
    }

    private fun unpacked(file: File): InputStream {
        val raw = file.inputStream().buffered()
        return when (file.extension.lowercase()) {
            "gz", "tgz" -> GzipCompressorInputStream(raw, true)
            "bz2", "tbz2" -> BZip2CompressorInputStream(raw, true)
            "xz", "txz" -> XZCompressorInputStream(raw, true)
            else -> raw
        }
    }

    /** يمر على محتويات tar مرة وحدة */
    private fun eachTar(file: File, block: (TarArchiveEntry, InputStream) -> Unit) {
        TarArchiveInputStream(unpacked(file), "UTF-8").use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                if (entry.isFile || entry.isDirectory) block(entry, tar)
            }
        }
    }

    /** كل طبقات المسار من الأرشيف الخارجي للداخلي */
    private fun resolve(context: Context, path: String): List<Layer> {
        val layers = mutableListOf<Layer>()
        var archive: File? = null
        var key = ""
        val inner = mutableListOf<String>()
        val seen = StringBuilder()
        for ((i, segment) in path.split('/').withIndex()) {
            val mark = isMark(segment)
            val name = if (mark) segment.dropLast(1) else segment
            if (i > 0) seen.append('/')
            seen.append(name)
            val current = archive
            if (current != null) inner += name
            if (mark) {
                archive = if (current == null) {
                    val outer = File(seen.toString())
                    // إذا أكو تعديلات معلقة نقرا ونكتب بالنسخة المعدلة
                    pending(context, outer) ?: readable(context, outer)
                } else {
                    val entry = inner.joinToString("/")
                    layers += Layer(current, key, entry)
                    inner.clear()
                    extractEntry(context, current, key, entry)
                }
                key = seen.toString()
            }
        }
        layers += Layer(checkNotNull(archive), key, inner.joinToString("/"))
        return layers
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

    // ───────────── تعديلات APK المعلقة ─────────────

    // noBackupFilesDir: ما يمسحها النظام مثل الكاش، وتبقى حتى لو انغلق التطبيق
    private fun pendingDir(context: Context, apk: File) =
        File(context.noBackupFilesDir, "pending/" + Integer.toHexString(apk.path.hashCode()))

    private fun stamp(apk: File) = "${apk.path}\n${apk.length()}:${apk.lastModified()}"

    private fun pending(context: Context, apk: File): File? {
        val dir = pendingDir(context, apk)
        val copy = File(dir, apk.name)
        if (!copy.isFile) return null
        // الأصلي تبدل من برا التطبيق: التعديلات القديمة ما تصير تنكتب فوقه
        if (runCatching { File(dir, ".stamp").readText() }.getOrNull() != stamp(apk)) {
            dir.deleteRecursively()
            return null
        }
        return copy
    }

    private fun stage(context: Context, apk: File) {
        val dir = pendingDir(context, apk)
        dir.deleteRecursively()
        check(dir.mkdirs()) { "تعذّرت الكتابة" }
        File(dir, ".stamp").writeText(stamp(apk))
        val part = File(dir, ".part")
        apk.copyTo(part)
        check(part.renameTo(File(dir, apk.name))) { "تعذّرت الكتابة" }
    }

    /** الـ APK الخارجي للمسار، إذا نكدر نكتب عليه */
    private fun outerApk(path: String): File? {
        val parts = path.split('/')
        val i = parts.indexOfFirst(::isMark)
        if (i < 0) return null
        val apk = File(parts.take(i + 1).joinToString("/").dropLast(1))
        return apk.takeIf { it.extension.equals("apk", true) && it.canWrite() }
    }

    /** قبل أي تعديل ناخذ النسخة، وإذا فشل أول تعديل نمسحها حتى ما يطلع سؤال حفظ على الفاضي */
    private fun <T> staged(context: Context, path: String, block: () -> T): T {
        val apk = outerApk(path)
        val fresh = apk != null && pending(context, apk) == null
        return try {
            if (fresh) stage(context, apk!!)
            block()
        } catch (e: Throwable) {
            if (fresh) pendingDir(context, apk!!).deleteRecursively()
            throw e
        }
    }

    /** إذا المسار هو جذر APK وبيه تعديلات معلقة يرجع ملف الـ APK */
    fun pendingRoot(context: Context, path: String): File? {
        val apk = outerApk(path) ?: return null
        return apk.takeIf { path == "${it.path}!" && pending(context, it) != null }
    }

    /** يكتب النسخة المعدلة فوق الأصلية، ويوقعها إذا طلبت */
    @Synchronized
    fun commit(context: Context, apk: File, sign: Boolean) {
        val work = checkNotNull(pending(context, apk)) { "ما أكو تعديلات" }
        val out = File(apk.parentFile, ".${apk.name}.tmp")
        try {
            // إذا فشل التوقيع أو الكتابة يبقى الأصلي والتعديلات مثل ما هم
            if (sign) ApkSign.sign(work, out) else work.copyTo(out, overwrite = true)
            check(out.renameTo(apk)) { "تعذّر الحفظ" }
        } finally {
            out.delete()
        }
        discard(context, apk)
    }

    @Synchronized
    fun discard(context: Context, apk: File) {
        pendingDir(context, apk).deleteRecursively()
        // النسخ المستخرجة ممكن بيها التعديلات الملغية
        File(context.cacheDir, "archive").deleteRecursively()
        revision.intValue++
    }

    // نتجاهل المسارات اللي بيها .. حتى ما يطلع شي خارج الأرشيف
    private fun clean(name: String): String? {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        return if (parts.isEmpty() || ".." in parts) null else parts.joinToString("/")
    }

    private fun sevenZ(file: File, key: String): SevenZFile {
        val builder = SevenZFile.builder().setFile(file)
        passwords[key]?.let { builder.setPassword(it) }
        return builder.get()
    }

    /** يحول أخطاء التشفير إلى طلب كلمة سر */
    private fun <T> guard(key: String, encrypted: Boolean, block: () -> T): T = try {
        block()
    } catch (e: PasswordRequiredException) {
        throw NeedPassword(key, false)
    } catch (e: IOException) {
        if (!encrypted) throw e
        val had = passwords.remove(key) != null
        throw NeedPassword(key, had)
    }

    private fun entries(file: File, key: String): List<Raw> = when (kind(file)) {
        "dex" -> Dex.classes(file).map { Raw(it, false, 0, file.lastModified()) }
        "arsc" -> Arsc.types(file.readBytes()).map { Raw("$it.txt", false, 0, file.lastModified()) }
        "tar" -> buildList {
            eachTar(file) { entry, _ ->
                clean(entry.name)?.let { add(Raw(it, entry.isDirectory, entry.size, entry.lastModifiedDate.time)) }
            }
        }
        "single" -> listOf(Raw(file.nameWithoutExtension, false, 0, file.lastModified()))
        "rar" -> Rar(file).use { rar ->
            rar.fileHeaders.mapNotNull {
                val path = clean(it.fileName) ?: return@mapNotNull null
                Raw(path, it.isDirectory, it.fullUnpackSize, it.mTime?.time ?: file.lastModified())
            }
        }
        "7z" -> guard(key, passwords.containsKey(key)) {
            sevenZ(file, key).use { seven ->
                seven.entries.mapNotNull {
                    val path = clean(it.name) ?: return@mapNotNull null
                    val time = if (it.hasLastModifiedDate) it.lastModifiedDate.time else file.lastModified()
                    Raw(path, it.isDirectory, it.size, time)
                }
            }
        }
        else -> try {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().mapNotNull {
                    val path = clean(it.name) ?: return@mapNotNull null
                    Raw(path, it.isDirectory, it.size, it.time)
                }.toList()
            }
        } catch (e: java.util.zip.ZipException) {
            // ZipFile مال النظام يرفض المدخلات المشفرة
            net.lingala.zip4j.ZipFile(file).use { zip ->
                zip.fileHeaders.mapNotNull {
                    val path = clean(it.fileName) ?: return@mapNotNull null
                    Raw(path, it.isDirectory, it.uncompressedSize, it.lastModifiedTimeEpoch)
                }
            }
        }
    }

    /** محتويات مجلد داخل الأرشيف */
    fun list(context: Context, path: String): List<Item> {
        val layer = resolve(context, path).last()
        val prefix = if (layer.inner.isEmpty()) "" else "${layer.inner}/"
        val items = LinkedHashMap<String, Item>()
        // أسماء العناصر المباشرة داخل كل مجلد
        val children = HashMap<String, HashSet<String>>()
        for (entry in entries(layer.file, layer.key)) {
            if (!entry.path.startsWith(prefix)) continue
            val rest = entry.path.removePrefix(prefix)
            val name = rest.substringBefore('/')
            // أغلب ملفات APK ما بيها مدخلات للمجلدات، فنستنتجها من المسارات
            val isDir = entry.isDir || '/' in rest
            if (isDir) {
                val inside = children.getOrPut(name) { HashSet() }
                val child = rest.substringAfter('/', "").substringBefore('/')
                if (child.isNotEmpty()) inside.add(child)
                items[name] = Item(name, true, 0, entry.time)
            } else items.getOrPut(name) { Item(name, false, entry.size, entry.time) }
        }
        return items.values.map {
            if (it.isDir) Item(it.name, true, 0, it.time, children[it.name]?.size ?: 0) else it
        }
    }

    /** يطلع ملف من داخل الأرشيف للكاش ويرجع النسخة */
    fun extract(context: Context, path: String): File {
        val layer = resolve(context, path).last()
        val target = extractEntry(context, layer.file, layer.key, layer.inner)
        // حتى المحرر يعرف وين يرجع التعديل
        File(target.parentFile, ".origin").writeText(path)
        return target
    }

    /** المسار الظاهري لنسخة طلعناها، أو null إذا هو ملف عادي */
    fun originOf(context: Context, file: File): String? {
        if (!file.path.startsWith(File(context.cacheDir, "archive").path + "/")) return null
        return File(file.parentFile, ".origin").takeIf { it.exists() }?.readText()
    }

    @Synchronized
    private fun extractEntry(context: Context, archive: File, key: String, inner: String): File {
        val id = "$key:${archive.path}:${archive.lastModified()}:${archive.length()}:$inner"
        val target = slot(context, id, inner.substringAfterLast('/'))
        if (target.exists()) return target
        val temp = File(target.parentFile, ".part")
        fun write(input: InputStream) = input.use { source -> temp.outputStream().use { source.copyTo(it) } }
        when (kind(archive)) {
            "dex" -> Dex.disassemble(archive, inner, temp)
            "arsc" -> temp.writeText(Arsc.export(archive.readBytes(), inner.removeSuffix(".txt")))
            "tar" -> {
                var found = false
                eachTar(archive) { entry, input ->
                    if (!found && entry.isFile && clean(entry.name) == inner) {
                        temp.outputStream().use { input.copyTo(it) }
                        found = true
                    }
                }
                check(found) { "الملف غير موجود" }
            }
            "single" -> write(unpacked(archive))
            "rar" -> Rar(archive).use { rar ->
                val header = rar.fileHeaders.first { !it.isDirectory && clean(it.fileName) == inner }
                temp.outputStream().use { rar.extractFile(header, it) }
            }
            "7z" -> guard(key, passwords.containsKey(key)) {
                sevenZ(archive, key).use { seven ->
                    val entry = seven.entries.first { !it.isDirectory && clean(it.name) == inner }
                    write(seven.getInputStream(entry))
                }
            }
            else -> {
                val plain = runCatching {
                    ZipFile(archive).use { zip ->
                        write(zip.getInputStream(zip.entries().asSequence().first { !it.isDirectory && clean(it.name) == inner }))
                    }
                }
                // إذا النظام رفضه (مشفر) نقراه بـ zip4j
                if (plain.isFailure) {
                    net.lingala.zip4j.ZipFile(archive, passwords[key]).use { zip ->
                        val header = zip.fileHeaders.first { !it.isDirectory && clean(it.fileName) == inner }
                        if (header.isEncrypted && passwords[key] == null) throw NeedPassword(key, false)
                        guard(key, header.isEncrypted) { write(zip.getInputStream(header)) }
                    }
                }
            }
        }
        check(temp.renameTo(target)) { "تعذّر الاستخراج" }
        return target
    }

    /** يرجع محتوى ‎content لمكانه داخل الأرشيف، ومنه لكل الأرشيفات اللي فوقه */
    @Synchronized
    fun save(context: Context, path: String, content: File): Unit = staged(context, path) {
        var source = content
        for (layer in resolve(context, path).asReversed()) {
            update(layer) { work -> replaceEntry(work, layer.key, layer.inner, source) }
            source = layer.file
        }
        revision.intValue++
    }

    @Synchronized
    fun delete(context: Context, path: String) = staged(context, path) { change(context, path, null) }

    @Synchronized
    fun rename(context: Context, path: String, newName: String) = staged(context, path) { change(context, path, newName) }

    private fun change(context: Context, path: String, newName: String?) {
        val layers = resolve(context, path)
        val last = layers.last()
        val newPath = newName?.let { last.inner.substringBeforeLast('/', "").let { p -> if (p.isEmpty()) it else "$p/$it" } }
        if (newPath != null) {
            require(entries(last.file, last.key).none { it.path == newPath || it.path.startsWith("$newPath/") }) { "الاسم موجود" }
        }
        update(last) { work ->
            if (kind(work) == "7z") rewrite7z(work, last.key, last.inner, newPath, null)
            else changeZip(work, last.key, last.inner, newPath)
        }
        var source = last.file
        for (layer in layers.dropLast(1).asReversed()) {
            update(layer) { work -> replaceEntry(work, layer.key, layer.inner, source) }
            source = layer.file
        }
        revision.intValue++
    }

    /** يطلع ملف أو مجلد كامل من الأرشيف إلى out */
    @Synchronized
    fun export(context: Context, path: String, isDir: Boolean, out: File) {
        val layer = resolve(context, path).last()
        val inner = layer.inner
        if (isDir) check(out.mkdirs() || out.isDirectory) { "تعذّرت الكتابة" }
        fun wanted(name: String?) = under(name, inner)
        fun target(name: String) = File(out.path + name.removePrefix(inner)).also { it.parentFile!!.mkdirs() }
        when (kind(layer.file)) {
            "zip" -> net.lingala.zip4j.ZipFile(layer.file, passwords[layer.key]).use { zip ->
                for (header in zip.fileHeaders) {
                    val name = clean(header.fileName) ?: continue
                    if (!wanted(name)) continue
                    if (header.isDirectory) { target(name).mkdirs(); continue }
                    if (header.isEncrypted && passwords[layer.key] == null) throw NeedPassword(layer.key, false)
                    guard(layer.key, header.isEncrypted) {
                        zip.getInputStream(header).use { input -> target(name).outputStream().use { input.copyTo(it) } }
                    }
                }
            }
            "7z" -> guard(layer.key, passwords.containsKey(layer.key)) {
                sevenZ(layer.file, layer.key).use { seven ->
                    for (entry in seven.entries) {
                        val name = clean(entry.name) ?: continue
                        if (!wanted(name)) continue
                        if (entry.isDirectory) target(name).mkdirs()
                        else target(name).outputStream().use { o ->
                            if (entry.hasStream()) seven.getInputStream(entry).use { it.copyTo(o) }
                        }
                    }
                }
            }
            "tar" -> eachTar(layer.file) { entry, input ->
                val name = clean(entry.name)
                if (name != null && wanted(name)) {
                    if (entry.isDirectory) target(name).mkdirs()
                    else target(name).outputStream().use { input.copyTo(it) }
                }
            }
            else -> for (entry in entries(layer.file, layer.key)) {
                if (!entry.isDir && wanted(entry.path)) {
                    extractEntry(context, layer.file, layer.key, entry.path).copyTo(target(entry.path), overwrite = true)
                }
            }
        }
    }

    /** يضيف ملف أو مجلد داخل مجلد بالأرشيف باسم name */
    @Synchronized
    fun add(context: Context, folder: String, content: File, name: String): Unit = staged(context, folder) {
        val layers = resolve(context, folder)
        val last = layers.last()
        val base = if (last.inner.isEmpty()) name else "${last.inner}/$name"
        val items = content.walkTopDown().onFail { _, e -> throw e }.map {
            val rel = it.relativeTo(content).invariantSeparatorsPath
            (if (rel.isEmpty()) base else "$base/$rel") to it
        }.toList()
        update(last) { work ->
            if (kind(work) == "7z") rewrite7z(work, last.key, "", "", null, items)
            else net.lingala.zip4j.ZipFile(work, passwords[last.key]).use { zip ->
                val locked = zip.fileHeaders.firstOrNull { it.isEncrypted }
                if (locked != null && passwords[last.key] == null) throw NeedPassword(last.key, false)
                for ((entry, file) in items) {
                    val params = locked?.let { parameters(it) } ?: ZipParameters()
                    // أندرويد يريد هذني بدون ضغط
                    params.compressionMethod =
                        if (entry == "resources.arsc" || entry.endsWith(".so")) CompressionMethod.STORE else CompressionMethod.DEFLATE
                    if (file.isDirectory) {
                        params.fileNameInZip = "$entry/"
                        zip.addStream(java.io.ByteArrayInputStream(ByteArray(0)), params)
                    } else {
                        params.fileNameInZip = entry
                        zip.addFile(file, params)
                    }
                }
            }
        }
        var source = last.file
        for (layer in layers.dropLast(1).asReversed()) {
            update(layer) { work -> replaceEntry(work, layer.key, layer.inner, source) }
            source = layer.file
        }
        revision.intValue++
    }

    /** نشتغل على نسخة ثم نبدل الأصلي، حتى ما يتلف إذا فشل شي */
    private fun update(layer: Layer, block: (File) -> Unit) {
        val dir = File(layer.file.absoluteFile.parentFile, ".edit-${System.nanoTime()}")
        check(dir.mkdir()) { "تعذّرت الكتابة" }
        try {
            val work = File(dir, layer.file.name)
            layer.file.copyTo(work)
            block(work)
            check(work.renameTo(layer.file)) { "تعذّر الحفظ" }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun replaceEntry(work: File, key: String, inner: String, content: File) {
        when (kind(work)) {
            "tar", "single", "rar" -> throw IOException("هذا الأرشيف للقراءة فقط")
            "dex" -> Dex.replace(work, inner, content)
            "arsc" -> work.writeBytes(Arsc.import(work.readBytes(), inner.removeSuffix(".txt"), content.readText()))
            "7z" -> rewrite7z(work, key, inner, inner, content)
            else -> net.lingala.zip4j.ZipFile(work, passwords[key]).use { zip ->
                val header = zip.fileHeaders.first { !it.isDirectory && clean(it.fileName) == inner }
                val params = parameters(header)
                if (header.isEncrypted && passwords[key] == null) throw NeedPassword(key, false)
                // نتأكد من كلمة السر قبل ما نكتب، حتى ما يصير الأرشيف بكلمتين
                if (header.isEncrypted) guard(key, true) {
                    zip.getInputStream(header).use { input ->
                        val skip = ByteArray(64 * 1024)
                        while (input.read(skip) >= 0) Unit
                    }
                }
                zip.removeFile(header)
                zip.addFile(content, params.apply { fileNameInZip = header.fileName })
            }
        }
    }

    /** نفس طريقة الضغط والتشفير الأصلية (resources.arsc مثلاً لازم يبقى بدون ضغط) */
    private fun parameters(header: FileHeader) = ZipParameters().apply {
        val aes = header.aesExtraDataRecord
        compressionMethod = aes?.compressionMethod ?: header.compressionMethod
        if (compressionMethod != CompressionMethod.STORE) compressionMethod = CompressionMethod.DEFLATE
        if (header.isEncrypted) {
            isEncryptFiles = true
            encryptionMethod = if (aes != null) EncryptionMethod.AES else EncryptionMethod.ZIP_STANDARD
            if (aes != null) aesKeyStrength = aes.aesKeyStrength
        }
    }

    private fun under(name: String?, inner: String) = name != null && (name == inner || name.startsWith("$inner/"))

    private fun changeZip(work: File, key: String, inner: String, newPath: String?) {
        net.lingala.zip4j.ZipFile(work, passwords[key]).use { zip ->
            val targets = zip.fileHeaders.filter { under(clean(it.fileName), inner) }.map { it.fileName }
            check(targets.isNotEmpty()) { "الملف غير موجود" }
            if (newPath == null) zip.removeFiles(targets)
            else zip.renameFiles(targets.associateWith { name ->
                newPath + clean(name)!!.removePrefix(inner) + if (name.endsWith("/")) "/" else ""
            })
        }
    }

    /** 7z ما ينعدل بمكانه فنكتبه من جديد */
    private fun rewrite7z(work: File, key: String, inner: String, newPath: String?, content: File?, extra: List<Pair<String, File>> = emptyList()) {
        val result = File(work.parentFile, "new.7z")
        val password = passwords[key]
        guard(key, password != null) {
            sevenZ(work, key).use { seven ->
                SevenZOutputFile(result, password).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    for (entry in seven.entries) {
                        val name = clean(entry.name)
                        val matched = under(name, inner)
                        if (matched && newPath == null) continue
                        // المحتوى ينقرا من المدخل القديم، والمدخل الجديد ينكتب بإعدادات ضغط نظيفة
                        val input = when {
                            entry.isDirectory -> null
                            content != null && name == inner -> content.inputStream()
                            entry.hasStream() -> seven.getInputStream(entry)
                            else -> null
                        }
                        val copy = SevenZArchiveEntry()
                        copy.name = if (matched) newPath + name!!.removePrefix(inner) else entry.name
                        copy.isDirectory = entry.isDirectory
                        if (entry.hasLastModifiedDate) copy.lastModifiedDate = entry.lastModifiedDate
                        out.putArchiveEntry(copy)
                        input?.use {
                            while (true) {
                                val n = it.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                            }
                        }
                        out.closeArchiveEntry()
                    }
                    for ((name, file) in extra) {
                        val added = SevenZArchiveEntry()
                        added.name = name
                        added.isDirectory = file.isDirectory
                        added.lastModifiedDate = java.util.Date(file.lastModified())
                        out.putArchiveEntry(added)
                        if (file.isFile) file.inputStream().use {
                            while (true) {
                                val n = it.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                            }
                        }
                        out.closeArchiveEntry()
                    }
                }
            }
        }
        check(result.renameTo(work)) { "تعذّر الحفظ" }
    }
}
