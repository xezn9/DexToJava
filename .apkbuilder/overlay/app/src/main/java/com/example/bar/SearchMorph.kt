package com.example.bar

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class SearchMode { Bar, Split, Search }

/** حافة واحدة من الشكل على نابض، فتتحرك كل حافة بسرعتها ويتمطط الشكل بينهما. */
class Edge {
    var value = 0f
    var velocity = 0f
    var target = 0f
    private var stiffness = 100f
    private var damping = .7f

    fun snap(v: Float) { value = v; target = v; velocity = 0f }

    fun go(to: Float, k: Float, d: Float) { target = to; stiffness = k; damping = d }

    fun step(dt: Float) {
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 240f)
            velocity += (stiffness * (target - value) - 2f * damping * sqrt(stiffness) * velocity) * h
            value += velocity * h
            left -= h
        }
    }

    val settled get() = abs(target - value) < .3f && abs(velocity) < 5f
}

/**
 * كل الأبعاد بوحدة dp، وتبدأ من بداية الشريط (يمين الشاشة بالعربي).
 * A = الشريط (ثم زر التبويب)، B = قطرة البحث (ثم حقل البحث).
 */
class SearchMorph {
    val aStart = Edge()
    val aEnd = Edge()
    val bStart = Edge()
    val bEnd = Edge()
    private val edges = listOf(aStart, aEnd, bStart, bEnd)

    var width = 0f
        private set
    var height = 0f
        private set
    var mode = SearchMode.Bar
        private set
    var idle = true
        private set

    val gap = 10f
    val splitWidth get() = width - height - gap

    fun measure(w: Float, h: Float) {
        if (w == width && h == height) return
        width = w
        height = h
        apply(mode, animate = false)
    }

    fun apply(next: SearchMode, animate: Boolean = true) {
        mode = next
        if (width <= 0f) return
        val h = height
        val t = when (next) {
            SearchMode.Bar -> floatArrayOf(0f, width, width - h - 14f, width - 14f)
            SearchMode.Split -> floatArrayOf(0f, splitWidth, width - h, width)
            SearchMode.Search -> floatArrayOf(0f, h, h + gap, width)
        }
        if (!animate) {
            edges.forEachIndexed { i, e -> e.snap(t[i]) }
            idle = true
            return
        }
        idle = false
        aStart.go(t[0], 90f, .70f)
        // الطرف الذي يبتعد يسبق بقليل، فيتكوّن خيط لزج بين الشكلين بدون ما يتراكبون
        val opening = next == SearchMode.Search
        val closing = next == SearchMode.Split && aEnd.value < splitWidth - height
        aEnd.go(t[1], if (opening) 76f else if (closing) 56f else 62f, .72f)
        bStart.go(t[2], if (opening) 60f else if (closing) 76f else 55f, .72f)
        bEnd.go(t[3], 60f, .60f)
    }

    fun step(dt: Float): Boolean {
        edges.forEach { it.step(dt) }
        if (edges.all { it.settled }) {
            edges.forEach { it.snap(it.target) }
            idle = true
        }
        return !idle
    }

    /** 0 = شريط كامل، 1 = القطرة انفصلت. */
    val split get() = ((width - aEnd.value) / (height + gap)).coerceIn(0f, 1f)

    /** 0 = منفصل، 1 = حقل البحث مفتوح. */
    val expand get() = ((splitWidth - aEnd.value) / max(1f, splitWidth - height)).coerceIn(0f, 1f)

    /** التصاق السائل: يظهر أثناء الحركة ويختفي بالسكون. */
    fun smoothness(): Float = if (idle) 0f else 44f * smooth(edges.maxOf { abs(it.velocity) } / 320f)

    /** شكل متمطط: طرفان مدوّران وبينهما خصر يرقّ كلما اختلفت سرعة الطرفين. */
    fun blobs(originX: Float, originY: Float, rtl: Boolean): List<Blob> {
        fun x(v: Float) = if (rtl) originX + width - v else originX + v
        return listOf(aStart to aEnd, bStart to bEnd).flatMap { (start, end) ->
            val length = max(height * .8f, end.value - start.value)
            val center = (start.value + end.value) / 2f
            val pulling = smooth(abs(end.velocity - start.velocity) / 700f)
            val cap = min(height * (1f - .10f * pulling), length)
            val waist = cap * (1f - .42f * pulling * smooth((length - height) / height))
            val spread = (length - cap) / 2f
            listOf(
                Blob(x(center - spread), originY, cap, cap),
                Blob(x(center), originY, 2f * spread + waist, waist),
                Blob(x(center + spread), originY, cap, cap),
            )
        }
    }
}
