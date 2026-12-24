package com.example.bar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.ui.LocalNavigationLabelVisibility
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// هنا تغيّر أسماء التبويبات وأيقوناتها
private val tabs = listOf(
    GlasmioTabItem(0, "الرئيسية", SfSymbol.House),
    GlasmioTabItem(1, "الملفات", SfSymbol.SquareStack),
    GlasmioTabItem(2, "الإعدادات", SfSymbol.Gearshape),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GlasmioTheme { BarScreen() } }
    }
}

@Composable
private fun BarScreen() {
    var selected by remember { mutableIntStateOf(0) }
    val compact = remember { mutableFloatStateOf(0f) }
    val backdrop = rememberLayerBackdrop()
    var dropped by rememberSaveable { mutableStateOf(false) }
    var split by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) } // تبقى true حتى تلتحم القطرة
    val barModifier: BoxScope.() -> Modifier = {
        Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 11.dp)
    }
    // الشريط يصغر عند النزول ويكبر عند الصعود أو تغيير التبويب
    val scroll = rememberScrollState()
    var small by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shrink = animateFloatAsState(
        if (small && !dropped && !searching) 1f else 0f,
        spring(dampingRatio = .8f, stiffness = 520f),
        label = "bar shrink",
    )
    val labels = remember { { (1f - shrink.value).coerceIn(0f, 1f) } }
    LaunchedEffect(scroll) {
        var anchor = scroll.value
        snapshotFlow { scroll.value }.collect { value ->
            if (dropped || searching) {
                anchor = value
            } else if (value - anchor > 24) {
                small = true
                anchor = value
            } else if (anchor - value > 24) {
                small = false
                anchor = value
            } else if ((small && value > anchor) || (!small && value < anchor)) {
                anchor = value
            }
        }
    }
    // إذا الشريط صغير نكبّره أولاً ثم نبدأ التحويل، حتى ما يقفز حجمه
    fun whenFullSize(action: () -> Unit) {
        scope.launch {
            if (small) {
                small = false
                delay(180)
            }
            action()
        }
    }
    val navigationBar: @Composable () -> Unit = {
        Box(
            Modifier.graphicsLayer {
                val scale = 1f - .1f * shrink.value
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(.5f, 1f)
            },
            propagateMinConstraints = true,
        ) {
            CompositionLocalProvider(LocalNavigationLabelVisibility provides labels) {
                GlasmioNavigationBar(
                    items = tabs,
                    selectedKey = selected,
                    onSelected = {
                        selected = it
                        small = false
                    },
                    onExpand = { compact.floatValue = 0f },
                    compactProgress = compact,
                    compactSize = 48.dp,
                )
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // خلفية متدرجة مع دوائر ضوئية وبطاقات، حتى يبين تأثير الزجاج
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1026), Color(0xFF2A1B5E), Color(0xFF0F4C75))))
                fun glow(color: Color, x: Float, y: Float, r: Float) {
                    val center = Offset(size.width * x, size.height * y)
                    val radius = size.width * r
                    drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
                }
                glow(Color(0xFFFF5E9C), .9f, .18f, .8f)
                glow(Color(0xFF38E1D6), .05f, .55f, .75f)
                glow(Color(0xFFFFB347), .8f, .95f, .85f)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll)
                    .statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 150.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(14) { i ->
                    val accent = Color.hsv((i * 47f + 190f) % 360f, .55f, 1f)
                    Row(
                        Modifier.fillMaxWidth().height(92.dp)
                            .background(Color.White.copy(alpha = .10f), RoundedCornerShape(26.dp))
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(Modifier.size(52.dp).background(accent, RoundedCornerShape(16.dp)))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(150.dp, 12.dp).background(Color.White.copy(alpha = .85f), CircleShape))
                            Box(Modifier.size(210.dp, 9.dp).background(Color.White.copy(alpha = .35f), CircleShape))
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            val symbol = tabs.first { it.key == selected }.symbol
            if (searching) {
                LiquidSearchBar(
                    split = split,
                    items = tabs,
                    selectedKey = selected,
                    backdrop = backdrop,
                    barModifier = barModifier(),
                    modifier = Modifier.fillMaxSize(),
                    onMerged = { searching = false },
                    bar = navigationBar,
                )
            } else {
                LiquidDropBar(
                    dropped = dropped,
                    selectedSymbol = symbol,
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxSize(),
                    barModifier = barModifier(),
                    bar = navigationBar,
                )
            }
            Column(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // كل ضغطة تعكس الحركة من مكانها
                if (!dropped) {
                    GlasmioButton(
                        onClick = { whenFullSize { split = !split; if (split) searching = true } },
                        size = GlasmioButtonSize.Large,
                    ) { Text(if (split) "ادمج البحث" else "افصل زر البحث") }
                }
                if (!searching) {
                    GlasmioButton(
                        onClick = { whenFullSize { dropped = !dropped } },
                        size = GlasmioButtonSize.Large,
                    ) { Text(if (dropped) "رجّع الشريط" else "حوّل إلى قطرة") }
                }
            }
        }
    }
}
