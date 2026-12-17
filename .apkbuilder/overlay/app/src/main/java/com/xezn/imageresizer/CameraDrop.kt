package com.xezn.imageresizer

import android.graphics.ColorMatrixColorFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader

/* تأثير تيليجرام: أيقونة الإعدادات تتحول لدائرة وتندمج (لزج) مع قطرة بمكان الكاميرا الأمامية */
object CameraDrop {
    var scroll by mutableStateOf<ScrollState?>(null)
    var rest by mutableStateOf(Offset.Unspecified)   // مركز الأيقونة قبل السحب
    var cameraY by mutableFloatStateOf(0f)

    val distance: Float get() = (rest.y - cameraY).coerceAtLeast(1f)

    fun progress(): Float {
        val s = scroll ?: return 0f
        if (rest == Offset.Unspecified) return 0f
        return (s.value / distance).coerceIn(0f, 1f)
    }
}

private fun smooth(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

@Composable
fun CameraDropOverlay(accent: Color, iconIndex: Int) {
    val view = LocalView.current
    val ctx = LocalContext.current
    val density = LocalDensity.current

    // مكان وحجم الكاميرا من الـ display cutout، وإذا ماكو نستخدم منتصف شريط الحالة
    val insets = view.rootWindowInsets
    val cut = insets?.displayCutout?.boundingRects?.firstOrNull { it.top < view.height / 4 }
    val minR = with(density) { 13.dp.toPx() }
    val maxR = with(density) { 19.dp.toPx() }
    val camX: Float
    val camY: Float
    val camR: Float
    if (cut != null) {
        val d = minOf(cut.width(), cut.height()).toFloat()
        camX = cut.exactCenterX()
        camY = if (cut.height() > cut.width()) cut.bottom - d / 2f else cut.exactCenterY()
        camR = (d / 2f * 1.15f).coerceIn(minR, maxR)
    } else {
        camX = view.width / 2f
        camY = with(density) { 18.dp.toPx() }
        camR = minR
    }
    SideEffect { CameraDrop.cameraY = camY }

    val p = CameraDrop.progress()
    if (p <= 0f) return
    val rest = CameraDrop.rest
    val scrolled = CameraDrop.scroll?.value ?: 0

    val full = with(density) { 84.dp.toPx() }
    val side = mix(full, camR * 1.5f, smooth(0f, 1f, p))
    val x = mix(rest.x, camX, smooth(0f, 0.85f, p))
    val y = (rest.y - scrolled).coerceAtLeast(camY)
    val corner = side * mix(24f / 84f, 0.5f, smooth(0f, 0.4f, p))

    val iconColor = IconBackgrounds[iconIndex]
    val blended = lerp(accent, iconColor, 0.5f)
    val t = smooth(0.3f, 0.75f, p)
    val blobColor = lerp(iconColor, blended, t)
    val dropColor = lerp(accent, blended, t)
    val appear = smooth(0.03f, 0.35f, p)

    val goo = remember(density) {
        val r = with(density) { 9.dp.toPx() }
        // ضباب ثم عتبة على الشفافية = اندماج لزج
        val threshold = android.graphics.ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 40f, -5100f
            )
        )
        AndroidRenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(threshold),
            AndroidRenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL)
        ).asComposeRenderEffect()
    }

    Box(Modifier.fillMaxWidth().height(320.dp)) {
        Canvas(Modifier.fillMaxWidth().height(320.dp).graphicsLayer { renderEffect = goo }) {
            drawCircle(dropColor, camR * mix(0.3f, 1f, appear), Offset(camX, camY), alpha = if (appear > 0f) 1f else 0f)
            drawRoundRect(
                blobColor,
                topLeft = Offset(x - side / 2f, y - side / 2f),
                size = Size(side, side),
                cornerRadius = CornerRadius(corner)
            )
        }
        val imageAlpha = 1f - smooth(0.35f, 0.75f, p)
        if (imageAlpha > 0f) {
            // الإحداثيات مطلقة (من يسار الشاشة) حتى مع اتجاه RTL
            Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft)) {
                AppIconThumb(
                    ctx, iconIndex,
                    Modifier
                        .size(with(density) { side.toDp() })
                        .graphicsLayer {
                            alpha = imageAlpha
                            translationX = x - side / 2f
                            translationY = y - side / 2f
                            clip = true
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(corner)
                        }
                )
            }
        }
    }
}
