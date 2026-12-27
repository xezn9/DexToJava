package io.github.neoruaa.glasmio.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** ضوء يتبع الإصبع، بدون ما يأكل اللمس من الأزرار */
internal fun Modifier.touchGlow(shape: Shape): Modifier = composed {
    var point by remember { mutableStateOf(Offset.Zero) }
    var pressed by remember { mutableStateOf(false) }
    val glow = animateFloatAsState(if (pressed) 1f else 0f, label = "glow")
    clip(shape).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.firstOrNull { it.pressed }?.let { point = it.position }
                pressed = event.changes.any { it.pressed }
            }
        }
    }.drawWithContent {
        drawContent()
        if (glow.value > .01f) drawRect(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = .22f * glow.value), Color.Transparent), point, 140.dp.toPx(),
            ),
            blendMode = BlendMode.Plus,
        )
    }
}
