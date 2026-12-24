package dev.xezn.liquidfiles

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.LiquidContactCapsule
import io.github.neoruaa.glasmio.glass.NavigationGlassUnionShape
import io.github.neoruaa.glasmio.glass.navigationGlassBackground
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioNavigationPlatterHost
import io.github.neoruaa.glasmio.ui.LocalGlasmioNavigationPlatterHost
import kotlinx.coroutines.channels.Channel
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** لقطة إطار واحد من القطرة بالبكسل. */
internal class DropFrame(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val shape: Shape,
)

internal fun dropFrame(blobs: List<Blob>, smoothness: Float, barHeight: Float, density: Float): DropFrame {
    val pad = smoothness / 4f + 3f
    val left = floor((blobs.minOf { it.cx - it.w / 2f } - pad) * density).toInt()
    val top = floor((blobs.minOf { it.cy - it.h / 2f } - pad) * density).toInt()
    val right = ceil((blobs.maxOf { it.cx + it.w / 2f } + pad) * density).toInt()
    val bottom = ceil((blobs.maxOf { it.cy + it.h / 2f } + pad) * density).toInt()
    val width = right - left
    val height = bottom - top
    val capsules = blobs.map { blob ->
        val bounds = Rect(
            (blob.cx - blob.w / 2f) * density - left,
            (blob.cy - blob.h / 2f) * density - top,
            (blob.cx + blob.w / 2f) * density - left,
            (blob.cy + blob.h / 2f) * density - top,
        )
        LiquidContactCapsule(bounds.size, bounds)
    }

    lateinit var union: NavigationGlassUnionShape
    val outline = object : Shape {
        private var cachedSize = Size.Unspecified
        private var cached: Outline? = null

        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            cached?.let { if (cachedSize == size) return it }
            val scaleX = size.width / width
            val scaleY = size.height / height
            val path = Path().apply { fillType = PathFillType.EvenOdd }
            dropContour(width.toFloat(), height.toFloat(), 3f * density.density, union::signedDistance)
                .forEach { loop ->
                    path.moveTo(loop[0] * scaleX, loop[1] * scaleY)
                    var i = 2
                    while (i < loop.size) {
                        path.lineTo(loop[i] * scaleX, loop[i + 1] * scaleY)
                        i += 2
                    }
                    path.close()
                }
            return Outline.Generic(path).also {
                cached = it
                cachedSize = size
            }
        }
    }
    union = NavigationGlassUnionShape(
        outline = outline,
        capsules = capsules,
        smoothness = smoothness * density,
        // نفس سماكة الشريط حتى يبقى الانكسار والضباب مطابقين له
        minimumDimension = barHeight * density,
    )
    return DropFrame(left, top, width, height, union)
}

/**
 * يغلّف الشريط السفلي: عند [dropped] يذوب زجاج الشريط نفسه إلى قطرة
 * تتحول إلى دائرة Liquid Glass قابلة للسحب، وبالعكس.
 */
@Composable
fun LiquidDropBar(
    dropped: Boolean,
    selectedSymbol: SfSymbol,
    backdrop: Backdrop,
    barModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
    bar: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val host = remember { GlasmioNavigationPlatterHost() }
    val physics = remember { LiquidDropPhysics() }
    val frame = remember { mutableStateOf<DropFrame?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var barMeasured by remember { mutableStateOf(false) }
    // إشارة إيقاظ لحلقة الأنيميشن، لا تضيع حتى لو وصلت أثناء دورانها
    val signal = remember { Channel<Unit>(Channel.CONFLATED) }
    var grabbed by remember { mutableStateOf(false) }

    fun publish() {
        if (!physics.ready) return
        frame.value = dropFrame(physics.blobs(), physics.smoothness(), physics.barH, density.density)
        host.platterHidden = !physics.isBar
        tick++
    }

    fun wake() {
        publish()
        signal.trySend(Unit)
    }

    LaunchedEffect(dropped, barMeasured) {
        physics.setDropped(dropped)
        if (!physics.isBar) wake()
    }

    LaunchedEffect(signal) {
        for (request in signal) {
            var last = 0L
            var moving = true
            while (moving) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 1f / 60f else min((now - last) / 1e9f, 1f / 30f)
                    last = now
                    moving = physics.step(dt)
                    publish()
                }
            }
        }
    }

    // حدود الحركة: كل الشاشة ما عدا أشرطة النظام
    val safe = WindowInsets.safeDrawing
    val insetLeft = safe.getLeft(density, direction)
    val insetTop = safe.getTop(density)
    val insetRight = safe.getRight(density, direction)
    val insetBottom = safe.getBottom(density)

    Box(
        modifier.onGloballyPositioned {
            val d = density.density
            physics.setArea(
                (insetLeft / d) + 8f,
                (insetTop / d) + 8f,
                (it.size.width - insetRight) / d - 8f,
                (it.size.height - insetBottom) / d - 8f,
            )
        },
    ) {
        GlassDrop(frame, host, backdrop, grabbed)

        // محتوى الشريط ينسحب إلى داخل القطرة
        Box(barModifier) {
            Box(
                Modifier
                    .onGloballyPositioned {
                        val d = density.density
                        val position = it.positionInRoot()
                        val cx = (position.x + it.size.width / 2f) / d
                        val cy = (position.y + it.size.height / 2f) / d
                        val width = it.size.width / d
                        val height = it.size.height / d
                        if (!physics.ready || cx != physics.barCenterX || cy != physics.barCenterY || height != physics.barH) {
                            physics.setBar(cx, cy, width, height)
                            barMeasured = true
                            wake()
                        }
                    }
                    .offset {
                        tick
                        // بعد ما يختفي نبعده حتى لا يستقبل اللمس
                        val gone = !physics.isBar && physics.dropped && contentAlpha(physics) == 0f
                        IntOffset(0, if (gone) 10_000 else 0)
                    }
                    .graphicsLayer {
                        tick
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        if (!physics.isBar) {
                            val melt = smooth(physics.endsProgress / .4f)
                            alpha = contentAlpha(physics)
                            scaleX = 1f - .4f * melt
                            scaleY = 1f - .15f * melt
                            translationX = (physics.centerX - physics.barCenterX) * this.density
                            translationY = (physics.centerY - physics.barCenterY) * this.density
                        }
                    },
            ) {
                CompositionLocalProvider(LocalGlasmioNavigationPlatterHost provides host, content = bar)
            }
        }

        if (dropped) {
            val touchSize = (physics.diameter + 16f).dp
            val half = with(density) { touchSize.toPx() / 2f }
            // أيقونة التبويب الحالي داخل الدائرة + منطقة السحب
            Box(
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            tick
                            placeable.place(
                                (physics.centerX * density.density - half).roundToInt(),
                                (physics.centerY * density.density - half).roundToInt(),
                            )
                        }
                    }
                    .size(touchSize)
                    .semantics { contentDescription = "دائرة قابلة للسحب" }
                    .pointerInput(physics) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            physics.grab()
                            grabbed = true
                            wake()
                            try {
                                drag(down.id) { change ->
                                    val delta = change.positionChange()
                                    change.consume()
                                    physics.dragBy(delta.x / density.density, delta.y / density.density)
                                    signal.trySend(Unit)
                                }
                            } finally {
                                physics.release()
                                grabbed = false
                                signal.trySend(Unit)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val tint = (host.materialContext ?: rememberGlassMaterialContext()).colors.accent
                SfIcon(
                    selectedSymbol, null,
                    modifier = Modifier.graphicsLayer {
                        tick
                        alpha = smooth((physics.bodyProgress - .65f) / .35f)
                    },
                    tint = tint,
                    size = 38.dp,
                )
            }
        }
    }
}

private fun contentAlpha(physics: LiquidDropPhysics): Float =
    if (physics.isBar) 1f else 1f - smooth(physics.endsProgress / .3f)

/** زجاج القطرة بنفس إعدادات زجاج الشريط السفلي. */
@Composable
internal fun BoxScope.GlassDrop(
    frame: State<DropFrame?>,
    host: GlasmioNavigationPlatterHost,
    backdrop: Backdrop,
    grabbed: Boolean,
) {
    val ready by remember { derivedStateOf { frame.value != null } }
    val fallback = rememberGlassMaterialContext()
    val material = host.materialContext ?: fallback
    val appearance = LocalGlassAppearance.current
    val innerShadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = .5f)
    val press = animateFloatAsState(if (grabbed) 1f else 0f, spring(.6f, 400f), label = "drop press")
    if (!ready) return

    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .layout { measurable, _ ->
                val current = frame.value!!
                val placeable = measurable.measure(
                    androidx.compose.ui.unit.Constraints.fixed(current.width, current.height),
                )
                layout(current.width, current.height) {
                    // place مطلق حتى لا ينعكس الموقع مع الاتجاه العربي
                    placeable.place(current.left, current.top)
                }
            }
            .graphicsLayer { alpha = if (host.platterHidden) 1f else 0f }
            .navigationGlassBackground(
                backdrop = backdrop,
                shape = { frame.value!!.shape },
                containerColor = material.colors.container,
                navigationMaterial = appearance.usesBackdrop,
                innerShadows = innerShadows,
                isDark = material.isDark,
                materialContext = material,
                pressProgressState = press,
                appearance = appearance,
            ),
    )
}
