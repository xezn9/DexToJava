package dev.xezn.liquidfiles

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import io.github.neoruaa.glasmio.glass.GlassSurface
import com.kyant.shapes.Capsule
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import io.github.neoruaa.glasmio.ui.CompactBottomControlIconSize
import io.github.neoruaa.glasmio.ui.LocalNavigationContentPosition
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.glass.NativeControlLensStyle
import io.github.neoruaa.glasmio.glass.nativeControlLens
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioNavigationPlatterHost
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.ui.LocalGlasmioNavigationPlatterHost
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val HANDOFF = .002f

/** الشريط مع قطرة البحث. [split] = القطرة منفصلة، و[onMerged] تُستدعى بعد ما ترجع وتلتحم. */
@Composable
fun LiquidSearchBar(
    split: Boolean,
    items: List<GlasmioTabItem<Int>>,
    selectedKey: Int,
    backdrop: Backdrop,
    barModifier: Modifier,
    modifier: Modifier = Modifier,
    onMerged: () -> Unit,
    onPaste: () -> Unit = {},
    /** داخل المجلدات: الشريط يتقلص لزر + والبحث يتمدد تلقائياً */
    plus: Boolean = false,
    onCreate: (isDir: Boolean) -> Unit = {},
    /** عدد المحدد: من 2 فما فوق يندمج زر + بالبحث ويصير زر التحديد */
    selectCount: Int = 0,
    /** واجهة استخراج APK: زر + يندمج بالبحث ويبقى حقل بحث واحد للتطبيقات */
    appSearch: Boolean = false,
    onSelectAll: () -> Unit = {},
    onDeselectAll: () -> Unit = {},
    /** البحث يصير داخل الحقل نفسه */
    searching: Boolean = false,
    query: String = "",
    onQuery: (String) -> Unit = {},
    onSubmit: () -> Unit = {},
    onSearch: () -> Unit = {},
    onCloseSearch: () -> Unit = {},
    bar: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val host = remember { GlasmioNavigationPlatterHost() }
    val morph = remember { SearchMorph().also { if (split) it.apply(SearchMode.Split, animate = false) } }
    val frame = remember { mutableStateOf<DropFrame?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    val plusNow by rememberUpdatedState(plus)
    // يبقى + ظاهر أثناء الرجوع لحد ما ينكمش البحث، حتى ما يختفي فجأة
    var wasPlus by remember { mutableStateOf(false) }
    var dropHidden by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var plusBounds by remember { mutableStateOf<Rect?>(null) }
    val menuAnchor = rememberGlasmioMenuAnchorState()
    // تحول أيقونة التبويب إلى + لما ندخل والشريط مقلص أصلاً (0 = الأيقونة، 1 = +)
    val enter = remember { Animatable(1f) }
    var entered by remember { mutableStateOf(plus) }
    fun entering() = if (plusNow && !entered) 0f else enter.value
    // بعد ما تستقر الحركة يستلم زر زجاجي عادي (مثل زر الرجوع) مكان القطرة
    val button by remember { derivedStateOf { tick; plusNow && morph.idle && morph.mode == SearchMode.Search } }
    var selectOpen by remember { mutableStateOf(false) }
    // التحديد يتغير فوراً، بس الأزرار تنفصل بعد ما تنسد القائمة حتى ما تقفز الحركة
    val choosing = plus && (appSearch || selectCount >= 2 || selectOpen)
    val appsNow by rememberUpdatedState(appSearch)
    // يبقى true لحد ما ينفصل زر + بعد الخروج، حتى ما يبين نص التحديد بالطريق
    val fromApps = remember { booleanArrayOf(appSearch) }
    // نفس الشي لزر التحديد بعد ما يكتمل الاندماج
    val selectButton by remember { derivedStateOf { tick; plusNow && morph.idle && morph.mode == SearchMode.Select } }
    var fieldBounds by remember { mutableStateOf<Rect?>(null) }
    val selectAnchor = rememberGlasmioMenuAnchorState()
    // true من يبدي الاندماج لحد ما يستقر الرجوع، حتى ارتداد فتح البحث العادي ما ينحسب اندماج
    val fromSelect = remember { booleanArrayOf(false) }
    // 0 = زر + منفصل، 1 = مندمج بالكامل
    fun merge(): Float {
        if (!fromSelect[0]) return 0f
        val home = morph.height + morph.gap
        if (home <= morph.gap) return 0f
        val value = 1f - (morph.bStart.value / home).coerceIn(0f, 1f)
        return if (value < .03f) 0f else value
    }
    fun plusShow() = if (plusNow || wasPlus) {
        smooth((morph.expand - .45f) / .35f) * smooth((entering() - .35f) / .3f) * (1f - smooth(merge() / .6f))
    } else 0f
    var originX by remember { mutableFloatStateOf(0f) }
    var originY by remember { mutableFloatStateOf(0f) }
    var measured by remember { mutableStateOf(false) }
    val signal = remember { Channel<Unit>(Channel.CONFLATED) }
    val merged by rememberUpdatedState(onMerged)
    // الأماكن الحقيقية للأيقونات والأسماء داخل الشريط (بالبكسل)
    val iconCenters = remember { mutableStateMapOf<Any?, Offset>() }
    val labelCenters = remember { mutableStateMapOf<Any?, Offset>() }
    val report = remember<(Any?, Boolean, Offset) -> Unit> {
        { key: Any?, label: Boolean, center: Offset ->
            // نحدّثها فقط والشريط بمكانه
            if (morph.expand < .01f) (if (label) labelCenters else iconCenters)[key] = center
        }
    }

    // ببحث التطبيقات ماكو لصق
    val pasting = !appSearch && FileClipboard.items.isNotEmpty()
    // دوران الزر وتحوله لـ X: وقت اللصق أو البحث
    val cross = pasting || searching
    val turn = animateFloatAsState(if (cross) 1f else 0f, tween(700, easing = FastOutSlowInEasing), label = "cross")
    // أيقونة الحقل تتحول للصق بس
    val paste = animateFloatAsState(if (pasting) 1f else 0f, tween(700, easing = FastOutSlowInEasing), label = "paste")
    val crossing by remember { derivedStateOf { turn.value > 0f } }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // إذا انفتح البحث والشريط كامل، يرجع كامل بعد الإغلاق
    var fromBar by remember { mutableStateOf(false) }
    LaunchedEffect(searching) {
        if (!searching && fromBar) {
            fromBar = false
            expanded = false
        }
    }
    // وصول الزر الدائري لمكانه
    fun arrive() = smooth((morph.expand - .45f) / .35f)
    // يكبر بنص الدوران ويرجع
    fun wave() = sin(turn.value.coerceIn(0f, 1f) * Math.PI.toFloat())
    // مطاطية القطرة: العرض والطول يتمددون بالعكس، والاهتزاز يهدأ بالنهاية
    val jelly = remember { Animatable(1f) }
    var last by remember { mutableStateOf(cross) }
    LaunchedEffect(cross) {
        if (cross != last) {
            last = cross
            jelly.snapTo(0f)
            jelly.animateTo(1f, tween(1000, easing = LinearEasing))
        }
    }
    fun pop(): Float {
        val t = (jelly.value / .7f).coerceIn(0f, 1f)
        return 1f + .2f * sin(t * Math.PI.toFloat())
    }
    fun wobble(): Float {
        val t = jelly.value
        return .11f * sin(t * 5f * Math.PI.toFloat()) * (1f - t)
    }
    fun wide() = pop() * (1f + wobble())
    fun tall() = pop() * (1f - wobble())
    // حقل البحث المتمدد عريض، فيهتز أخف حتى ما يطلع برّه الشاشة
    fun soft(value: Float) = 1f + (value - 1f) * (1f - .65f * morph.expand)

    fun publish() {
        if (!measured) return
        if (morph.mode == SearchMode.Select) fromSelect[0] = true else if (morph.idle) fromSelect[0] = false
        if (appsNow) fromApps[0] = true else if (morph.mode == SearchMode.Select || morph.idle) fromApps[0] = false
        // بعد ما يستلمون الأزرار العادية ما تبقى أي قطرة نرسمها
        if (!dropHidden) frame.value = dropFrame(
            morph.blobs(originX, originY, rtl).mapIndexed { i, b ->
                when {
                    i == 1 -> b.copy(w = b.w * soft(wide()), h = b.h * soft(tall()))
                    // زر التبويب المتقلص يكبر ويصغر وهو يتحول
                    !plusNow && morph.expand > .5f -> b.copy(w = b.w * wide(), h = b.h * tall())
                    else -> b
                }
            }, morph.smoothness(), morph.height, density.density,
        )
        host.platterHidden = !(morph.idle && morph.mode == SearchMode.Bar)
        tick++
    }

    LaunchedEffect(plus) {
        if (plus) {
            wasPlus = true
            if (morph.mode == SearchMode.Search && morph.expand > .9f) {
                // الشريط مقلص أصلاً: الزر يكبر ويصغر ويتحول لـ +
                enter.snapTo(0f)
                entered = true
                launch {
                    jelly.snapTo(0f)
                    jelly.animateTo(1f, tween(1000, easing = LinearEasing))
                }
                enter.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
            } else {
                enter.snapTo(1f)
                entered = true
            }
        } else {
            menuOpen = false
            selectOpen = false
            entered = false
            enter.snapTo(1f)
            expanded = false
        }
        publish()
    }

    // الزر يتركب أولاً وبعدين نخفي القطرة، وبالرجوع ترجع القطرة قبل ما ينشال، حتى ما يومض
    val realButtons = button || selectButton
    LaunchedEffect(realButtons) {
        if (realButtons) repeat(2) { withFrameNanos { } }
        dropHidden = realButtons
        publish()
    }
    LaunchedEffect(choosing) {
        // ما نسد قائمة التحديد هنا حتى تكمل حركة إغلاقها
        if (choosing) menuOpen = false
    }

    LaunchedEffect(split, expanded, measured, plus, choosing) {
        if (!measured) return@LaunchedEffect
        if (!split) expanded = false
        val next = when {
            !split -> SearchMode.Bar
            choosing -> SearchMode.Select
            expanded || plus -> SearchMode.Search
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

        // نسجّل زجاج الشريط حتى المؤشر المتحرك ياخذ نفس لون المؤشر الأصلي بالضبط
        val dropBackdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize().layerBackdrop(dropBackdrop)) {
            if (!dropHidden) GlassDrop(frame, host, backdrop, grabbed = false)
        }
        val material = host.materialContext ?: rememberGlassMaterialContext()
        val leaving by remember { derivedStateOf { tick; morph.expand > .001f } }
        // تحت الشريط الأصلي، حتى يستلم المؤشر الأصلي فوقه بدون ومضة
        if (measured && leaving) {
            LeavingIndicator(
                count = items.size,
                iconHome = iconCenters[selectedKey],
                backdrop = rememberCombinedBackdrop(backdrop, dropBackdrop),
                isDark = material.isDark,
                morph = morph,
                tick = { tick },
                originX = originX,
                originY = originY,
                rtl = rtl,
            )
        }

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
                            placeable.placeRelative(0, if (morph.expand > .08f) 10_000 else 0)
                        }
                    }
                    .graphicsLayer {
                        tick
                        // تبديل مباشر بدون تلاشي متقاطع، حتى ما تومض الأيقونات أو تبين مكررة
                        alpha = if (morph.expand > HANDOFF) 0f else 1f
                    },
            ) {
                CompositionLocalProvider(
                    LocalGlasmioNavigationPlatterHost provides host,
                    LocalNavigationContentPosition provides report,
                    content = bar,
                )
            }
        }

        val colors = material.colors
        if (measured && leaving) {
            val idleColor = if (material.isDark) Color.White else Color.Black
            items.forEachIndexed { index, item ->
                LeavingTab(
                    item = item,
                    index = index,
                    count = items.size,
                    selected = item.key == selectedKey,
                    color = if (item.key == selectedKey) colors.accent else idleColor,
                    iconHome = iconCenters[item.key],
                    labelHome = labelCenters[item.key],
                    morph = morph,
                    tick = { tick },
                    originX = originX,
                    originY = originY,
                    rtl = rtl,
                    fade = {
                        when {
                            item.key != selectedKey -> 1f
                            button || dropHidden || merge() > 0f -> 0f
                            !plusNow && !wasPlus && (searching || (crossing && !pasting)) -> 1f - arrive()
                            else -> 1f - plusShow()
                        }
                    },
                )
            }
        }

        LaunchedEffect(turn) { snapshotFlow { turn.value to jelly.value }.collect { publish() } }
        LaunchedEffect(pasting) { if (pasting) {
            expanded = false
            menuOpen = false
            publish()
        } }

        // نفس قائمة زر السهم بشريط التحديد
        if (menuOpen) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                GlasmioCascadingMenu(
                    anchorBounds = plusBounds,
                    items = listOf(
                        GlasmioCascadingMenuItem("إنشاء ملف", "doc.badge.plus", onClick = { onCreate(false) }),
                        GlasmioCascadingMenuItem("إنشاء مجلد", "folder.badge.plus", onClick = { onCreate(true) }),
                    ),
                    title = "إنشاء",
                    inWindow = true,
                    expandedDescription = "مفتوحة",
                    collapsedDescription = "مغلقة",
                    onDismiss = { menuOpen = false },
                    backdrop = backdrop,
                    menuAnchorState = menuAnchor,
                    useAccentIcons = false,
                    expandFromAnchor = if (rtl) Alignment.End else Alignment.Start,
                    itemHeight = 40.dp,
                    runImmediately = true,
                    // الضغط المتكرر على مكان الزر يعكس الحركة من وين ما وصلت
                    reopenFromAnchor = true,
                )
            }
        }

        if (selectOpen) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                GlasmioCascadingMenu(
                    anchorBounds = fieldBounds,
                    items = listOf(
                        GlasmioCascadingMenuItem("تحديد الكل", "checkmark.circle", onClick = onSelectAll),
                        GlasmioCascadingMenuItem("إلغاء تحديد الكل", "xmark.circle", onClick = onDeselectAll),
                    ),
                    title = "التحديد",
                    inWindow = true,
                    expandedDescription = "مفتوحة",
                    collapsedDescription = "مغلقة",
                    onDismiss = { selectOpen = false },
                    backdrop = backdrop,
                    menuAnchorState = selectAnchor,
                    useAccentIcons = false,
                    centerHorizontally = true,
                    itemHeight = 40.dp,
                    // التحديد يصير فوراً ويا الضغطة، بدون انتظار حركة الإغلاق
                    runImmediately = true,
                    reopenFromAnchor = true,
                )
            }
        }

        if (split && measured) {
            // زر التبويب الحالي بعد تقلص الشريط
            // زر التبويب المتقلص يتحول لـ X بنفس حركة زر +
            if (!plus && !wasPlus && (searching || (crossing && !pasting))) {
                Box(
                    Modifier.follow { tick; morph.aStart to morph.aEnd }
                        .graphicsLayer { tick; alpha = arrive(); scaleX = wide(); scaleY = tall() },
                    Alignment.Center,
                ) {
                    val p = turn.value
                    val swap = smooth((p - .35f) / .3f)
                    Box(
                        Modifier.graphicsLayer { rotationZ = 360f * p }
                            .blur((5f * sin(p * Math.PI.toFloat()).coerceAtLeast(0f)).dp, BlurredEdgeTreatment.Unbounded),
                        Alignment.Center,
                    ) {
                        items.firstOrNull { it.key == selectedKey }?.let {
                            SfIcon(
                                it.symbol, null,
                                modifier = Modifier.graphicsLayer { alpha = 1f - swap },
                                tint = colors.accent,
                                size = CompactBottomControlIconSize,
                                fontSize = 16.sp,
                                weight = FontWeight.Medium,
                                fontFeatureSettings = "'ss16' 1",
                                fitGlyphToBounds = false,
                            )
                        }
                        SfIcon("xmark", null, Modifier.graphicsLayer { alpha = swap }, tint = colors.accent, size = 24.dp)
                    }
                }
            }
            if (expanded && !plus) {
                Box(
                    Modifier.follow { tick; morph.aStart to morph.aEnd }
                        .clickable(remember { MutableInteractionSource() }, null) {
                            if (searching) onCloseSearch() else expanded = false
                        }
                        .semantics { contentDescription = if (searching) "إغلاق البحث" else "رجوع للشريط" },
                ) {}
            }
            val holding by remember { derivedStateOf { tick; morph.expand > .45f } }
            SideEffect { if (!plus && !holding) wasPlus = false }
            if (plus || (wasPlus && holding)) {
                // + يدور ويتغبش ويتحول لـ X أثناء النسخ أو القص
                @Composable
                fun PlusIcon() {
                    val p = turn.value
                    val swap = smooth((p - .35f) / .3f)
                    val e = entering()
                    val show = smooth((e - .35f) / .3f)
                    val blur = max(wave(), sin(e * Math.PI.toFloat())).coerceAtLeast(0f)
                    Box(
                        Modifier.graphicsLayer { rotationZ = 360f * (p + e) }
                            .blur((5f * blur).dp, BlurredEdgeTreatment.Unbounded),
                        Alignment.Center,
                    ) {
                        val tab = items.firstOrNull { it.key == selectedKey }
                        if (tab != null && show < 1f) {
                            SfIcon(
                                tab.symbol, null,
                                modifier = Modifier.graphicsLayer { alpha = 1f - show },
                                tint = colors.accent,
                                size = CompactBottomControlIconSize,
                                fontSize = 16.sp,
                                weight = FontWeight.Medium,
                                fontFeatureSettings = "'ss16' 1",
                                fitGlyphToBounds = false,
                            )
                        }
                        SfIcon("plus", null, Modifier.graphicsLayer { alpha = show * (1f - swap) }, tint = colors.accent, size = 26.dp)
                        SfIcon("xmark", null, Modifier.graphicsLayer { alpha = show * swap }, tint = colors.accent, size = 24.dp)
                    }
                }
                if ((button || dropHidden) && !selectButton) {
                    // زر عادي بنفس خصائص زر الرجوع، ويكبر ويصغر بالاتجاهين
                    Box(
                        Modifier.follow { tick; morph.aStart to morph.aEnd }
                            .onGloballyPositioned { plusBounds = it.boundsInWindow() }
                            .graphicsLayer {
                                tick
                                alpha = 1f - smooth(merge() / .6f)
                                scaleX = wide()
                                scaleY = tall()
                            },
                    ) {
                        GlasmioIconButton(
                            onClick = {
                                if (searching) onCloseSearch()
                                else if (plus) { if (pasting) FileClipboard.clear() else menuOpen = true }
                            },
                            modifier = Modifier.fillMaxSize().glasmioMenuAnchor(menuAnchor)
                                .onPressDown { if (!searching && plus && !pasting) menuOpen = true }
                                .semantics { contentDescription = if (searching) "إغلاق البحث" else if (pasting) "إلغاء" else "إنشاء" },
                            backdrop = backdrop,
                        ) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { PlusIcon() }
                        }
                    }
                } else {
                    Box(
                        Modifier.follow { tick; morph.aStart to morph.aEnd }
                            .graphicsLayer { tick; alpha = plusShow(); scaleX = wide(); scaleY = tall() },
                        Alignment.Center,
                    ) { PlusIcon() }
                }
            }

            // الأيقونة والكلمة: تكبر وتصغر بنفس مقدار زر + وزر X
            @Composable
            fun FieldContent() {
                Box(Modifier.fillMaxSize()) {
                    // نص زر التحديد يظهر ويا الاندماج
                    Text(
                        "تحديد الكل / إلغاء التحديد",
                        Modifier.align(Alignment.Center).graphicsLayer {
                            tick
                            alpha = if (fromApps[0]) 0f else smooth((merge() - .4f) / .6f)
                        },
                        color = colors.accent,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Row(
                        Modifier.align(Alignment.CenterStart).graphicsLayer {
                            tick
                            alpha = if (fromApps[0]) 1f else 1f - smooth(merge() / .6f)
                            // الحقل نفسه يهتز أخف، فنكمل الفرق هنا للمحتوى
                            scaleX = wide() / soft(wide())
                            scaleY = tall() / soft(tall())
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(with(density) { (morph.height * density.density).toDp() }), Alignment.Center) {
                            val p = paste.value
                            val swap = smooth((p - .35f) / .3f)
                            Box(
                                Modifier.graphicsLayer { rotationZ = 360f * p }
                                    .blur((9f * sin(p * Math.PI.toFloat()).coerceAtLeast(0f)).dp, BlurredEdgeTreatment.Unbounded),
                                Alignment.Center,
                            ) {
                                SfIcon(SfSymbol.Search, null, Modifier.graphicsLayer { alpha = 1f - swap }, tint = colors.accent, size = 26.dp)
                                SfIcon("doc.on.clipboard", null, Modifier.graphicsLayer { alpha = swap }, tint = colors.accent, size = 26.dp)
                            }
                            if (FileClipboard.busy) CircularProgressIndicator(Modifier.size(44.dp), colors.accent, 2.dp)
                        }
                        if (searching) SearchInput(
                            query, onQuery, onSubmit, field, Modifier.weight(1f).padding(end = 18.dp),
                            placeholder = if (appSearch) "بحث عن تطبيق" else "بحث",
                        )
                        else Text(
                            if (pasting) "لصق" else if (appSearch) "بحث عن تطبيق" else "بحث",
                            color = colors.accent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.graphicsLayer { tick; alpha = smooth((morph.expand - .6f) / .4f) },
                        )
                }
                }
            }

            // قطرة البحث ثم حقل البحث (بدون فتح الكيبورد)
            val onField: () -> Unit = {
                when {
                    searching -> {
                        field.requestFocus()
                        keyboard?.show()
                    }
                    appSearch -> onSearch()
                    choosing -> selectOpen = true
                    pasting -> onPaste()
                    else -> {
                        if (!plus) {
                            fromBar = !expanded
                            expanded = true
                        }
                        onSearch()
                    }
                }
            }
            val place = Modifier.follow { tick; morph.bStart to morph.bEnd }
                .graphicsLayer {
                    tick
                    alpha = smooth((morph.split - .4f) / .6f)
                    scaleX = soft(wide())
                    scaleY = soft(tall())
                }
            val label = Modifier.semantics {
                contentDescription = if (appSearch) "بحث عن تطبيق" else if (choosing) "تحديد" else if (pasting) "لصق" else "بحث"
            }.onPressDown { if (!searching && !appSearch && choosing) selectOpen = true }
            val anchor = if ((choosing && !appSearch) || selectOpen) Modifier.glasmioMenuAnchor(selectAnchor) else Modifier
            if (button || dropHidden) {
                // زر عادي بنفس خصائص زر X
                Box(place.onGloballyPositioned { fieldBounds = it.boundsInWindow() }, propagateMinConstraints = true) {
                    GlassSurface(
                        modifier = Modifier.fillMaxSize().then(anchor).then(label),
                        backdrop = backdrop,
                        shape = CircleShape,
                        onClick = onField,
                        contentAlignment = Alignment.CenterStart,
                    ) { FieldContent() }
                }
            } else {
                Box(
                    place.clickable(remember { MutableInteractionSource() }, null, onClick = onField).then(label),
                    Alignment.CenterStart,
                ) { FieldContent() }
            }
        }
    }
}

/** ينفذ من أول ما يلمس الإصبع، بدون ما يأخذ اللمسة من الزر نفسه */
@Composable
private fun Modifier.onPressDown(action: () -> Unit): Modifier {
    val latest by rememberUpdatedState(action)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            latest()
        }
    }
}

/**
 * نسخة من التبويب تظهر أثناء الإغلاق: الأيقونات تتحرك مع حافة الشريط من أول لحظة وتغبّش وتختفي،
 * والأيقونة المختارة تنزلق لمكان الزر الدائري. وبالرجوع تنعكس الحركة.
 */
@Composable
private fun BoxScope.LeavingTab(
    item: GlasmioTabItem<Int>,
    index: Int,
    count: Int,
    selected: Boolean,
    color: Color,
    iconHome: Offset?,
    labelHome: Offset?,
    morph: SearchMorph,
    tick: () -> Int,
    originX: Float,
    originY: Float,
    rtl: Boolean,
    fade: () -> Float,
) {
    if (iconHome == null || labelHome == null) return
    val density = LocalDensity.current
    // الأبعد عن الزر يختفي أولاً
    fun gone() = smooth((morph.expand - .25f - (count - 1 - index) * .1f) / .45f)

    // الارتفاع ثابت للكل، وبس المختارة تنزل باتجاه واحد لمركز الزر
    fun Modifier.ride(home: Offset, toButton: Boolean) = align(AbsoluteAlignment.TopLeft)
        .layout { measurable, _ ->
            tick()
            val d = density.density
            val placeable = measurable.measure(Constraints())
            val barStart = if (rtl) originX + morph.width else originX
            val direction = if (rtl) -1f else 1f
            val from = (home.x / d - barStart) * direction
            val along = if (selected) from + (morph.height / 2f - from) * morph.expand
                else from * (morph.aEnd.value / morph.splitWidth)
            val x = (barStart + along * direction) * d
            val y = if (toButton) home.y + (originY * d - home.y) * morph.expand else home.y
            layout(placeable.width, placeable.height) {
                placeable.place(
                    (x - placeable.width / 2f).roundToInt(),
                    (y - placeable.height / 2f).roundToInt(),
                )
            }
        }
        .graphicsLayer {
            tick()
            alpha = if (morph.expand > HANDOFF) (1f - (if (selected) 0f else gone())) * fade() else 0f
        }

    // نفس إعدادات أيقونة الشريط الأصلية حتى ما يتغير شكلها
    SfIcon(
        item.symbol, null,
        modifier = Modifier.ride(iconHome, toButton = selected),
        tint = color,
        size = CompactBottomControlIconSize,
        fontSize = 16.sp,
        weight = FontWeight.Medium,
        fontFeatureSettings = "'ss16' 1",
        fitGlyphToBounds = false,
    )
    Text(
        item.label,
        color = color,
        style = IosTypography.caption.copy(fontSize = 10.sp, lineHeight = 12.sp),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.ride(labelHome, toButton = false).graphicsLayer {
            tick()
            if (selected) alpha = 1f - smooth(morph.expand / .4f)
        },
    )
}

/**
 * المؤشر أثناء تكبير الشريط: يظهر من نقطة صغيرة خلف الأيقونة المختارة، يتمدد مع ارتداد خفيف
 * ويمشي وياها لمكانه، وبعدها يستلم المؤشر الأصلي. وعند التقلص تنعكس الحركة.
 */
@Composable
private fun BoxScope.LeavingIndicator(
    count: Int,
    iconHome: Offset?,
    backdrop: Backdrop,
    isDark: Boolean,
    morph: SearchMorph,
    tick: () -> Int,
    originX: Float,
    originY: Float,
    rtl: Boolean,
) {
    if (iconHome == null) return
    val density = LocalDensity.current
    // يبدأ الظهور من أول التكبير ويكتمل قبل ما يوصل الشريط
    fun reveal() = smooth((.85f - morph.expand) / .7f)

    Box(
        Modifier.align(AbsoluteAlignment.TopLeft)
            .layout { measurable, _ ->
                tick()
                val d = density.density
                val t = reveal()
                val grow = t + sin(t * Math.PI.toFloat()) * .12f
                val inset = 4f
                val fullW = (morph.splitWidth - inset * 2f) / count
                val fullH = morph.height - inset * 2f
                val dot = fullH * .4f
                val w = ((dot + (fullW - dot) * grow) * d).roundToInt().coerceAtLeast(0)
                val h = ((dot + (fullH - dot) * grow) * d).roundToInt().coerceAtLeast(0)
                val barStart = if (rtl) originX + morph.width else originX
                val direction = if (rtl) -1f else 1f
                val from = (iconHome.x / d - barStart) * direction
                // يوصل مكانه قبل ما يبدي الشريط الأصلي بالظهور (expand = .08)
                val away = ((morph.expand - .08f) / .92f).coerceIn(0f, 1f)
                val x = barStart + (from + (morph.height / 2f - from) * away) * direction
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) {
                    placeable.place((x * d - w / 2f).roundToInt(), (originY * d - h / 2f).roundToInt())
                }
            }
            .drawPlainBackdrop(
                backdrop = backdrop,
                shape = { Capsule() },
                // نفس تأثير المؤشر الأصلي بوضع السكون
                effects = {
                    nativeControlLens(
                        style = NativeControlLensStyle.TabBarIndicator,
                        liftProgress = 0f,
                        isDark = isDark,
                    )
                },
                layerBlock = {
                    tick()
                    alpha = reveal()
                },
                onDrawSurface = {
                    if (!isRuntimeShaderSupported()) {
                        drawRect((if (isDark) Color.White else Color.Black).copy(alpha = .10f))
                    }
                },
            ),
    )
}
