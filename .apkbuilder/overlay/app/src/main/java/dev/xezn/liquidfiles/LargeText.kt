package dev.xezn.liquidfiles

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** الملفات مهما كان حجمها تنفتح صفحة صفحة، والحفظ يبدل الصفحة بمكانها */
object LargeText {
    // صغيرة حتى المحرر يبقى خفيف مهما كان الملف
    const val PAGE = 24 * 1024

    /** بدايات الصفحات، وآخر عنصر هو طول الملف. القص عند نهاية سطر إذا أمكن */
    fun pages(file: File, size: Int = PAGE): MutableList<Long> {
        val starts = mutableListOf(0L)
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            val window = ByteArray(minOf(size, 8192))
            var start = 0L
            while (length - start > size) {
                var cut = start + size
                raf.seek(cut - window.size)
                raf.readFully(window)
                val newline = window.lastIndexOf('\n'.code.toByte())
                if (newline >= 0) {
                    cut = cut - window.size + newline + 1
                } else {
                    // ما نقص حرف UTF-8 من النص
                    raf.seek(cut)
                    var back = 0
                    while (back < 3 && raf.read().let { it and 0xC0 == 0x80 }) {
                        back++
                        raf.seek(cut - back)
                    }
                    cut -= back
                }
                starts += cut
                start = cut
            }
            starts += length
        }
        return starts
    }

    fun read(file: File, from: Long, to: Long): ByteArray {
        val bytes = ByteArray((to - from).toInt())
        RandomAccessFile(file, "r").use {
            it.seek(from)
            it.readFully(bytes)
        }
        return bytes
    }

    /** null إذا الترميز مو UTF-8 */
    fun strict(bytes: ByteArray): String? =
        runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()

    private fun InputStream.pass(out: OutputStream?, count: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = count
        while (left > 0) {
            val n = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            check(n >= 0) { "الملف تغير أثناء الحفظ" }
            out?.write(buffer, 0, n)
            left -= n
        }
    }

    /** نكتب لملف مؤقت ثم نبدل، حتى ما يتلف الأصلي إذا انقطع الحفظ */
    fun rewrite(file: File, block: (OutputStream) -> Unit) {
        val temp = File.createTempFile(".save", ".tmp", file.absoluteFile.parentFile)
        try {
            temp.outputStream().buffered().use(block)
            check(temp.renameTo(file)) { "تعذّر الحفظ" }
        } finally {
            temp.delete()
        }
    }

    fun splice(file: File, from: Long, to: Long, data: ByteArray) {
        val length = file.length()
        rewrite(file) { out ->
            file.inputStream().use { input ->
                input.pass(out, from)
                out.write(data)
                input.pass(null, to - from)
                input.pass(out, length - to)
            }
        }
    }

    /** أول صفحة من ‎first بيها النص، ويلف من البداية. ‎-1 إذا ماكو */
    fun search(file: File, pages: List<Long>, first: Int, query: String, forward: Boolean): Int {
        val count = pages.size - 1
        for (step in 0 until count) {
            val i = Math.floorMod(if (forward) first + step else first - step, count)
            if (String(read(file, pages[i], pages[i + 1])).contains(query, true)) return i
        }
        return -1
    }

    /** استبدال بكل الملف. الصفحات اللي مو UTF-8 تبقى مثل ما هي */
    fun replaceAll(file: File, pages: List<Long>, query: String, with: String) {
        rewrite(file) { out ->
            for (i in 0 until pages.size - 1) {
                val bytes = read(file, pages[i], pages[i + 1])
                val text = strict(bytes)
                out.write(text?.replace(query, with, true)?.toByteArray() ?: bytes)
            }
        }
    }
}
