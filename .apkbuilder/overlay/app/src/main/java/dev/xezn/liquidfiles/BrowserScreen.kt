package dev.xezn.liquidfiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.text.format.DateFormat
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import io.github.neoruaa.glasmio.icons.SfIcon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ‎/storage/emulated/0 */
val storageRoot: File = Environment.getExternalStorageDirectory()

private val HEADER_HEIGHT = 80.dp

private class Entry(
    val file: File, val isDir: Boolean, val size: Long, val modified: Long,
    /** عدد العناصر داخل المجلد، أو null إذا ما نكدر نقراه */
    val count: Int?,
) {
    val date = DateFormat.format("yyyy/MM/dd", modified).toString()
    val info = when {
        !isDir -> if (size < 0) "" else formatSize(size)
        else -> count?.let(::formatCount).orEmpty()
    }
}

/** مثل 78.60MB (الكيلو = 1024) */
private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    var value = bytes / 1024.0
    var unit = 0
    val units = listOf("KB", "MB", "GB", "TB")
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, "%.2f%s", value, units[unit])
}

private fun formatCount(n: Int) = when {
    n == 0 -> "فارغ"
    n == 1 -> "عنصر واحد"
    n == 2 -> "عنصران"
    n % 100 in 3..10 -> "$n عناصر"
    else -> "$n عنصر"
}

/** المجلدات أولاً دائماً. حجم المجلد = عدد عناصره */
private fun sortEntries(list: List<Entry>, key: SortKey, ascending: Boolean): List<Entry> {
    val name = compareBy<Entry> { it.file.name.lowercase() }
    val by = when (key) {
        SortKey.Name -> name
        SortKey.Size -> compareBy<Entry> { if (it.isDir) (it.count ?: 0).toLong() else it.size }
        SortKey.Date -> compareBy<Entry> { it.modified }
    }
    val directed = if (ascending) by else by.reversed()
    return list.sortedWith(compareBy<Entry> { !it.isDir }.then(directed).then(name))
}

// آخر محتوى لكل مجلد، حتى ما تطلع الواجهة فارغة أثناء حركة الرجوع
private val cache = HashMap<String, List<Entry>>()

/** أندرويد يمنع هذني المجلدين حتى ويه إذن كل الملفات */
internal fun isRestricted(path: String) = listOf("data", "obb").any {
    val dir = "${storageRoot.path}/Android/$it"
    path == dir || path.startsWith("$dir/")
}

private fun load(context: Context, path: String): List<Entry> {
    // داخل ملف مضغوط: نعرض كل شي حتى الملفات المخفية
    if (Archive.isInside(path)) {
        return Archive.list(context, path)
            .map { Entry(File(path, it.name), it.isDir, it.size, it.time, it.count) }
    }
    val restricted = isRestricted(path)
    val listed = if (restricted) ShizukuAccess.list(path) else null
    val files = if (restricted) emptyList() else File(path).listFiles().orEmpty().toList()
    // المجلدات المحمية ما تنقرا إلا بشيزوكو
    val protectedChildren = restricted || files.any { isRestricted(it.path) }
    val counts = if (protectedChildren && ShizukuAccess.ready) {
        runCatching { ShizukuAccess.counts(path) }.getOrDefault(emptyMap())
    } else {
        emptyMap()
    }
    val all = listed?.map {
        Entry(File(path, it.name), it.isDir, it.size, it.modified, counts[it.name])
    } ?: files.map {
        val isDir = it.isDirectory
        val count = when {
            !isDir -> null
            isRestricted(it.path) -> counts[it.name]
            // الملفات المخفية ما تنعد لأنها ما تنعرض
            else -> it.list()?.count { child -> ViewPrefs.hidden || !child.startsWith(".") }
        }
        Entry(it, isDir, it.length(), it.lastModified(), count)
    }
    return all.filter { ViewPrefs.hidden || !it.file.name.startsWith(".") }
}

/** كل كم نفحص المجلد المفتوح */
private const val WATCH_MS = 1000L

/** بصمة خفيفة للمجلد: الأسماء والأحجام والأوقات، تتغير إذا انضاف أو انمسح أو كبر ملف */
private fun snapshot(path: String): Int? = runCatching {
    if (isRestricted(path)) {
        ShizukuAccess.list(path).filter { ViewPrefs.hidden || !it.name.startsWith(".") }
            .map { "${it.name}/${it.size}/${it.modified}" }.toSet().hashCode()
    } else {
        File(path).listFiles().orEmpty().filter { ViewPrefs.hidden || !it.name.startsWith(".") }
            .map { "${it.name}/${it.length()}/${it.lastModified()}" }.toSet().hashCode()
    }
}.getOrNull()

/** التطبيقات الثانية ما تكدر تقرا Android/data، فننسخ الملف للكاش ونفتح النسخة */
internal fun copyToCache(context: Context, file: File): File {
    val dir = File(context.cacheDir, "shizuku")
    dir.deleteRecursively()
    dir.mkdirs()
    val copy = File(dir, file.name)
    ShizukuAccess.copy(file, copy)
    return copy
}

internal fun open(context: Context, file: File) {
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.onFailure { GlassToast.show("لا يوجد تطبيق يفتح هذا الملف") }
}

private val Accent = Color(0xFF0A84FF)

/** سحب العنصر لليسار يحدده */
@Composable
private fun SwipeToSelect(key: String, onSwipe: () -> Unit, content: @Composable () -> Unit) {
    val offset = remember(key) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val swipe by rememberUpdatedState(onSwipe)
    Box(
        Modifier.pointerInput(key) {
            val limit = 96.dp.toPx()
            val trigger = 64.dp.toPx()
            var total = 0f
            fun release() = scope.launch { offset.animateTo(0f) }
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    if (total <= -trigger) swipe()
                    release()
                },
                onDragCancel = { release() },
            ) { change, amount ->
                change.consume()
                total = (total + amount).coerceIn(-limit, 0f)
                scope.launch { offset.snapTo(total) }
            }
        }.graphicsLayer { translationX = offset.value },
    ) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserScreen(
    path: String, resumes: Int, onOpenFolder: (String) -> Unit, onView: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val allowed = remember(resumes) { Environment.isExternalStorageManager() }
    // null = جاري التحميل
    val restricted = isRestricted(path)
    val ready = ShizukuAccess.ready
    var error by remember(path) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // الملف المفتوحة قائمته، وعداد لتحديث القائمة بعد أي تغيير
    var selected by remember(path) { mutableStateOf<Entry?>(null) }
    var changes by remember(path) { mutableIntStateOf(0) }
    var selectionMenu by remember(path) { mutableStateOf<List<ClipItem>?>(null) }
    val entries by key(path) {
        produceState(cache[path], resumes, allowed, ready, changes, Archive.revision.intValue, FileClipboard.revision, ViewPrefs.hidden) {
            if (allowed && (!restricted || ready)) {
                runCatching { withPassword { withContext(Dispatchers.IO) { load(context, path) } } }
                    .onSuccess {
                        error = null
                        cache[path] = it
                        value = it
                    }
                    .onFailure {
                        if (it is CancellationException) throw it
                        error = (it.cause ?: it).toString()
                    }
            }
        }
    }
    // تحديث فوري: نراقب المجلد طول ما التطبيق ظاهر، ونعيد تحميله بس إذا تغير شي
    LaunchedEffect(path, allowed, ready, ViewPrefs.hidden) {
        if (!allowed || (restricted && !ready) || Archive.isInside(path)) return@LaunchedEffect
        val lifecycle = (context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        var last: Int? = null
        while (true) {
            var wait = WATCH_MS
            if (lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) != false) {
                val start = android.os.SystemClock.uptimeMillis()
                val now = withContext(Dispatchers.IO) { snapshot(path) }
                if (now != null) {
                    if (last != null && now != last) changes++
                    last = now
                }
                // المجلد الضخم نفحصه على راحتنا حتى ما يصرف بطارية
                wait = maxOf(WATCH_MS, (android.os.SystemClock.uptimeMillis() - start) * 10)
            }
            kotlinx.coroutines.delay(wait)
        }
    }
    // الصورة تنفتح بضغطة وحدة، وداخل أرشيف أو Android/data نطلع نسخة أولاً
    var opening by remember(path) { mutableStateOf(false) }
    fun openImage(file: File) {
        if (opening) return
        val inside = Archive.isInside(file.path)
        if (!inside && !restricted) return onView(file.path, false)
        opening = true
        scope.launch {
            runCatching {
                withPassword {
                    withContext(Dispatchers.IO) { if (inside) Archive.extract(context, file.path) else copyToCache(context, file) }
                }
            }
                .onSuccess { onView(it.path, restricted) }
                .onFailure {
                    if (it !is CancellationException) GlassToast.show("تعذّر فتح الملف")
                }
            opening = false
        }
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // المساحة فوق أول عنصر، والقائمة تمر من تحتها عند التمرير
    val headerSpace = statusTop + HEADER_HEIGHT
    Box(Modifier.fillMaxSize()) {
        TopBlur(height = HEADER_HEIGHT) {
        val sortKey = SortOrder.key
        val ascending = SortOrder.ascending
        val list = remember(entries, sortKey, ascending) { entries?.let { sortEntries(it, sortKey, ascending) } }
        when {
            !allowed -> Column(
                Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = headerSpace, bottom = 32.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Text("يحتاج التطبيق إذن الوصول لكل الملفات", color = Color.White, fontSize = 17.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }) { Text("منح الإذن") }
            }
            restricted && !ready && list == null -> Column(
                Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = headerSpace, bottom = 32.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Text("هذا المجلد يحتاج شيزوكو", color = Color.White, fontSize = 17.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    if (!ShizukuAccess.connect()) {
                        GlassToast.show("شغّل تطبيق شيزوكو أولاً")
                    }
                }) { Text("اتصال") }
            }
            list == null -> error?.let {
                Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    Text("تعذّرت قراءة المجلد:\n$it", color = Gray, fontSize = 14.sp)
                }
            } ?: Unit
            list.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("المجلد فارغ", color = Gray) }
            else -> key(path) {
                val listState = rememberLazyListState()
                // تغيير الفرز يرجع القائمة لأولها
                val order = "$sortKey$ascending"
                var shownOrder by rememberSaveable { mutableStateOf(order) }
                SideEffect {
                    if (shownOrder != order) {
                        shownOrder = order
                        listState.requestScrollToItem(0)
                    }
                }
                // إذا إنت بأول القائمة، الملف الجديد يبين فوراً وما يختبي فوق
                val shown = remember { arrayOf(list) }
                SideEffect {
                    if (shown[0] !== list) {
                        shown[0] = list
                        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                            listState.requestScrollToItem(0)
                        }
                        if (Selection.active) Selection.visible = list.map { it.file.path }
                    }
                }
                val reveal = Reveal.path
                LaunchedEffect(reveal, list) {
                    val index = list.indexOfFirst { it.file.path == reveal }
                    if (index >= 0) {
                        listState.scrollToItem(index / if (ViewPrefs.grid) 3 else 1)
                        kotlinx.coroutines.delay(2000)
                        Reveal.path = null
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        top = headerSpace,
                        bottom = 110.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                ) {
                    val columns = if (ViewPrefs.grid) 3 else 1
                    items(list.chunked(columns), key = { it.first().file.path }) { line -> Row {
                        line.forEach { entry -> Column(Modifier.weight(1f)) {
                        val itemPath = entry.file.path
                        val checked = itemPath in Selection.paths
                        fun toggle() {
                            Selection.visible = list.map { it.file.path }
                            Selection.toggle(itemPath)
                        }
                        fun tap() {
                            when {
                                // أثناء التحديد الضغطة تحدد بس، ما تفتح
                                Selection.active -> toggle()
                                !entry.isDir && !restricted && !Archive.isInside(itemPath) &&
                                    CreatedFiles.has(context, itemPath) && isEditable(entry.file) -> onView(itemPath, false)
                                entry.isDir -> onOpenFolder(itemPath)
                                isImage(entry.file.name) || entry.file.extension.equals("dex", true) -> openImage(entry.file)
                                else -> selected = entry
                            }
                        }
                        fun hold() {
                            when {
                                !Selection.active -> selected = entry
                                // ضغط مطول على محدد: قائمة العمليات، وعلى غيره: يتحدد
                                checked -> selectionMenu = list.filter { it.file.path in Selection.paths }
                                    .map { ClipItem(it.file, it.isDir) }
                                else -> toggle()
                            }
                        }
                        if (columns > 1) {
                            Column(
                                Modifier.fillMaxWidth()
                                    .background(if (checked || itemPath == reveal) Accent.copy(alpha = .2f) else Color.Transparent)
                                    .combinedClickable(onClick = ::tap, onLongClick = ::hold)
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(64.dp), Alignment.Center) {
                                    if (entry.isDir) FolderIcon(entry.file) else FileIcon(entry.file)
                                    if (checked) Box(
                                        Modifier.align(Alignment.BottomStart).size(20.dp).background(Accent, CircleShape),
                                        Alignment.Center,
                                    ) { SfIcon("checkmark", "محدد", tint = Color.White, size = 13.dp) }
                                }
                                Text(
                                    entry.file.name, color = Color.White, fontSize = 13.sp, minLines = 2, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    style = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrLtr),
                                )
                            }
                        } else SwipeToSelect(itemPath, onSwipe = ::toggle) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(
                                        androidx.compose.animation.animateColorAsState(
                                            when {
                                                itemPath == reveal -> Accent.copy(alpha = .35f)
                                                checked -> Accent.copy(alpha = .18f)
                                                else -> Color.Transparent
                                            },
                                            // بدون حركة للتحديد حتى يبين فوراً
                                            if (checked) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(400),
                                            label = "row",
                                        ).value,
                                    )
                                    .combinedClickable(onClick = ::tap, onLongClick = ::hold)
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // ضغطة على الأيقونة تبدي التحديد المتعدد
                                Box(
                                    Modifier.size(52.dp).combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = ::toggle,
                                        onLongClick = ::hold,
                                    ),
                                    Alignment.Center,
                                ) {
                                    if (entry.isDir) FolderIcon(entry.file)
                                    else FileIcon(entry.file)
                                    if (checked) Box(
                                        Modifier.align(Alignment.BottomStart).size(20.dp).background(Accent, CircleShape),
                                        Alignment.Center,
                                    ) { SfIcon("checkmark", "محدد", tint = Color.White, size = 13.dp) }
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Text(
                                        entry.file.name, Modifier.fillMaxWidth(), color = Color.White, fontSize = 17.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Right,
                                        // اسم مثل 1785.jpg ما ينقلب إلى jpg.1785
                                        style = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrLtr),
                                    )
                                    Text(
                                        entry.info, Modifier.fillMaxWidth(), color = Gray, fontSize = 13.sp,
                                        maxLines = 1, textAlign = TextAlign.Right,
                                        // حتى يبقى 78.60MB و "5 عناصر" بترتيبهم الصحيح
                                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                                    )
                                }
                                // آخر عنصر بالصف العربي = جهة اليسار
                                Text(entry.date, color = Gray, fontSize = 13.sp, maxLines = 1)
                            }
                        }
                        if (columns == 1) HorizontalDivider(Modifier.padding(start = 86.dp, end = 20.dp), color = Color(0xFF242426))
                        } }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    } }
                }
            }
        }
        }
        selectionMenu?.let { targets ->
            SelectionMenu(targets, path, onChanged = { changes++ }, onClose = { selectionMenu = null })
        }
        selected?.let { item ->
            FileMenu(
                item.file, item.isDir, restricted,
                onOpenFolder = { onOpenFolder(item.file.path) },
                onBrowse = { onOpenFolder(item.file.path + "!") },
                onView = onView,
                onChanged = { changes++ },
                onClose = { selected = null },
            )
        }
        // العنوان والمسار بين زر الرجوع والزر الثنائي
        Column(
            Modifier.fillMaxWidth().statusBarsPadding()
                .padding(start = 18.dp + 48.dp + 10.dp, end = 18.dp + DUAL_WIDTH + 10.dp, top = 8.dp)
                .heightIn(min = 48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                if (path == storageRoot.path) "هاتفي" else File(path).name.removeSuffix("!"),
                color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                path.removePrefix("/storage/"),
                color = Gray, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                // المسار من اليسار لليمين، فتصير النقاط بنهايته
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            )
        }
    }
}
