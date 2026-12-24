package dev.xezn.liquidfiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop

/** ضبابية أعلى الشاشة تختفي تدريجياً من الأسفل. [height] هو الارتفاع تحت شريط الحالة. */
@Composable
fun TopBlur(height: Dp, content: @Composable () -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) { content() }
        Box(
            Modifier.fillMaxWidth().height(statusTop + height)
                .progressiveBlurBackdrop(backdrop, active = true, alpha = { 1f }, maxRadius = 16.dp)
                // تعتيم خفيف حتى يبقى العنوان والساعة واضحين
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))),
        )
    }
}
