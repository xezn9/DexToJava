package dev.xezn.liquidfiles

import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick as semanticsClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.GlassSurface
import kotlinx.coroutines.launch

/*
 * زر الرجوع اللي يتحول إلى زر صح.
 * المنحنيات والمشغّل منقولة مثل ما هي من EditCheckButton.kt
 * (الأرقام بوحدة الفيديو: ارتفاع الزر 132).
 */

// ───────────── قنوات الانيميشن ─────────────
private const val X0 = 0     // يسار الزر
private const val X1 = 1     // يمين الزر
private const val HT = 2     // ارتفاع الزر
private const val FX = 3     // مكان زر المجلد
private const val CR = 4     // اللون
private const val CG = 5
private const val CB = 6
private const val TA = 7     // النص: شفافية / تغبيش / حجم
private const val TB = 8
private const val TS = 9
private const val KA = 10    // الصح: شفافية / تغبيش / حجم
private const val KB = 11
private const val KS = 12
private const val NECK = 13  // الجسر السائل بين الزرين
private const val TIP = 14   // رؤوس الجسر قبل ما يتصل
private const val COUNT = 15

private class CheckTrack(private vararg val v: Float) {
    fun at(t: Float): Float {
        if (t <= v[0]) return v[1]
        var i = 2
        while (i < v.size) {
            if (t <= v[i]) {
                val p = (t - v[i - 2]) / (v[i] - v[i - 2])
                return v[i - 1] + (v[i + 1] - v[i - 1]) * p
            }
            i += 2
        }
        return v[v.size - 1]
    }
}

private fun k(vararg v: Number) = CheckTrack(*FloatArray(v.size) { v[it].toFloat() })
private fun c(x: Number) = k(0, x)

private class CheckSegment(val duration: Int, private vararg val tracks: CheckTrack) {
    init { require(tracks.size == COUNT) }
    fun at(t: Float) = FloatArray(COUNT) { tracks[it].at(t) }
}

// ───────────── الحالات الثابتة ─────────────
private val RestBack = CheckSegment(
    120,
    c(48), c(180), c(132), c(292), c(31), c(31), c(31),
    c(1), c(0), c(1), c(0), c(18), c(.8f), c(0), c(0)
)
private val RestCheck = CheckSegment(
    120,
    c(48), c(180), c(132), c(216), c(255), c(61), c(129),
    c(0), c(18), c(.8f), c(1), c(0), c(1), c(0), c(0)
)

// ───────────── لمسة الإصبع ─────────────
private val PressGray = k(0, 31, 17, 43, 34, 58, 51, 68, 67, 74, 84, 76)
private val PressBack = CheckSegment(
    84,
    c(48), c(180), c(132), c(292), PressGray, PressGray, PressGray,
    k(0, 1, 17, .55f, 50, .75f, 67, 1), c(0), c(1), c(0), c(18), c(.8f), c(0), c(0)
)
private val PressCheck = CheckSegment(
    85,
    c(48), c(180), c(132), c(216), c(255),
    k(0, 61, 17, 67, 34, 77, 51, 81, 68, 85, 85, 86),
    k(0, 129, 17, 145, 34, 166, 51, 178, 68, 186, 85, 189),
    c(0), c(18), c(.8f), c(1), c(0), c(1), c(0), c(0)
)

// ───────────── تحرير ← صح ─────────────
private val ToCheck = CheckSegment(
    520,
    // L
    k(0,48, 20,48, 51,46, 67,44, 84,40, 100,38, 117,36, 134,35, 151,34, 168,34, 185,35, 203,36,
      219,38, 235,40, 251,42, 269,43, 286,45, 303,46, 319,48, 359,49, 386,50, 436,50, 469,49, 520,48),
    // R
    k(0,255, 20,254, 51,250, 67,246, 84,234, 100,228, 117,223, 134,216, 151,212, 168,206, 185,203,
      203,196, 219,192, 235,190, 251,186, 269,184, 286,182, 303,180, 319,178, 436,178, 469,180),
    // H
    k(0,132, 20,134, 51,136, 67,139, 84,144, 100,148, 117,152, 168,152, 185,151, 203,148, 219,146,
      235,143, 251,140, 269,139, 286,136, 303,135, 319,133, 359,132, 386,131, 436,131, 469,132),
    // FX
    k(0,292, 20,290, 51,284, 67,276, 84,260, 100,252, 117,245, 134,238, 151,232, 168,228, 185,224,
      203,221, 219,219, 235,217, 251,216, 269,215, 286,215, 303,214, 359,214, 386,215, 436,216),
    // CR, CG, CB
    k(0,76, 20,88, 51,117, 67,154, 84,227, 100,253, 520,255),
    k(0,76, 51,76, 84,79, 168,77, 203,77, 219,75, 251,71, 286,67, 319,65, 386,63, 469,61),
    k(0,76, 20,82, 51,91, 67,105, 84,131, 100,139, 117,146, 134,153, 168,156, 203,159, 219,154,
      251,150, 286,145, 319,138, 386,135, 469,129),
    // TA, TB, TS
    k(0,1, 51,1, 67,.75f, 84,.4f, 100,.12f, 117,0),
    k(0,0, 20,1, 51,4, 67,9, 84,16, 117,20),
    k(0,1, 51,1, 84,.86f),
    // KA, KB, KS
    k(0,0, 67,0, 84,.12f, 100,.3f, 117,.45f, 151,.65f, 168,.85f, 203,1),
    k(0,18, 100,16, 134,12, 168,7, 203,2.5f, 251,0),
    k(0,.8f, 84,.82f, 117,.9f, 168,1),
    // NECK, TIP
    c(0),
    k(0,0, 100,0, 117,7, 134,8, 151,0)
)

// ───────────── صح ← تحرير ─────────────
private val ToBack = CheckSegment(
    530,
    // L
    k(0,48, 15,47, 64,44, 81,42, 101,32, 119,30, 166,30, 200,31, 216,33, 232,39, 251,42, 267,44,
      282,46, 299,48, 317,49, 332,50, 350,51, 449,51, 466,50, 500,49, 530,48),
    // R
    k(0,180, 15,184, 64,198, 81,210, 101,250, 119,258, 150,262, 166,266, 200,269, 216,270,
      232,267, 251,264, 267,261, 282,259, 299,258, 317,256, 332,255, 350,254, 366,253,
      383,252, 433,252, 449,253, 483,254, 530,255),
    // H
    k(0,132, 15,135, 64,139, 81,143, 101,152, 150,152, 166,151, 200,148, 216,146, 232,140,
      251,138, 267,136, 282,134, 299,132, 350,130, 433,130, 449,132),
    // FX
    k(0,216, 15,218, 64,231, 81,239, 101,263, 119,275, 150,279, 166,283, 200,286, 216,287,
      232,292, 251,293, 267,294, 332,294, 350,293, 416,293, 433,292),
    // CR, CG, CB
    k(0,255, 64,255, 81,253, 101,130, 119,103, 150,83, 166,68, 200,55, 216,45, 232,36, 282,33, 350,31),
    k(0,84, 64,79, 81,73, 101,54, 119,48, 150,48, 166,44, 200,40, 216,38, 232,36, 282,33, 350,31),
    k(0,178, 64,158, 81,142, 101,79, 119,68, 150,61, 166,53, 200,47, 216,40, 232,36, 282,33, 350,31),
    // TA, TB, TS
    k(0,0, 81,0, 101,.4f, 119,.65f, 150,.75f, 166,.75f, 200,.9f, 216,1),
    k(0,18, 101,18, 119,12, 150,10, 166,6, 200,3, 216,1.5f, 232,0),
    k(0,.8f, 101,.8f, 119,.92f, 150,1),
    // KA, KB, KS
    k(0,1, 64,.85f, 81,.5f, 101,0),
    k(0,0, 15,0, 64,4, 81,10, 101,18),
    k(0,1, 64,1, 81,.9f, 101,.8f),
    // NECK, TIP
    k(0,0, 108,0, 119,14, 150,24, 166,26, 200,12, 214,0),
    k(0,0, 81,0, 101,8, 118,0)
)

// ───────────── المشغّل ─────────────
private class CheckPlayer(start: CheckSegment) {
    private var segment by mutableStateOf(start)
    private val time = Animatable(0f)
    private var from = start.at(0f)

    fun values(): FloatArray {
        val t = time.value
        val s = segment
        val now = s.at(t)
        // زر الرجوع دائرة مو زر طويل، فنشيل الزيادة بالعرض تدريجياً
        if (s === ToBack) now[X1] -= 75f * (t / 330f).coerceAtMost(1f)
        // إذا تغيرت الحالة بنص الحركة ما يصير قفز
        val w = 1f - t / 120f
        if (w > 0f) {
            val first = s.at(0f)
            for (i in 0 until COUNT) now[i] += (from[i] - first[i]) * w
        }
        return now
    }

    suspend fun play(next: CheckSegment) {
        from = values()
        time.snapTo(0f)
        segment = next
        time.animateTo(next.duration.toFloat(), tween(next.duration, easing = LinearEasing))
    }
}

/** [check] = أكو تعديل، فيصير الزر صح */
@Composable
fun SaveBackButton(check: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val player = remember { CheckPlayer(if (check) RestCheck else RestBack) }
    var shown by remember { mutableStateOf(check) }
    val scope = rememberCoroutineScope()
    val click by rememberUpdatedState(onClick)
    val checked by rememberUpdatedState(check)

    LaunchedEffect(check) {
        if (shown == check) return@LaunchedEffect
        shown = check
        player.play(if (check) ToCheck else ToBack)
    }

    val label = if (check) "حفظ" else "رجوع"
    Box(modifier, contentAlignment = Alignment.Center) {
        val v = player.values()
        val u = 48.dp / 132f
        val width = u * (v[X1] - v[X0])
        val height = u * v[HT]
        val shift = u * ((v[X0] + v[X1]) / 2f - CENTER)
        val shape = Modifier.absoluteOffset(x = shift).requiredSize(width, height)

        GlassSurface(modifier = shape, shape = CircleShape) {}

        // أخضر من يصير صح
        Box(shape.graphicsLayer { alpha = v[KA].coerceIn(0f, 1f) }.clip(CircleShape).background(Color(0xFF34C759)))

        // سهم الرجوع ياخذ مكان كلمة "تحرير"
        Canvas(Modifier.fillMaxSize().content(v, TA, TB, TS, shift)) {
            val halfW = 5.dp.toPx()
            val halfH = 10.dp.toPx()
            line(3.dp.toPx()) {
                moveTo(center.x - halfW, center.y - halfH)
                lineTo(center.x + halfW, center.y)
                lineTo(center.x - halfW, center.y + halfH)
            }
        }

        // علامة الصح بنفس مقاساتها
        Canvas(Modifier.fillMaxSize().content(v, KA, KB, KS, shift)) {
            val k = (48.dp / 132f).toPx()
            val cx = center.x
            val cy = center.y
            line(6f * k) {
                moveTo(cx - 24.5f * k, cy + 2.6f * k)
                lineTo(cx - 7.2f * k, cy + 24.4f * k)
                lineTo(cx + 23.5f * k, cy - 23.2f * k)
            }
        }

        // طبقة اللمس
        Box(
            shape.clip(CircleShape)
                .semantics {
                    contentDescription = label
                    semanticsClick { click(); true }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            val was = checked
                            val press = scope.launch { player.play(if (was) PressCheck else PressBack) }
                            tryAwaitRelease()
                            scope.launch {
                                press.join()
                                // إذا تغيرت الحالة فحركة التحول هي اللي تكمل
                                if (checked == was) player.play(if (was) RestCheck else RestBack)
                            }
                        },
                        onTap = { click() },
                    )
                },
        )
    }
}

/** مركز الزر الدائري بوحدة الفيديو */
private const val CENTER = 114f

/** الأيقونة تتحرك ويا مركز الزر مع الشفافية والتغبيش والحجم */
private fun Modifier.content(v: FloatArray, alphaI: Int, blurI: Int, scaleI: Int, shift: androidx.compose.ui.unit.Dp) =
    graphicsLayer {
        translationX = shift.toPx()
        alpha = v[alphaI].coerceIn(0f, 1f)
        scaleX = v[scaleI]
        scaleY = v[scaleI]
        val blur = v[blurI] * (48.dp / 132f).toPx()
        renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
    }

private fun DrawScope.line(width: Float, build: Path.() -> Unit) = drawPath(
    Path().apply(build),
    Color.White,
    style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round),
)

/** [⋮ | إعادة] يندمج لدائرة نقاط بمنحنيات وتوقيت ملف EditCheckButton */
@Composable
fun MergeButton(single: Boolean, onMore: () -> Unit, onReload: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(single) }
    val time = remember { Animatable(530f) }
    LaunchedEffect(single) {
        if (single == shown) return@LaunchedEffect
        time.snapTo(0f)
        shown = single
        val duration = if (single) ToCheck.duration else ToBack.duration
        time.animateTo(duration.toFloat(), tween(duration, easing = LinearEasing))
    }
    val segment = if (shown) ToCheck else ToBack
    val v = segment.at(time.value)
    val q = ((v[X1] - 180f) / 75f).coerceAtLeast(0f)
    val moving = time.value < segment.duration
    Box(modifier.size(DUAL_WIDTH, DUAL_HEIGHT)) {
        if (!moving) {
            GlassSurface(Modifier.requiredHeight(DUAL_HEIGHT).width(if (shown) DUAL_HEIGHT else DUAL_WIDTH), shape = CircleShape) {}
        }
        Canvas(Modifier.fillMaxSize()) {
            val u = DUAL_HEIGHT.toPx() / 132f
            val cy = center.y
            val r = v[HT] * u / 2f
            val a = (66f + v[X0] - 48f) * u
            val b = (66f + 165f * q) * u
            if (moving) {
                fun circle(x: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(x, cy), r)) }
                val pinch = kotlin.math.sin(Math.PI.toFloat() * q.coerceAtMost(1f)) * 30f * u
                val bridge = Path().apply {
                    moveTo(a, cy - r)
                    quadraticTo((a + b) / 2f, cy - r + 2 * pinch, b, cy - r)
                    lineTo(b, cy + r)
                    quadraticTo((a + b) / 2f, cy + r - 2 * pinch, a, cy + r)
                    close()
                }
                val ends = Path().apply { op(circle(a), circle(b), PathOperation.Union) }
                val body = Path().apply { op(ends, bridge, PathOperation.Union) }
                drawPath(body, Color(0xFF1F1F1F))
                drawPath(body, Color.White.copy(alpha = 0.14f), style = Stroke(1.dp.toPx()))
            }
            dots(Offset(DUAL_HEIGHT.toPx() / 2f + 5.dp.toPx() * q.coerceAtMost(1f), cy), 1f, Color.White)
        }
        // زر الإعادة يتموّه ويختفي مثل كلمة "تحرير"
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = v[TA].coerceIn(0f, 1f)
                val blur = v[TB] * (48.dp / 132f).toPx()
                renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
            },
        ) {
            reload(Offset(24.dp.toPx() + 55.dp.toPx() * q, center.y), v[TS], Color.White)
        }
        Box(Modifier.size(if (single) DUAL_HEIGHT else DUAL_WIDTH / 2, DUAL_HEIGHT).clickable(null, null, onClickLabel = "المزيد") { onMore() })
        if (!single) {
            Box(Modifier.offset(x = DUAL_WIDTH / 2).size(DUAL_WIDTH / 2, DUAL_HEIGHT).clickable(null, null, onClickLabel = "إعادة") { onReload() })
        }
    }
}
