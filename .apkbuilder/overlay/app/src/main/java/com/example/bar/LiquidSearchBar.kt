package com.example.bar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioNavigationPlatterHost
import io.github.neoruaa.glasmio.ui.LocalGlasmioNavigationPlatterHost
import kotlinx.coroutines.channels.Channel
import kotlin.math.min
import kotlin.math.roundToInt

/** الشريط مع قطرة البحث. [split] = القطرة منفصلة، و[onMerged] تُستدعى بعد ما ترجع وتلتحم. */
@Composable
fun LiquidSearchBar(
    split: Boolean,
    selectedSymbol: SfSymbol,
    backdrop: Backdrop,
    barModifier: Modifier,
    modifier: Modifier = Modifier,
    onMerged: () -> Unit,
    bar: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val host = remember { GlasmioNavigationPlatterHost() }
    val morph = remember { SearchMorph() }
    val frame = remember { mutableStateOf<DropFrame?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var originX by remember { mutableFloatStateOf(0f) }
    var originY by remember { mutableFloatStateOf(0f) }
    var measured by remember { mutableStateOf(false) }
    val signal = remember { Channel<Unit>(Channel.CONFLATED) }
    val merged by rememberUpdatedState(onMerged)

    fun publish() {
        if (!measured) return
        frame.value = dropFrame(
            morph.blobs(originX, originY, rtl), morph.smoothness(), morph.height, density.density,
        )
        host.platterHidden = !(morph.idle && morph.mode == SearchMode.Bar)
        tick++
    }

    LaunchedEffect(split, expanded, measured) {
        if (!measured) return@LaunchedEffect
        if (!split) expanded = false
        val next = when {
            !split -> SearchMode.Bar
            expanded -> SearchMode.Search
            else -> SearchMode.Split
        }
        if (!split && morph.mode == SearchMode.Bar && morph.idle) merged()
        if (next != morph.mode) {
            morph.apply(next)
            publish()
            signal.trySend(Unit)
        }
    }

    LaunchedEffect(signal) {
        for (request in signal) {
            var last = 0L
            var moving = true
            while (moving) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 1f / 60f else min((now - last) / 1e9f, 1f / 30f)
                    last = now
                    moving = morph.step(dt)
                    publish()
                }
            }
            if (morph.mode == SearchMode.Bar) merged()
        }
    }

    Box(modifier) {
        // يضع العنصر فوق جزء الزجاج المطلوب ويتحرك معه
        fun Modifier.follow(edges: () -> Pair<Edge, Edge>) = align(AbsoluteAlignment.TopLeft)
            .layout { measurable, _ ->
                val (start, end) = edges()
                val d = density.density
                val w = ((end.value - start.value).coerceAtLeast(morph.height) * d).roundToInt()
                val h = (morph.height * d).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) {
                    val left = if (rtl) originX + morph.width - end.value else originX + start.value
                    placeable.place((left * d).roundToInt(), ((originY - morph.height / 2f) * d).roundToInt())
                }
            }

        GlassDrop(frame, host, backdrop, grabbed = false)

        Box(
            barModifier.fillMaxWidth().onGloballyPositioned {
                val d = density.density
                val position = it.positionInRoot()
                originX = position.x / d
                originY = (position.y + it.size.height / 2f) / d
                morph.measure(it.size.width / d, it.size.height / d)
                measured = true
                publish()
            },
        ) {
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        tick
                        val full = constraints.maxWidth
                        val cut = ((morph.height + morph.gap) * morph.split * density.density).roundToInt()
                        val w = (full - cut).coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                        layout(full, placeable.height) {
                            // بعد الاختفاء نبعده حتى لا يستقبل اللمس
                            placeable.placeRelative(0, if (morph.expand > .5f) 10_000 else 0)
                        }
                    }
                    .graphicsLayer {
                        tick
                        alpha = 1f - smooth(morph.expand / .35f)
                    },
            ) {
                CompositionLocalProvider(LocalGlasmioNavigationPlatterHost provides host, content = bar)
            }
        }

        if (split && measured) {
            val colors = (host.materialContext ?: rememberGlassMaterialContext()).colors
            // زر التبويب الحالي بعد تقلص الشريط
            if (expanded) {
                Box(
                    Modifier.follow { tick; morph.aStart to morph.aEnd }
                        .graphicsLayer { tick; alpha = smooth((morph.expand - .5f) * 2f) }
                        .clickable(remember { MutableInteractionSource() }, null) { expanded = false }
                        .semantics { contentDescription = "رجوع للشريط" },
                    Alignment.Center,
                ) { SfIcon(selectedSymbol, null, tint = colors.accent, size = 28.dp) }
            }
            // قطرة البحث ثم حقل البحث (بدون فتح الكيبورد)
            Row(
                Modifier.follow { tick; morph.bStart to morph.bEnd }
                    .graphicsLayer { tick; alpha = smooth((morph.split - .4f) / .6f); clip = true }
                    .clickable(remember { MutableInteractionSource() }, null) { expanded = true }
                    .semantics { contentDescription = "بحث" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(with(density) { (morph.height * density.density).toDp() }), Alignment.Center) {
                    SfIcon(SfSymbol.Search, null, tint = colors.accent, size = 26.dp)
                }
                Text(
                    "بحث",
                    color = colors.accent,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.graphicsLayer { tick; alpha = smooth((morph.expand - .6f) / .4f) },
                )
            }
        }
    }
}
