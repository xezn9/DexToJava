package com.example.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * محرك المجرة: كل نجمة هي نقطة 3D فقط (مثل GL_POINTS في الفيديو).
 * لا يعتمد على Android إطلاقاً، فقط رياضيات صافية.
 *
 * الفكرة:
 *  - كل نجمة لها "بذرة" عشوائية ثابتة (u, v, w + 3 قيم غاوسية).
 *  - كل شكل (حلزونية، حلقة، زهرة...) يعطي لنفس النجمة مكان مختلف حسب البذرة.
 *  - أثناء التحول ننتقل من مكان الشكل الحالي لمكان الشكل التالي مع دوامة وموجة تنطلق من المركز.
 */
class GalaxyShape(
    val name: String,
    val x: FloatArray,
    val y: FloatArray,
    val z: FloatArray,
    /** 3 ألوان ARGB: [المركز، الوسط، الأطراف] */
    val palette: IntArray,
)

class GalaxyEngine(val count: Int = 3500, seed: Int = 7) {

    companion object {
        const val DEPTH_BINS = 4
        const val COLOR_BINS = 5
        const val BUCKETS = DEPTH_BINS * COLOR_BINS

        /** ثواني البقاء على الشكل قبل التحول */
        const val HOLD = 3.0f

        /** ثواني التحول إلى الشكل التالي */
        const val MORPH = 4.8f

        private const val CAM = 3.2f
        private const val MAX_DELAY = 0.35f

        /** انحراف عشوائي بسيط عن الخط المستقيم (0 = خط مستقيم تماماً) */
        private const val SCATTER = 0.03f

        /** قوة الدوامة أثناء التحول (0 = بدون دوامة) */
        private const val SWIRL = 0.9f

        /** تنفّس بسيط (تكبير) وقت التحول، موحّد لكل النقاط (0 = بدون) */
        private const val BREATH = 0.10f

        /** نافذة تحسين المطابقة بين نقاط الشكلين */
        private const val MATCH_WINDOW = 14
        private const val TWO_PI = (2.0 * PI).toFloat()
        private const val PI_F = PI.toFloat()
    }

    // ---- بذور النجوم (ثابتة) ----
    private val rnd = Random(seed)
    private val u = FloatArray(count) { rnd.nextFloat() }
    private val v = FloatArray(count) { rnd.nextFloat() }
    private val w = FloatArray(count) { rnd.nextFloat() }
    private val g1 = FloatArray(count) { gauss() }
    private val g2 = FloatArray(count) { gauss() }
    private val g3 = FloatArray(count) { gauss() }

    private val phase = FloatArray(count) { rnd.nextFloat() * TWO_PI }
    private val twinkles = BooleanArray(count) { rnd.nextFloat() < 0.28f }

    val shapes: List<GalaxyShape> = listOf(
        build("مجرة حلزونية", intArrayOf(0xFFFFE6B0.toInt(), 0xFFFFFFFF.toInt(), 0xFF9CC4FF.toInt())) { i, o ->
            spiral(i, o, arms = 2, twist = 5.2f, spread = 0.30f, bulge = 0.14f)
        },
        build("مجرة حلقية", intArrayOf(0xFFA8FFF0.toInt(), 0xFFFFFFFF.toInt(), 0xFF6CB8FF.toInt())) { i, o ->
            ring(i, o)
        },
        build("حلزون رباعي الأذرع", intArrayOf(0xFFFFC8F0.toInt(), 0xFFFFFFFF.toInt(), 0xFFB28CFF.toInt())) { i, o ->
            spiral(i, o, arms = 4, twist = 8.5f, spread = 0.17f, bulge = 0.10f)
        },
        build("حلقة نجمية", intArrayOf(0xFFFFE08A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF8AD0.toInt())) { i, o ->
            torus(i, o)
        },
        build("مجرة ذات قضيب", intArrayOf(0xFFFFD39A.toInt(), 0xFFFFF4E0.toInt(), 0xFFFF8F70.toInt())) { i, o ->
            barred(i, o)
        },
        build("زهرة المجرة", intArrayOf(0xFFFFB0C8.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD27A.toInt())) { i, o ->
            flower(i, o)
        },
        build("عنقود كروي", intArrayOf(0xFFB8FFD0.toInt(), 0xFFFFFFFF.toInt(), 0xFF7AA8FF.toInt())) { i, o ->
            sphere(i, o)
        },
    )

    /**
     * perms[k][i] = رقم النقطة في الشكل (k+1) التي تذهب لها النقطة i من الشكل k.
     * المطابقة مكانية: النقاط القريبة من بعضها في الشكل القديم تروح لنقاط قريبة
     * من بعضها في الشكل الجديد، فالشكل القديم نفسه "يتحول" للجديد بدل ما يتبعثر.
     */
    private val perms: Array<IntArray> = Array(shapes.size) { k ->
        matchShapes(shapes[k], shapes[(k + 1) % shapes.size])
    }

    // ---- مخرجات كل إطار ----
    /** إحداثيات الشاشة (x,y) مرتبة حسب الـ bucket: الأبعد أولاً */
    val sorted = FloatArray(count * 2)

    /** bucketStart[b] .. bucketStart[b+1] = مدى النقاط (بعدد النقاط وليس الأرقام) في sorted */
    val bucketStart = IntArray(BUCKETS + 1)

    /** ألوان RGB (ARGB معتم) للدرجات اللونية من المركز للأطراف */
    val binColors = IntArray(COLOR_BINS)

    /** طاقة التحول 0..1: تطلع وتنزل أثناء الانتقال (تستعملها الواجهة للتوهج) */
    var energy = 0f
        private set

    private var lastTime = -1f
    private var yawAcc = 0f

    private val sx = FloatArray(count)
    private val sy = FloatArray(count)
    private val bucketOf = IntArray(count)

    // =====================================================================
    //                            التحديث
    // =====================================================================
    fun update(
        time: Float,
        userYaw: Float,
        userPitch: Float,
        zoom: Float,
        width: Float,
        height: Float,
    ) {
        val n = shapes.size
        val cycle = HOLD + MORPH
        val idx = ((time / cycle).toInt()) % n
        val local = time % cycle
        val prog = if (local < HOLD) 0f else (local - HOLD) / MORPH
        val a = shapes[idx]
        val b = shapes[(idx + 1) % n]

        // طاقة التحول (جرس ناعم: 0 وقت الثبات، 1 في منتصف الانتقال)
        val bell = sin(PI_F * prog)
        energy = bell * bell * (3f - 2f * bell)

        // الألوان: تتحول وتتوهج نحو الأبيض أثناء الانتقال
        val pe = smoother(prog)
        val flash = 0.5f * energy
        for (k in 0 until COLOR_BINS) {
            val t = k / (COLOR_BINS - 1f)
            val c = lerpColor(samplePalette(a.palette, t), samplePalette(b.palette, t), pe)
            binColors[k] = lerpColor(c, 0xFFFFFFFF.toInt(), flash)
        }

        // الكاميرا: الدوران ما يوقف أبداً، ويتسارع شوي وقت التحول
        val dt = if (lastTime < 0f) 0f else (time - lastTime).coerceIn(0f, 0.1f)
        lastTime = time
        yawAcc += dt * (0.32f + 1.6f * energy)
        val yaw = yawAcc + userYaw
        val pitch = (0.95f + 0.22f * sin(time * 0.17f) + userPitch).coerceIn(-1.45f, 1.45f)
        val cy = cos(yaw); val sy0 = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        // الكاميرا ترجع للخلف شوي وقت الانفجار عشان كل شي يبان
        val f = min(width, height) * 0.5f * CAM * zoom * 0.8f * (1f - 0.10f * energy)
        val cx = width * 0.5f
        val cyScreen = height * 0.5f

        // اتجاه الموجة: تنتشر من المركز للأطراف، والتحول اللي بعده بالعكس
        val outward = idx % 2 == 0

        java.util.Arrays.fill(bucketStart, 0)

        val perm = perms[idx]

        for (i in 0 until count) {
            val t = perm[i] // النقطة المقابلة لها في الشكل الجديد

            // 1) تحول الشكل: كل نقطة تروح لمقابلتها، بموجة خفيفة حسب بُعدها عن المركز
            val rad0 = min(1f, sqrt(a.x[i] * a.x[i] + a.z[i] * a.z[i]))
            val wave = if (outward) rad0 else 1f - rad0
            val dly = (0.9f * wave + 0.1f * u[i]) * MAX_DELAY
            val p = ((prog - dly) / (1f - MAX_DELAY)).coerceIn(0f, 1f)
            val e = smoother(p)
            var x = a.x[i] + (b.x[t] - a.x[i]) * e
            var y = a.y[i] + (b.y[t] - a.y[i]) * e
            var z = a.z[i] + (b.z[t] - a.z[i]) * e
            var s = 0f
            if (p > 0f && p < 1f) {
                s = sin(PI_F * p)
                // انحراف بسيط جداً عن الخط المستقيم
                x += g1[i] * SCATTER * s
                y += g2[i] * SCATTER * s
                z += g3[i] * SCATTER * s
                // دوامة خفيفة: المركز يلف أسرع (متناسقة لكل الشكل، مو عشوائية)
                val rad = sqrt(x * x + z * z)
                val ang = SWIRL * s / (0.40f + rad)
                val ca = cos(ang); val sa = sin(ang)
                val nx = x * ca + z * sa
                val nz = -x * sa + z * ca
                // تنفّس موحّد لكل النقاط
                val k = 1f + BREATH * s
                x = nx * k; z = nz * k; y *= k
            }

            // 2) تدوير الكاميرا حول Y ثم X
            val x1 = x * cy + z * sy0
            val z1 = -x * sy0 + z * cy
            val y2 = y * cp - z1 * sp
            val z2 = y * sp + z1 * cp

            // 3) إسقاط منظوري
            val zc = max(0.3f, z2 + CAM)
            val kp = f / zc
            sx[i] = cx + x1 * kp
            sy[i] = cyScreen - y2 * kp

            // 4) تصنيف: العمق + اللون + وميض
            var near = (-z2 + 1.3f) / 2.6f
            // الوميض ينتقل تدريجياً من خصائص النقطة القديمة لخصائص النقطة الجديدة
            val tw0 = if (twinkles[i]) sin(time * 3.2f + phase[i]) else 0f
            val tw1 = if (twinkles[t]) sin(time * 3.2f + phase[t]) else 0f
            near += 0.45f * (tw0 + (tw1 - tw0) * e)
            // النجوم المتحركة تشع أكثر (يصير للموجة حافة مضيئة) + لمعان عام وقت التحول
            near += 0.5f * s
            near += 0.15f * energy * sin(time * 8f + phase[i] * 3f)
            val depthBin = (near.coerceIn(0f, 0.999f) * DEPTH_BINS).toInt()
            val r3 = sqrt(x * x + y * y + z * z)
            val colorBin = ((r3 / 1.05f).coerceIn(0f, 1f) * (COLOR_BINS - 1) + 0.5f).toInt()
            val bucket = depthBin * COLOR_BINS + colorBin
            bucketOf[i] = bucket
            bucketStart[bucket + 1]++
        }

        // counting sort
        for (bk in 0 until BUCKETS) bucketStart[bk + 1] += bucketStart[bk]
        val cursor = bucketStart.copyOf(BUCKETS)
        for (i in 0 until count) {
            val pos = cursor[bucketOf[i]]++
            sorted[pos * 2] = sx[i]
            sorted[pos * 2 + 1] = sy[i]
        }
    }

    /** اسم الشكل الذي يظهر للمستخدم (يتبدل منتصف التحول) */
    fun labelAt(time: Float): String {
        val n = shapes.size
        val cycle = HOLD + MORPH
        val idx = ((time / cycle).toInt()) % n
        val local = time % cycle
        val showNext = local >= HOLD + MORPH * 0.5f
        return shapes[if (showNext) (idx + 1) % n else idx].name
    }

    // =====================================================================
    //                    مطابقة نقاط شكل بنقاط شكل آخر
    // =====================================================================
    private fun matchShapes(a: GalaxyShape, b: GalaxyShape): IntArray {
        val ia = IntArray(count) { it }
        val ib = IntArray(count) { it }
        splitMatch(a, b, ia, ib, 0, count)
        val perm = IntArray(count)
        for (k in 0 until count) perm[ia[k]] = ib[k]

        // تحسين محلي: نقاط متجاورة (حسب ترتيب ia) تتبادل أهدافها إذا قلّت المسافة
        fun d2(si: Int, ti: Int): Float {
            val dx = a.x[si] - b.x[ti]; val dy = a.y[si] - b.y[ti]; val dz = a.z[si] - b.z[ti]
            return dx * dx + dy * dy + dz * dz
        }
        repeat(3) {
            for (k in 0 until count) {
                val i = ia[k]
                for (d in 1..MATCH_WINDOW) {
                    val k2 = k + d
                    if (k2 >= count) break
                    val j = ia[k2]
                    val before = d2(i, perm[i]) + d2(j, perm[j])
                    val after = d2(i, perm[j]) + d2(j, perm[i])
                    if (after < before) {
                        val t = perm[i]; perm[i] = perm[j]; perm[j] = t
                    }
                }
            }
        }
        return perm
    }

    /** تقسيم تكراري (مثل k-d tree): نقسم الشكلين بنفس المحور وبنفس العدد ونكمل */
    private fun splitMatch(a: GalaxyShape, b: GalaxyShape, ia: IntArray, ib: IntArray, lo: Int, hi: Int) {
        val n = hi - lo
        if (n <= 1) return
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (k in lo until hi) {
            val i = ia[k]; val j = ib[k]
            minX = min(minX, min(a.x[i], b.x[j])); maxX = max(maxX, max(a.x[i], b.x[j]))
            minY = min(minY, min(a.y[i], b.y[j])); maxY = max(maxY, max(a.y[i], b.y[j]))
            minZ = min(minZ, min(a.z[i], b.z[j])); maxZ = max(maxZ, max(a.z[i], b.z[j]))
        }
        val ex = maxX - minX; val ey = maxY - minY; val ez = maxZ - minZ
        val ka: FloatArray; val kb: FloatArray
        when {
            ex >= ey && ex >= ez -> { ka = a.x; kb = b.x }
            ey >= ez -> { ka = a.y; kb = b.y }
            else -> { ka = a.z; kb = b.z }
        }
        sortRange(ia, lo, hi, ka)
        sortRange(ib, lo, hi, kb)
        val mid = lo + n / 2
        splitMatch(a, b, ia, ib, lo, mid)
        splitMatch(a, b, ia, ib, mid, hi)
    }

    private fun sortRange(idx: IntArray, lo: Int, hi: Int, key: FloatArray) {
        val sortedPart = (lo until hi).map { idx[it] }.sortedBy { key[it] }
        for (k in sortedPart.indices) idx[lo + k] = sortedPart[k]
    }

    // =====================================================================
    //                          مولدات الأشكال
    // =====================================================================
    private fun build(name: String, palette: IntArray, gen: (Int, FloatArray) -> Unit): GalaxyShape {
        val xs = FloatArray(count); val ys = FloatArray(count); val zs = FloatArray(count)
        val o = FloatArray(3)
        for (i in 0 until count) {
            gen(i, o)
            xs[i] = o[0]; ys[i] = o[1]; zs[i] = o[2]
        }
        return GalaxyShape(name, xs, ys, zs, palette)
    }

    private fun set(o: FloatArray, x: Float, y: Float, z: Float) { o[0] = x; o[1] = y; o[2] = z }

    private fun bulgeBall(i: Int, o: FloatArray, s: Float) =
        set(o, g1[i] * s, g2[i] * s * 0.6f, g3[i] * s)

    private fun spiral(i: Int, o: FloatArray, arms: Int, twist: Float, spread: Float, bulge: Float) {
        if (w[i] < bulge) { bulgeBall(i, o, 0.13f); return }
        var r = u[i].pow(0.6f)
        val arm = min((v[i] * arms).toInt(), arms - 1)
        r += g2[i] * 0.015f
        val th = arm * (TWO_PI / arms) + r * twist + g1[i] * spread * (1.1f - r * 0.6f)
        val h = g3[i] * 0.02f + g3[i] * 0.09f * kotlin.math.exp(-r * 3.5f)
        set(o, r * cos(th), h, r * sin(th))
    }

    private fun barred(i: Int, o: FloatArray) {
        val barLen = 0.36f
        val sign = if (v[i] < 0.5f) 1f else -1f
        when {
            w[i] < 0.10f -> bulgeBall(i, o, 0.12f)
            w[i] < 0.32f -> { // القضيب
                val t = u[i] * barLen
                set(o, sign * t + g1[i] * 0.02f, g3[i] * 0.03f, g2[i] * 0.045f)
            }
            else -> {         // الذراعان تبدآن من طرفَي القضيب
                val r = barLen + (1f - barLen) * u[i].pow(0.7f)
                val th = (if (sign > 0) 0f else PI_F) + (r - barLen) * 5.2f + g1[i] * 0.17f
                set(o, r * cos(th), g3[i] * 0.03f, r * sin(th))
            }
        }
    }

    private fun ring(i: Int, o: FloatArray) {
        if (w[i] < 0.38f) { bulgeBall(i, o, 0.16f); return }
        val band = if (u[i] < 0.55f) 0.52f + 0.26f * (u[i] / 0.55f)
        else 0.84f + 0.14f * ((u[i] - 0.55f) / 0.45f)
        val th = v[i] * TWO_PI
        val x = band * cos(th)
        val y = g3[i] * 0.015f
        val z = band * sin(th)
        val a = 0.5f // ميلان الحلقة
        set(o, x * cos(a) - y * sin(a), x * sin(a) + y * cos(a), z)
    }

    private fun flower(i: Int, o: FloatArray) {
        if (w[i] < 0.12f) { bulgeBall(i, o, 0.10f); return }
        val th = v[i] * TWO_PI
        val lobe = 0.5f + 0.5f * cos(5f * th)
        val r = (0.35f + 0.65f * lobe) * u[i].pow(0.55f)
        val th2 = th + r * 1.4f
        set(o, r * cos(th2), 0.25f * r * lobe + g3[i] * 0.03f, r * sin(th2))
    }

    private fun torus(i: Int, o: FloatArray) {
        val th = v[i] * TWO_PI
        val ph = w[i] * TWO_PI
        val rho = 0.27f * sqrt(u[i])
        val rm = 0.62f + rho * cos(ph)
        set(o, rm * cos(th), rho * sin(ph), rm * sin(th))
    }

    private fun sphere(i: Int, o: FloatArray) {
        val len = max(1e-4f, sqrt(g1[i] * g1[i] + g2[i] * g2[i] + g3[i] * g3[i]))
        val r = 0.95f * u[i].pow(0.42f)
        set(o, g1[i] / len * r, g2[i] / len * r, g3[i] / len * r)
    }

    // =====================================================================
    //                              أدوات
    // =====================================================================
    private fun gauss(): Float {
        val r1 = max(1e-6f, rnd.nextFloat())
        val r2 = rnd.nextFloat()
        return sqrt(-2f * ln(r1)) * cos(TWO_PI * r2)
    }

    private fun smoother(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * c * (c * (c * 6f - 15f) + 10f)
    }

    private fun samplePalette(p: IntArray, t: Float): Int =
        if (t < 0.5f) lerpColor(p[0], p[1], t * 2f) else lerpColor(p[1], p[2], (t - 0.5f) * 2f)

    private fun lerpColor(c0: Int, c1: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val a = (c0 shr shift) and 0xFF
            val b = (c1 shr shift) and 0xFF
            return (a + (b - a) * t).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
