package dev.xezn.liquidfiles

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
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
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.icons.GlasmioIcon
import io.github.neoruaa.glasmio.ui.*
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import java.io.File
import kotlinx.coroutines.*

private val dexTabs = listOf(
    GlasmioTabItem(0, "الكلاسات", SfSymbol.FolderFilled),
    GlasmioTabItem(1, "بحث", SfSymbol.Search),
    GlasmioTabItem(2, "النصوص", SfSymbol.SquareStackFilled),
)
private val DexBlue = Color(0xFF0A84FF)
private val slide = tween<IntOffset>(350, easing = FastOutSlowInEasing)

/** نفس حركة المجلدات بالتطبيق */
private fun pages(deeper: Boolean) =
    if (deeper) slideInHorizontally(slide) { -it } togetherWith slideOutHorizontally(slide) { it / 4 }
    else slideInHorizontally(slide) { it / 4 } togetherWith slideOutHorizontally(slide) { -it }

private class Row1(val label: String, val key: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DexScreen(file: File, readOnly: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val origin = remember(file) { Archive.originOf(context, file) }
    var source by remember { mutableStateOf(file) }
    var classes by remember { mutableStateOf<List<String>?>(null) }
    var strings by remember { mutableStateOf<List<String>?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var inCode by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf(emptyList<String>()) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var menu by remember { mutableStateOf<String?>(null) }
    var editString by remember { mutableStateOf<String?>(null) }
    var newString by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    val recent = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var changes by remember { mutableIntStateOf(0) }
    val compact = remember { mutableFloatStateOf(0f) }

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
                val latest = origin?.let { Archive.extract(context, it) } ?: file
                latest to Dex.classes(latest).sorted()
            }
        }.onSuccess { source = it.first; classes = it.second; strings = null }
            .onFailure { Toast.makeText(context, it.message ?: "تعذّرت القراءة", Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(tab, classes, strings) {
        if (tab == 2 && strings == null && classes != null)
            strings = withContext(Dispatchers.Default) { runCatching { Dex.strings(source) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(query, inCode, classes, tab) {
        if (tab != 1 || query.isEmpty()) { hits = emptyList(); return@LaunchedEffect }
        delay(300)
        hits = withContext(Dispatchers.Default) {
            if (inCode) runCatching { Dex.search(source, query) }.getOrDefault(emptyList())
            else classes.orEmpty().filter { it.contains(query, true) }
        }
    }

    fun smali(name: String) = task {
        opened = withContext(Dispatchers.IO) { Archive.extract(context, "${origin ?: file.path}!/$name") } to readOnly
        recent.remove(name)
        recent.add(0, name)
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

    fun modify(block: () -> Unit) = task {
        withContext(Dispatchers.IO) {
            block()
            origin?.let { Archive.save(context, it, source) }
        }
        picked = emptySet()
        changes++
    }

    fun up() {
        folder = folder.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    }

    fun back() {
        when {
            picked.isNotEmpty() -> picked = emptySet()
            tab != 0 -> { tab = 0; query = "" }
            folder.isNotEmpty() -> up()
            else -> onClose()
        }
    }

    @Composable
    fun ClassList(rows: List<Row1>) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = listPadding()) {
            items(rows, key = { it.key }) { row ->
                val isFolder = row.key.endsWith('/')
                val on = row.key in picked
                val fill by androidx.compose.animation.animateColorAsState(if (on) DexBlue.copy(alpha = .25f) else Color.Transparent, label = "pick")
                fun toggle() { picked = if (on) picked - row.key else picked + row.key }
                Column(Modifier.animateItem()) {
                    Row(
                        Modifier.fillMaxWidth().background(fill).combinedClickable(
                            onClick = { if (isFolder) folder = row.key else if (picked.isNotEmpty()) toggle() else smali(row.key) },
                            onLongClick = { if (!isFolder) menu = row.key },
                        ).padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(52.dp), Alignment.Center) {
                            if (isFolder) PackageIcon() else ClassIcon()
                        }
                        Ltr(row.label, Modifier.weight(1f).padding(horizontal = 14.dp))
                    }
                    HorizontalDivider(Modifier.padding(start = 86.dp, end = 20.dp), color = Color(0xFF242426))
                }
            }
        }
    }

    val backdrop = rememberLayerBackdrop()
    GlasmioBackdropProvider(backdrop) {
        AnimatedContent(opened, transitionSpec = { pages(targetState != null) }, label = "code") { code ->
            if (code != null) {
                val state = remember(code.first) { CodeState() }
                var panel by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    TextEditor(code.first, code.second, state) { opened = null }
                    BackHandler(panel) { panel = false }
                    GlassSurface(
                        Modifier.align(Alignment.BottomEnd).imePadding().navigationBarsPadding().padding(12.dp).size(52.dp),
                        shape = CircleShape,
                    ) {
                        Box(Modifier.fillMaxSize().clickable { panel = !panel }, Alignment.Center) { GlasmioIcon("function", "الدوال", tint = Color.White) }
                    }
                    AnimatedVisibility(
                        panel, Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically(spring(dampingRatio = .8f, stiffness = 380f)) { it } + fadeIn(),
                        exit = slideOutVertically(slide) { it } + fadeOut(),
                    ) {
                        val members = state.lines.indices.filter { state.lines[it].startsWith(".method") || state.lines[it].startsWith(".field") }
                        GlassSurface(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).heightIn(max = 440.dp), shape = RoundedCornerShape(32.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                            // الهيدر ثابت فوق حتى يبقى زر الإغلاق ظاهر ويه التمرير
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("الدوال", Modifier.weight(1f), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { panel = false }) { GlasmioIcon("xmark", "إغلاق", tint = Color.White) }
                            }
                            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)) {
                                item {
                                    // الكلاسات المفتوحة مؤخراً مثل التابات
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(recent.toList()) { name ->
                                            Text(name.substringAfterLast('/').removeSuffix(".smali"), color = DexBlue,
                                                modifier = Modifier.background(Color(0x22FFFFFF), CircleShape).clickable {
                                                    if (state.dirty) Toast.makeText(context, "احفظ أولاً", Toast.LENGTH_SHORT).show()
                                                    else { panel = false; smali(name) }
                                                }.padding(horizontal = 14.dp, vertical = 8.dp))
                                        }
                                    }
                                }
                                items(members) { i ->
                                    Ltr(state.lines[i].substringAfter(' '), Modifier.fillMaxWidth().clickable {
                                        panel = false
                                        scope.launch { state.list.animateScrollToItem(i) }
                                    }.padding(vertical = 12.dp), 14.sp)
                                }
                            }
                            }
                        }
                    }
                }
            } else {
                BackHandler { back() }
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) {
                        TopBlur(height = 60.dp) {
                            AnimatedContent(tab to folder, transitionSpec = {
                                pages(targetState.first > initialState.first || targetState.second.length > initialState.second.length)
                            }, label = "tab") { (page, dir) ->
                                Box(Modifier.fillMaxSize().background(Color.Black)) {
                                    when (page) {
                                        0 -> ClassList(remember(classes, dir) {
                                            classes.orEmpty().filter { it.startsWith(dir) }.map { it.removePrefix(dir) }
                                                .map { if ('/' in it) it.substringBefore('/') + "/" else it }
                                                .distinct().sortedBy { !it.endsWith('/') }
                                                .map { Row1(it.removeSuffix("/").removeSuffix(".smali"), dir + it) }
                                        })
                                        1 -> ClassList(remember(hits) { hits.map { Row1(it.removeSuffix(".smali"), it) } })
                                        else -> {
                                            val shown = remember(strings, query) { strings.orEmpty().filter { it.contains(query, true) } }
                                            LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = listPadding()) {
                                                items(shown, key = { it }) { s ->
                                                    Ltr(s.ifEmpty { "\"\"" }, Modifier.animateItem().fillMaxWidth()
                                                        .clickable(enabled = !readOnly) { newString = s; editString = s }
                                                        .padding(horizontal = 20.dp, vertical = 14.dp), 14.sp, 2)
                                                    HorizontalDivider(color = Color(0xFF242426))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    BackButton(visible = true, onClick = ::back, modifier = Modifier.align(Alignment.TopStart)
                        .statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp).size(48.dp))
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 76.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(if (busy || classes == null || (tab == 2 && strings == null)) "جاري العمل…" else folder.ifEmpty { "${classes?.size} كلاس" },
                            color = Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AnimatedVisibility(picked.isNotEmpty() && !readOnly, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                            GlassSurface(shape = CircleShape) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable {
                                        val names = picked.toList()
                                        modify { names.forEach { Dex.remove(source, it) } }
                                    }.padding(horizontal = 24.dp, vertical = 14.dp)) {
                                    GlasmioIcon("trash.fill", null, tint = Color(0xFFFF453A), size = 20.dp)
                                    Text("حذف ${picked.size}", color = Color(0xFFFF453A), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        AnimatedVisibility(tab != 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            GlassSurface(Modifier.fillMaxWidth().height(50.dp), shape = CircleShape) {
                                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) {
                                        if (query.isEmpty()) Text("بحث", color = Gray)
                                        BasicTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(DexBlue))
                                    }
                                    if (tab == 1) Box(Modifier.clickable { inCode = !inCode }.padding(8.dp)) {
                                        GlasmioIcon(if (inCode) "curlybraces" else "textformat", "نوع البحث", tint = DexBlue)
                                    }
                                }
                            }
                        }
                        GlasmioNavigationBar(
                            items = dexTabs, selectedKey = tab,
                            onSelected = { tab = it; query = ""; picked = emptySet() },
                            onExpand = { compact.floatValue = 0f },
                            compactProgress = compact, compactSize = 48.dp,
                        )
                    }
                }
            }
        }
        GlasmioAlertDialog(
            visible = menu != null, onDismissRequest = { menu = null },
            title = menu?.substringAfterLast('/')?.removeSuffix(".smali") ?: "",
            buttons = listOfNotNull(
                GlasmioAlertButtonSpec("عرض Java", { menu?.let(::java); menu = null }),
                if (readOnly) null else GlasmioAlertButtonSpec("تحديد للحذف", { menu?.let { picked = picked + it }; menu = null }, GlasmioAlertButtonRole.Destructive),
                GlasmioAlertButtonSpec("إلغاء", { menu = null }, GlasmioAlertButtonRole.Cancel),
            ),
        )
        AnimatedVisibility(editString != null, enter = fadeIn() + scaleIn(initialScale = .9f), exit = fadeOut() + scaleOut(targetScale = .9f)) {
            BackHandler { editString = null }
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).imePadding().padding(24.dp), Alignment.Center) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("تبديل النص بكل الكلاسات", color = Color.White, fontWeight = FontWeight.Bold)
                        BasicTextField(newString, { newString = it }, Modifier.fillMaxWidth().heightIn(max = 200.dp),
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(DexBlue))
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("إلغاء", color = Gray, modifier = Modifier.clickable { editString = null }.padding(10.dp))
                            Text("تبديل", color = DexBlue, modifier = Modifier.clickable {
                                val old = editString
                                val new = newString
                                editString = null
                                if (old != null && old != new) modify { Dex.replaceString(source, old, new) }
                            }.padding(10.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun listPadding() = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp, bottom = 220.dp,
)

/** أسماء الكود دائماً من اليسار لليمين */
@Composable
private fun Ltr(text: String, modifier: Modifier, size: TextUnit = 17.sp, lines: Int = 1) {
    Text(text, modifier, color = Color.White, fontSize = size, maxLines = lines, overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Right, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
}
