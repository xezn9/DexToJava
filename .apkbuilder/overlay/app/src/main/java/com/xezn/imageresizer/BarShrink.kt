package com.xezn.imageresizer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.pointerInput
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlasmioDisplayCutoutFixEnabled
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * حركة الشريط السفلي: لما تنزل بأي صفحة الشريط يصغر شوي، ولما تطلع يرجع لحجمه الطبيعي.
 * تنطفي من الإعدادات، وبالإعدادات عرض توضيحي (BarShrinkDemo) يبين الحركة.
 */
object BarShrink {
    /** حجم الشريط وهو مصغّر (1 = الحجم الطبيعي) */
    const val Scale = 0.90f

    /** نفس الزنبرك للشريط الحقيقي وللعرض التوضيحي */
    fun spec(): AnimationSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 420f)
}

/** حالة الشريط: مصغّر أو لا. */
class BarShrinkState {
    var compact by mutableStateOf(false)
}

/**
 * يسمع لتمرير أي صفحة (عن طريق nestedScroll) ويقرر الاتجاه:
 * نزول بالصفحة ≈ 28dp = تصغير، طلوع ≈ 14dp = رجوع للحجم الطبيعي.
 * ولو وصلت لأعلى الصفحة (ما بقى شي يطلع) يرجع طبيعي دايماً.
 */
class BarShrinkConnection(
    private val state: BarShrinkState,
    private val enabled: () -> Boolean,
    private val downPx: Float,
    private val upPx: Float
) : NestedScrollConnection {
    private var acc = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (!enabled()) {
            if (state.compact) state.compact = false
            return Offset.Zero
        }
        // سحب لتحت وما بقى محتوى فوق = أعلى الصفحة
        if (available.y > 0f) {
            acc = 0f
            state.compact = false
            return Offset.Zero
        }
        val dy = consumed.y
        if (dy == 0f) return Offset.Zero
        // تغيّر الاتجاه: نبدأ العدّ من جديد
        if (acc != 0f && (acc > 0f) != (dy > 0f)) acc = 0f
        acc += dy
        // dy سالب = المحتوى يطلع لفوق = المستخدم ينزل بالصفحة
        if (acc < -downPx) state.compact = true
        else if (acc > upPx) state.compact = false
        return Offset.Zero
    }
}

/* ------------------------------------------------------------------ */
/*  العرض التوضيحي (بالإعدادات)                                        */
/* ------------------------------------------------------------------ */
@Composable
fun BarShrinkDemo(ui: UiCtx, modifier: Modifier = Modifier) {
    var compact by remember { mutableStateOf(false) }
    val scroll = remember { Animatable(0f) }
    val barScale by animateFloatAsState(
        targetValue = if (compact) BarShrink.Scale else 1f,
        animationSpec = BarShrink.spec(),
        label = "demoBarScale"
    )

    // حلقة: ينزل بالصفحة (الشريط يصغر) ... يوقف ... يطلع (الشريط يرجع) ... يوقف
    LaunchedEffect(Unit) {
        while (true) {
            delay(900)
            compact = true
            scroll.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
            delay(1100)
            compact = false
            scroll.animateTo(0f, tween(1200, easing = FastOutSlowInEasing))
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("معاينة الحركة", color = ui.subText, fontSize = 13.sp, fontWeight = FontWeight.Medium)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(212.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(if (ui.dark) Color(0xFF0B0B0D) else Color(0xFFE9E9EE))
        ) {
            // محتوى صفحة وهمية يتحرك لفوق مع "النزول"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .graphicsLayer { translationY = -scroll.value * 96.dp.toPx() },
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                repeat(8) { i ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ui.text.copy(alpha = 0.12f))
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(if (i % 2 == 0) 0.62f else 0.46f)
                                    .height(9.dp)
                                    .clip(CircleShape)
                                    .background(ui.text.copy(alpha = 0.16f))
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(if (i % 3 == 0) 0.3f else 0.4f)
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(ui.text.copy(alpha = 0.08f))
                            )
                        }
                    }
                }
            }

            // الشريط السفلي الحقيقي (نفس مكوّن Glasmio المستخدم بالتطبيق) ويصغر بنفس الحركة
            val tabs = remember {
                listOf(
                    GlasmioTabItem(0, "الأبعاد", SfSymbol.Resize),
                    GlasmioTabItem(1, "الحجم", SfSymbol.Document),
                    GlasmioTabItem(2, "الصيغة", SfSymbol.DocRichtext),
                    GlasmioTabItem(3, "الإعدادات", SfSymbol.SliderHorizontal3)
                )
            }
            val compactProgress = remember { mutableStateOf(0f) }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = barScale
                        scaleY = barScale
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
            ) {
                CompositionLocalProvider(LocalGlasmioDisplayCutoutFixEnabled provides false) {
                    GlasmioTheme(
                        isDark = ui.dark,
                        colorScheme = remember(ui.dark, ui.accent) { glasmioColorScheme(ui.dark, ui.accent) }
                    ) {
                        GlasmioBackdropProvider(ui.glassBg) {
                            GlasmioNavigationBar(
                                items = tabs,
                                selectedKey = 3,
                                onSelected = {},
                                onExpand = {},
                                compactProgress = compactProgress,
                                compactSize = CompactBottomControlSize,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                // طبقة شفافة فوق الشريط: المعاينة للعرض بس، ما تنضغط، والتمرير يمر عادي
                Box(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                )
            }
        }
    }
}
