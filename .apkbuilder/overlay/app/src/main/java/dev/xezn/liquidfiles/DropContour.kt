package dev.xezn.liquidfiles

import kotlin.math.ceil
import kotlin.math.max

/**
 * يرسم حدود القطرة (marching squares) من نفس دالة المسافة التي يستعملها شيدر الزجاج.
 * كل عنصر بالناتج حلقة مغلقة: x0,y0,x1,y1,...
 */
fun dropContour(
    width: Float,
    height: Float,
    cell: Float,
    distance: (Float, Float) -> Float,
): List<FloatArray> {
    val cols = max(2, ceil(width / cell).toInt())
    val rows = max(2, ceil(height / cell).toInt())
    val dx = width / cols
    val dy = height / rows
    val stride = cols + 1
    val field = FloatArray(stride * (rows + 1))
    for (j in 0..rows) for (i in 0..cols) {
        val border = i == 0 || j == 0 || i == cols || j == rows
        val d = distance(i * dx, j * dy)
        // الحافة دائماً "خارج" حتى تنغلق كل الحلقات
        field[j * stride + i] = if (border) max(d, .01f) else d
    }

    val points = HashMap<Int, FloatArray>()
    val links = HashMap<Int, IntArray>()

    fun edge(i: Int, j: Int, vertical: Boolean): Int {
        val key = (j * stride + i) * 2 + if (vertical) 1 else 0
        if (key !in points) {
            val a = field[j * stride + i]
            val b = if (vertical) field[(j + 1) * stride + i] else field[j * stride + i + 1]
            val t = (a / (a - b)).coerceIn(0f, 1f)
            points[key] = if (vertical) floatArrayOf(i * dx, (j + t) * dy)
            else floatArrayOf((i + t) * dx, j * dy)
        }
        return key
    }

    fun link(a: Int, b: Int) {
        fun add(from: Int, to: Int) {
            val slot = links.getOrPut(from) { intArrayOf(-1, -1) }
            if (slot[0] < 0) slot[0] = to else slot[1] = to
        }
        add(a, b)
        add(b, a)
    }

    for (j in 0 until rows) for (i in 0 until cols) {
        val tl = field[j * stride + i] < 0f
        val tr = field[j * stride + i + 1] < 0f
        val br = field[(j + 1) * stride + i + 1] < 0f
        val bl = field[(j + 1) * stride + i] < 0f
        val crossed = IntArray(4)
        var n = 0
        if (tl != tr) crossed[n++] = edge(i, j, false)          // أعلى
        if (tr != br) crossed[n++] = edge(i + 1, j, true)       // يمين
        if (br != bl) crossed[n++] = edge(i, j + 1, false)      // أسفل
        if (bl != tl) crossed[n++] = edge(i, j, true)           // يسار
        if (n == 2) link(crossed[0], crossed[1])
        else if (n == 4) {
            val center = distance((i + .5f) * dx, (j + .5f) * dy) < 0f
            if (center == tl) {
                link(crossed[0], crossed[1]); link(crossed[2], crossed[3])
            } else {
                link(crossed[0], crossed[3]); link(crossed[1], crossed[2])
            }
        }
    }

    val loops = ArrayList<FloatArray>()
    val visited = HashSet<Int>()
    for (start in links.keys) {
        if (start in visited) continue
        val loop = ArrayList<Int>()
        var previous = -1
        var current = start
        while (current >= 0 && visited.add(current)) {
            loop += current
            val next = links.getValue(current)
            val forward = if (next[0] != previous) next[0] else next[1]
            previous = current
            current = forward
        }
        if (loop.size < 3) continue
        val out = FloatArray(loop.size * 2)
        loop.forEachIndexed { k, key ->
            val p = points.getValue(key)
            out[k * 2] = p[0]
            out[k * 2 + 1] = p[1]
        }
        loops += out
    }
    return loops
}
