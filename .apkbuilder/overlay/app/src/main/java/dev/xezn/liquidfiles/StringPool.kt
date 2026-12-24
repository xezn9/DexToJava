package dev.xezn.liquidfiles

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun le(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

internal class Out : ByteArrayOutputStream() {
    fun u8(v: Int) = write(v and 0xFF)
    fun u16(v: Int) { u8(v); u8(v shr 8) }
    fun int(v: Int) { u16(v); u16(v shr 16) }
    fun align() { while (size() % 4 != 0) u8(0) }
}

/** جدول النصوص المشترك بين XML الثنائية و resources.arsc */
internal object StringPool {
    private const val UTF8 = 0x100
    private const val SORTED = 0x1

    fun read(bytes: ByteArray, start: Int): List<String> {
        val b = le(bytes)
        fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
        val count = b.getInt(start + 8)
        val utf8 = b.getInt(start + 16) and UTF8 != 0
        val data = start + b.getInt(start + 20)
        return List(count) { i ->
            var at = data + b.getInt(start + u16(start + 2) + i * 4)
            if (utf8) {
                // طولين: بالأحرف ثم بالبايتات
                at += if (bytes[at].toInt() and 0x80 != 0) 2 else 1
                var length = bytes[at++].toInt() and 0xFF
                if (length and 0x80 != 0) length = (length and 0x7F shl 8) or (bytes[at++].toInt() and 0xFF)
                String(bytes, at, length, Charsets.UTF_8)
            } else {
                var length = u16(at)
                at += 2
                if (length and 0x8000 != 0) {
                    length = (length and 0x7FFF shl 16) or u16(at)
                    at += 2
                }
                String(bytes, at, length * 2, Charsets.UTF_16LE)
            }
        }
    }

    private fun encode(out: Out, text: String, utf8: Boolean) {
        if (utf8) {
            val data = text.toByteArray(Charsets.UTF_8)
            fun length(n: Int) {
                require(n <= 0x7FFF) { "النص أطول من اللازم" }
                if (n > 0x7F) out.u8((n shr 8) or 0x80)
                out.u8(n)
            }
            length(text.length)
            length(data.size)
            out.write(data)
            out.u8(0)
        } else {
            if (text.length > 0x7FFF) out.u16((text.length shr 16) or 0x8000)
            out.u16(text.length)
            out.write(text.toByteArray(Charsets.UTF_16LE))
            out.u16(0)
        }
    }

    /** جدول جديد UTF-16 */
    fun build(strings: List<String>): ByteArray {
        val data = Out()
        val offsets = strings.map { s -> data.size().also { encode(data, s, false) } }
        data.align()
        val out = Out()
        val start = 28 + 4 * strings.size
        out.u16(0x0001); out.u16(28); out.int(start + data.size())
        out.int(strings.size); out.int(0); out.int(0); out.int(start); out.int(0)
        offsets.forEach(out::int)
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    /** يضيف نصوص بنهاية جدول موجود بدون ما يغير أرقام القديمة أو تنسيقها */
    fun append(chunk: ByteArray, extra: List<String>): ByteArray {
        val b = le(chunk)
        val header = b.getShort(2).toInt()
        val count = b.getInt(8)
        val styles = b.getInt(12)
        val flags = b.getInt(16)
        val stringsStart = b.getInt(20)
        val stylesStart = b.getInt(24)
        val end = if (styles > 0) stylesStart else chunk.size
        val data = Out()
        data.write(chunk, stringsStart, end - stringsStart)
        val added = extra.map { s -> data.size().also { encode(data, s, flags and UTF8 != 0) } }
        data.align()
        val newStrings = header + 4 * (count + extra.size + styles)
        val newStyles = if (styles > 0) newStrings + data.size() else 0
        val total = newStrings + data.size() + if (styles > 0) chunk.size - stylesStart else 0
        val out = Out()
        out.write(chunk, 0, 4)
        out.int(total); out.int(count + extra.size); out.int(styles)
        out.int(flags and SORTED.inv()); out.int(newStrings); out.int(newStyles)
        out.write(chunk, 28, header - 28)
        out.write(chunk, header, 4 * count)
        added.forEach(out::int)
        out.write(chunk, header + 4 * count, 4 * styles)
        out.write(data.toByteArray())
        if (styles > 0) out.write(chunk, stylesStart, chunk.size - stylesStart)
        return out.toByteArray()
    }
}
