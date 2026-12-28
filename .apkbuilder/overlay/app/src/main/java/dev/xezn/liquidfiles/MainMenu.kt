package dev.xezn.liquidfiles

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** خيارات العرض واختصارات المسارات، كلها محفوظة */
object ViewPrefs {
    var hidden by mutableStateOf(false)
        private set
    var grid by mutableStateOf(false)
        private set
    var shortcuts by mutableStateOf(listOf<String>())
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("view", Context.MODE_PRIVATE)

    fun load(c: Context) {
        hidden = prefs(c).getBoolean("hidden", false)
        grid = prefs(c).getBoolean("grid", false)
        shortcuts = prefs(c).getString("shortcuts", "").orEmpty().split("\n").filter { it.isNotEmpty() }
    }

    fun toggleHidden(c: Context) {
        hidden = !hidden
        prefs(c).edit().putBoolean("hidden", hidden).apply()
    }

    fun toggleGrid(c: Context) {
        grid = !grid
        prefs(c).edit().putBoolean("grid", grid).apply()
    }

    fun toggleShortcut(c: Context, path: String) {
        shortcuts = if (path in shortcuts) shortcuts - path else shortcuts + path
        prefs(c).edit().putString("shortcuts", shortcuts.joinToString("\n")).apply()
    }
}

/** عناصر قائمة النقاط الثلاث، [shortcuts] هي القائمة الفرعية اللي تنفتح فوقها */
fun mainMenuItems(
    context: Context,
    shortcuts: List<GlasmioCascadingMenuItem>,
    onExtract: () -> Unit,
) = listOf(
    GlasmioCascadingMenuItem("الإعدادات", "gearshape", checked = null),
    GlasmioCascadingMenuItem("اختصار المسار", "link", separatorBefore = true, children = shortcuts, checked = null),
    GlasmioCascadingMenuItem(
        "إظهار الملفات المخفية", "eye",
        onClick = { ViewPrefs.toggleHidden(context) }, checked = ViewPrefs.hidden,
    ),
    GlasmioCascadingMenuItem(
        "عرض الشبكة", "square.grid.2x2",
        onClick = { ViewPrefs.toggleGrid(context) }, checked = ViewPrefs.grid,
    ),
    GlasmioCascadingMenuItem("استخراج APK", "square.and.arrow.down", onClick = onExtract, checked = null),
)

/** صفحة كاملة فوق التطبيق: عنوان وزر إغلاق */
@Composable
private fun Page(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding().imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = Color.White, fontSize = 20.sp)
            Box(Modifier.size(40.dp).clickable(onClick = onClose), Alignment.Center) {
                SfIcon("xmark", "إغلاق", size = 20.dp, tint = Color.White)
            }
        }
        content()
    }
}

/** اختيار المجلد اللي نسويله اختصار */
@Composable
fun ShortcutPicker(onClose: () -> Unit) {
    val context = LocalContext.current
    var dir by remember { mutableStateOf(storageRoot) }
    val folders by produceState(emptyList<File>(), dir) {
        value = withContext(Dispatchers.IO) {
            dir.listFiles().orEmpty()
                .filter { it.isDirectory && (ViewPrefs.hidden || !it.name.startsWith(".")) }
                .sortedBy { it.name.lowercase() }
        }
    }
    fun back() { if (dir.path == storageRoot.path) onClose() else dir = dir.parentFile ?: storageRoot }
    Page("اختر المكان", onClose) {
        BackHandler { back() }
        Text(dir.path, Modifier.padding(horizontal = 20.dp), color = Color.Gray, fontSize = 13.sp)
        LazyColumn(Modifier.weight(1f)) {
            if (dir.path != storageRoot.path) item {
                Text("‏.. رجوع", Modifier.fillMaxWidth().clickable { back() }.padding(20.dp, 16.dp), color = Color.White)
            }
            items(folders, key = { it.path }) { folder ->
                Row(
                    Modifier.fillMaxWidth().clickable { dir = folder }.padding(20.dp, 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp), Alignment.Center) { FolderIcon(folder) }
                    Text(folder.name, Modifier.padding(horizontal = 14.dp), color = Color.White, fontSize = 17.sp)
                }
            }
        }
        Button(
            onClick = { ViewPrefs.toggleShortcut(context, dir.path); onClose() },
            modifier = Modifier.fillMaxWidth().padding(20.dp, 10.dp),
        ) { Text(if (dir.path in ViewPrefs.shortcuts) "حذف الاختصار" else "اختيار هذا المكان") }
    }
}
