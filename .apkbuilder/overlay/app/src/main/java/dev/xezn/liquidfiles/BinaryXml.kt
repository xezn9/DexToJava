package dev.xezn.liquidfiles

/**
 * ملفات XML داخل APK مخزونة بصيغة ثنائية.
 * ‎decode يحولها لنص، و ‎encode يرجع النص المعدل لنفس الصيغة.
 */
object BinaryXml {
    fun matches(bytes: ByteArray) =
        bytes.size > 8 && bytes[0] == 3.toByte() && bytes[1] == 0.toByte() && bytes[2] == 8.toByte() && bytes[3] == 0.toByte()

    private class Original(val type: Int, val data: Int)

    private class Parsed(
        val text: String,
        /** (العنصر، الخاصية، النص) ← القيمة الأصلية، حتى الغير معدل يرجع مثل ما هو */
        val values: Map<Triple<String, String, String>, Original>,
        val types: Map<Pair<String, String>, Set<Int>>,
        val ids: Map<String, Int>,
    )

    fun decode(bytes: ByteArray): String = parse(bytes).text

    private fun parse(bytes: ByteArray): Parsed {
        val b = le(bytes)
        fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
        fun int(at: Int) = b.getInt(at)

        var strings = emptyList<String>()
        var ids = IntArray(0)
        val prefixes = HashMap<String, String>()
        val pending = mutableListOf<Pair<String, String>>()
        val out = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        val values = HashMap<Triple<String, String, String>, Original>()
        val types = HashMap<Pair<String, String>, MutableSet<Int>>()
        val names = HashMap<String, Int>()
        var depth = 0
        var open = false

        fun string(i: Int) = strings.getOrNull(i).orEmpty()
        fun closeOpen() {
            if (open) out.append(">\n")
            open = false
        }
        fun indent() = repeat(depth) { out.append("    ") }

        var at = u16(2)
        while (at + 8 <= bytes.size) {
            val type = u16(at)
            val header = u16(at + 2)
            val size = int(at + 4)
            if (size < 8 || at + size > bytes.size) break
            when (type) {
                0x0001 -> strings = StringPool.read(bytes, at)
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
                    val tag = string(int(body + 4))
                    indent()
                    out.append('<').append(tag)
                    pending.forEach { (p, u) -> out.append(" xmlns:$p=\"${escape(u)}\"") }
                    pending.clear()
                    var attr = body + u16(body + 8)
                    repeat(u16(body + 12)) {
                        val index = int(attr + 4)
                        val id = ids.getOrElse(index) { 0 }
                        val name = string(index).ifEmpty { "attr_0x%08x".format(id) }
                        val prefix = prefixes[string(int(attr))]?.let { "$it:" }.orEmpty()
                        val qualified = prefix + name
                        val kind = bytes[attr + 15].toInt() and 0xFF
                        val data = int(attr + 16)
                        val text = if (kind == ResValue.STRING) string(data) else ResValue.format(kind, data)
                        if (id != 0) names[qualified] = id
                        values[Triple(tag, qualified, text)] = Original(kind, data)
                        types.getOrPut(tag to qualified) { HashSet() } += kind
                        out.append('\n')
                        repeat(depth + 1) { out.append("    ") }
                        out.append("$qualified=\"${escape(text)}\"")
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
        return Parsed(out.toString(), values, types, names)
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("\n", "&#10;").replace("\r", "&#13;")

    private class Attr(val uri: String?, val name: String, val qualified: String, val id: Int, val value: String)

    private class Node(val tag: String, val attrs: List<Attr>, val namespaces: List<Pair<String, String>>) {
        val children = mutableListOf<Any>()
    }

    /**
     * ‎original هو الملف الثنائي قبل التعديل.
     * ‎attrId يجيب رقم خاصية android جديدة (من النظام).
     */
    fun encode(text: String, original: ByteArray, attrId: (String) -> Int): ByteArray {
        val source = parse(original)
        val root = XmlReader(text, source, attrId).read()

        val ids = mutableListOf<Int>()
        val strings = mutableListOf<String>()
        val mapped = HashMap<Pair<String, Int>, Int>()
        // أسماء الخصائص اللي إلها أرقام لازم تكون أول الجدول
        fun collect(node: Node) {
            node.attrs.filter { it.id != 0 }.forEach {
                mapped.getOrPut(it.name to it.id) { strings.add(it.name); ids.add(it.id); strings.size - 1 }
            }
            node.children.filterIsInstance<Node>().forEach(::collect)
        }
        collect(root)
        val plain = HashMap<String, Int>()
        fun ref(s: String) = plain.getOrPut(s) { strings.add(s); strings.size - 1 }

        val body = Out()
        fun start(type: Int, size: Int) {
            body.u16(type); body.u16(16); body.int(size); body.int(1); body.int(-1)
        }

        fun typed(node: Node, attr: Attr): Triple<Int, Int, Int> {
            val known = source.values[Triple(node.tag, attr.qualified, attr.value)]
            val kind: Int
            val data: Int
            if (known != null) {
                kind = known.type
                data = known.data
            } else {
                // خاصية كانت دائماً نص (مثل versionName) تبقى نص
                val textual = source.types[node.tag to attr.qualified] == setOf(ResValue.STRING)
                val parsed = if (textual) null else ResValue.parse(attr.value)
                require(parsed != null || textual || !Regex("@\\+?[\\w.:]+/.+").matches(attr.value)) {
                    "استعمل الرقم @0x… بدل ${attr.value}"
                }
                kind = parsed?.first ?: ResValue.STRING
                data = parsed?.second ?: 0
            }
            if (kind != ResValue.STRING) return Triple(-1, kind, data)
            val index = ref(attr.value)
            return Triple(index, kind, index)
        }

        fun write(node: Node) {
            node.namespaces.forEach { (prefix, uri) ->
                start(0x0100, 24); body.int(ref(prefix)); body.int(ref(uri))
            }
            // النظام يتوقع الخصائص مرتبة حسب أرقامها
            val attrs = node.attrs.sortedBy { if (it.id == 0) Long.MAX_VALUE else it.id.toLong() and 0xFFFFFFFFL }
            val tag = ref(node.tag)
            start(0x0102, 36 + 20 * attrs.size)
            body.int(-1); body.int(tag)
            body.u16(20); body.u16(20); body.u16(attrs.size)
            body.u16(attrs.indexOfFirst { it.qualified == "android:id" } + 1)
            body.u16(attrs.indexOfFirst { it.qualified == "class" } + 1)
            body.u16(attrs.indexOfFirst { it.qualified == "style" } + 1)
            for (attr in attrs) {
                body.int(attr.uri?.let(::ref) ?: -1)
                body.int(if (attr.id != 0) mapped.getValue(attr.name to attr.id) else ref(attr.name))
                val (raw, kind, data) = typed(node, attr)
                body.int(raw)
                body.u16(8); body.u8(0); body.u8(kind)
                body.int(data)
            }
            node.children.forEach {
                if (it is Node) write(it) else {
                    start(0x0104, 28)
                    body.int(ref(it as String))
                    body.u16(8); body.u8(0); body.u8(0); body.int(0)
                }
            }
            start(0x0103, 24); body.int(-1); body.int(tag)
            node.namespaces.asReversed().forEach { (prefix, uri) ->
                start(0x0101, 24); body.int(ref(prefix)); body.int(ref(uri))
            }
        }
        write(root)

        val pool = StringPool.build(strings)
        val out = Out()
        out.u16(0x0003); out.u16(8); out.int(8 + pool.size + 8 + 4 * ids.size + body.size())
        out.write(pool)
        out.u16(0x0180); out.u16(8); out.int(8 + 4 * ids.size)
        ids.forEach(out::int)
        out.write(body.toByteArray())
        return out.toByteArray()
    }

    /** قارئ XML صغير للنص اللي يطلعه ‎decode */
    private class XmlReader(val text: String, val source: Parsed, val attrId: (String) -> Int) {
        var at = 0

        fun fail(message: String): Nothing {
            val line = text.substring(0, minOf(at, text.length)).count { it == '\n' } + 1
            throw IllegalArgumentException("$message (سطر $line)")
        }

        fun skipSpace() {
            while (at < text.length && text[at].isWhitespace()) at++
        }

        fun skipMisc() {
            while (true) {
                skipSpace()
                val end = when {
                    text.startsWith("<?", at) -> "?>"
                    text.startsWith("<!--", at) -> "-->"
                    else -> return
                }
                val found = text.indexOf(end, at)
                if (found < 0) fail("ناقص $end")
                at = found + end.length
            }
        }

        fun name(): String {
            val start = at
            while (at < text.length && !text[at].isWhitespace() && text[at] !in "=/><\"'") at++
            if (at == start) fail("اسم ناقص")
            return text.substring(start, at)
        }

        fun unescape(s: String) = Regex("&(#x[0-9a-fA-F]+|#\\d+|\\w+);").replace(s) {
            val e = it.groupValues[1]
            when {
                e == "amp" -> "&"
                e == "lt" -> "<"
                e == "gt" -> ">"
                e == "quot" -> "\""
                e == "apos" -> "'"
                e.startsWith("#x") -> String(Character.toChars(e.drop(2).toInt(16)))
                e.startsWith("#") -> String(Character.toChars(e.drop(1).toInt()))
                else -> fail("رمز غير معروف &$e;")
            }
        }

        fun read(): Node {
            skipMisc()
            val root = element(emptyMap())
            skipMisc()
            if (at < text.length) fail("كلام زايد بعد العنصر الأخير")
            return root
        }

        fun element(scope: Map<String, String>): Node {
            if (!text.startsWith("<", at)) fail("متوقع <")
            at++
            val tag = name()
            val raw = mutableListOf<Pair<String, String>>()
            var closed = false
            while (true) {
                skipSpace()
                if (text.startsWith("/>", at)) { at += 2; closed = true; break }
                if (text.startsWith(">", at)) { at++; break }
                val key = name()
                skipSpace()
                if (!text.startsWith("=", at)) fail("متوقع =")
                at++
                skipSpace()
                val quote = text.getOrNull(at)
                if (quote != '"' && quote != '\'') fail("القيمة لازم بين علامتين")
                val end = text.indexOf(quote, at + 1)
                if (end < 0) fail("علامة غير مسدودة")
                raw += key to unescape(text.substring(at + 1, end))
                at = end + 1
            }
            val namespaces = raw.filter { it.first.startsWith("xmlns:") }.map { it.first.substring(6) to it.second }
            val inner = scope + namespaces
            val attrs = raw.filterNot { it.first.startsWith("xmlns:") }.map { (key, value) ->
                val colon = key.indexOf(':')
                val uri = if (colon < 0) null else inner[key.substring(0, colon)] ?: fail("بادئة غير معرفة $key")
                val local = key.substring(colon + 1)
                var id = source.ids[key] ?: 0
                if (id == 0 && local.startsWith("attr_0x")) id = local.substring(7).toLong(16).toInt()
                if (id == 0 && uri == "http://schemas.android.com/apk/res/android") {
                    id = attrId(local)
                    if (id == 0) fail("خاصية غير معروفة $key")
                }
                Attr(uri, if (local.startsWith("attr_0x")) "" else local, key, id, value)
            }
            val node = Node(tag, attrs, namespaces)
            if (closed) return node
            while (true) {
                skipMisc()
                if (at >= text.length) fail("العنصر <$tag> ما مسدود")
                if (text.startsWith("</", at)) {
                    at += 2
                    if (name() != tag) fail("إغلاق غير مطابق لـ <$tag>")
                    skipSpace()
                    if (!text.startsWith(">", at)) fail("متوقع >")
                    at++
                    return node
                }
                if (text.startsWith("<", at)) node.children += element(inner) else {
                    val end = text.indexOf('<', at).let { if (it < 0) text.length else it }
                    node.children += unescape(text.substring(at, end).trim())
                    at = end
                }
            }
        }
    }
}
