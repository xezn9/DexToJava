package dev.xezn.liquidfiles

import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import java.io.File

private val tabs = listOf(
    GlasmioTabItem(0, "حديثة", SfSymbol.ClockFilled),
    GlasmioTabItem(1, "التصفح", SfSymbol.FolderFilled),
    GlasmioTabItem(2, "الإعدادات", SfSymbol.Gearshape),
)

class MainActivity : ComponentActivity() {
    // يزيد كل ما نرجع للتطبيق حتى نعيد فحص الإذن والملفات
    private val resumes = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(AColor.TRANSPARENT), SystemBarStyle.dark(AColor.TRANSPARENT))
        setContent {
            GlasmioTheme(isDark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    App(resumes.intValue)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }
}

@Composable
private fun App(resumes: Int) {
    var selected by rememberSaveable { mutableIntStateOf(1) }
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    val compact = remember { mutableFloatStateOf(0f) }
    val backdrop = rememberLayerBackdrop()
    val inBrowser = selected == 1 && path != null

    fun up() {
        val current = path ?: return
        path = if (current == storageRoot.path) null else File(current).parent
    }
    BackHandler(inBrowser) { up() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) {
            when {
                selected == 0 -> EmptyScreen("حديثة")
                selected == 2 -> EmptyScreen("الإعدادات")
                path == null -> HomeScreen(onPhone = { path = storageRoot.path })
                else -> BrowserScreen(path!!, resumes, onOpenFolder = { path = it })
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            LiquidSearchBar(
                split = true,
                items = tabs,
                selectedKey = selected,
                backdrop = backdrop,
                barModifier = Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 11.dp),
                modifier = Modifier.fillMaxSize(),
                onMerged = {},
            ) {
                GlasmioNavigationBar(
                    items = tabs,
                    selectedKey = selected,
                    onSelected = { selected = it },
                    onExpand = { compact.floatValue = 0f },
                    compactProgress = compact,
                    compactSize = 48.dp,
                )
            }
            val corner = Modifier.statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp).size(48.dp)
            // زر النقاط الثلاث: يسار الشاشة (شكل فقط)
            GlasmioIconButton(onClick = {}, modifier = Modifier.align(Alignment.TopEnd).then(corner)) {
                Icon(Icons.Rounded.MoreVert, "المزيد", tint = Color.White)
            }
            if (inBrowser) {
                GlasmioIconButton(onClick = ::up, modifier = Modifier.align(Alignment.TopStart).then(corner)) {
                    Icon(Icons.Rounded.ChevronRight, "رجوع", tint = Color.White)
                }
            }
        }
    }
}
