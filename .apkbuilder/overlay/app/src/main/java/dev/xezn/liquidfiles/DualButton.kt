package dev.xezn.liquidfiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.GlassSurface
import kotlin.math.roundToInt

/** مكان الزر الثنائي بالبكسل (من يسار وأعلى الشاشة) */
class DualAnchor(val left: Float, val top: Float, val width: Float, val height: Float)

val DUAL_WIDTH = 108.dp
val DUAL_HEIGHT = 48.dp

/** معامل إبطاء الحركات: أكبر = أبطأ (1 = سرعة الفيديو الأصلي) */
const val SLOW = 2.3f

private class Curve(private vararg val v: Float) {
    fun at(t: Float): Float {
        if (t <= v[0]) return v[1]
        var i = 2
        while (i < v.size) {
            if (t <= v[i]) return v[i - 1] + (v[i + 1] - v[i - 1]) * (t - v[i - 2]) / (v[i] - v[i - 2])
            i += 2
        }
        return v[v.size - 1]
    }
}

private fun curve(vararg v: Number) = Curve(*FloatArray(v.size) { v[it].toFloat() })

// المنحنيات منقولة من EditCheckButton: L, R, H, ثم شفافية/تغبيش/حجم المحتوى
private val EXPAND = arrayOf(
    curve(0,48, 15,47, 64,44, 81,42, 101,32, 119,30, 166,30, 200,31, 216,33, 232,39, 251,42, 267,44,
      282,46, 299,48, 317,49, 332,50, 350,51, 449,51, 466,50, 500,49, 530,48),
    curve(0,180, 15,184, 64,198, 81,210, 101,250, 119,258, 150,262, 166,266, 200,269, 216,270,
      232,267, 251,264, 267,261, 282,259, 299,258, 317,256, 332,255, 350,254, 366,253,
      383,252, 433,252, 449,253, 483,254, 530,255),
    curve(0,132, 15,135, 64,139, 81,143, 101,152, 150,152, 166,151, 200,148, 216,146, 232,140,
      251,138, 267,136, 282,134, 299,132, 350,130, 433,130, 449,132),
    curve(0,0, 81,0, 101,.4f, 119,.65f, 150,.75f, 166,.75f, 200,.9f, 216,1),
    curve(0,18, 101,18, 119,12, 150,10, 166,6, 200,3, 216,1.5f, 232,0),
    curve(0,.8f, 101,.8f, 119,.92f, 150,1),
)
private val COLLAPSE = arrayOf(
    curve(0,48, 20,48, 51,46, 67,44, 84,40, 100,38, 117,36, 134,35, 151,34, 168,34, 185,35, 203,36,
      219,38, 235,40, 251,42, 269,43, 286,45, 303,46, 319,48, 359,49, 386,50, 436,50, 469,49, 520,48),
    curve(0,255, 20,254, 51,250, 67,246, 84,234, 100,228, 117,223, 134,216, 151,212, 168,206, 185,203,
      203,196, 219,192, 235,190, 251,186, 269,184, 286,182, 303,180, 319,178, 436,178, 469,180),
    curve(0,132, 20,134, 51,136, 67,139, 84,144, 100,148, 117,152, 168,152, 185,151, 203,148, 219,146,
      235,143, 251,140, 269,139, 286,136, 303,135, 319,133, 359,132, 386,131, 436,131, 469,132),
    curve(0,1, 51,1, 67,.75f, 84,.4f, 100,.12f, 117,0),
    curve(0,0, 20,1, 51,4, 67,9, 84,16, 117,20),
    curve(0,1, 51,1, 84,.86f),
)

// ترتيب القيم الناتجة
private const val LEFT = 0    // إزاحة الحافة اليسرى (0 = مكانها)
private const val WIDE = 1    // 0 دائرة، 1 زر ثنائي
private const val TALL = 2    // نسبة الارتفاع
private const val ALPHA = 3
private const val BLUR = 4
private const val SCALE = 5

private fun pose(expanded: Boolean, t: Float): FloatArray {
    val c = if (expanded) EXPAND else COLLAPSE
    return floatArrayOf(
        (c[0].at(t) - 48f) / 75f,
        (c[1].at(t) - 180f) / 75f,
        c[2].at(t) / 132f,
        c[3].at(t), c[4].at(t), c[5].at(t),
    )
}

/** النقاط الثلاث وأيقونة المستند. [left] و [width] و [cy] بالبكسل */
fun DrawScope.drawDualContent(
    doc: ImageBitmap, left: Float, cy: Float, width: Float, k: Float,
    progress: Float, alpha: Float,
) {
    val p = progress.coerceIn(0f, 1f)
    // نفس مقاس نقاط الزر الدائري
    val r = 2.dp.toPx() * k
    val gap = 6.dp.toPx() * k
    val dotX = left + width / 2f + (width * 0.232f - width / 2f) * p
    for (i in -1..1) drawCircle(Color.White.copy(alpha = alpha), r, Offset(dotX, cy + i * gap))
    if (p > 0f) drawDoc(doc, left + width * 0.778f, cy, k, alpha)
}

private fun DrawScope.drawDoc(doc: ImageBitmap, cx: Float, cy: Float, k: Float, alpha: Float) {
    // ارتفاع الأيقونة = ارتفاع النقاط الثلاث (16dp)
    val h = 16.dp.toPx() * k
    val w = h * doc.width / doc.height
    drawImage(
        doc,
        dstOffset = IntOffset((cx - w / 2f).roundToInt(), (cy - h / 2f).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = ColorFilter.tint(Color.White),
    )
}

/**
 * زر النقاط الثلاث: دائرة بالرئيسية، ويصير زر ثنائي داخل "هاتفي".
 * يثبت على حافته اليسرى، فالـ modifier لازم يحدد مكان الزاوية فقط.
 */
@Composable
fun DualButton(
    expanded: Boolean, hidden: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    // أيقونة ثانية بدل المستند، وإلها ضغطة خاصة (زر التحديث بالاستعراض)
    second: (DrawScope.(Offset, Float, Color) -> Unit)? = null,
    onSecond: (() -> Unit)? = null,
    // يربط سطح الزجاج بقائمة منبثقة حتى يتحول إلها
    surfaceModifier: Modifier = Modifier,
) {
    var value by remember { mutableStateOf(pose(expanded, 1000f)) }
    var shown by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (shown == expanded) return@LaunchedEffect
        shown = expanded
        val from = value
        val first = pose(expanded, 0f)
        val total = if (expanded) 530f else 520f
        Animatable(0f).animateTo(total, tween((total * SLOW).toInt(), easing = LinearEasing)) {
            val now = pose(expanded, this.value)
            // إذا انعكست الحركة بالنص ما يصير قفز
            val w = (1f - this.value / 120f).coerceAtLeast(0f)
            value = FloatArray(now.size) { i -> now[i] + (from[i] - first[i]) * w }
        }
    }

    val v = value
    val click by rememberUpdatedState(onClick)
    val secondClick by rememberUpdatedState(onSecond)
    val open by rememberUpdatedState(expanded)
    // على أي نص نزل الإصبع (الزر قطعة زجاج وحدة)
    var pressedSecond by remember { mutableStateOf(false) }
    val extra: Dp = DUAL_WIDTH - DUAL_HEIGHT
    val height = DUAL_HEIGHT * v[TALL]
    val width = (DUAL_HEIGHT + extra * v[WIDE] - extra * v[LEFT]).coerceAtLeast(height)
    val doc = ImageBitmap.imageResource(R.drawable.doc_list)

    Box(
        modifier
            .absoluteOffset(x = extra * v[LEFT], y = (DUAL_HEIGHT - height) / 2)
            .alpha(if (hidden) 0f else 1f),
    ) {
        GlassSurface(
            modifier = Modifier.requiredSize(width, height).then(surfaceModifier)
                // بس نقرا مكان اللمسة، بدون ما نأخذها من الزر
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pressedSecond = down.position.x > size.width / 2
                    }
                }
                .semantics { contentDescription = "المزيد" },
            shape = CircleShape,
            // نفس خصائص زر الرجوع: يرتفع ويضوي وينسحب ويا الإصبع، وينفذ من ترفع إصبعك
            onClick = {
                if (pressedSecond && secondClick != null && open) secondClick?.invoke() else click()
                pressedSecond = false
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val p = v[WIDE].coerceIn(0f, 1f)
                val x = size.width / 2f + (DUAL_WIDTH.toPx() * 0.232f - size.width / 2f) * p
                for (i in -1..1) drawCircle(Color.White, 2.dp.toPx(), Offset(x, center.y + i * 6.dp.toPx()))
            }
            // الأيقونة وحدها تتموّه وتظهر
            Canvas(Modifier.fillMaxSize().blur((v[BLUR] / 3f).coerceAtLeast(0f).dp, BlurredEdgeTreatment.Unbounded)) {
                if (v[ALPHA] > 0.01f) {
                    val x = size.width - DUAL_WIDTH.toPx() * 0.222f
                    if (second != null) second(Offset(x, center.y), v[SCALE], Color.White.copy(alpha = v[ALPHA].coerceIn(0f, 1f)))
                    else drawDoc(doc, x, center.y, v[SCALE], v[ALPHA])
                }
            }
        }
    }
}
