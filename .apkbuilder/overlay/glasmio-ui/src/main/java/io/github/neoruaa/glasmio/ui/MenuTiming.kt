package io.github.neoruaa.glasmio.ui

import android.content.Context
import android.widget.Toast

/** قياس مؤقت لتأخير فتح القائمة، ينشال بعد ما نلگي الخطوة البطيئة */
object MenuTiming {
    private var first = 0L
    private var last = 0L
    private val steps = mutableListOf<Long>()

    fun start() {
        first = System.nanoTime()
        last = first
        steps.clear()
    }

    internal fun mark() {
        if (first == 0L) return
        val now = System.nanoTime()
        steps.add((now - last) / 1_000_000)
        last = now
    }

    internal fun show(context: Context) {
        if (first == 0L) return
        val parts = steps.mapIndexed { i, ms -> "${i + 1}=$ms" }
        // سطرين بس، لأن أندرويد يقص الـ Toast بعد السطر الثاني
        val text = parts.take(4).joinToString("  ") + "\n" +
            parts.drop(4).joinToString("  ") + "  T=" + (last - first) / 1_000_000
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        first = 0L
    }
}
