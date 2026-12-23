package com.example.bar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** جزء من القطرة (كل الأبعاد بوحدة dp). */
data class Blob(val cx: Float, val cy: Float, val w: Float, val h: Float)

/**
 * نابض مخمّد يحتفظ بموقعه وسرعته عند تغيير الهدف،
 * لهذا الضغط المتكرر السريع يعكس الحركة من مكانها بدون قفز.
 */
private class Spring(var stiffness: Float, var damping: Float) {
    var value = 0f
    var velocity = 0f
    var target = 0f

    fun snap(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    fun step(dt: Float) {
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 240f)
            velocity += (stiffness * (target - value) - 2f * damping * sqrt(stiffness) * velocity) * h
            value += velocity * h
            left -= h
        }
    }

    fun settled(epsilon: Float) = abs(target - value) < epsilon && abs(velocity) < epsilon * 20f
}

class LiquidDropPhysics {
    private val body = Spring(150f, .64f)   // تجمّع وسط القطرة
    private val ends = Spring(85f, .74f)    // طرفا الشريط (يتأخرون فيصير "عنق" سائل)
    private val x = Spring(100f, .66f)
    private val y = Spring(95f, .62f)
    private val tail1X = Spring(190f, .62f)
    private val tail1Y = Spring(190f, .62f)
    private val tail2X = Spring(95f, .60f)
    private val tail2Y = Spring(95f, .60f)
    private val wobble = Spring(260f, .22f) // اهتزاز جيلي
    private val press = Spring(420f, .55f)

    val diameter = 64f
    private var barX = 0f
    private var barY = 0f
    private var barW = 0f
    var barH = 0f
        private set
    private var minX = 0f
    private var minY = 0f
    private var maxX = 0f
    private var maxY = 0f
    private var homeX = 0f
    private var homeY = 0f
    private var hasHome = false

    var ready = false
        private set
    var dropped = false
        private set
    private var grabbed = false

    /** true عندما يكون الشكل مطابقاً للشريط الأصلي تماماً. */
    var isBar = true
        private set

    val bodyProgress get() = body.value.coerceIn(0f, 1f)
    val endsProgress get() = ends.value.coerceIn(0f, 1f)
    val centerX get() = x.value
    val centerY get() = y.value
    val barCenterX get() = barX
    val barCenterY get() = barY

    fun setArea(left: Float, top: Float, right: Float, bottom: Float) {
        minX = left + diameter / 2f
        minY = top + diameter / 2f
        maxX = max(minX, right - diameter / 2f)
        maxY = max(minY, bottom - diameter / 2f)
        if (hasHome) {
            homeX = homeX.coerceIn(minX, maxX)
            homeY = homeY.coerceIn(minY, maxY)
            if (dropped && !grabbed) {
                x.target = homeX
                y.target = homeY
            }
        }
    }

    fun setBar(cx: Float, cy: Float, width: Float, height: Float) {
        barX = cx
        barY = cy
        barW = width
        barH = height
        if (!ready || isBar) {
            x.snap(cx); y.snap(cy)
            tail1X.snap(cx); tail1Y.snap(cy)
            tail2X.snap(cx); tail2Y.snap(cy)
        } else if (!dropped) {
            x.target = cx
            y.target = cy
        }
        ready = true
    }

    fun setDropped(value: Boolean) {
        if (!ready || value == dropped) return
        dropped = value
        grabbed = false
        press.target = 0f
        isBar = false
        if (value) {
            if (!hasHome) {
                homeX = barX.coerceIn(minX, maxX)
                homeY = (barY - 110f).coerceIn(minY, maxY)
                hasHome = true
            }
            body.tune(150f, .64f); ends.tune(85f, .74f)
            x.tune(100f, .66f); y.tune(90f, .60f)
            body.target = 1f; ends.target = 1f
            x.target = homeX; y.target = homeY
        } else {
            // بالرجوع تسقط القطرة أولاً، وعند وصولها تنفرش (splash() داخل step)
            body.tune(70f, .78f); ends.tune(105f, .58f)
            x.tune(120f, .82f); y.tune(115f, .72f)
            x.target = barX; y.target = barY
        }
        wobble.velocity += if (value) 2.4f else -2.0f
    }

    fun grab() {
        if (!dropped) return
        grabbed = true
        x.tune(700f, .78f); y.tune(700f, .78f)
        x.target = x.value; y.target = y.value
        press.target = 1f
        wobble.velocity += 1.2f
    }

    fun dragBy(dx: Float, dy: Float) {
        if (!grabbed) return
        x.target = (x.target + dx).coerceIn(minX, maxX)
        y.target = (y.target + dy).coerceIn(minY, maxY)
    }

    fun release() {
        if (!grabbed) return
        grabbed = false
        press.target = 0f
        // قليل من القصور الذاتي بعد الرمي
        homeX = (x.target + x.velocity * .08f).coerceIn(minX, maxX)
        homeY = (y.target + y.velocity * .08f).coerceIn(minY, maxY)
        x.tune(170f, .55f); y.tune(170f, .55f)
        x.target = homeX; y.target = homeY
        wobble.velocity += 1.6f
    }

    private fun Spring.tune(k: Float, d: Float) {
        stiffness = k
        damping = d
    }

    /** يرجع false عندما تسكن الحركة كلها. */
    fun step(dt: Float): Boolean {
        if (!dropped && ends.target != 0f && hypot(x.value - barX, y.value - barY) < 34f) {
            body.target = 0f
            ends.target = 0f
            wobble.velocity -= 1.4f
        }
        body.step(dt); ends.step(dt); x.step(dt); y.step(dt)
        tail1X.target = x.value; tail1Y.target = y.value
        tail1X.step(dt); tail1Y.step(dt)
        tail2X.target = tail1X.value; tail2Y.target = tail1Y.value
        tail2X.step(dt); tail2Y.step(dt)
        wobble.step(dt)
        press.step(dt)

        val still = !grabbed &&
            body.settled(.002f) && ends.settled(.002f) && x.settled(.3f) && y.settled(.3f) &&
            tail1X.settled(.4f) && tail1Y.settled(.4f) && tail2X.settled(.4f) && tail2Y.settled(.4f) &&
            wobble.settled(.003f) && press.settled(.005f)
        if (still) {
            body.snap(body.target); ends.snap(ends.target)
            x.snap(x.target); y.snap(y.target)
            tail1X.snap(x.value); tail1Y.snap(y.value)
            tail2X.snap(x.value); tail2Y.snap(y.value)
            wobble.snap(0f); press.snap(press.target)
            if (!dropped) isBar = true
        }
        return !still
    }

    /** مقدار التصاق أجزاء السائل ببعضها. */
    fun smoothness(): Float {
        if (isBar) return 0f
        val moved = hypot(x.value - barX, y.value - barY) / 30f
        return 36f * smooth(max(max(abs(body.value), abs(ends.value)) / .15f, moved))
    }

    fun blobs(): List<Blob> {
        val bar = Blob(barX, barY, barW, barH)
        if (isBar) return listOf(bar)

        val a = body.value.coerceIn(-.03f, 1.1f)
        val b = ends.value.coerceIn(-.035f, 1f)
        val a01 = a.coerceIn(0f, 1f)
        val b01 = b.coerceIn(0f, 1f)
        val jelly = wobble.value.coerceIn(-.16f, .16f)
        val swell = 1f + .14f * press.value
        val cx = x.value
        val cy = y.value

        // الطرفان يبقيان قرب مكان الشريط ثم ينسحبان داخل القطرة
        val half = (barW - barH) / 2f
        val spread = half * (1f - b)
        val follow = smooth(b01 * 1.5f)
        val endX = lerp(barX, cx, follow)
        val endY = lerp(barY, cy, follow)
        val endSize = lerp(barH, diameter * .56f, b01)

        val neck = 1f - .46f * sin(PI.toFloat() * b01)
        val thickness = lerp(barH, diameter * .5f, b01) * neck
        val bridge = Blob(endX, endY, 2f * spread + thickness, thickness)

        val mainSize = lerp(barH * .3f, diameter * swell, a01) + max(0f, a - 1f) * diameter * .5f
        val main = Blob(cx, cy, mainSize * (1f + jelly), mainSize * (1f - jelly))

        val result = ArrayList<Blob>(6)
        result += main

        fun add(blob: Blob) {
            // الجزء المغمور بالكامل داخل الدائرة لا يغيّر الشكل، نحذفه حتى تبقى الدائرة نظيفة
            val reach = hypot(blob.cx - main.cx, blob.cy - main.cy) + max(blob.w, blob.h) / 2f
            if (reach > min(main.w, main.h) / 2f - .5f) result += blob
        }

        add(bridge)
        if (b01 > .02f) {
            add(Blob(endX - spread, endY, endSize, endSize))
            add(Blob(endX + spread, endY, endSize, endSize))
        }

        // ذيل القطرة: يتمدد خلف الدائرة عند السحب ثم يرتد إليها
        val tail = smooth((a01 - .2f) / .6f)
        if (tail > 0f) {
            fun trail(tx: Float, ty: Float, size: Float, limit: Float) {
                var dx = tx - cx
                var dy = ty - cy
                val length = hypot(dx, dy)
                if (length > limit) {
                    dx *= limit / length
                    dy *= limit / length
                }
                add(Blob(cx + dx, cy + dy, size * tail, size * tail))
            }
            trail(tail1X.value, tail1Y.value, diameter * .68f, diameter * .48f)
            trail(tail2X.value, tail2Y.value, diameter * .42f, diameter * .86f)
        }
        return result
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

fun smooth(t: Float): Float {
    val v = t.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}
