package com.xezn.imageresizer

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * زر (×) يتحول إلى (تم) بنفس انيميشن "تحرير ⇄ صح" المقاس من الفيديو.
 * الانيميشن الأصلي: الدائرة = حالة "صح" ، والكبسولة = حالة "تحرير".
 * هنا: الدائرة = (×) ، الكبسولة = (تم). يعني (×) ← (تم) يستخدم ToEdit ، و(تم) ← (×) يستخدم ToCheck.
 * بدون زر المجلد الجانبي والجسر السائل (ما نحتاجهم هنا).
 * الأرقام بوحدات الفيديو (3 وحدات = 1dp).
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

private class DcTrack(private vararg val v: Float) {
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

private fun dk(vararg v: Number) = DcTrack(*FloatArray(v.size) { v[it].toFloat() })
private fun dc(x: Number) = dk(0, x)

private class DcSegment(val duration: Int, private vararg val tracks: DcTrack) {
    init { require(tracks.size == COUNT) }
    fun at(t: Float) = FloatArray(COUNT) { tracks[it].at(t) }
}
// ───────────── الحالات الثابتة ─────────────
private val RestEdit = DcSegment(
    120,
    dc(48), dc(255), dc(132), dc(292), dc(31), dc(31), dc(31),
    dc(1), dc(0), dc(1), dc(0), dc(18), dc(.8f), dc(0), dc(0)
)
private val RestCheck = DcSegment(
    120,
    dc(48), dc(180), dc(132), dc(216), dc(255), dc(61), dc(129),
    dc(0), dc(18), dc(.8f), dc(1), dc(0), dc(1), dc(0), dc(0)
)

// ───────────── لمسة الإصبع ─────────────
private val PressGray = dk(0, 31, 17, 43, 34, 58, 51, 68, 67, 74, 84, 76)
private val PressEdit = DcSegment(
    84,
    dc(48), dc(255), dc(132), dc(292), PressGray, PressGray, PressGray,
    dk(0, 1, 17, .55f, 50, .75f, 67, 1), dc(0), dc(1), dc(0), dc(18), dc(.8f), dc(0), dc(0)
)
private val PressCheck = DcSegment(
    85,
    dc(48), dc(180), dc(132), dc(216), dc(255),
    dk(0, 61, 17, 67, 34, 77, 51, 81, 68, 85, 85, 86),
    dk(0, 129, 17, 145, 34, 166, 51, 178, 68, 186, 85, 189),
    dc(0), dc(18), dc(.8f), dc(1), dc(0), dc(1), dc(0), dc(0)
)

// ───────────── تحرير ← صح ─────────────
private val ToCheck = DcSegment(
    520,
    // L
    dk(0,48, 20,48, 51,46, 67,44, 84,40, 100,38, 117,36, 134,35, 151,34, 168,34, 185,35, 203,36,
      219,38, 235,40, 251,42, 269,43, 286,45, 303,46, 319,48, 359,49, 386,50, 436,50, 469,49, 520,48),
    // R
    dk(0,255, 20,254, 51,250, 67,246, 84,234, 100,228, 117,223, 134,216, 151,212, 168,206, 185,203,
      203,196, 219,192, 235,190, 251,186, 269,184, 286,182, 303,180, 319,178, 436,178, 469,180),
    // H
    dk(0,132, 20,134, 51,136, 67,139, 84,144, 100,148, 117,152, 168,152, 185,151, 203,148, 219,146,
      235,143, 251,140, 269,139, 286,136, 303,135, 319,133, 359,132, 386,131, 436,131, 469,132),
    // FX
    dk(0,292, 20,290, 51,284, 67,276, 84,260, 100,252, 117,245, 134,238, 151,232, 168,228, 185,224,
      203,221, 219,219, 235,217, 251,216, 269,215, 286,215, 303,214, 359,214, 386,215, 436,216),
    // CR, CG, CB
    dk(0,76, 20,88, 51,117, 67,154, 84,227, 100,253, 520,255),
    dk(0,76, 51,76, 84,79, 168,77, 203,77, 219,75, 251,71, 286,67, 319,65, 386,63, 469,61),
    dk(0,76, 20,82, 51,91, 67,105, 84,131, 100,139, 117,146, 134,153, 168,156, 203,159, 219,154,
      251,150, 286,145, 319,138, 386,135, 469,129),
    // TA, TB, TS
    dk(0,1, 51,1, 67,.75f, 84,.4f, 100,.12f, 117,0),
    dk(0,0, 20,1, 51,4, 67,9, 84,16, 117,20),
    dk(0,1, 51,1, 84,.86f),
    // KA, KB, KS
    dk(0,0, 67,0, 84,.12f, 100,.3f, 117,.45f, 151,.65f, 168,.85f, 203,1),
    dk(0,18, 100,16, 134,12, 168,7, 203,2.5f, 251,0),
    dk(0,.8f, 84,.82f, 117,.9f, 168,1),
    // NECK, TIP
    dc(0),
    dk(0,0, 100,0, 117,7, 134,8, 151,0)
)

// ───────────── صح ← تحرير ─────────────
private val ToEdit = DcSegment(
    530,
    // L
    dk(0,48, 15,47, 64,44, 81,42, 101,32, 119,30, 166,30, 200,31, 216,33, 232,39, 251,42, 267,44,
      282,46, 299,48, 317,49, 332,50, 350,51, 449,51, 466,50, 500,49, 530,48),
    // R
    dk(0,180, 15,184, 64,198, 81,210, 101,250, 119,258, 150,262, 166,266, 200,269, 216,270,
      232,267, 251,264, 267,261, 282,259, 299,258, 317,256, 332,255, 350,254, 366,253,
      383,252, 433,252, 449,253, 483,254, 530,255),
    // H
    dk(0,132, 15,135, 64,139, 81,143, 101,152, 150,152, 166,151, 200,148, 216,146, 232,140,
      251,138, 267,136, 282,134, 299,132, 350,130, 433,130, 449,132),
    // FX
    dk(0,216, 15,218, 64,231, 81,239, 101,263, 119,275, 150,279, 166,283, 200,286, 216,287,
      232,292, 251,293, 267,294, 332,294, 350,293, 416,293, 433,292),
    // CR, CG, CB
    dk(0,255, 64,255, 81,253, 101,130, 119,103, 150,83, 166,68, 200,55, 216,45, 232,36, 282,33, 350,31),
    dk(0,84, 64,79, 81,73, 101,54, 119,48, 150,48, 166,44, 200,40, 216,38, 232,36, 282,33, 350,31),
    dk(0,178, 64,158, 81,142, 101,79, 119,68, 150,61, 166,53, 200,47, 216,40, 232,36, 282,33, 350,31),
    // TA, TB, TS
    dk(0,0, 81,0, 101,.4f, 119,.65f, 150,.75f, 166,.75f, 200,.9f, 216,1),
    dk(0,18, 101,18, 119,12, 150,10, 166,6, 200,3, 216,1.5f, 232,0),
    dk(0,.8f, 101,.8f, 119,.92f, 150,1),
    // KA, KB, KS
    dk(0,1, 64,.85f, 81,.5f, 101,0),
    dk(0,0, 15,0, 64,4, 81,10, 101,18),
    dk(0,1, 64,1, 81,.9f, 101,.8f),
    // NECK, TIP
    dk(0,0, 108,0, 119,14, 150,24, 166,26, 200,12, 214,0),
    dk(0,0, 81,0, 101,8, 118,0)
)

// ───────────── سرعة التحول ─────────────
// 1.0 = السرعة الأصلية ، 1.6 = أبطأ بـ 60% ، 2.0 = ضعف المدة. عدّل الرقم هذا بس.
private const val MORPH_SLOW = 1.6f

// ───────────── المشغّل ─────────────
private class DcPlayer(start: DcSegment) {
    private var segment by mutableStateOf(start)
    private val time = Animatable(0f)
    private var from = start.at(0f)

    fun values(): FloatArray {
        val t = time.value
        val s = segment
        val now = s.at(t)
        // إذا انضغط الزر بنص الحركة ما يصير قفز
        val w = 1f - t / 120f
        if (w > 0f) {
            val first = s.at(0f)
            for (i in 0 until COUNT) now[i] += (from[i] - first[i]) * w
        }
        return now
    }

    suspend fun play(next: DcSegment) {
        from = values()
        time.snapTo(0f)
        segment = next
        // التحول (× ⇄ تم) يتبطّأ بمعامل MORPH_SLOW، أما حركة اللمس تبقى بسرعتها الأصلية
        val slow = if (next === ToCheck || next === ToEdit) MORPH_SLOW else 1f
        val wallMs = (next.duration * slow).toInt()
        time.animateTo(next.duration.toFloat(), tween(wallMs, easing = LinearEasing))
    }
}

// أصل الرسم: الزر يبدأ من X=48 (يسار)، والارتفاع 132 وحدة
private const val OX = 48f
private const val BOX_W = 207f
private const val BOX_H = 132f
private const val CY = 100f

/**
 * زر الإغلاق (×) اللي يتحول إلى (تم) إذا صار تعديل.
 *
 * @param done false = (×) دائرة ، true = (تم) كبسولة. أي تغيير بالقيمة يشغّل الانيميشن.
 * @param closeColor لون دائرة (×)
 * @param doneColor لون كبسولة (تم)
 * @param onAction ينفذ بعد ما تخلص حركة اللمس
 */
@Composable
fun DoneCloseButton(
    done: Boolean,
    closeColor: Color,
    doneColor: Color,
    onDoneColor: Color,
    onCloseColor: Color,
    modifier: Modifier = Modifier,
    label: String = "تم",
    closeDescription: String = "إغلاق",
    onAction: () -> Unit
) {
    val player = remember { DcPlayer(if (done) RestEdit else RestCheck) }
    val scope = rememberCoroutineScope()
    val doneNow by rememberUpdatedState(done)
    val callback by rememberUpdatedState(onAction)
    val density = LocalDensity.current
    val textSize = with(density) { 16.dp.toSp() }

    // (×) ⇄ (تم): ما نشغّل الحركة أول تركيب
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(done) {
        if (first) {
            first = false
        } else {
            player.play(if (done) ToEdit else ToCheck)
        }
    }

    Box(
        modifier
            .size((BOX_W / 3f).dp, (BOX_H / 3f).dp)
            .semantics {
                role = Role.Button
                contentDescription = if (done) label else closeDescription
                onClick { callback(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pos ->
                    val u = 1.dp.toPx() / 3f
                    val v = player.values()
                    if (pos.x / u + OX !in v[X0]..v[X1]) return@detectTapGestures

                    val press = scope.launch {
                        player.play(if (doneNow) PressEdit else PressCheck)
                    }
                    val released = tryAwaitRelease()
                    scope.launch {
                        press.join()
                        if (released) callback()
                        player.play(if (doneNow) RestEdit else RestCheck)
                    }
                })
            }
    ) {
        // الأشكال
        Canvas(Modifier.fillMaxSize()) {
            val v = player.values()
            val u = 1.dp.toPx() / 3f
            scale(u, u, pivot = Offset.Zero) {
                translate(-OX, BOX_H / 2f - CY) {
                    drawButton(v, closeColor, doneColor)
                }
            }
        }

        // نص (تم)
        Box(
            Modifier.fillMaxSize().dcContent(player, TA, TB, TS, offsetY = 1.5f),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                label,
                style = TextStyle(onDoneColor, textSize, FontWeight.Bold),
                maxLines = 1
            )
        }

        // علامة (×)
        Canvas(Modifier.fillMaxSize().dcContent(player, KA, KB, KS, offsetY = 0f)) {
            val u = 1.dp.toPx() / 3f
            val cx = size.width / 2f
            val cy = size.height / 2f
            val d = 14f * u
            val path = Path().apply {
                moveTo(cx - d, cy - d); lineTo(cx + d, cy + d)
                moveTo(cx + d, cy - d); lineTo(cx - d, cy + d)
            }
            drawPath(
                path, onCloseColor,
                style = Stroke(6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/** يحرك النص أو العلامة ويا مركز الزر مع الشفافية والتغبيش */
private fun Modifier.dcContent(
    player: DcPlayer, alphaI: Int, blurI: Int, scaleI: Int, offsetY: Float
) = graphicsLayer {
    val v = player.values()
    val u = 1.dp.toPx() / 3f
    translationX = ((v[X0] + v[X1]) / 2f - OX - 0.5f) * u - size.width / 2f
    translationY = offsetY * u
    alpha = v[alphaI].coerceIn(0f, 1f)
    scaleX = v[scaleI]
    scaleY = v[scaleI]
    val blur = v[blurI] * u
    renderEffect = if (Build.VERSION.SDK_INT >= 31 && blur > 0.5f) {
        BlurEffect(blur, blur, TileMode.Decal)
    } else null
}

/**
 * قنوات اللون الأصلية تنتقل بين الوردي (دائرة) والرمادي (كبسولة)، مع تفتيح وقت اللمس.
 * نطلع منها نسبة المزج (R-G) ونستبدلها بلونينا، والتفتيح نطلعه من قناة G.
 */
private fun buttonColor(v: FloatArray, closeColor: Color, doneColor: Color): Color {
    val r = v[CR]
    val g = v[CG]
    val f = ((r - g) / 194f).coerceIn(0f, 1f) // 1 = دائرة (×) ، 0 = كبسولة (تم)
    val base = lerp(doneColor, closeColor, f)
    val baseG = 31f + 30f * f
    val lift = ((g - baseG) / (255f - baseG)).coerceIn(0f, 0.3f)
    return lerp(base, Color.White, lift)
}

private fun DrawScope.drawButton(v: FloatArray, closeColor: Color, doneColor: Color) {
    val h = v[HT]
    val topLeft = Offset(v[X0], CY - h / 2f)
    val sz = Size(v[X1] - v[X0], h)
    val radius = CornerRadius(minOf(sz.width, h) / 2f)
    drawRoundRect(buttonColor(v, closeColor, doneColor), topLeft, sz, radius)
    drawRoundRect(rim(CY - h / 2f, CY + h / 2f), topLeft, sz, radius, style = Stroke(2f))
}

private fun rim(top: Float, bottom: Float) = Brush.verticalGradient(
    0f to Color.White.copy(alpha = .22f),
    .5f to Color.White.copy(alpha = .04f),
    1f to Color.White.copy(alpha = .14f),
    startY = top, endY = bottom
)
