package dev.xezn.liquidfiles

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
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
    private val tailX = Spring(120f, .50f)  // إزاحة ذيل القطرة عن مركز الدائرة
    private val tailY = Spring(120f, .50f)
    private val wobble = Spring(260f, .22f) // اهتزاز جيلي
    private val press = Spring(420f, .55f)

    val diameter = 92f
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
            tailX.snap(0f); tailY.snap(0f)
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
                homeY = (barY - 150f).coerceIn(minY, maxY)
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
        if (!dropped && ends.target != 0f && hypot(x.value - barX, y.value - barY) < 40f) {
            body.target = 0f
            ends.target = 0f
            wobble.velocity -= 1.4f
        }
        // حركة أبطأ وأثقل مثل السائل، لكن أثناء السحب تبقى الدائرة تلحق الإصبع فوراً
        val slow = dt * SPEED
        val move = if (grabbed) dt else slow
        body.step(slow); ends.step(slow); x.step(move); y.step(move)

        // الذيل يمتد عكس اتجاه الحركة حسب السرعة، ثم يرتد داخل الدائرة
        val speed = hypot(x.velocity, y.velocity)
        val pull = if (speed > 1f) diameter * .62f * (speed / (speed + 420f)) / speed else 0f
        tailX.target = -x.velocity * pull
        tailY.target = -y.velocity * pull
        tailX.step(slow); tailY.step(slow)
        wobble.step(slow)
        press.step(dt)

        val still = !grabbed &&
            body.settled(.002f) && ends.settled(.002f) && x.settled(.3f) && y.settled(.3f) &&
            tailX.settled(.3f) && tailY.settled(.3f) &&
            wobble.settled(.003f) && press.settled(.005f)
        if (still) {
            body.snap(body.target); ends.snap(ends.target)
            x.snap(x.target); y.snap(y.target)
            tailX.snap(0f); tailY.snap(0f)
            wobble.snap(0f); press.snap(press.target)
            if (!dropped) isBar = true
        }
        return !still
    }

    /** مقدار التصاق أجزاء السائل ببعضها. */
    fun smoothness(): Float {
        if (isBar) return 0f
        val moved = hypot(x.value - barX, y.value - barY) / 30f
        return 30f * smooth(max(max(abs(body.value), abs(ends.value)) / .15f, moved))
    }

    /**
     * القطرة جسم واحد: الشريط نفسه ينكمش ويتكوّر حتى يصير الدائرة.
     * أول عنصر هو الدائرة، والباقي (الذيل) متداخل معها دائماً فلا ينفصل عنها.
     */
    fun blobs(): List<Blob> {
        if (isBar) return listOf(Blob(barX, barY, barW, barH))

        val a = body.value.coerceIn(-.04f, 1.12f)
        val b = ends.value.coerceIn(-.035f, 1.06f)
        val a01 = a.coerceIn(0f, 1f)
        val b01 = b.coerceIn(0f, 1f)
        val jelly = wobble.value.coerceIn(-.13f, .13f)
        val swell = 1f + .10f * press.value

        // تمدد باتجاه الحركة وانضغاط بالاتجاه المعاكس
        val vx = x.velocity
        val vy = y.velocity
        val stretch = .16f * b01 * (vx * vx - vy * vy) / (vx * vx + vy * vy + 250_000f)

        val width = lerp(barW, diameter * swell, b) * (1f + jelly + stretch)
        val height = lerp(barH, diameter * swell, a) * (1f - jelly - stretch)
        val main = Blob(x.value, y.value, width, height)

        val show = smooth((b01 - .7f) / .3f) * smooth(a01)
        val length = hypot(tailX.value, tailY.value) * show
        if (length < 2f) return listOf(main)

        val dirX = tailX.value * show / length
        val dirY = tailY.value * show / length
        val radius = min(width, height) / 2f
        val reach = min(length, diameter * .6f)
        val result = ArrayList<Blob>(6)
        result += main
        // دوائر متدرجة ومتقاربة ترسم شكل دمعة متصل
        for (i in 1..5) {
            val t = i / 5f
            val r = radius * (1f - .68f * t)
            val offset = (radius - r) * min(1f, reach / 8f) + reach * t
            result += Blob(main.cx + dirX * offset, main.cy + dirY * offset, 2f * r, 2f * r)
        }
        return result
    }
}

private const val SPEED = .6f

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

fun smooth(t: Float): Float {
    val v = t.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}
