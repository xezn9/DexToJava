package dev.xezn.liquidfiles

/** قيمة أندرويد (نوع + 32 بت) من وإلى نص، تستعملها XML الثنائية و resources.arsc */
object ResValue {
    const val REFERENCE = 0x01
    const val STRING = 0x03
    private val dimensions = arrayOf("px", "dp", "sp", "pt", "in", "mm")
    private val fractions = arrayOf("%", "%p")
    private val radix = floatArrayOf(1f / 256, 1f / 32768, 1f / 8388608, 1f / 2147483648f)

    private fun complex(data: Int, units: Array<String>): String {
        var value = (data and 0xFFFFFF00.toInt()).toFloat() * radix[data shr 4 and 3]
        if (units[0] == "%") value *= 100
        return "$value${units.getOrElse(data and 0xF) { "" }}"
    }

    /** لكل الأنواع عدا النص */
    fun format(type: Int, data: Int): String = when (type) {
        0x00 -> "@null"
        0x01 -> "@0x%08x".format(data)
        0x02 -> "?0x%08x".format(data)
        0x04 -> Float.fromBits(data).toString()
        0x05 -> complex(data, dimensions)
        0x06 -> complex(data, fractions)
        0x10 -> data.toString()
        0x11 -> "0x%x".format(data)
        0x12 -> (data != 0).toString()
        else -> "#%08x".format(data)
    }

    private fun pack(value: Float, unit: Int): Int {
        val magnitude = kotlin.math.abs(value)
        // نختار أدق تمثيل يتسع للرقم
        val (shift, scale) = when {
            value == value.toInt().toFloat() && magnitude < 8388608 -> 0 to 1f
            magnitude < 1 -> 3 to 8388608f
            magnitude < 256 -> 2 to 32768f
            magnitude < 65536 -> 1 to 128f
            else -> 0 to 1f
        }
        val mantissa = Math.round(value * scale)
        return (mantissa shl 8) or (shift shl 4) or unit
    }

    /** يرجع (النوع، القيمة) أو null إذا هو مجرد نص */
    fun parse(text: String): Pair<Int, Int>? {
        if (text == "@null") return 0x01 to 0
        if (text == "true") return 0x12 to -1
        if (text == "false") return 0x12 to 0
        Regex("([@?])0x([0-9a-fA-F]{1,8})").matchEntire(text)?.let {
            return (if (it.groupValues[1] == "@") 0x01 else 0x02) to it.groupValues[2].toLong(16).toInt()
        }
        if (Regex("0x[0-9a-fA-F]{1,8}").matches(text)) return 0x11 to text.substring(2).toLong(16).toInt()
        if (Regex("-?\\d+").matches(text)) return text.toIntOrNull()?.let { 0x10 to it }
        Regex("#([0-9a-fA-F]+)").matchEntire(text)?.let {
            val hex = it.groupValues[1]
            fun wide(s: String) = s.map { c -> "$c$c" }.joinToString("")
            return when (hex.length) {
                8 -> 0x1c to hex.toLong(16).toInt()
                6 -> 0x1d to "ff$hex".toLong(16).toInt()
                4 -> 0x1e to wide(hex).toLong(16).toInt()
                3 -> 0x1f to "ff${wide(hex)}".toLong(16).toInt()
                else -> null
            }
        }
        Regex("(-?\\d+(?:\\.\\d+)?)(px|dp|dip|sp|pt|in|mm|%p|%)?").matchEntire(text)?.let {
            val number = it.groupValues[1].toFloat()
            return when (val unit = it.groupValues[2]) {
                "" -> 0x04 to number.toBits()
                "%", "%p" -> 0x06 to pack(number / 100, fractions.indexOf(unit))
                else -> 0x05 to pack(number, dimensions.indexOf(if (unit == "dip") "dp" else unit))
            }
        }
        return null
    }
}
