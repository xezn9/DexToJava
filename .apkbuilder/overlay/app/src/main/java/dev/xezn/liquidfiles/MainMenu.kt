package dev.xezn.liquidfiles

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

@Composable
fun MainMenuItems(close: () -> Unit, onShortcuts: () -> Unit, onExtract: () -> Unit) {
    val context = LocalContext.current
    @Composable
    fun item(icon: String, label: String, checked: Boolean = false, action: () -> Unit) = Row(
        Modifier.fillMaxWidth().height(52.dp).clickable { close(); action() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfIcon(icon, null, size = 22.dp, tint = Color.White)
        Spacer(Modifier.width(14.dp))
        Text(label, Modifier.weight(1f), color = Color.White, fontSize = 17.sp)
        if (checked) SfIcon("checkmark", null, size = 18.dp, tint = Color(0xFF34C759))
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.padding(8.dp)) {
            item("gearshape", "الإعدادات") {}
            Box(Modifier.fillMaxWidth().padding(16.dp, 4.dp).height(1.dp).background(Color.White.copy(alpha = .12f)))
            item("link", "اختصار المسار", action = onShortcuts)
            item("eye", "إظهار الملفات المخفية", ViewPrefs.hidden) { ViewPrefs.toggleHidden(context) }
            item("square.grid.2x2", "عرض الشبكة", ViewPrefs.grid) { ViewPrefs.toggleGrid(context) }
            item("square.and.arrow.down", "استخراج APK", action = onExtract)
        }
    }
}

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

private class AppItem(val label: String, val version: String, val info: ApplicationInfo)

/** يحفظ التطبيق بمجلد MT2، والتطبيق المقسّم ينحفظ كل أجزائه بملف apks */
private fun extract(app: AppItem): File {
    val folder = File(storageRoot, "MT2").apply { mkdirs() }
    val splits = app.info.splitSourceDirs.orEmpty()
    val name = "${app.label}_${app.version}".replace(Regex("[\\\\/:*?\"<>|\\n]"), "_")
    val out = File(folder, name + if (splits.isEmpty()) ".apk" else ".apks")
    val temp = File(folder, "${app.info.packageName}.tmp")
    try {
        if (splits.isEmpty()) File(app.info.sourceDir).copyTo(temp, overwrite = true)
        else ZipOutputStream(temp.outputStream().buffered()).use { zip ->
            (listOf(app.info.sourceDir) + splits).map(::File).forEach { part ->
                zip.putNextEntry(ZipEntry(part.name))
                part.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        out.delete()
        check(temp.renameTo(out))
    } finally {
        temp.delete()
    }
    return out
}

@Composable
fun ApkExtractor(onClose: () -> Unit, onOpen: (File) -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<AppItem?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<File?>(null) }
    val apps by produceState<List<AppItem>?>(null) {
        value = withContext(Dispatchers.IO) {
            pm.getInstalledApplications(0).map {
                val version = runCatching { pm.getPackageInfo(it.packageName, 0).versionName }.getOrNull()
                AppItem(it.loadLabel(pm).toString(), version ?: "1", it)
            }.sortedBy { it.label.lowercase() }
        }
    }
    Page("استخراج APK", { if (!busy) onClose() }) {
        BasicTextField(
            query, { query = it }, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 17.sp), cursorBrush = SolidColor(Color.White),
            modifier = Modifier.fillMaxWidth().padding(20.dp, 6.dp).background(Color(0xFF1C1C1E)).padding(14.dp),
            decorationBox = { field ->
                if (query.isEmpty()) Text("بحث عن تطبيق", color = Color.Gray)
                field()
            },
        )
        val list = apps?.filter { it.label.contains(query, true) || it.info.packageName.contains(query, true) }
        if (list == null) Text("جاري التحميل…", Modifier.padding(20.dp), color = Color.Gray)
        else LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.info.packageName }) { app ->
                val icon by produceState<Bitmap?>(null, app) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { bitmap ->
                                app.info.loadIcon(pm).apply { setBounds(0, 0, 128, 128) }.draw(Canvas(bitmap))
                            }
                        }.getOrNull()
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { chosen = app }.padding(20.dp, 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(46.dp)) { icon?.let { Image(it.asImageBitmap(), null) } }
                    Column(Modifier.padding(horizontal = 14.dp)) {
                        val system = app.info.flags and ApplicationInfo.FLAG_SYSTEM != 0
                        Text(app.label, color = Color.White, fontSize = 17.sp, maxLines = 1)
                        Text(app.info.packageName + if (system) " • نظام" else "", color = Color.Gray, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    GlasmioAlertDialog(
        visible = chosen != null,
        onDismissRequest = { if (!busy) chosen = null },
        title = if (busy) "جاري الاستخراج…" else "استخراج التطبيق؟",
        message = chosen?.label,
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { if (!busy) chosen = null }, GlasmioAlertButtonRole.Cancel, !busy),
            GlasmioAlertButtonSpec("استخراج", {
                val app = chosen
                if (app != null && !busy) {
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { extract(app) } }
                            .onSuccess { saved = it }
                            .onFailure { GlassToast.show("تعذّر الاستخراج، تأكد من إذن الملفات والمساحة") }
                        chosen = null
                        busy = false
                    }
                }
            }, enabled = !busy),
        ),
    )
    GlasmioAlertDialog(
        visible = saved != null,
        onDismissRequest = { saved = null },
        title = "تم الاستخراج",
        message = saved?.let { "‏MT2/${it.name}" },
        buttons = listOf(
            GlasmioAlertButtonSpec("إغلاق", { saved = null }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("الذهاب للمكان", { saved?.let(onOpen) }),
        ),
    )
}
