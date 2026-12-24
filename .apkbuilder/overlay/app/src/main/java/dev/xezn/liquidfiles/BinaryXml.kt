package dev.xezn.liquidfiles

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ملفات XML داخل APK مخزونة بصيغة ثنائية، وهذا يحولها لنص مقروء (للعرض فقط) */
object BinaryXml {
    fun matches(bytes: ByteArray) =
        bytes.size > 8 && bytes[0] == 3.toByte() && bytes[1] == 0.toByte() && bytes[2] == 8.toByte() && bytes[3] == 0.toByte()

    fun decode(bytes: ByteArray): String {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
        fun int(at: Int) = b.getInt(at)

        var strings = emptyList<String>()
        var ids = IntArray(0)
        val prefixes = HashMap<String, String>()
        val pending = mutableListOf<Pair<String, String>>()
        val out = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        var depth = 0
        var open = false

        fun string(i: Int) = strings.getOrNull(i).orEmpty()
        fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun closeOpen() {
            if (open) out.append(">\n")
            open = false
        }
        fun indent() = repeat(depth) { out.append("    ") }

        fun pool(start: Int): List<String> {
            val count = int(start + 8)
            val utf8 = int(start + 16) and 0x100 != 0
            val data = start + int(start + 20)
            return List(count) { i ->
                var at = data + int(start + u16(start + 2) + i * 4)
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

        fun dimension(data: Int, units: Array<String>): String {
            val radix = floatArrayOf(1f / 256, 1f / 32768, 1f / 8388608, 1f / 2147483648f)
            var value = (data and 0xFFFFFF00.toInt()).toFloat() * radix[data shr 4 and 3]
            if (units[0] == "%") value *= 100
            return "$value${units.getOrElse(data and 0xF) { "" }}"
        }

        fun value(type: Int, data: Int) = when (type) {
            0x01 -> "@0x%08x".format(data)
            0x02 -> "?0x%08x".format(data)
            0x03 -> string(data)
            0x04 -> Float.fromBits(data).toString()
            0x05 -> dimension(data, arrayOf("px", "dp", "sp", "pt", "in", "mm"))
            0x06 -> dimension(data, arrayOf("%", "%p"))
            0x12 -> (data != 0).toString()
            0x10 -> data.toString()
            0x11 -> "0x%x".format(data)
            else -> "#%08x".format(data)
        }

        var at = u16(2)
        while (at + 8 <= bytes.size) {
            val type = u16(at)
            val header = u16(at + 2)
            val size = int(at + 4)
            if (size < 8 || at + size > bytes.size) break
            when (type) {
                0x0001 -> strings = pool(at)
                0x0180 -> ids = IntArray((size - header) / 4) { int(at + header + it * 4) }
                0x0100 -> {
                    val prefix = string(int(at + header))
                    val uri = string(int(at + header + 4))
                    prefixes[uri] = prefix
                    pending += prefix to uri
                }
                0x0102 -> {
                    closeOpen()
                    val body = at + header
                    indent()
                    out.append('<').append(string(int(body + 4)))
                    pending.forEach { (p, u) -> out.append(" xmlns:$p=\"${escape(u)}\"") }
                    pending.clear()
                    var attr = body + u16(body + 8)
                    repeat(u16(body + 12)) {
                        val index = int(attr + 4)
                        val name = string(index).ifEmpty { "attr_0x%08x".format(ids.getOrElse(index) { 0 }) }
                        val prefix = prefixes[string(int(attr))]?.let { "$it:" }.orEmpty()
                        val text = value(bytes[attr + 15].toInt() and 0xFF, int(attr + 16))
                        out.append('\n')
                        repeat(depth + 1) { out.append("    ") }
                        out.append("$prefix$name=\"${escape(text)}\"")
                        attr += u16(body + 10)
                    }
                    open = true
                    depth++
                }
                0x0103 -> {
                    depth--
                    if (open) {
                        out.append(" />\n")
                        open = false
                    } else {
                        indent()
                        out.append("</").append(string(int(at + header + 4))).append(">\n")
                    }
                }
                0x0104 -> {
                    closeOpen()
                    indent()
                    out.append(escape(string(int(at + header)))).append('\n')
                }
            }
            at += size
        }
        return out.toString()
    }
}
