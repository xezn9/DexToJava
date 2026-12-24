package dev.xezn.liquidfiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import kotlinx.coroutines.launch

// منحنى الدخول من AnimationEnter: مقدار الاختفاء (1 = مخفي، 0 = ظاهر)
private const val ENTER_MS = 267
private val ENTER_CURVE = floatArrayOf(1f, 0.97f, 0.91f, 0.70f, 0.38f, 0.29f, 0.15f, 0.03f, 0f)

// منحنى الخروج من AnimationExit: تقدّم الاختفاء
private const val EXIT_MS = 200
private val EXIT_CURVE = floatArrayOf(0f, 0.30f, 0.40f, 0.71f, 0.92f, 0.94f, 1f)

private const val HIDDEN_SCALE = 1.2f
private val MAX_BLUR = 16.dp

private fun sample(curve: FloatArray, time: Float): Float {
    val x = time.coerceIn(0f, 1f) * (curve.size - 1)
    val i = x.toInt().coerceAtMost(curve.size - 2)
    return curve[i] + (curve[i + 1] - curve[i]) * (x - i)
}

/** يحرك مقدار الاختفاء (1 = مخفي، 0 = ظاهر) بمنحنيات الدخول والخروج */
private suspend fun animateHidden(start: Float, show: Boolean, set: (Float) -> Unit) {
    // نبدأ من الوضع الحالي، حتى لو انقطعت الحركة بالنص ما يقفز
    val target = if (show) 0f else 1f
    if (start == target) return
    Animatable(0f).animateTo(1f, tween(if (show) ENTER_MS else EXIT_MS, easing = LinearEasing)) {
        val left = if (show) sample(ENTER_CURVE, value) else 1f - sample(EXIT_CURVE, value)
        set(target + (start - target) * left)
    }
}

/** أيقونة تتموّه وتكبر وهي تختفي */
@Composable
private fun Glyph(hidden: Float, draw: DrawScope.() -> Unit) {
    if (hidden >= 1f) return
    Canvas(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val scale = 1f + (HIDDEN_SCALE - 1f) * hidden
                scaleX = scale
                scaleY = scale
                alpha = 1f - hidden
            }
            .blur(MAX_BLUR * hidden, BlurredEdgeTreatment.Unbounded),
        draw,
    )
}

private fun DrawScope.line(color: Color, build: Path.() -> Unit) = drawPath(
    Path().apply(build),
    color,
    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
)

/** [check] يحول سهم الرجوع إلى علامة صح بنفس حركة الزر */
@Composable
fun BackButton(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, check: Boolean = false) {
    // 1 = مخفي، 0 = ظاهر
    var hidden by remember { mutableFloatStateOf(if (visible) 0f else 1f) }
    var arrowHidden by remember { mutableFloatStateOf(if (check) 1f else 0f) }
    var checkHidden by remember { mutableFloatStateOf(if (check) 0f else 1f) }

    LaunchedEffect(visible) { animateHidden(hidden, visible) { hidden = it } }
    LaunchedEffect(check) {
        launch { animateHidden(arrowHidden, !check) { arrowHidden = it } }
        launch { animateHidden(checkHidden, check) { checkHidden = it } }
    }

    // بعد ما يختفي نشيله حتى ما يستقبل اللمس
    val gone by remember { derivedStateOf { hidden >= 1f } }
    if (!visible && gone) return

    val label = if (check) "حفظ" else "رجوع"
    Box(
        modifier.graphicsLayer {
            val scale = 1f + (HIDDEN_SCALE - 1f) * hidden
            scaleX = scale
            scaleY = scale
            alpha = 1f - hidden
        },
    ) {
        GlasmioIconButton(
            onClick = { if (visible) onClick() },
            modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
        ) {
            // الأيقونة وحدها تتموّه
            Box(Modifier.fillMaxSize().blur(MAX_BLUR * hidden, BlurredEdgeTreatment.Unbounded)) {
                Glyph(arrowHidden) {
                    val halfW = 5.dp.toPx()
                    val halfH = 10.dp.toPx()
                    line(Color.White) {
                        moveTo(center.x - halfW, center.y - halfH)
                        lineTo(center.x + halfW, center.y)
                        lineTo(center.x - halfW, center.y + halfH)
                    }
                }
                Glyph(checkHidden) {
                    line(Color(0xFF0A84FF)) {
                        moveTo(center.x - 9.dp.toPx(), center.y + 0.5.dp.toPx())
                        lineTo(center.x - 3.dp.toPx(), center.y + 6.5.dp.toPx())
                        lineTo(center.x + 9.dp.toPx(), center.y - 6.5.dp.toPx())
                    }
                }
            }
        }
    }
}
