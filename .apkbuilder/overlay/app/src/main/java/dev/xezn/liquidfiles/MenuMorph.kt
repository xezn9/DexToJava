package dev.xezn.liquidfiles

import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.graphics.TransformOrigin
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Shader
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.GlassSurface
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// الحركة من LiquidMenuMorph.kt، مربوطة بمكان الزر الثنائي، والقائمة فارغة مؤقتاً

// ---------------------------------------------------------------------------
// Timeline constants (seconds)
// ---------------------------------------------------------------------------
private const val BUTTON_BACK_AT = 0.45f // الزر الأصلي يرجع جوه الطبقة قبل ما تنشال
private const val GOO_END = 0.30f
private const val FLAT_FADE = 0.10f      // تلاشي رسمة الدمج السائل حتى يبين الزجاج
private const val OPEN_T = 0.80f   // press -> fully settled
private const val CLOSE_T = 0.60f  // close start -> pill settled

private const val CARD_GRAY = 26f       // نفس لون الزر (أقل = أغمق)
private const val REF_W = 1080f

// re-tap tuning
private const val TAU = 0.05f             // residual decay (s)
private const val GHOST_T = 0.06f         // close -> open: the pill bud fades out in this time (s)
private const val END_FADE = 0.05f        // closing: the residual fades out before the body is removed (s)
private const val MIN_REVERSE_T = 0.118f  // opening: earlier than this the pill is still being pressed
private const val BODY_GONE_T = 0.283f    // closing: the body is removed at this time


private val REST_PILL = floatArrayOf(216f, 156f, 517f, 288f)
private val FINAL_BODY = floatArrayOf(24f, 156f, 774f, 1449f)

// ---------------------------------------------------------------------------
// Measured keyframes.  Row layout is documented above each table.
// ---------------------------------------------------------------------------

/** OPEN card bounds: [t, left, top, right, bottom] */
private val OPEN_BOX = Track(
    arrayOf(
        // FIX: the pill itself morphs into the original droplet (208 x 237 ref px) – no separate cap.
        floatArrayOf(0.084f, 232f, 163f, 498f, 292f),   // = pressed pill (same rect as OPEN_PILL @0.084)
        floatArrayOf(0.118f, 212f, 312f, 421f, 549f),   // = original droplet, exact size (same time as the video)
        floatArrayOf(0.136f, 173f, 345f, 490f, 740f),
        floatArrayOf(0.163f, 139f, 368f, 552f, 924f),
        floatArrayOf(0.176f, 111f, 373f, 607f, 1088f),
        floatArrayOf(0.217f, 66f, 337f, 693f, 1331f),
        floatArrayOf(0.252f, 39f, 269f, 746f, 1459f),
        floatArrayOf(0.268f, 30f, 238f, 763f, 1490f),
        floatArrayOf(0.295f, 21f, 190f, 781f, 1511f),
        floatArrayOf(0.318f, 18f, 173f, 785f, 1510f),
        floatArrayOf(0.334f, 17f, 153f, 787f, 1497f),
        floatArrayOf(0.352f, 18f, 148f, 786f, 1489f),
        floatArrayOf(0.369f, 19f, 145f, 785f, 1481f),
        floatArrayOf(0.385f, 20f, 145f, 783f, 1473f),
        floatArrayOf(0.404f, 20f, 145f, 781f, 1467f),
        floatArrayOf(0.418f, 21f, 146f, 779f, 1462f),
        floatArrayOf(0.438f, 22f, 147f, 778f, 1457f),
        floatArrayOf(0.453f, 23f, 149f, 777f, 1454f),
        floatArrayOf(0.469f, 23f, 150f, 776f, 1451f),
        floatArrayOf(0.486f, 24f, 151f, 775f, 1450f),
        floatArrayOf(0.504f, 24f, 153f, 774f, 1449f),
        floatArrayOf(0.519f, 24f, 154f, 774f, 1448f),
        floatArrayOf(0.553f, 25f, 155f, 773f, 1448f),
        floatArrayOf(0.587f, 25f, 156f, 773f, 1448f),
        floatArrayOf(0.654f, 25f, 156f, 773f, 1449f),
        floatArrayOf(0.738f, 24f, 156f, 774f, 1449f),
        floatArrayOf(0.800f, 24f, 156f, 774f, 1449f),
    )
)

/** OPEN corner radius (clamped to half of the smaller side): [t, radius] */
private val OPEN_R = Track(
    arrayOf(
        floatArrayOf(0.084f, 66f),      // pill radius (half height) -> droplet
        floatArrayOf(0.118f, 400f),
        floatArrayOf(0.217f, 340f),
        floatArrayOf(0.252f, 310f),
        floatArrayOf(0.268f, 274f),
        floatArrayOf(0.295f, 202f),
        floatArrayOf(0.318f, 178f),
        floatArrayOf(0.334f, 138f),
        floatArrayOf(0.385f, 98f),
        floatArrayOf(0.453f, 90f),
        floatArrayOf(0.550f, 94f),
        floatArrayOf(0.800f, 94f),
    )
)

/** OPEN menu content: [t, blurSigma, alpha, scale] (scale is about the card centre) */
private val OPEN_CONTENT = Track(
    arrayOf(
        floatArrayOf(0.118f, 28f, 0.00f, 1.100f),
        floatArrayOf(0.136f, 26f, 0.25f, 1.100f),
        floatArrayOf(0.163f, 22f, 0.40f, 1.100f),
        floatArrayOf(0.176f, 20f, 0.45f, 1.090f),
        floatArrayOf(0.217f, 13f, 0.75f, 1.080f),
        floatArrayOf(0.252f, 8f, 0.90f, 1.080f),
        floatArrayOf(0.268f, 5.5f, 0.96f, 1.075f),
        floatArrayOf(0.295f, 3.5f, 1.00f, 1.070f),
        floatArrayOf(0.318f, 2.2f, 1.00f, 1.060f),
        floatArrayOf(0.334f, 1.0f, 1.00f, 1.035f),
        floatArrayOf(0.352f, 0f, 1.00f, 1.020f),
        floatArrayOf(0.369f, 0f, 1.00f, 1.012f),
        floatArrayOf(0.385f, 0f, 1.00f, 1.010f),
        floatArrayOf(0.418f, 0f, 1.00f, 1.007f),
        floatArrayOf(0.453f, 0f, 1.00f, 1.003f),
        floatArrayOf(0.500f, 0f, 1.00f, 1.000f),
        floatArrayOf(0.800f, 0f, 1.00f, 1.000f),
    )
)

/** OPEN pill (press + squash): [t, left, top, right, bottom, gray(0..255), contentAlpha, alpha] */
private val OPEN_PILL = Track(
    arrayOf(
        floatArrayOf(0.000f, 216f, 156f, 517f, 288f, 31f, 1.00f, 1f),
        floatArrayOf(0.025f, 216f, 156f, 517f, 288f, 43f, 1.00f, 1f),
        floatArrayOf(0.040f, 216f, 156f, 517f, 288f, 60f, 0.90f, 1f),
        floatArrayOf(0.066f, 216f, 156f, 517f, 288f, 87f, 0.75f, 1f),
        floatArrayOf(0.084f, 232f, 163f, 498f, 292f, 86f, 0.45f, 1f),
        floatArrayOf(0.098f, 232f, 163f, 498f, 292f, 86f, 0.00f, 1f),   // icons are gone, body takes over at 0.084
    )
)

/** CLOSE card bounds: [t, left, top, right, bottom] */
private val CLOSE_BOX = Track(
    arrayOf(
        floatArrayOf(0.000f, 24f, 156f, 774f, 1449f),
        floatArrayOf(0.016f, 29f, 203f, 764f, 1460f),
        floatArrayOf(0.032f, 42f, 276f, 739f, 1442f),
        floatArrayOf(0.066f, 61f, 332f, 704f, 1375f),
        floatArrayOf(0.082f, 81f, 364f, 664f, 1271f),
        floatArrayOf(0.100f, 126f, 370f, 578f, 1016f),
        floatArrayOf(0.132f, 167f, 330f, 498f, 769f),
        floatArrayOf(0.150f, 185f, 300f, 463f, 663f),
        floatArrayOf(0.166f, 201f, 268f, 432f, 572f),
        floatArrayOf(0.184f, 216f, 236f, 405f, 495f),
        floatArrayOf(0.216f, 238f, 200f, 364f, 381f),
        floatArrayOf(0.234f, 248f, 175f, 345f, 340f),
        floatArrayOf(0.267f, 262f, 150f, 332f, 290f),
        floatArrayOf(0.283f, 281f, 150f, 313f, 262f),   // FIX: tail is fully inside the pill before it is removed (no pop)
    )
)

/** CLOSE corner radius: [t, radius] (clamped to half of the smaller side) */
private val CLOSE_R = Track(
    arrayOf(
        floatArrayOf(0.000f, 94f),
        floatArrayOf(0.016f, 110f),
        floatArrayOf(0.032f, 150f),
        floatArrayOf(0.066f, 230f),
        floatArrayOf(0.082f, 400f),
    )
)

/** CLOSE menu content: [t, blurSigma, alpha, scale] */
private val CLOSE_CONTENT = Track(
    arrayOf(
        floatArrayOf(0.000f, 0.0f, 1.00f, 1.000f),
        floatArrayOf(0.016f, 0.5f, 1.00f, 0.985f),
        floatArrayOf(0.032f, 4.0f, 0.92f, 0.970f),
        floatArrayOf(0.066f, 9.0f, 0.60f, 0.950f),
        floatArrayOf(0.082f, 13f, 0.35f, 0.940f),
        floatArrayOf(0.100f, 16f, 0.12f, 0.930f),
        floatArrayOf(0.120f, 18f, 0.00f, 0.920f),
    )
)

/**
 * CLOSE pill blob that re-forms + overshoots: [t, left, top, right, bottom, alpha]
 * FIX: rows up to 0.267 were re-fitted against the ORIGINAL video frame by frame (goo simulation,
 * IoU ~0.97): the bud is born as a ROUND bud of 70 x 78 ref px (not a flat 97 x 55 pill) and
 * grows into the pill the same way the original does.
 */
private val CLOSE_PILL = Track(
    arrayOf(
        floatArrayOf(0.110f, 323f, 230f, 363f, 270f, 0f),
        floatArrayOf(0.118f, 308f, 209f, 378f, 287f, 1f),   // original bud size, exact
        floatArrayOf(0.132f, 308f, 209f, 378f, 287f, 1f),
        floatArrayOf(0.150f, 277f, 178f, 414f, 306f, 1f),
        floatArrayOf(0.166f, 262f, 160f, 435f, 283f, 1f),
        floatArrayOf(0.184f, 250f, 150f, 454f, 269f, 1f),
        floatArrayOf(0.216f, 234f, 137f, 482f, 261f, 1f),
        floatArrayOf(0.234f, 229f, 134f, 490f, 260f, 1f),
        floatArrayOf(0.267f, 221f, 134f, 504f, 263f, 1f),
        floatArrayOf(0.283f, 221f, 136f, 510f, 273f, 1f),
        floatArrayOf(0.300f, 219f, 138f, 514f, 270f, 1f),
        floatArrayOf(0.316f, 217f, 140f, 516f, 272f, 1f),
        floatArrayOf(0.334f, 216f, 142f, 518f, 275f, 1f),
        floatArrayOf(0.350f, 215f, 144f, 520f, 277f, 1f),
        floatArrayOf(0.367f, 215f, 146f, 520f, 280f, 1f),
        floatArrayOf(0.384f, 215f, 147f, 521f, 281f, 1f),
        floatArrayOf(0.403f, 214f, 149f, 521f, 283f, 1f),
        floatArrayOf(0.417f, 214f, 150f, 521f, 284f, 1f),
        floatArrayOf(0.503f, 215f, 155f, 520f, 288f, 1f),
        floatArrayOf(0.570f, 216f, 156f, 517f, 288f, 1f),
    )
)

/** CLOSE pill icons alpha (dots + share): [t, alpha] – measured from the original (fades in 0.17 -> 0.27) */
private val CLOSE_PILL_CONTENT = Track(
    arrayOf(
        floatArrayOf(0.000f, 0.00f),
        floatArrayOf(0.150f, 0.00f),
        floatArrayOf(0.166f, 0.20f),
        floatArrayOf(0.184f, 0.50f),
        floatArrayOf(0.216f, 0.86f),
        floatArrayOf(0.234f, 0.92f),
        floatArrayOf(0.267f, 1.00f),
        floatArrayOf(0.600f, 1.00f),
    )
)

// ---------------------------------------------------------------------------
// Frame evaluation
// ---------------------------------------------------------------------------

private enum class Phase { Closed, Opening, Open, Closing }

private class Frame(
    var body: FloatArray?,      // l, t, r, b (reference px)
    var bodyR: Float,
    var bodyGray: Float,        // body colour 0..255 (the pressed pill is brighter while it morphs into the droplet)
    var pill: FloatArray?,      // l, t, r, b  (also the anchor of the pill icons)
    var pillShape: Boolean,     // draw the pill rect itself? (false while it is morphing as the body)
    var pillGray: Float,
    var pillContent: Float,
    var pillAlpha: Float,
    var iconFixed: Boolean,     // closing: icons keep a FIXED x / size (like the original) and only follow the pill's y
    var menu: FloatArray?,      // sigma, alpha, scale
    var goo: Boolean,
    var rim: Float,
)

/** What the user saw at the instant of a re-tap minus the first frame of the new motion; it decays. */
private class Residual(
    val v: FloatArray,   // l, t, r, b, radius, sigma, alpha, scale, rim
    val start: Float,    // clock value of the new motion when it started
)

/** The pill bud that was on screen when a closing card is turned back into an opening one. */
private class Ghost(val rect: FloatArray, val content: Float, val alpha: Float, val start: Float)

private val DEF_CLOSE_CONTENT = floatArrayOf(18f, 0f, 0.92f)
private val DEF_OPEN_CONTENT = floatArrayOf(28f, 0f, 1.10f)

private fun smooth01(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun clampR(r: Float, b: FloatArray) = min(r, min(b[2] - b[0], b[3] - b[1]) / 2f)

private fun frameFor(phase: Phase, t: Float): Frame = when (phase) {
    Phase.Closed -> Frame(null, 0f, 31f, REST_PILL, true, 31f, 1f, 1f, false, null, false, 1f)

    Phase.Open -> Frame(FINAL_BODY, 94f, 31f, null, false, 31f, 0f, 0f, false, floatArrayOf(0f, 1f, 1f), false, 1f)

    Phase.Opening -> {
        val p = OPEN_PILL.eval(t)
        // FIX: from t = 0.084 the pill IS the body (it morphs pill -> droplet), so there is no cap on top.
        val morph = t >= 0.084f
        val body = if (morph) OPEN_BOX.eval(t) else null
        Frame(
            body = body,
            bodyR = body?.let { clampR(OPEN_R.eval(t)[0], it) } ?: 0f,
            bodyGray = 31f,
            pill = when {
                !morph -> floatArrayOf(p[0], p[1], p[2], p[3])
                t < 0.098f -> body            // only anchors the fading icons
                else -> null
            },
            pillShape = !morph,
            pillGray = 31f,
            pillContent = p[5],
            pillAlpha = p[6],
            iconFixed = false,
            menu = if (t >= 0.118f) OPEN_CONTENT.eval(t) else null,
            goo = false,
            rim = 1f,
        )
    }

    Phase.Closing -> {
        // FIX: the tail is removed only once it is fully inside the pill (0.283) – no pop.
        val body = if (t < 0.283f) CLOSE_BOX.eval(t) else null
        val pillV = if (t >= 0.110f) CLOSE_PILL.eval(t) else null
        val goo = t in 0.09f..0.30f
        // FIX: the glass rim fades out before the merge and fades back in after it (it used to pop on/off).
        val rim = if (t < 0.283f) (1f - (t - 0.07f) / 0.03f).coerceIn(0f, 1f)
        else smooth01((t - 0.283f) / 0.12f)
        Frame(
            body = body,
            bodyR = body?.let { clampR(CLOSE_R.eval(t)[0], it) } ?: 0f,
            bodyGray = 31f,
            pill = pillV?.let { floatArrayOf(it[0], it[1], it[2], it[3]) },
            pillShape = true,
            pillGray = 31f,
            pillContent = CLOSE_PILL_CONTENT.eval(t)[0],
            pillAlpha = pillV?.get(4) ?: 0f,
            iconFixed = true,
            menu = if (t < 0.12f) CLOSE_CONTENT.eval(t) else null,
            goo = goo,
            rim = rim,
        )
    }
}

/** Time on [track] in [lo, hi] whose card bounds are closest to [target] (l, t, r, b). */
private fun bestMatch(track: Track, lo: Float, hi: Float, target: FloatArray): Float {
    var best = lo
    var bestD = Float.MAX_VALUE
    var t = lo
    while (t <= hi) {
        val b = track.eval(t)
        var d = 0f
        for (i in 0..3) {
            val e = b[i] - target[i]
            d += e * e
        }
        if (d < bestD) {
            bestD = d
            best = t
        }
        t += 0.002f
    }
    return best
}

private fun makeResidual(now: Frame, newPhase: Phase, t0: Float): Residual {
    val base = frameFor(newPhase, t0)
    val nb = now.body ?: floatArrayOf(0f, 0f, 0f, 0f)
    val bb = base.body ?: nb
    val closing = newPhase == Phase.Closing
    val bm = base.menu ?: (if (closing) DEF_CLOSE_CONTENT else DEF_OPEN_CONTENT)
    val nm = now.menu ?: (if (closing) DEF_OPEN_CONTENT else DEF_CLOSE_CONTENT)
    return Residual(
        floatArrayOf(
            nb[0] - bb[0], nb[1] - bb[1], nb[2] - bb[2], nb[3] - bb[3],
            now.bodyR - base.bodyR,
            nm[0] - bm[0], nm[1] - bm[1], nm[2] - bm[2],
            now.rim - base.rim,
        ),
        t0,
    )
}

/** Adds the decaying residual (re-tap continuity) and the fading pill bud to [fr]. */
private fun applyOverlay(fr: Frame, phase: Phase, t: Float, res: Residual?, ghost: Ghost?) {
    if (res != null && (phase == Phase.Opening || phase == Phase.Closing)) {
        val end = if (phase == Phase.Closing) smooth01((BODY_GONE_T - t) / END_FADE) else 1f
        val k = exp(-(t - res.start).coerceAtLeast(0f) / TAU) * end
        val r = res.v
        fr.body?.let { b ->
            val nb = FloatArray(4) { b[it] + r[it] * k }
            fr.body = nb
            fr.bodyR = clampR(fr.bodyR + r[4] * k, nb)
        }
        val base = fr.menu ?: (if (phase == Phase.Closing) DEF_CLOSE_CONTENT else DEF_OPEN_CONTENT)
        val sigma = (base[0] + r[5] * k).coerceAtLeast(0f)
        val alpha = (base[1] + r[6] * k).coerceIn(0f, 1f)
        val scale = base[2] + r[7] * k
        fr.menu = if (alpha > 0.003f && fr.body != null) floatArrayOf(sigma, alpha, scale) else null
        fr.rim = (fr.rim + r[8] * k).coerceIn(0f, 1f)
    }
    if (ghost != null && phase == Phase.Opening) {
        val g = ((t - ghost.start) / GHOST_T).coerceIn(0f, 1f)
        if (g < 1f) {
            fr.pill = ghost.rect
            fr.pillShape = true
            fr.pillGray = 31f
            fr.pillAlpha = ghost.alpha * (1f - g)
            fr.pillContent = ghost.content * (1f - g)
            fr.iconFixed = true
            fr.goo = true
        }
    }
}

/**
 * Monotone cubic Hermite (Fritsch-Carlson / PCHIP) over irregular time stamps.
 * Row = [t, v0, v1, ...]. Keeps the measured overshoot without adding new ones.
 */
private class Track(rows: Array<FloatArray>) {
    private val n = rows.size
    private val ch = rows[0].size - 1
    private val ts = FloatArray(n) { rows[it][0] }
    private val vs = Array(ch) { c -> FloatArray(n) { rows[it][c + 1] } }
    private val ms = Array(ch) { c -> tangents(vs[c]) }

    private fun tangents(v: FloatArray): FloatArray {
        if (n == 1) return FloatArray(1)
        val d = FloatArray(n - 1) { (v[it + 1] - v[it]) / (ts[it + 1] - ts[it]) }
        val s = FloatArray(n)
        s[0] = d[0]
        s[n - 1] = d[n - 2]
        for (i in 1 until n - 1) {
            s[i] = if (d[i - 1] * d[i] <= 0f) {
                0f
            } else {
                val h0 = ts[i] - ts[i - 1]
                val h1 = ts[i + 1] - ts[i]
                val w1 = 2f * h1 + h0
                val w2 = h1 + 2f * h0
                (w1 + w2) / (w1 / d[i - 1] + w2 / d[i])
            }
        }
        return s
    }

    fun eval(t: Float): FloatArray {
        val out = FloatArray(ch)
        if (t <= ts[0]) {
            for (c in 0 until ch) out[c] = vs[c][0]
            return out
        }
        if (t >= ts[n - 1]) {
            for (c in 0 until ch) out[c] = vs[c][n - 1]
            return out
        }
        var i = 0
        while (t > ts[i + 1]) i++
        val h = ts[i + 1] - ts[i]
        val x = (t - ts[i]) / h
        val x2 = x * x
        val x3 = x2 * x
        val h00 = 2f * x3 - 3f * x2 + 1f
        val h10 = x3 - 2f * x2 + x
        val h01 = -2f * x3 + 3f * x2
        val h11 = x3 - x2
        for (c in 0 until ch) {
            out[c] = h00 * vs[c][i] + h10 * h * ms[c][i] + h01 * vs[c][i + 1] + h11 * h * ms[c][i + 1]
        }
        return out
    }
}

/** Blur -> alpha threshold = metaball ("gooey") merge between the card and the pill. */
internal fun gooEffect(blurPx: Float): RenderEffect {
    val blur = android.graphics.RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL)
    val m = ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            // threshold = 0.5 -> an isolated shape keeps its exact size (the old 9/22 threshold swelled it by ~2px
            // and it "jumped" back when the filter was switched off = the little shake of the button)
            0f, 0f, 0f, 22f, -11f * 255f,
        )
    )
    return android.graphics.RenderEffect
        .createColorFilterEffect(ColorMatrixColorFilter(m), blur)
        .asComposeRenderEffect()
}

/**
 * طبقة القائمة فوق الشاشة كلها.
 * [anchor] مكان الزر بالبكسل، و [openRequest] يزيد مع كل ضغطة على الزر.
 */
@Composable
fun MenuMorph(anchor: DualAnchor, openRequest: Int,
    menuHeight: androidx.compose.ui.unit.Dp? = null,
    hidePill: Boolean = false,
    pillIcons: (androidx.compose.ui.graphics.drawscope.DrawScope.(Float, Float, Float, Float, Float) -> Unit)? = null,
    items: (@Composable (close: () -> Unit) -> Unit)? = null,
    onRunning: (Boolean) -> Unit = {},
    /** القائمة تنفتح لفوق (لزر أسفل الشاشة) */
    openUp: Boolean = false,
    /** القائمة تصطف ويا الحافة اليمنى للزر */
    alignRight: Boolean = false,
    onActive: (Boolean) -> Unit,
) {
    var phase by remember { mutableStateOf(Phase.Closed) }
    val clock = remember { Animatable(0f) }
    var residual by remember { mutableStateOf<Residual?>(null) }
    var ghost by remember { mutableStateOf<Ghost?>(null) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }

    /** The frame that is on screen right now (track + re-tap residual + fading bud). */
    fun currentFrame(): Frame {
        val f = frameFor(phase, clock.value)
        applyOverlay(f, phase, clock.value, residual, ghost)
        return f
    }

    /** Plays [newPhase] from clock time [t0]. A running animation is cancelled by snapTo. */
    fun start(newPhase: Phase, t0: Float, res: Residual?, gh: Ghost?) {
        job?.cancel()
        job = scope.launch {
            clock.snapTo(t0)                       // reset first, then switch phase (no stale frame)
            residual = res
            ghost = gh
            phase = newPhase
            val total = if (newPhase == Phase.Opening) OPEN_T else CLOSE_T
            val ms = ((total - t0) * 1000f * SLOW).toInt()
            if (ms > 0) clock.animateTo(total, tween(ms, easing = LinearEasing))
            phase = if (newPhase == Phase.Opening) Phase.Open else Phase.Closed
            residual = null
            ghost = null
        }
    }

    /** One tap on the pill / the scrim. Works in every phase, also in the middle of an animation. */
    fun tap() {
        when (phase) {
            Phase.Closed -> start(Phase.Opening, 0f, null, null)
            Phase.Open -> start(Phase.Closing, 0f, null, null)
            Phase.Opening -> {
                if (clock.value < MIN_REVERSE_T) return
                val now = currentFrame()
                val nb = now.body ?: return
                val tc = bestMatch(CLOSE_BOX, 0f, BODY_GONE_T, nb)
                start(Phase.Closing, tc, makeResidual(now, Phase.Closing, tc), null)
            }
            Phase.Closing -> {
                val now = currentFrame()
                val nb = now.body
                if (nb == null) {
                    // only the pill is left (settling): a plain, fresh opening
                    start(Phase.Opening, 0f, null, null)
                } else {
                    val to = bestMatch(OPEN_BOX, MIN_REVERSE_T, 0.30f, nb)
                    val p = now.pill
                    val bud = if (p != null && now.pillAlpha > 0.01f) {
                        Ghost(p.copyOf(), now.pillContent, now.pillAlpha, to)
                    } else {
                        null
                    }
                    start(Phase.Opening, to, makeResidual(now, Phase.Opening, to), bud)
                }
            }
        }
    }

    val seen = remember { mutableIntStateOf(openRequest) }
    LaunchedEffect(openRequest) {
        if (openRequest != seen.intValue) {
            seen.intValue = openRequest
            tap()
        }
    }
    val active = phase != Phase.Closed
    // الطبقة ترسم نفس زجاج الزر، فالتبديل بينهم ما يبين
    val now = clock.value
    val buttonHidden = when (phase) {
        Phase.Closed -> false
        Phase.Opening, Phase.Open -> true
        Phase.Closing -> now < BUTTON_BACK_AT
    }
    SideEffect {
        onActive(buttonHidden)
        onRunning(active)
    }
    if (!active) return
    // زر الرجوع يسدها أثناء الفتح أو وهي مفتوحة
    BackHandler { if (phase != Phase.Closing) tap() }

    val doc = ImageBitmap.imageResource(R.drawable.doc_list)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val u = constraints.maxWidth / REF_W
            val fr = currentFrame()
            val ratio = menuHeight?.let { with(LocalDensity.current) { it.toPx() } / u / 1293f } ?: 1f
            val goo = remember(u) { gooEffect(9f * u) }

            // أبعاد الزر بوحدات الفيديو
            val aw = anchor.width / u
            val ah = anchor.height / u
            val acx = anchor.left / u + aw / 2f
            val acy = anchor.top / u + ah / 2f
            val sx = aw / 301f
            val sy = ah / 132f

            // مسار الإغلاق مقاس على الزر العريض، فالدائرة تحتاج ضبط حتى تندمج من وسطها
            val closingCircle = phase == Phase.Closing && anchor.width < anchor.height * 1.5f

            fun mapPill(p: FloatArray): FloatArray {
                // البرعم الصغير يبقى مدوّر، مو رفيع
                val q = ((p[2] - p[0] - 70f) / 231f).coerceIn(0f, 1f)
                val px = if (closingCircle) sy + (sx - sy) * q else sx
                val cx = acx + ((p[0] + p[2]) / 2f - 366.5f) * sx
                val cy = acy + ((p[1] + p[3]) / 2f - 222f) * sy
                val hw = (p[2] - p[0]) * px / 2f
                val hh = (p[3] - p[1]) * sy / 2f
                return floatArrayOf(cx - hw, cy - hh, cx + hw, cy + hh)
            }

            // الكارت يبدأ بمقاس الزر وينتهي مصفوف ويا حافته اليسرى
            fun mapBody(b: FloatArray): FloatArray {
                val k = ((b[3] - b[1] - 129f) / (1293f - 129f)).coerceIn(0f, 1f)
                fun mix(a: Float, c: Float) = a + (c - a) * k
                // القطرة تاخذ عرضها الطبيعي بسرعة حتى لو الزر دائرة
                val grow = ((b[3] - b[1] - 129f) / 110f).coerceIn(0f, 1f)
                // كل ما تصغر القطرة تنسحب لمنتصف الزر الدائري وتضيق ويا عرضه
                val pull = if (closingCircle) ((b[3] - b[1] - 129f) / 700f).coerceIn(0f, 1f) else 1f
                val free = (b[0] + b[2]) / 2f + mix(acx - 366.5f, anchor.left / u - 24f)
                val cx = acx + (free - acx) * pull
                val cy = (b[1] + b[3]) / 2f + mix(acy - 222f, anchor.top / u - 156f)
                val wide = if (closingCircle) pull else grow
                val hw = (b[2] - b[0]) * (sx + (1f - sx) * wide) / 2f
                val hh = (b[3] - b[1]) * (sy + (1f - sy) * grow) / 2f
                if (menuHeight != null) {
                    // قائمة قصيرة: القطرة تنزل وترجع بنفس مسار ومقاس الأصل، بس التمدد الجوّاها هو اللي يقصر
                    val drop = 237f
                    val top = cy - hh
                    var h = 2f * hh
                    if (h > drop) h = drop + (h - drop) * (1293f * ratio - drop) / (1293f - drop)
                    return floatArrayOf(cx - hw, top, cx + hw, top + h)
                }
                return floatArrayOf(cx - hw, cy - hh, cx + hw, cy + hh)
            }

            // نعكس الشكل حوالين مركز الزر، فنفس الحركة المقاسة تشتغل لفوق أو لليمين
            fun flip(r: FloatArray) = floatArrayOf(
                if (alignRight) 2f * acx - r[2] else r[0],
                if (openUp) 2f * acy - r[3] else r[1],
                if (alignRight) 2f * acx - r[0] else r[2],
                if (openUp) 2f * acy - r[1] else r[3],
            )
            val pill = if (hidePill && phase == Phase.Closing) null else fr.pill?.let { flip(mapPill(it)) }
            val card = fr.body?.let { flip(mapBody(it)) }

            // الدمج السائل ما ينرسم بالزجاج، فبس وقته نستخدم رسمة صلبة
            val flat = when {
                fr.goo -> 1f
                phase == Phase.Closing && now > GOO_END -> (1f - (now - GOO_END) / FLAT_FADE).coerceIn(0f, 1f)
                else -> 0f
            }
            if (flat < 1f && pill != null && fr.pillShape) GlassShape(pill, u, CircleShape)

            // الزر + الكارت (فلتر الدمج السائل وقت الإغلاق)
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    if (fr.goo) renderEffect = goo
                }
            ) {
                fun shape(b: FloatArray, r: Float, color: Color) = drawRoundRect(
                    color, Offset(b[0] * u, b[1] * u),
                    Size((b[2] - b[0]) * u, (b[3] - b[1]) * u), CornerRadius(r * u),
                )
                if (flat > 0f && pill != null && fr.pillShape) {
                    val g = fr.pillGray / 255f
                    shape(pill, min(pill[2] - pill[0], pill[3] - pill[1]) / 2f, Color(g, g, g, fr.pillAlpha * flat))
                }
                if (card != null) {
                    val open = ((card[3] - card[1] - ah) / (1293f * ratio - ah)).coerceIn(0f, 1f)
                    val g = (fr.bodyGray + (CARD_GRAY - fr.bodyGray) * open) / 255f
                    shape(card, clampR(fr.bodyR, card), Color(g, g, g))
                }
            }

            Canvas(Modifier.fillMaxSize()) {
                // النقاط والأيقونة
                if (pill != null && fr.pillContent > 0.01f) {
                    val k = if (fr.iconFixed) 0.7f + 0.3f * fr.pillContent else (pill[2] - pill[0]) / aw
                    val cx = (if (fr.iconFixed) acx else (pill[0] + pill[2]) / 2f) * u
                    val cy = (pill[1] + pill[3]) / 2f * u
                    if (pillIcons != null) pillIcons(cx - anchor.width * k / 2f, cy, anchor.width * k, k, fr.pillContent * fr.pillAlpha)
                    else drawDualContent(
                        doc, cx - anchor.width * k / 2f, cy, anchor.width * k, k,
                        progress = if (anchor.width > anchor.height * 1.5f) 1f else 0f, alpha = fr.pillContent * fr.pillAlpha,
                    )
                }
                // الحافة الزجاجية
                fun rim(b: FloatArray, r: Float, a: Float) = drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.20f * a), Color.White.copy(alpha = 0.05f * a)),
                        startY = b[1] * u, endY = b[3] * u,
                    ),
                    Offset(b[0] * u, b[1] * u), Size((b[2] - b[0]) * u, (b[3] - b[1]) * u),
                    CornerRadius(r * u), style = Stroke(2.5f * u),
                )
                if (fr.rim > 0.01f) {
                    if (pill != null && fr.pillShape) {
                        rim(pill, min(pill[2] - pill[0], pill[3] - pill[1]) / 2f, fr.pillAlpha * fr.rim * flat)
                    }
                    if (card != null) rim(card, clampR(fr.bodyR, card), fr.rim)
                }
            }

            // اللمس: الطبقة تبلع الضغطات حتى ما توصل للملفات
            val phaseNow by rememberUpdatedState(phase)
            Box(
                Modifier.fillMaxSize().pointerInput(u, anchor.width, anchor.left, anchor.top) {
                    val slack = 12.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val up = waitForUpOrCancellation()
                        val pos = down.position
                        val menuW = 750f * u
                        val menuH = 1293f * ratio * u
                        val cardLeft = if (alignRight) anchor.left + anchor.width - menuW else anchor.left
                        val cardTop = if (openUp) anchor.top + anchor.height - menuH else anchor.top
                        val insideCard = pos.x in cardLeft..(cardLeft + menuW) && pos.y in cardTop..(cardTop + menuH)
                        // الضغط على مكان الزر يشتغل بأي لحظة ويعكس الحركة، مثل الملف الأصلي
                        val onButton = pos.x in (anchor.left - slack)..(anchor.left + anchor.width + slack) &&
                            pos.y in (anchor.top - slack)..(anchor.top + anchor.height + slack)
// مثل الأصلي: أثناء الفتح أي ضغطة تسدها من نفس النقطة،
                        // وأثناء الإغلاق الضغط برّه ما يعيد فتحها
                        val outside = phaseNow == Phase.Opening || (phaseNow == Phase.Open && !insideCard)
                        if (up != null && (onButton || outside)) tap()
                    }
                }
            )
            val content = fr.menu
            if (items != null && menuHeight != null && card != null && content != null) {
                val d = LocalDensity.current
                Box(
                    Modifier.absoluteOffset { IntOffset((card[0] * u).roundToInt(), (card[1] * u).roundToInt()) }
                        .requiredSize(
                            with(d) { ((card[2] - card[0]) * u).coerceAtLeast(0f).toDp() },
                            with(d) { ((card[3] - card[1]) * u).coerceAtLeast(0f).toDp() },
                        )
                        .clip(RoundedCornerShape(with(d) { (clampR(fr.bodyR, card) * u).toDp() })),
                ) {
                    Box(
                        Modifier.wrapContentSize(Alignment.Center, unbounded = true)
                            .requiredSize(with(d) { (750f * u).toDp() }, menuHeight)
                            .graphicsLayer {
                                scaleX = content[2]
                                scaleY = content[2]
                                alpha = content[1]
                                val blur = content[0] * u
                                renderEffect = if (content[0] > 0.3f) androidx.compose.ui.graphics.BlurEffect(
                                    blur, blur, androidx.compose.ui.graphics.TileMode.Decal,
                                ) else null
                            },
                    ) { items { if (phase != Phase.Closing) tap() } }
                }
            }
            // القائمة المفتوحة لفوق تغطي مكان الزر، فنخلي الضغط عليه فوق العناصر حتى التكرار السريع ما يختار عنصر
            if (openUp) {
                val d = LocalDensity.current
                Box(
                    Modifier.absoluteOffset { IntOffset(anchor.left.roundToInt(), anchor.top.roundToInt()) }
                        .requiredSize(with(d) { anchor.width.toDp() }, with(d) { anchor.height.toDp() })
                        .pointerInput(Unit) { detectTapGestures { tap() } },
                )
            }
        }
    }
}


/** سطح زجاج بنفس إعدادات الزر، على المستطيل [b] (بوحدات الفيديو) */
@Composable
private fun GlassShape(b: FloatArray, u: Float, shape: Shape) {
    val size = with(LocalDensity.current) {
        DpSize(((b[2] - b[0]) * u).coerceAtLeast(0f).toDp(), ((b[3] - b[1]) * u).coerceAtLeast(0f).toDp())
    }
    GlassSurface(
        modifier = Modifier
            .absoluteOffset { IntOffset((b[0] * u).roundToInt(), (b[1] * u).roundToInt()) }
            .requiredSize(size),
        shape = shape,
    ) {}
}
