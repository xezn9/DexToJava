package dev.xezn.liquidfiles

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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

private class Loaded(val text: String, val readOnly: Boolean, val note: String?, val page: Int)

/**
 * الملف المفتوح. ‎XML الثنائي ينفك لملف نصي مؤقت ويرجع ثنائي عند الحفظ،
 * والملف اللي من داخل أرشيف يرجع لأرشيفه.
 */
private class Document(private val context: Context, private val source: File, val readOnly: Boolean) {
    private var binary: ByteArray? = null
    private var text = source
    private val origin = Archive.originOf(context, source)
    // نسخة كاش ما نعرف أصلها ما نعدلها
    private val orphan = origin == null && source.path.startsWith(context.cacheDir.path + "/")
    var pages = mutableListOf(0L, 0L)
        private set
    val count get() = pages.size - 1

    fun open(): Document {
        val head = source.inputStream().use { input -> ByteArray(16).let { it.copyOf(maxOf(input.read(it), 0)) } }
        if (BinaryXml.matches(head)) {
            val bytes = source.readBytes()
            binary = bytes
            text = File.createTempFile("xml", ".xml", context.cacheDir).apply { writeText(BinaryXml.decode(bytes)) }
        }
        pages = LargeText.pages(text)
        return this
    }

    fun load(page: Int): Loaded {
        val bytes = LargeText.read(text, pages[page], pages[page + 1])
        // إذا الترميز مو UTF-8 ما نسمح بالحفظ حتى ما يخرب الملف
        val strict = LargeText.strict(bytes)
        val locked = readOnly || orphan || strict == null
        val note = when {
            strict == null -> "ترميز غير UTF-8: للقراءة فقط"
            locked -> "للقراءة فقط"
            binary != null -> "XML ثنائي"
            else -> null
        }
        return Loaded(strict ?: String(bytes), locked, note, page)
    }

    fun save(page: Int, content: String) {
        val data = content.toByteArray()
        val delta = data.size - (pages[page + 1] - pages[page])
        LargeText.splice(text, pages[page], pages[page + 1], data)
        for (i in page + 1 until pages.size) pages[i] += delta
        commit()
    }

    fun search(from: Int, query: String, forward: Boolean) = LargeText.search(text, pages, from, query, forward)

    fun replaceAll(query: String, with: String) {
        LargeText.replaceAll(text, pages, query, with)
        pages = LargeText.pages(text)
        commit()
    }

    private fun commit() {
        binary?.let { original ->
            val encoded = BinaryXml.encode(text.readText(), original) {
                Resources.getSystem().getIdentifier(it, "attr", "android")
            }
            LargeText.rewrite(source) { out -> out.write(encoded) }
            binary = encoded
        }
        origin?.let { Archive.save(context, it, source) }
    }
}

private class Change(val start: Int, val before: String, val after: String)

/** يحمل EditText والتمرير والتراجع والبحث */
private class Editor(context: Context, initial: String, private val colored: Boolean, readOnly: Boolean, private val topPx: Int, private val bottomPx: Int) {
    private val density = context.resources.displayMetrics.density
    private val undo = ArrayDeque<Change>()
    private val redo = ArrayDeque<Change>()
    private var replaying = false
    private var mark: BackgroundColorSpan? = null
    private var vertical: ScrollView? = null

    // يختلف النص عن المحفوظ؟ نقارن المحتوى، فإذا رجعت التعديلات بإيدك يرجع false
    var dirty by mutableStateOf(false)
        private set
    private var saved = initial
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var scrolled by mutableIntStateOf(0)
        private set
    var wrap by mutableStateOf(true)
        private set
    private var fontSize = 14f

    val input = EditText(context).apply {
        setText(initial)
        background = null
        typeface = Typeface.MONOSPACE
        setTextColor(0xFFF2F2F7.toInt())
        highlightColor = 0x660A84FF
        setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize)
        gravity = Gravity.TOP or Gravity.LEFT
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val pad = (16 * density).toInt()
        setPadding(pad, 0, pad, 0)
        textCursorDrawable = GradientDrawable().apply {
            setColor(0xFF0A84FF.toInt())
            setSize((2 * density).toInt(), 0)
        }
        textSelectHandle?.setTintList(ColorStateList.valueOf(0xFF0A84FF.toInt()))
        textSelectHandleLeft?.setTintList(ColorStateList.valueOf(0xFF0A84FF.toInt()))
        textSelectHandleRight?.setTintList(ColorStateList.valueOf(0xFF0A84FF.toInt()))
        isSaveEnabled = false
        if (readOnly) {
            keyListener = null
            setTextIsSelectable(true)
        }
    }

    val root = FrameLayout(context)

    // التلوين: نحلل النص كله، ونلون بس الأسطر الظاهرة وحواليها حتى يبقى سريع
    private class Tint(color: Int) : ForegroundColorSpan(color)
    private var tokens: List<Highlight.Token>? = null
    private var painted = IntRange.EMPTY
    private val colorize = Runnable { paint() }

    private fun repaint(changed: Boolean = false) {
        if (!colored) return
        if (changed) {
            tokens = null
            painted = IntRange.EMPTY
        }
        root.removeCallbacks(colorize)
        root.postDelayed(colorize, if (changed) 120 else 30)
    }

    private fun paint() {
        val layout = input.layout ?: return
        val scroll = vertical ?: return
        val top = scroll.scrollY - topPx
        val height = scroll.height
        fun offset(y: Int) = layout.getLineForVertical(maxOf(y, 0))
        val first = layout.getLineStart(offset(top))
        val last = layout.getLineEnd(offset(top + height))
        if (tokens != null && first >= painted.first && last <= painted.last) return
        val from = layout.getLineStart(offset(top - height))
        val to = layout.getLineEnd(offset(top + 2 * height))
        val text = input.text
        val list = tokens ?: Highlight.tokens(text.toString()).also { tokens = it }
        text.getSpans(0, text.length, Tint::class.java).forEach { text.removeSpan(it) }
        for (token in list) {
            if (token.end <= from) continue
            if (token.start >= to) break
            text.setSpan(Tint(token.color), token.start, token.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        painted = from..to
    }

    init {
        input.addTextChangedListener(object : TextWatcher {
            private var before = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                before = s.substring(start, start + count)
            }
            override fun onTextChanged(s: CharSequence, start: Int, old: Int, count: Int) {
                repaint(changed = true)
                if (replaying) return
                val after = s.substring(start, start + count)
                if (before == after) return
                undo.addLast(Change(start, before, after))
                if (undo.size > 300) undo.removeFirst()
                redo.clear()
                update()
            }
            override fun afterTextChanged(s: Editable) {}
        })
        // أول رسم، وأي تغيير بالعرض أو حجم الخط
        input.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            painted = IntRange.EMPTY
            repaint()
        }
        build()
    }

    fun markSaved(text: String) {
        saved = text
        update()
    }

    private fun update() {
        dirty = !saved.contentEquals(input.text)
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
    }

    // لف الأسطر يحتاج ترتيب مختلف للواجهات
    private fun build() {
        (input.parent as? ViewGroup)?.removeView(input)
        root.removeAllViews()
        val context = root.context
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, topPx, 0, bottomPx)
            setOnScrollChangeListener { _, _, _, _, _ ->
                scrolled++
                repaint()
            }
        }
        input.setHorizontallyScrolling(!wrap)
        if (wrap) {
            scroll.addView(input, ViewGroup.LayoutParams(-1, -2))
        } else {
            val horizontal = HorizontalScrollView(context).apply {
                isFillViewport = true
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                addView(input, ViewGroup.LayoutParams(-2, -2))
                setOnScrollChangeListener { _, _, _, _, _ -> scrolled++ }
            }
            scroll.addView(horizontal, ViewGroup.LayoutParams(-1, -2))
        }
        vertical = scroll
        root.addView(scroll, ViewGroup.LayoutParams(-1, -1))
    }

    fun toggleWrap() {
        wrap = !wrap
        build()
    }

    fun zoom(step: Float) {
        fontSize = (fontSize + step).coerceIn(9f, 28f)
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize)
    }

    private fun apply(start: Int, remove: String, insert: String) {
        replaying = true
        input.text.replace(start, start + remove.length, insert)
        input.setSelection(start + insert.length)
        replaying = false
    }

    fun undo() {
        val change = undo.removeLastOrNull() ?: return
        apply(change.start, change.after, change.before)
        redo.addLast(change)
        update()
    }

    fun redo() {
        val change = redo.removeLastOrNull() ?: return
        apply(change.start, change.before, change.after)
        undo.addLast(change)
        update()
    }

    fun clearMark() {
        mark?.let { input.text.removeSpan(it) }
        mark = null
    }

    /** يدور على التالي أو السابق ويلف من البداية */
    fun find(query: String, forward: Boolean, wrapAround: Boolean = true): Boolean {
        if (query.isEmpty()) return false
        val text = input.text
        val current = mark?.let { text.getSpanStart(it) } ?: -1
        var at = if (forward) text.toString().indexOf(query, current + 1, true)
        else text.toString().lastIndexOf(query, if (current < 0) text.length else current - 1, true)
        if (at < 0 && wrapAround) at = if (forward) text.toString().indexOf(query, 0, true) else text.toString().lastIndexOf(query, text.length, true)
        clearMark()
        if (at < 0) return false
        mark = BackgroundColorSpan(0xAAFF9F0A.toInt()).also {
            text.setSpan(it, at, at + query.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        input.setSelection(at)
        input.post {
            val layout = input.layout ?: return@post
            val line = layout.getLineForOffset(at)
            vertical?.smoothScrollTo(0, layout.getLineTop(line) - (vertical!!.height - topPx - bottomPx) / 3)
            (input.parent as? HorizontalScrollView)?.smoothScrollTo(layout.getPrimaryHorizontal(at).toInt() - input.paddingLeft * 4, 0)
        }
        return true
    }

    fun replace(query: String, with: String) {
        val span = mark ?: return
        val start = input.text.getSpanStart(span)
        val end = input.text.getSpanEnd(span)
        clearMark()
        if (start >= 0) input.text.replace(start, end, with)
        find(query, true)
    }

    fun replaceAll(query: String, with: String) {
        if (query.isEmpty()) return
        clearMark()
        val old = input.text.toString()
        val new = old.replace(query, with, true)
        if (new != old) input.text.replace(0, old.length, new)
    }
}

@Composable
fun TextEditor(file: File, readOnly: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var error by remember(file) { mutableStateOf<String?>(null) }
    var page by remember(file) { mutableIntStateOf(0) }
    // يزيد حتى نعيد قراءة الصفحة
    var reload by remember(file) { mutableIntStateOf(0) }
    // بحث ننفذه بعد ما تنفتح الصفحة اللي لقيناه بيها
    var seek by remember(file) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val document by produceState<Document?>(null, file) {
        runCatching { withContext(Dispatchers.IO) { Document(context, file, readOnly).open() } }
            .onSuccess { value = it }
            .onFailure { error = it.message ?: it.toString() }
    }
    val loaded by produceState<Loaded?>(null, document, page, reload) {
        val current = document ?: return@produceState
        runCatching { withContext(Dispatchers.IO) { current.load(page.coerceIn(0, current.count - 1)) } }
            .onSuccess { value = it }
            .onFailure { error = it.message ?: it.toString() }
    }
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val editor = remember(loaded) {
        loaded?.let {
            val top = statusTop + with(density) { 76.dp.roundToPx() }
            val bottom = navBottom + with(density) { 90.dp.roundToPx() }
            Editor(context, it.text, Highlight.supports(file.name), it.readOnly, top, bottom)
        }
    }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf<TextFieldValue?>(null) }
    val dirty = editor?.dirty == true

    fun fail(e: Throwable) {
        if (e !is CancellationException) Toast.makeText(context, e.message ?: "تعذّر الحفظ", Toast.LENGTH_LONG).show()
    }

    fun save(then: () -> Unit = {}) {
        val current = editor ?: return
        val target = document ?: return
        val shown = loaded?.page ?: return
        if (saving) return
        saving = true
        val text = current.input.text.toString()
        scope.launch {
            runCatching { withPassword { withContext(Dispatchers.IO) { target.save(shown, text) } } }
                .onSuccess {
                    current.markSaved(text)
                    val apk = Archive.originOf(context, file)?.contains(".apk!/", true) == true
                    Toast.makeText(context, if (apk) "تم الحفظ. وقّع الـ APK قبل التثبيت" else "تم الحفظ", Toast.LENGTH_SHORT).show()
                    then()
                }
                .onFailure(::fail)
            saving = false
        }
    }

    fun goTo(target: Int) {
        if (dirty) Toast.makeText(context, "احفظ التغييرات أولاً", Toast.LENGTH_SHORT).show()
        else page = target
    }

    fun none() = Toast.makeText(context, "ماكو نتيجة", Toast.LENGTH_SHORT).show()

    // البحث بالصفحة الحالية، وإذا ما بيها ندور بباقي الملف
    fun go(forward: Boolean) {
        val current = editor ?: return
        val target = document ?: return
        if (target.count == 1) {
            if (!current.find(query, forward)) none()
            return
        }
        if (query.isEmpty() || current.find(query, forward, wrapAround = false)) return
        if (dirty) {
            Toast.makeText(context, "احفظ حتى أدور بباقي الصفحات", Toast.LENGTH_SHORT).show()
            return
        }
        val from = (loaded?.page ?: return) + if (forward) 1 else -1
        val wanted = query
        scope.launch {
            val found = withContext(Dispatchers.IO) { target.search(from, wanted, forward) }
            when (found) {
                -1 -> none()
                loaded?.page -> current.find(wanted, forward)
                else -> {
                    seek = wanted to forward
                    page = found
                }
            }
        }
    }

    fun replaceAll() {
        val current = editor ?: return
        val target = document ?: return
        if (target.count == 1) return current.replaceAll(query, replacement)
        if (query.isEmpty() || saving) return
        if (dirty) {
            Toast.makeText(context, "احفظ التغييرات أولاً", Toast.LENGTH_SHORT).show()
            return
        }
        saving = true
        val old = query
        val new = replacement
        scope.launch {
            runCatching { withPassword { withContext(Dispatchers.IO) { target.replaceAll(old, new) } } }
                .onSuccess {
                    reload++
                    Toast.makeText(context, "تم الاستبدال والحفظ بكل الملف", Toast.LENGTH_SHORT).show()
                }
                .onFailure(::fail)
            saving = false
        }
    }

    LaunchedEffect(editor) {
        val (wanted, forward) = seek ?: return@LaunchedEffect
        if (editor != null && loaded?.page == page) {
            seek = null
            editor.find(wanted, forward)
        }
    }

    fun closeSearch() {
        searching = false
        editor?.clearMark()
        focus.clearFocus()
    }

    fun back() {
        when {
            searching -> closeSearch()
            dirty -> asking = true
            else -> onClose()
        }
    }
    BackHandler { back() }

    val backdrop = rememberLayerBackdrop()
    GlasmioBackdropProvider(backdrop) {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) {
                // النص يمر تحت الضبابية، وهي تختفي تدريجياً من الأسفل
                TopBlur(height = 76.dp) {
                    Box(Modifier.fillMaxSize().imePadding()) {
                        editor?.let { current ->
                            key(current) {
                                AndroidView(
                                    factory = { current.root },
                                    modifier = Modifier.fillMaxSize(),
                                    // قراءة scrolled تعيد رسم الضبابية ويه التمرير
                                    update = { if (current.scrolled >= 0) it.invalidate() },
                                )
                            }
                        }
                        error?.let { Text("تعذّرت القراءة:\n$it", Modifier.align(Alignment.Center).padding(32.dp), color = Gray) }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // بعد أي تعديل يصير زر الرجوع زر حفظ
                    val canSave = dirty && loaded?.readOnly == false
                    SaveBackButton(
                        check = canSave, modifier = Modifier.size(48.dp),
                        onClick = { if (canSave) save() else back() },
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val status = if (dirty) "غير محفوظ" else loaded?.note
                        status?.let { Text(it, color = Gray, fontSize = 12.sp, maxLines = 1) }
                    }
                }
                if (searching && editor != null) {
                    GlassSurface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(26.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Field(query, "بحث", Modifier.weight(1f)) { query = it; editor.clearMark() }
                                Tool(Icons.Rounded.KeyboardArrowUp, "السابق") { go(false) }
                                Tool(Icons.Rounded.KeyboardArrowDown, "التالي") { go(true) }
                                Tool(Icons.Rounded.Close, "إغلاق") { closeSearch() }
                            }
                            if (loaded?.readOnly == false) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Field(replacement, "استبدال بـ", Modifier.weight(1f)) { replacement = it }
                                    Tool(Icons.Rounded.FindReplace, "استبدال") { editor.replace(query, replacement) }
                                    Tool(Icons.Rounded.DoneAll, "استبدال الكل") { replaceAll() }
                                }
                            }
                        }
                    }
                }
            }

            editor?.let { current ->
                Column(
                    Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                val total = document?.count ?: 1
                val shown = loaded?.page ?: 0
                if (total > 1) {
                    GlassSurface(shape = CircleShape) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tool(Icons.Rounded.KeyboardArrowUp, "الصفحة السابقة", shown > 0) { goTo(shown - 1) }
                            Text(
                                "${shown + 1} / $total",
                                Modifier.clickable { jump = TextFieldValue("") }.padding(vertical = 10.dp, horizontal = 6.dp),
                                color = Color.White, fontSize = 14.sp,
                            )
                            Tool(Icons.Rounded.KeyboardArrowDown, "الصفحة التالية", shown < total - 1) { goTo(shown + 1) }
                        }
                    }
                }
                GlassSurface(shape = CircleShape) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                        if (loaded?.readOnly == false) {
                            Tool(Icons.AutoMirrored.Rounded.Undo, "تراجع", current.canUndo) { current.undo() }
                            Tool(Icons.AutoMirrored.Rounded.Redo, "إعادة", current.canRedo) { current.redo() }
                        }
                        Tool(Icons.Rounded.Search, "بحث") { searching = true }
                        Tool(Icons.AutoMirrored.Rounded.WrapText, "لف الأسطر", tint = if (current.wrap) Color(0xFF0A84FF) else Color.White) { current.toggleWrap() }
                        Tool(Icons.Rounded.TextDecrease, "تصغير") { current.zoom(-1f) }
                        Tool(Icons.Rounded.TextIncrease, "تكبير") { current.zoom(1f) }
                    }
                }
                }
            }
        }

        GlasmioAlertDialog(
            visible = jump != null,
            onDismissRequest = { jump = null },
            title = "روح إلى صفحة",
            buttons = listOf(
                GlasmioAlertButtonSpec("إلغاء", { jump = null }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec("روح", {
                    jump?.text?.trim()?.toIntOrNull()?.let { goTo(it.coerceIn(1, document?.count ?: 1) - 1) }
                    jump = null
                }),
            ),
        ) {
            GlasmioAlertFieldGroup {
                GlasmioAlertTextField(jump ?: TextFieldValue(""), { if (jump != null) jump = it })
            }
        }

        GlasmioAlertDialog(
            visible = asking,
            onDismissRequest = { asking = false },
            title = "حفظ التغييرات؟",
            buttons = listOf(
                GlasmioAlertButtonSpec("إلغاء", { asking = false }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec("تجاهل", { asking = false; onClose() }, GlasmioAlertButtonRole.Destructive),
                GlasmioAlertButtonSpec("حفظ", { asking = false; save(onClose) }),
            ),
        )
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(icon, label, tint = if (enabled) tint else Color(0xFF636366)) }
}

@Composable
private fun Field(value: String, hint: String, modifier: Modifier, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange, modifier.padding(vertical = 10.dp), singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color(0xFF0A84FF)),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = Gray, fontSize = 16.sp)
                field()
            }
        },
    )
}
