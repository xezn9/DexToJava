package com.example.bar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
            .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp)
    }
    val navigationBar: @Composable () -> Unit = {
        GlasmioNavigationBar(
            items = tabs,
            selectedKey = selected,
            onSelected = { selected = it },
            onExpand = { compact.floatValue = 0f },
            compactProgress = compact,
            compactSize = 48.dp,
        )
    }
    Box(Modifier.fillMaxSize()) {
        // خلفية ملونة حتى يبين تأثير الزجاج عند التمرير
        Column(
            Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.White)
                .verticalScroll(rememberScrollState()),
        ) {
            repeat(30) { i ->
                val color = Color.hsv(i * 37f % 360f, 0.6f, 0.9f)
                Box(Modifier.fillMaxWidth().height(72.dp).background(color), Alignment.Center) {
                    Text("${i + 1}", color = Color.Black)
                }
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            val symbol = tabs.first { it.key == selected }.symbol
            if (searching) {
                LiquidSearchBar(
                    split = split,
                    selectedSymbol = symbol,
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
                        onClick = { split = !split; if (split) searching = true },
                        size = GlasmioButtonSize.Large,
                    ) { Text(if (split) "ادمج البحث" else "افصل زر البحث") }
                }
                if (!searching) {
                    GlasmioButton(
                        onClick = { dropped = !dropped },
                        size = GlasmioButtonSize.Large,
                    ) { Text(if (dropped) "رجّع الشريط" else "حوّل إلى قطرة") }
                }
            }
        }
    }
}
