package dev.xezn.liquidfiles

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import java.io.File
import kotlinx.coroutines.*

/** محرر dex بستايل التطبيق: حزم وكلاسات، بحث، تعديل smali، عرض Java، حذف */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DexScreen(file: File, readOnly: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val origin = remember(file) { Archive.originOf(context, file) }
    var source by remember { mutableStateOf(file) }
    var classes by remember { mutableStateOf<List<String>?>(null) }
    var folder by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var inCode by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf(emptyList<String>()) }
    var menu by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var changes by remember { mutableIntStateOf(0) }

    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.makeText(context, e.message ?: e.toString(), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(changes, Archive.revision.intValue) {
        runCatching {
            withContext(Dispatchers.IO) {
                // داخل APK: ناخذ أحدث نسخة بعد كل حفظ
                val latest = origin?.let { Archive.extract(context, it) } ?: file
                latest to Dex.classes(latest).sorted()
            }
        }.onSuccess { source = it.first; classes = it.second }
            .onFailure { Toast.makeText(context, it.message ?: "تعذّرت القراءة", Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(query, inCode, classes) {
        delay(300)
        hits = withContext(Dispatchers.Default) {
            when {
                query.isEmpty() -> emptyList()
                inCode -> runCatching { Dex.search(source, query) }.getOrDefault(emptyList())
                else -> classes.orEmpty().filter { it.contains(query, true) }
            }
        }
    }

    fun smali(name: String) = task {
        val entry = withContext(Dispatchers.IO) { Archive.extract(context, "${origin ?: file.path}!/$name") }
        opened = entry to readOnly
    }

    fun java(name: String) = task {
        opened = withContext(Dispatchers.IO) {
            val args = JadxArgs().apply { inputFiles.add(source); isSkipResources = true }
            JadxDecompiler(args).use { jadx ->
                jadx.load()
                val found = jadx.searchJavaClassByOrigFullName(name.removeSuffix(".smali").replace('/', '.'))
                    ?: error("ما لكيت الكلاس")
                val out = File(context.cacheDir, name.substringAfterLast('/').removeSuffix(".smali") + ".java")
                out.writeText((found.topParentClass ?: found).code)
                out to true
            }
        }
    }

    fun delete(name: String) = task {
        withContext(Dispatchers.IO) {
            Dex.remove(source, name)
            origin?.let { Archive.save(context, it, source) }
        }
        changes++
    }

    opened?.let { (entry, locked) ->
        val state = remember(entry) { CodeState() }
        TextEditor(entry, locked, state) { opened = null; changes++ }
        return
    }

    fun back() {
        if (query.isNotEmpty()) query = ""
        else if (folder.isNotEmpty()) folder = folder.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        else onClose()
    }
    BackHandler { back() }

    // (الاسم المعروض، المسار الكامل)، المجلدات أولاً
    val rows = remember(classes, folder, query, hits) {
        if (query.isNotEmpty()) hits.map { it.removeSuffix(".smali") to it }
        else classes.orEmpty().filter { it.startsWith(folder) }
            .map { it.removePrefix(folder) }
            .map { if ('/' in it) it.substringBefore('/') + "/" else it }
            .distinct().sortedBy { !it.endsWith('/') }
            .map { it.removeSuffix("/") to folder + it }
    }

    val backdrop = rememberLayerBackdrop()
    GlasmioBackdropProvider(backdrop) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) {
                TopBlur(height = 60.dp) {
                    LazyColumn(
                        Modifier.fillMaxSize().imePadding(),
                        contentPadding = PaddingValues(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp,
                            bottom = 130.dp,
                        ),
                    ) {
                        items(rows, key = { it.second }) { (label, path) ->
                            val isFolder = path.endsWith('/')
                            Row(
                                Modifier.fillMaxWidth().combinedClickable(
                                    onClick = { if (isFolder) folder = path else smali(path) },
                                    onLongClick = { if (!isFolder) menu = path },
                                ).padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(52.dp), Alignment.Center) {
                                    if (isFolder) FolderIcon(File(label)) else FileIcon(File(path))
                                }
                                Text(
                                    label, Modifier.weight(1f).padding(horizontal = 14.dp), color = Color.White,
                                    fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Right,
                                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                )
                            }
                            HorizontalDivider(Modifier.padding(start = 86.dp, end = 20.dp), color = Color(0xFF242426))
                        }
                    }
                }
            }
            BackButton(visible = true, onClick = ::back, modifier = Modifier.align(Alignment.TopStart)
                .statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp).size(48.dp))
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 76.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(if (busy || classes == null) "جاري التحميل…" else folder.ifEmpty { "${classes?.size} كلاس" },
                    color = Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassSurface(Modifier.weight(1f).height(52.dp), shape = CircleShape) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), Alignment.CenterStart) {
                        if (query.isEmpty()) Text(if (inCode) "بحث داخل الكود" else "بحث عن كلاس", color = Gray)
                        BasicTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                            cursorBrush = SolidColor(Color(0xFF0A84FF)))
                    }
                }
                GlassSurface(Modifier.size(52.dp), shape = CircleShape) {
                    Box(Modifier.fillMaxSize().clickable { inCode = !inCode }, Alignment.Center) {
                        Text("{ }", color = if (inCode) Color(0xFF0A84FF) else Color.White)
                    }
                }
            }
        }
        GlasmioAlertDialog(
            visible = menu != null,
            onDismissRequest = { menu = null },
            title = menu?.substringAfterLast('/')?.removeSuffix(".smali") ?: "",
            buttons = listOfNotNull(
                GlasmioAlertButtonSpec("عرض Java", { menu?.let(::java); menu = null }),
                if (readOnly) null else GlasmioAlertButtonSpec("حذف الكلاس", { menu?.let(::delete); menu = null }, GlasmioAlertButtonRole.Destructive),
                GlasmioAlertButtonSpec("إلغاء", { menu = null }, GlasmioAlertButtonRole.Cancel),
            ),
        )
    }
}
