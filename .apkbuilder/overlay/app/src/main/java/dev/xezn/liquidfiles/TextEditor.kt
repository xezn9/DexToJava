package dev.xezn.liquidfiles

import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.onFocusChanged
import android.content.Context
import android.content.res.Resources
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import io.github.neoruaa.glasmio.icons.GlasmioIcon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay

private const val Z = "\u200B" // حتى نعرف ضغطة المسح بأول السطر
private const val MIN_SPIN_MS = 600L // أقل مدة لدائرة التحميل

/** محتوى الملف كأسطر، يبقى محفوظ لما تتنقل بين الكود والاستعراض */
class CodeState {
    private class Change(val id: Int, val at: Int, val old: List<String>, val new: List<String>)
    val lines = mutableStateListOf<String>()
    val list = LazyListState()
    private val undo = mutableStateListOf<Change>()
    private val redo = mutableStateListOf<Change>()
    private var next = 0
    private var savedId by mutableIntStateOf(0)
    private var newline = "\n"
    var ready by mutableStateOf(false)
    var locked by mutableStateOf(true)
    var note: String? = null
    var binary: ByteArray? = null
    var asking by mutableStateOf(false)
    var editing by mutableIntStateOf(-1)
    var all by mutableStateOf(false)
    var field by mutableStateOf(TextFieldValue())
    val stamp get() = undo.lastOrNull()?.id ?: 0
    val dirty get() = stamp != savedId
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun set(text: String) {
        if ("\r\n" in text) newline = "\r\n"
        lines.clear()
        lines.addAll(text.replace("\r\n", "\n").split('\n'))
        ready = true
    }

    fun text() = lines.joinToString(newline)
    fun saved(id: Int) { savedId = id }

    private fun swap(at: Int, count: Int, new: List<String>) {
        lines.removeRange(at, at + count)
        lines.addAll(at, new)
    }

    fun edit(at: Int, count: Int, new: List<String>, merge: Boolean = false) {
        val last = undo.lastOrNull()
        val join = merge && last != null && last.id != savedId && last.at == at && last.new.size == 1 && count == 1 && new.size == 1
        val old = if (join) undo.removeAt(undo.lastIndex).old else lines.subList(at, at + count).toList()
        undo.add(Change(++next, at, old, new))
        redo.clear()
        swap(at, count, new)
    }

    fun undo() {
        val c = undo.removeLastOrNull() ?: return
        editing = -1
        swap(c.at, c.new.size, c.old)
        redo.add(c)
    }

    fun redo() {
        val c = redo.removeLastOrNull() ?: return
        editing = -1
        swap(c.at, c.old.size, c.new)
        undo.add(c)
    }

    /** يحذف النص المحدد. إذا متكرر ناخذ الأقرب للسطر [near] */
    fun cut(selected: String, near: Int): Boolean {
        val wanted = selected.replace("\r", "").replace("\n", "")
        if (wanted.isEmpty()) return false
        // نطابق بدون نهايات الأسطر، لأن التحديد ممكن يجي بيها أو بدونها
        val starts = IntArray(lines.size)
        val flat = StringBuilder()
        lines.forEachIndexed { i, line -> starts[i] = flat.length; flat.append(line) }
        fun lineAt(at: Int): Int {
            var low = 0
            var high = lines.lastIndex
            while (low < high) {
                val mid = (low + high + 1) / 2
                if (starts[mid] <= at) low = mid else high = mid - 1
            }
            return low
        }
        var best = -1
        var distance = Int.MAX_VALUE
        var at = flat.indexOf(wanted)
        while (at >= 0) {
            val away = kotlin.math.abs(lineAt(at) - near)
            if (away < distance) { best = at; distance = away }
            at = flat.indexOf(wanted, at + 1)
        }
        if (best < 0) return false
        val first = lineAt(best)
        val last = lineAt(best + wanted.length - 1)
        val rest = lines[first].substring(0, best - starts[first]) + lines[last].substring(best + wanted.length - starts[last])
        editing = -1
        edit(first, last - first + 1, listOf(rest))
        return true
    }

    fun focus(line: Int, column: Int) {
        editing = line
        field = TextFieldValue(Z + lines[line], TextRange(column.coerceIn(0, lines[line].length) + 1))
    }

    fun type(value: TextFieldValue) {
        val i = editing
        if (i !in lines.indices) return
        // تحديد الكل بالسطر معناه كل الملف، لأن كل سطر حقل لوحده
        if (value.text == field.text && value.text.isNotEmpty() && value.selection.min == 0 && value.selection.max == value.text.length) {
            editing = -1
            all = true
            return
        }
        if (!value.text.startsWith(Z)) {
            if (value.text == lines[i] && i > 0) {
                val previous = lines[i - 1]
                edit(i - 1, 2, listOf(previous + value.text))
                focus(i - 1, previous.length)
            } else {
                type(TextFieldValue(Z + value.text, TextRange(value.selection.end + 1)))
            }
            return
        }
        val body = value.text.substring(1)
        if ('\n' in body) {
            val before = value.text.substring(1, value.selection.end.coerceAtLeast(1))
            edit(i, 1, body.split('\n'))
            focus(i + before.count { it == '\n' }, before.substringAfterLast('\n').length)
        } else {
            field = value
            if (body != lines[i]) edit(i, 1, listOf(body), merge = true)
        }
    }
}

private class Tints(val lines: List<String>, val starts: IntArray, val tokens: List<Highlight.Token>)

private fun tints(lines: List<String>): Tints {
    val starts = IntArray(lines.size)
    for (i in 1 until lines.size) starts[i] = starts[i - 1] + lines[i - 1].length + 1
    return Tints(lines, starts, Highlight.tokens(lines.joinToString("\n")))
}

/** يلون سطر واحد بس، وقت ما يظهر */
private fun paint(line: String, index: Int, all: Tints?, query: String, shift: Int = 0) = buildAnnotatedString {
    append(if (shift == 1) Z + line else line)
    if (all != null) {
        val fresh = all.lines.getOrNull(index) === line
        val base = if (fresh) all.starts[index] else 0
        val tokens = if (fresh) all.tokens else Highlight.tokens(line)
        var low = 0
        var high = tokens.size
        while (low < high) {
            val mid = (low + high) / 2
            if (tokens[mid].end <= base) low = mid + 1 else high = mid
        }
        while (low < tokens.size && tokens[low].start < base + line.length) {
            val token = tokens[low++]
            val from = (token.start - base).coerceAtLeast(0)
            val to = (token.end - base).coerceAtMost(line.length)
            if (to > from) addStyle(SpanStyle(color = Color(token.color)), from + shift, to + shift)
        }
    }
    if (query.isNotEmpty()) {
        var at = line.indexOf(query, 0, true)
        while (at >= 0) {
            addStyle(SpanStyle(background = Color(0x99FF9F0A)), at + shift, at + query.length + shift)
            at = line.indexOf(query, at + query.length, true)
        }
    }
}

private val codeStyle = TextStyle(
    color = Color(0xFFABB2BF), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 21.sp,
    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
)

/** ‎LazyColumn يبني بس الأسطر اللي على الشاشة */
@Composable
private fun CodeView(state: CodeState, colored: Boolean, query: String, current: Int, top: androidx.compose.ui.unit.Dp) {
    val all by produceState<Tints?>(null, state.stamp, state.ready) {
        if (!colored || !state.ready) return@produceState
        if (state.stamp != 0) delay(400)
        val copy = state.lines.toList()
        value = withContext(Dispatchers.Default) { tints(copy) }
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // التكبير والتصغير بإصبعين، ويبقى محفوظ للمرة الجاية
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("code", Context.MODE_PRIVATE) }
    var zoom by remember { mutableFloatStateOf(prefs.getFloat("zoom", 1f)) }
    val style = codeStyle.copy(fontSize = codeStyle.fontSize * zoom, lineHeight = codeStyle.lineHeight * zoom)
    val char = remember(density, zoom) { measurer.measure("0000000000", style).size.width / 10f }
    val longest by remember(state) { derivedStateOf { state.lines.maxOfOrNull { it.length + 3 * it.count { c -> c == '\t' } } ?: 0 } }
    val gutter = with(density) { (char * (state.lines.size.toString().length + 2)).toDp() }
    val side = rememberScrollState()
    LaunchedEffect(current) {
        if (current in state.lines.indices) {
            state.list.scrollToItem(current, -with(density) { 120.dp.roundToPx() })
            val column = state.lines[current].indexOf(query, 0, true)
            side.animateScrollTo((column * char - 200).toInt().coerceAtLeast(0))
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var pinching = false
                    do {
                        // Initial حتى ناخذ الإصبعين قبل التمرير والتحديد
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            pinching = true
                            zoom = (zoom * event.calculateZoom()).coerceIn(0.5f, 3f)
                        }
                        // بعد ما يبدأ التكبير ما نخلي الإصبع الباقي يمرر أو يفتح الكتابة
                        if (pinching) event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    if (pinching) prefs.edit().putFloat("zoom", zoom).apply()
                }
            }.horizontalScroll(side),
        ) {
            val screen = with(density) { context.resources.displayMetrics.widthPixels.toDp() }
            val width = with(density) { (longest * char * 1.15f).coerceAtMost(60000f).toDp() } + gutter + 40.dp
            // تغييره يمسح التحديد القديم بعد القص أو تحديد الكل
            var epoch by remember { mutableIntStateOf(0) }
            var listTop by remember { mutableFloatStateOf(0f) }
            DisposableEffect(state, state.locked) {
                io.github.neoruaa.glasmio.ui.GlasmioSelectAll.handler = {
                    state.editing = -1
                    state.all = true
                    epoch++
                }
                io.github.neoruaa.glasmio.ui.GlasmioSelectionCut.handler = if (state.locked) null else { text, top ->
                    val y = top - listTop
                    val items = state.list.layoutInfo.visibleItemsInfo
                    val near = items.lastOrNull { it.offset - state.list.layoutInfo.viewportStartOffset <= y } ?: items.firstOrNull()
                    if (state.cut(text, near?.index ?: 0)) GlassToast.show("تم القص")
                    else GlassToast.show("تم النسخ، بس تعذّر حذف التحديد")
                    epoch++
                }
                onDispose {
                    io.github.neoruaa.glasmio.ui.GlasmioSelectAll.handler = null
                    io.github.neoruaa.glasmio.ui.GlasmioSelectAll.blocked = false
                    io.github.neoruaa.glasmio.ui.GlasmioSelectionCut.handler = null
                }
            }
            val clip = androidx.compose.ui.platform.LocalClipboardManager.current
            fun copyAll(cut: Boolean) {
                runCatching { clip.setText(androidx.compose.ui.text.AnnotatedString(state.text())) }
                    .onSuccess {
                        if (cut) state.edit(0, state.lines.size, listOf(""))
                        GlassToast.show(if (cut) "تم قص الكل" else "تم نسخ الكل")
                    }
                    .onFailure { GlassToast.show("النص كبير على الحافظة") }
                state.all = false
            }
            io.github.neoruaa.glasmio.ui.GlasmioAlertDialog(
                visible = state.all,
                onDismissRequest = { state.all = false },
                title = "تم تحديد كل النص",
                message = "${state.lines.size} سطر",
                buttons = listOfNotNull(
                    io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec("نسخ الكل", { copyAll(false) }),
                    io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec("قص الكل", { copyAll(true) }).takeIf { !state.locked },
                    io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec("إلغاء", { state.all = false }, io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole.Cancel),
                ),
            )
            key(epoch) {
            androidx.compose.foundation.text.selection.SelectionContainer {
            LazyColumn(
                Modifier.width(maxOf(width, screen)).fillMaxHeight().onGloballyPositioned { listTop = it.positionOnScreen().y }, state.list,
                contentPadding = PaddingValues(top = top, bottom = 110.dp),
            ) {
                items(state.lines.size) { i ->
                    val line = state.lines.getOrNull(i) ?: return@items
                    val found = query.isNotEmpty() && line.contains(query, true)
                    val back = if (i == current) Color(0x66FF9F0A) else if (found) Color(0x33FF9F0A) else if (state.all) Color(0x660A84FF) else Color.Transparent
                    Row(Modifier.fillMaxWidth().background(back)) {
                        androidx.compose.foundation.text.selection.DisableSelection { Text("${i + 1}", Modifier.width(gutter).padding(end = 10.dp), style = style.copy(color = Color(0xFF6B7385), textAlign = androidx.compose.ui.text.style.TextAlign.End)) }
                        if (state.editing == i) {
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            androidx.compose.foundation.text.selection.DisableSelection {
                            BasicTextField(
                                state.field, state::type, Modifier.weight(1f).focusRequester(focus),
                                textStyle = style, cursorBrush = SolidColor(Color(0xFF0A84FF)),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii),
                                visualTransformation = VisualTransformation {
                                    TransformedText(paint(it.text.removePrefix(Z), i, all, query, if (it.text.startsWith(Z)) 1 else 0), OffsetMapping.Identity)
                                },
                            )
                            }
                        } else {
                            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                            Text(
                                paint(line, i, all, query),
                                Modifier.weight(1f).pointerInput(i, line, state.locked) {
                                    // ضغطة سريعة تعدّل، والضغطة المطولة تبقى للتحديد
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val up = waitForUpOrCancellation()
                                        if (up != null && !state.locked && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis)
                                            state.focus(i, layout?.getOffsetForPosition(up.position) ?: line.length)
                                    }
                                },
                                style = style, softWrap = false, maxLines = 1, onTextLayout = { layout = it },
                            )
                        }
                    }
                }
            }
            }
            }
        }
    }
}

private fun open(context: Context, file: File, readOnly: Boolean, state: CodeState) {
    val bytes = file.readBytes()
    val isBinary = BinaryXml.matches(bytes.copyOf(minOf(16, bytes.size)))
    // إذا الترميز مو UTF-8 ما نسمح بالحفظ حتى ما يخرب الملف
    val strict = if (isBinary) BinaryXml.decode(bytes) else LargeText.strict(bytes)
    val orphan = Archive.originOf(context, file) == null && file.path.startsWith(context.cacheDir.path + "/")
    state.binary = bytes.takeIf { isBinary }
    state.locked = readOnly || orphan || strict == null
    state.note = if (strict == null) "ترميز غير UTF-8: للقراءة فقط" else if (state.locked) "للقراءة فقط" else if (isBinary) "XML ثنائي" else null
    state.set(strict ?: String(bytes))
    // ملف فارغ: نبدي الكتابة مباشرة ويطلع الكيبورد
    if (bytes.isEmpty() && !state.locked) state.focus(0, 0)
}

private fun write(context: Context, file: File, state: CodeState, text: String) {
    val original = state.binary
    val data = if (original == null) text.toByteArray() else BinaryXml.encode(text, original) {
        Resources.getSystem().getIdentifier(it, "attr", "android")
    }.also { state.binary = it }
    LargeText.rewrite(file) { it.write(data) }
    Archive.originOf(context, file)?.let { Archive.save(context, it, file) }
}

@Composable
fun TextEditor(file: File, readOnly: Boolean, state: CodeState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var current by remember { mutableIntStateOf(-1) }
    var replacing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val wanted = if (searching) query else ""
    val found by remember(wanted) {
        derivedStateOf { if (wanted.isEmpty()) emptyList() else state.lines.indices.filter { state.lines[it].contains(wanted, true) } }
    }
    LaunchedEffect(state) {
        if (!state.ready) runCatching { withContext(Dispatchers.IO) { open(context, file, readOnly, state) } }
            .onFailure { error = it.message ?: it.toString() }
    }

    fun save(then: () -> Unit = {}) {
        if (saving) return
        saving = true
        val id = state.stamp
        val text = state.text()
        scope.launch {
            val start = SystemClock.uptimeMillis()
            runCatching { withPassword { withContext(Dispatchers.IO) { write(context, file, state, text) } } }
                .onSuccess {
                    // الملف الصغير ينحفظ بلحظة، فنخلي الحركة تبين
                    delay(MIN_SPIN_MS - (SystemClock.uptimeMillis() - start))
                    state.saved(id)
                    GlassToast.show("تم الحفظ")
                    then()
                }
                .onFailure { if (it !is CancellationException) GlassToast.show(it.message ?: "تعذّر الحفظ") }
            saving = false
        }
    }

    fun go(forward: Boolean) {
        if (found.isEmpty()) return
        state.editing = -1
        current = if (forward) found.firstOrNull { it > current } ?: found.first()
        else found.lastOrNull { it < current } ?: found.last()
    }

    fun closeSearch() {
        searching = false
        current = -1
        focus.clearFocus()
    }

    fun back() {
        when {
            saving -> Unit // ما نطلع بنص الحفظ
            searching -> closeSearch()
            state.dirty -> state.asking = true
            else -> onClose()
        }
    }
    BackHandler { back() }

    val backdrop = rememberLayerBackdrop()
    val background = Color(0xFF282C34)
    val top = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() } + 72.dp
    GlasmioBackdropProvider(backdrop) {
        Box(Modifier.fillMaxSize().background(background).pointerInput(Unit) { detectTapGestures { } }) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(background)) {
                TopBlur(height = 76.dp) {
                    Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                        CodeView(state, Highlight.supports(file.name), wanted, current, top)
                        error?.let { Text("تعذّرت القراءة:\n$it", Modifier.align(Alignment.Center).padding(32.dp), color = Gray) }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val canSave = state.dirty && !state.locked
                    SaveBackButton(check = canSave, loading = saving, modifier = Modifier.size(48.dp), onClick = { if (canSave) save() else back() })
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val status = if (searching && wanted.isNotEmpty()) "${found.size} سطر" else if (state.dirty) "غير محفوظ" else state.note
                        status?.let { Text(it, color = Gray, fontSize = 12.sp, maxLines = 1) }
                    }
                    // مكان زر الاستعراض
                    if (file.extension.lowercase() in setOf("html", "htm")) Spacer(Modifier.width(DUAL_HEIGHT))
                }
                if (searching) {
                    GlassSurface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(26.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val first = remember { FocusRequester() }
                                LaunchedEffect(Unit) { first.requestFocus() }
                                // يروح لأول نتيجة وانت تكتب، وزر البحث بالكيبورد يروح للي بعدها
                                Field(query, "بحث", Modifier.weight(1f).focusRequester(first), onSearch = { go(true) }) { text ->
                                    if (text != query) {
                                        query = text
                                        state.editing = -1
                                        current = if (text.isEmpty()) -1 else state.lines.indexOfFirst { it.contains(text, true) }
                                    }
                                }
                                if (!state.locked) Tool("arrow.triangle.2.circlepath", "إظهار الاستبدال") { replacing = !replacing }
                                Tool("chevron.up", "السابق") { go(false) }
                                Tool("chevron.down", "التالي") { go(true) }
                                Tool("xmark", "إغلاق") { closeSearch() }
                            }
                            if (!state.locked && replacing) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Field(replacement, "استبدال بـ", Modifier.weight(1f)) { replacement = it }
                                    Tool("arrow.2.squarepath", "استبدال") {
                                        if (current in found) {
                                            state.editing = -1
                                            state.edit(current, 1, state.lines[current].replaceFirst(query, replacement, true).split('\n'))
                                        } else go(true)
                                    }
                                    Tool("checkmark.circle.fill", "استبدال الكل") {
                                        if (found.isNotEmpty()) {
                                            state.editing = -1
                                            val new = state.lines.joinToString("\n").replace(query, replacement, true)
                                            state.edit(0, state.lines.size, new.split('\n'))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            GlassSurface(
                Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom = 10.dp),
                shape = CircleShape,
            ) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                    if (!state.locked) {
                        Tool("arrow.uturn.backward", "تراجع", state.canUndo) { state.undo() }
                        Tool("arrow.uturn.forward", "إعادة", state.canRedo) { state.redo() }
                    }
                    Tool("magnifyingglass", "بحث") { searching = true }
                }
            }
        }

        GlasmioAlertDialog(
            visible = state.asking,
            onDismissRequest = { state.asking = false },
            title = "حفظ التغييرات؟",
            buttons = listOf(
                GlasmioAlertButtonSpec("إلغاء", { state.asking = false }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec("تجاهل", { state.asking = false; onClose() }, GlasmioAlertButtonRole.Destructive),
                GlasmioAlertButtonSpec("حفظ", { state.asking = false; save(onClose) }),
            ),
        )
    }
}

@Composable
private fun Tool(icon: String, label: String, enabled: Boolean = true, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { GlasmioIcon(icon, label, tint = if (enabled) tint else Color(0xFF636366)) }
}

@Composable
private fun Field(value: String, hint: String, modifier: Modifier, onSearch: (() -> Unit)? = null, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange,
        modifier.onFocusChanged { io.github.neoruaa.glasmio.ui.GlasmioSelectAll.blocked = it.isFocused }
            .padding(vertical = 10.dp),
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            imeAction = if (onSearch != null) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Done,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() }),
        textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color(0xFF0A84FF)),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = Gray, fontSize = 16.sp)
                field()
            }
        },
    )
}
