package dev.xezn.liquidfiles

/**
 * محرر resources.arsc: كل نوع (string, color, …) ينعرض كملف نصي، سطر لكل قيمة.
 * نغير بس القيم اللي تغير سطرها، والنصوص الجديدة تنضاف بنهاية الجدول.
 */
object Arsc {
    private class Value(val key: String, val type: String, val label: String, val at: Int, val compact: Boolean)

    private class Table(val bytes: ByteArray, val strings: List<String>, val values: List<Value>) {
        val b = le(bytes)

        // بالصيغتين النوع بالبايت الثالث والقيمة من الرابع
        fun kind(v: Value) = bytes[v.at + 3].toInt() and 0xFF

        fun data(v: Value) = b.getInt(v.at + 4)

        fun text(v: Value): String {
            val kind = kind(v)
            return if (kind == ResValue.STRING) quote(strings.getOrElse(data(v)) { "" }) else ResValue.format(kind, data(v))
        }
    }

    private fun quote(s: String) =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""

    private fun unquote(s: String): String {
        require(s.length >= 2 && s.endsWith('"')) { "النص لازم ينتهي بعلامة \"" }
        return Regex("\\\\(.)").replace(s.substring(1, s.length - 1)) {
            when (val c = it.groupValues[1]) {
                "n" -> "\n"
                "r" -> "\r"
                "t" -> "\t"
                else -> c
            }
        }
    }

    private fun parse(bytes: ByteArray): Table {
        val b = le(bytes)
        fun u8(at: Int) = bytes[at].toInt() and 0xFF
        fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
        fun int(at: Int) = b.getInt(at)
        require(bytes.size > 12 && u16(0) == 0x0002) { "ملف resources.arsc غير صالح" }

        var strings = emptyList<String>()
        val values = ArrayList<Value>()
        var at = u16(2)
        while (at + 8 <= bytes.size) {
            val size = int(at + 4)
            if (size < 8 || at + size > bytes.size) break
            if (u16(at) == 0x0001) strings = StringPool.read(bytes, at)
            if (u16(at) == 0x0200) {
                val id = int(at + 8)
                val typeNames = StringPool.read(bytes, at + int(at + 268))
                val keyNames = StringPool.read(bytes, at + int(at + 276))
                val configs = HashMap<Int, Int>()
                var child = at + u16(at + 2)
                while (child + 8 <= at + size) {
                    val length = int(child + 4)
                    if (length < 8 || child + length > at + size) break
                    if (u16(child) == 0x0201) {
                        val header = u16(child + 2)
                        val typeId = u8(child + 8)
                        val flags = u8(child + 9)
                        val count = int(child + 12)
                        val start = child + int(child + 16)
                        val type = typeNames.getOrElse(typeId - 1) { "type$typeId" }
                        val config = configs.merge(typeId, 1, Int::plus)!! - 1
                        val label = qualifiers(bytes, child + 20)
                        for (i in 0 until count) {
                            var index = i
                            val offset = when {
                                flags and 0x01 != 0 -> { // متفرق
                                    index = u16(child + header + i * 4)
                                    u16(child + header + i * 4 + 2) * 4
                                }
                                flags and 0x02 != 0 -> u16(child + header + i * 2).let { if (it == 0xFFFF) -1 else it * 4 }
                                else -> int(child + header + i * 4)
                            }
                            if (offset == -1) continue
                            val entry = start + offset
                            val entryFlags = u16(entry + 2)
                            val compact = entryFlags and 0x08 != 0
                            val name = keyNames.getOrElse(if (compact) u16(entry) else int(entry + 4)) { "?" }
                            val key = "0x%08x:%d".format((id shl 24) or (typeId shl 16) or index, config)
                            val shown = if (label.isEmpty()) name else "$name [$label]"
                            when {
                                // الصيغة المضغوطة: النوع بالبايت الثالث والقيمة بعده، مثل Res_value
                                compact -> values += Value(key, type, shown, entry, true)
                                entryFlags and 0x01 != 0 -> {
                                    var item = entry + u16(entry)
                                    repeat(int(entry + 12)) { n ->
                                        values += Value("$key#$n", type, "$shown item $n", item + 4, false)
                                        item += 4 + u16(item + 4)
                                    }
                                }
                                else -> values += Value(key, type, shown, entry + u16(entry), false)
                            }
                        }
                    }
                    child += length
                }
            }
            at += size
        }
        return Table(bytes, strings, values)
    }

    /** وصف مختصر للغة والكثافة والوضع الليلي والإصدار */
    private fun qualifiers(bytes: ByteArray, at: Int): String {
        val b = le(bytes)
        val size = b.getInt(at)
        val parts = mutableListOf<String>()
        fun code(o: Int) = if (size >= o + 2 && bytes[at + o] > 0) String(bytes, at + o, 2, Charsets.US_ASCII) else null
        code(8)?.let { parts += it }
        code(10)?.let { parts += "r$it" }
        if (size >= 16) (b.getShort(at + 14).toInt() and 0xFFFF).let { if (it != 0) parts += "${it}dpi" }
        if (size >= 30 && bytes[at + 29].toInt() and 0x30 == 0x20) parts += "night"
        if (size >= 26) b.getShort(at + 24).toInt().let { if (it != 0) parts += "v$it" }
        return parts.joinToString("-")
    }

    fun types(bytes: ByteArray): List<String> = parse(bytes).values.map { it.type }.distinct()

    fun export(bytes: ByteArray, type: String): String {
        val table = parse(bytes)
        return buildString {
            table.values.filter { it.type == type }.forEach {
                append(it.key).append(' ').append(it.label).append(" = ").append(table.text(it)).append('\n')
            }
        }
    }

    private val line = Regex("(0x[0-9a-f]{8}:\\d+(?:#\\d+)?) .*? = (.*)")

    fun import(bytes: ByteArray, type: String, text: String): ByteArray {
        val table = parse(bytes)
        val values = table.values.filter { it.type == type }.associateBy { it.key }
        val out = bytes.copyOf()
        val b = le(out)
        val added = mutableListOf<String>()
        text.lineSequence().forEachIndexed { number, raw ->
            val trimmed = raw.trimEnd('\r')
            if (trimmed.isBlank()) return@forEachIndexed
            val match = requireNotNull(line.matchEntire(trimmed)) { "سطر ${number + 1} غير مفهوم" }
            val (key, new) = match.destructured
            val value = requireNotNull(values[key]) { "سطر ${number + 1}: رقم غير موجود" }
            if (new == table.text(value)) return@forEachIndexed
            val (kind, data) = if (new.startsWith('"')) {
                added += unquote(new)
                ResValue.STRING to table.strings.size + added.size - 1
            } else {
                requireNotNull(ResValue.parse(new)) { "سطر ${number + 1}: قيمة غير صالحة (النصوص بين \"\")" }
            }
            out[value.at + 3] = kind.toByte()
            b.putInt(value.at + 4, data)
        }
        if (added.isEmpty()) return out
        val start = le(out).getShort(2).toInt()
        val size = le(out).getInt(start + 4)
        val pool = StringPool.append(out.copyOfRange(start, start + size), added)
        val result = Out()
        result.write(out, 0, start)
        result.write(pool)
        result.write(out, start + size, out.size - start - size)
        return result.toByteArray().also { le(it).putInt(4, it.size) }
    }
}
