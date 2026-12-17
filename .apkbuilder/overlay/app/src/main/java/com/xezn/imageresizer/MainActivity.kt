package com.xezn.imageresizer

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xezn.imageresizer.anim.LiquidMenuHost
import com.xezn.imageresizer.anim.TabRevealHost
import com.xezn.imageresizer.liquid.LiveBackgroundLayer
import com.xezn.imageresizer.liquid.liveBackgroundTouch
import com.xezn.imageresizer.liquid.rememberLiveBackground
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlasmioDisplayCutoutFixEnabled
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop as rememberGlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // بدون هذا النظام يرسم طبقة شبه معتمة تحت شريط التنقل ولا تبقى الواجهة كاملة الشاشة
        window.isNavigationBarContrastEnforced = false
        // تنزيل إطارات حركة صفحة التواصل (مرة وحدة، ويكمل من وين وقف إذا انقطع)
        KvFrames.start(applicationContext)
        // تنزيل صور الأيقونات الخمس (مرة وحدة) لمعاينتها في الإعدادات
        IconArt.start(applicationContext)
        val settings = SettingsStore(this)
        setContent { App(settings) }
    }
}

@Composable
fun App(settings: SettingsStore) {
    val dark = settings.darkMode
    val accent = settings.accentColor
    var tab by rememberSaveable { mutableStateOf(0) }

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    val gallery = remember { GalleryState() }
    val fileBrowser = remember { FileBrowserState() }
    val contact = remember { ContactState() }
    val themeReveal = remember { ThemeRevealState() }
    val themeStudio = remember { ThemeStudioState() }
    val glassStyle = remember(settings) { GlassStyle(settings) }
    val backdropAll = rememberLayerBackdrop()
    val backdropBg = rememberLayerBackdrop()
    // خلفية الشريط السفلي (Glasmio) تسجّل نفس المحتوى، منفصلة عن backdrop حق باقي التطبيق
    val glasmioBackdrop = rememberGlasmioLayerBackdrop()
    // الخلفية فقط (بدون البطاقات والأزرار) لزجاج Glasmio حق الأزرار والعجلة
    val glasmioBg = rememberGlasmioLayerBackdrop()

    // الخلفية السوداء المنقطة (محوّلة من LiveBackground.java حق HyperSpring)
    val liveBg = rememberLiveBackground(dark, accent, paused = { themeReveal.overlayVisible || !settings.dotsBackground || themeStudio.progress.value >= 1f })

    val colorScheme = if (dark) {
        darkColorScheme(primary = accent)
    } else {
        lightColorScheme(primary = accent)
    }

    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalGallery provides gallery,
            LocalFileBrowser provides fileBrowser,
            LocalContact provides contact,
            LocalThemeReveal provides themeReveal,
            LocalThemeStudio provides themeStudio,
            LocalGlass provides glassStyle
        ) {
            // الأزرار والبطاقات تأخذ الخلفية فقط، والشريط السفلي يأخذ كل المحتوى
            val uiForContent = UiCtx(backdropBg, dark, accent, glasmioBg)
            // أيقونات الشريط من مكتبة الأيقونات (SF Symbols)
            val tabs = remember {
                listOf(
                    GlasmioTabItem(0, "الأبعاد", SfSymbol.Resize),
                    GlasmioTabItem(1, "الحجم", SfSymbol.Document),
                    GlasmioTabItem(2, "الصيغة", SfSymbol.DocRichtext),
                    GlasmioTabItem(3, "الإعدادات", SfSymbol.SliderHorizontal3)
                )
            }

            // مراكز أزرار الشريط ومكان منطقة الصفحات (بإحداثيات النافذة)، عشان موجة التبديل تطلع من الزر اللي انضغط
            val tabCenters = remember { HashMap<Int, Offset>() }
            var hostOrigin by remember { mutableStateOf(Offset.Zero) }
            val compactProgress = remember { mutableStateOf(0f) }

            // حركة الشريط السفلي: يصغر شوي لما تنزل بأي صفحة ويرجع لما تطلع (تنطفي من الإعدادات)
            val barShrink = remember { BarShrinkState() }
            val barDensity = LocalDensity.current
            val barConnection = remember(settings) {
                BarShrinkConnection(
                    state = barShrink,
                    enabled = { settings.barShrinkEnabled },
                    downPx = with(barDensity) { 28.dp.toPx() },
                    upPx = with(barDensity) { 14.dp.toPx() }
                )
            }
            val barScale = animateFloatAsState(
                targetValue = if (barShrink.compact && settings.barShrinkEnabled) BarShrink.Scale else 1f,
                animationSpec = BarShrink.spec(),
                label = "barShrinkScale"
            )
            // تبديل التبويب = صفحة جديدة من فوق، فالشريط يرجع طبيعي
            LaunchedEffect(tab) { barShrink.compact = false }

            // القوائم المنسدلة (LiquidMenuMorph) تنرسم فوق كل شي، حتى الشريط السفلي
            LiquidMenuHost(
                dark = dark,
                accent = accent,
                textColor = if (dark) Color.White else Color(0xFF101828),
                modifier = Modifier.fillMaxSize(),
                // قوائم الألوان تاخذ زجاج Glasmio
                glassBackdrop = glasmioBackdrop
            ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .liveBackgroundTouch(liveBg)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(barConnection)
                        .layerBackdrop(backdropAll)
                        .glassBackdropSource(glasmioBackdrop)
                        .trackBackdropPosition(glasmioBackdrop)
                ) {
                    if (settings.dotsBackground) {
                        LiveBackgroundLayer(
                            liveBg,
                            Modifier
                                .fillMaxSize()
                                .glassBackdropSource(glasmioBg)
                                .trackBackdropPosition(glasmioBg)
                                .layerBackdrop(backdropBg)
                        )
                    } else {
                        // خلفية سادة بدون نقاط (سوداء بالوضع الداكن)
                        Box(
                            Modifier
                                .fillMaxSize()
                                .glassBackdropSource(glasmioBg)
                                .trackBackdropPosition(glasmioBg)
                                .background(if (dark) Color.Black else Color(0xFFF4F4F7))
                                .layerBackdrop(backdropBg)
                        )
                    }

                    TabRevealHost(
                        selectedTab = tab,
                        tabCenter = { i -> tabCenters[i]?.let { it - hostOrigin } },
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { hostOrigin = it.positionInWindow() },
                        accent = accent
                    ) { index, revealBase ->
                        when (index) {
                            0 -> ResizeScreen(uiForContent, settings, revealBase)
                            1 -> SizeScreen(uiForContent, settings, revealBase)
                            2 -> FormatScreen(uiForContent, settings, revealBase)
                            else -> SettingsScreen(uiForContent, settings, revealBase)
                        }
                    }

                    // واجهة "ثيم التطبيق" فوق الصفحات
                    ThemeStudioOverlay(themeStudio, uiForContent, settings)
                }

                // تغبيش تدريجي بأعلى الشاشة (المحتوى يمر تحت شريط الحالة)
                TopProgressiveBlur(backdropAll, Modifier.align(Alignment.TopCenter))

                // قطرة الكاميرا بالإعدادات (فوق التغبيش)
                if (tab == 3 && themeStudio.progress.value == 0f) {
                    CameraDropOverlay(accent, settings.iconIndex)
                }

                val barDark = dark
                // الشريط السفلي من مكتبة Glasmio (الثيم هنا يخص الشريط فقط، وباقي التطبيق ما يتأثر)
                CompositionLocalProvider(LocalGlasmioDisplayCutoutFixEnabled provides false) {
                    GlasmioTheme(
                        isDark = barDark,
                        colorScheme = remember(barDark, accent) { glasmioColorScheme(barDark, accent) }
                    ) {
                        // الشريط يستخدم مادة Glasmio الأصلية، وما يتأثر بسلايدرات الشفافية والضبابية والانكسار
                        GlasmioBackdropProvider(glasmioBackdrop) {
                            GlasmioNavigationBar(
                                items = tabs,
                                selectedKey = tab,
                                onSelected = { tab = it },
                                onExpand = { compactProgress.value = 0f },
                                compactProgress = compactProgress,
                                compactSize = CompactBottomControlSize,
                                onItemBoundsChanged = { key, bounds -> tabCenters[key] = bounds.center },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 20.dp, vertical = 16.dp)
                                    .graphicsLayer {
                                        val sc = barScale.value
                                        scaleX = sc
                                        scaleY = sc
                                        // الشريط ينزل ويختفي لما تنفتح واجهة الثيم
                                        translationY = themeStudio.progress.value * size.height * 2f
                                        transformOrigin = TransformOrigin(0.5f, 1f)
                                    }
                            )
                        }
                    }
                }

                // مستعرض الصور المدمج: شاشة كاملة فوق كل شي (حتى الشريط السفلي)
                GalleryOverlay(gallery, uiForContent)

                // مستعرض الملفات المدمج (اختيار مجلد الحفظ): نفس الورقة السفلية
                FileBrowserOverlay(fileBrowser, uiForContent)

                // صفحة التواصل (تنفتح من زر بالإعدادات): ورقة سفلية بنفس أسلوب المستعرضين
                ContactOverlay(contact, uiForContent)

                // انيميشن تبديل الثيم: صورة الشاشة القديمة تنثقب بدائرة تكبر من الزر
                ThemeRevealOverlay(themeReveal)
            }
            }
        }
    }
}
