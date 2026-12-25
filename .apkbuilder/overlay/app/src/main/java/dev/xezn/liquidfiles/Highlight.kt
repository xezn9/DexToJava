package dev.xezn.liquidfiles

/** تلوين HTML و XML، ويه CSS و JavaScript اللي بداخلهم */
object Highlight {
    class Token(val start: Int, val end: Int, val color: Int)

    private const val COMMENT = 0xFF5C6370.toInt()
    private const val TAG = 0xFFE06C75.toInt()
    private const val ATTRIBUTE = 0xFFD19A66.toInt()
    private const val STRING = 0xFF98C379.toInt()
    private const val KEYWORD = 0xFFC678DD.toInt()
    private const val NUMBER = 0xFFE5C07B.toInt()
    private const val PROPERTY = 0xFF56B6C2.toInt()

    private val extensions = setOf("html", "htm", "xhtml", "xml", "svg")

    fun supports(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

    // تعليق، أو وسم (فتح أو إغلاق) ويه خصائصه، أو كيان مثل ‎&amp;
    private val markup = Regex(
        "<!--[\\s\\S]*?(?:-->|\\z)|<[!?/]?[A-Za-z][\\w:.-]*+(?:\"[^\"]*+\"|'[^']*+'|[^<>\"']++)*+>?|&#?\\w++;",
    )
    private val tagName = Regex("^<[!?/]?[A-Za-z][\\w:.-]*")
    private val attribute = Regex("([^\\s\"'=<>/?]++)(?:\\s*+=\\s*+(\"[^\"]*+\"|'[^']*+'|[^\\s\"'>]++))?")

    // مكتوبة بحيث ما تتكرر لكل حرف، وإلا النص الطويل جداً يطيّح التطبيق
    private val script = Regex(
        "(//[^\\n]*+|/\\*[\\s\\S]*?(?:\\*/|\\z))" +
            "|(\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"?" +
            "|'[^'\\\\\\n]*+(?:\\\\.[^'\\\\\\n]*+)*+'?" +
            "|`[^`\\\\]*+(?:\\\\[\\s\\S][^`\\\\]*+)*+`?)" +
            "|\\b(var|let|const|function|return|if|else|for|while|do|switch|case|break|continue|new|class|extends|" +
            "this|super|import|export|from|default|try|catch|finally|throw|async|await|typeof|instanceof|in|of|" +
            "true|false|null|undefined)\\b" +
            "|\\b(\\d++(?:\\.\\d++)?)\\b",
    )
    private val style = Regex(
        "(/\\*[\\s\\S]*?(?:\\*/|\\z))" +
            "|(\"[^\"\\n]*+\"?|'[^'\\n]*+'?)" +
            "|(?<![\\w-])([a-zA-Z-]{1,40}+)(?=\\s{0,8}:[^{};]{0,200}[;}])" +
            "|(#[0-9a-fA-F]{3,8}\\b|\\b\\d++(?:\\.\\d++)?(?:px|em|rem|%|vh|vw|s|ms|deg)?)",
    )

    fun tokens(text: String): List<Token> {
        val out = ArrayList<Token>()
        fun add(start: Int, end: Int, color: Int) {
            if (end > start) out += Token(start, end, color)
        }

        fun code(regex: Regex, from: Int, to: Int, colors: IntArray) {
            for (match in regex.findAll(text.substring(from, to))) {
                val group = (1..4).first { match.groups[it] != null }
                add(from + match.range.first, from + match.range.last + 1, colors[group - 1])
            }
        }

        var at = 0
        while (true) {
            val match = markup.find(text, at) ?: break
            val start = match.range.first
            val value = match.value
            at = match.range.last + 1
            if (value.startsWith("<!--")) {
                add(start, at, COMMENT)
                continue
            }
            if (value.startsWith("&")) {
                add(start, at, NUMBER)
                continue
            }
            val name = tagName.find(value)!!.value
            add(start, start + name.length, TAG)
            var rest = value.length
            if (value.endsWith(">")) {
                rest -= if (value.endsWith("/>") || value.endsWith("?>")) 2 else 1
                add(start + rest, at, TAG)
            }
            if (rest > name.length) {
                for (a in attribute.findAll(value.substring(name.length, rest))) {
                    val base = start + name.length
                    a.groups[1]!!.range.let { add(base + it.first, base + it.last + 1, ATTRIBUTE) }
                    a.groups[2]?.range?.let { add(base + it.first, base + it.last + 1, STRING) }
                }
            }
            // محتوى script و style مو HTML
            val inner = name.drop(1).lowercase()
            if ((inner == "script" || inner == "style") && !value.endsWith("/>")) {
                val close = text.indexOf("</$inner", at, ignoreCase = true).let { if (it < 0) text.length else it }
                if (inner == "script") code(script, at, close, intArrayOf(COMMENT, STRING, KEYWORD, NUMBER))
                else code(style, at, close, intArrayOf(COMMENT, STRING, PROPERTY, NUMBER))
                at = close
            }
        }
        // التلوين بالمحرر يحتاجها مرتبة
        out.sortBy { it.start }
        return out
    }
}
