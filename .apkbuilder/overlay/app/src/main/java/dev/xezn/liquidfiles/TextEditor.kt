package dev.xezn.liquidfiles

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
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
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_EDIT = 1024 * 1024
private const val MAX_VIEW = 512 * 1024

private class Loaded(val text: String, val readOnly: Boolean, val note: String?)

private fun read(file: File, readOnly: Boolean): Loaded {
    // نقرا لحد الحد الأعلى + 1 حتى نعرف إذا الملف أكبر
    val head = file.inputStream().use { input ->
        val buffer = ByteArray(minOf(file.length(), MAX_EDIT + 1L).toInt())
        var n = 0
        while (n < buffer.size) {
            val got = input.read(buffer, n, buffer.size - n)
            if (got < 0) break
            n += got
        }
        buffer.copyOf(n)
    }
    if (BinaryXml.matches(head)) {
        require(file.length() <= 4 * MAX_EDIT) { "الملف كبير جداً" }
        return Loaded(BinaryXml.decode(file.readBytes()), true, "XML ثنائي: للقراءة فقط")
    }
    if (head.size > MAX_EDIT) {
        return Loaded(String(head, 0, MAX_VIEW), true, "ملف كبير: أول 512KB للقراءة فقط")
    }
    // إذا الترميز مو UTF-8 ما نسمح بالحفظ حتى ما يخرب الملف
    val strict = runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(head)).toString() }.getOrNull()
    return when {
        strict == null -> Loaded(String(head), true, "ترميز غير UTF-8: للقراءة فقط")
        else -> Loaded(strict, readOnly, if (readOnly) "للقراءة فقط" else null)
    }
}

/** نكتب لملف مؤقت ثم نبدل، حتى ما يتلف الأصلي إذا انقطع الحفظ */
private fun write(file: File, text: String) {
    val temp = File.createTempFile(".save", ".tmp", file.parentFile)
    try {
        temp.writeText(text)
        check(temp.renameTo(file))
    } finally {
        temp.delete()
    }
}

private class Change(val id: Int, val start: Int, val before: String, val after: String)

/** يحمل EditText والتمرير والتراجع والبحث */
private class Editor(context: Context, initial: String, readOnly: Boolean, private val topPx: Int, private val bottomPx: Int) {
    private val density = context.resources.displayMetrics.density
    private val undo = ArrayDeque<Change>()
    private val redo = ArrayDeque<Change>()
    private var nextId = 1
    private var replaying = false
    private var mark: BackgroundColorSpan? = null
    private var vertical: ScrollView? = null

    var version by mutableIntStateOf(0)
        private set
    var savedVersion by mutableIntStateOf(0)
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

    init {
        input.addTextChangedListener(object : TextWatcher {
            private var before = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                before = s.substring(start, start + count)
            }
            override fun onTextChanged(s: CharSequence, start: Int, old: Int, count: Int) {
                if (replaying) return
                val after = s.substring(start, start + count)
                if (before == after) return
                undo.addLast(Change(nextId++, start, before, after))
                if (undo.size > 300) undo.removeFirst()
                redo.clear()
                update()
            }
            override fun afterTextChanged(s: Editable) {}
        })
        build()
    }

    private fun update() {
        version = undo.lastOrNull()?.id ?: 0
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
            setOnScrollChangeListener { _, _, _, _, _ -> scrolled++ }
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
    fun find(query: String, forward: Boolean): Boolean {
        if (query.isEmpty()) return false
        val text = input.text
        val current = mark?.let { text.getSpanStart(it) } ?: -1
        var at = if (forward) text.toString().indexOf(query, current + 1, true)
        else text.toString().lastIndexOf(query, if (current < 0) text.length else current - 1, true)
        if (at < 0) at = if (forward) text.toString().indexOf(query, 0, true) else text.toString().lastIndexOf(query, text.length, true)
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
    var error by remember(file) { mutableStateOf<String?>(null) }
    val loaded by produceState<Loaded?>(null, file) {
        runCatching { withContext(Dispatchers.IO) { read(file, readOnly) } }
            .onSuccess { value = it }
            .onFailure { error = it.message ?: it.toString() }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val editor = remember(loaded) {
        loaded?.let {
            val top = statusTop + with(density) { 76.dp.roundToPx() }
            val bottom = navBottom + with(density) { 90.dp.roundToPx() }
            Editor(context, it.text, it.readOnly, top, bottom)
        }
    }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val dirty = editor != null && editor.version != editor.savedVersion

    fun save(then: () -> Unit = {}) {
        val current = editor ?: return
        if (saving) return
        saving = true
        val version = current.version
        val text = current.input.text.toString()
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { write(file, text) } }
                .onSuccess {
                    current.savedVersion = version
                    Toast.makeText(context, "تم الحفظ", Toast.LENGTH_SHORT).show()
                    then()
                }
                .onFailure { Toast.makeText(context, "تعذّر الحفظ", Toast.LENGTH_SHORT).show() }
            saving = false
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
                    BackButton(visible = true, onClick = ::back, modifier = Modifier.size(48.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val status = if (dirty) "غير محفوظ" else loaded?.note
                        status?.let { Text(it, color = Gray, fontSize = 12.sp, maxLines = 1) }
                    }
                    if (loaded?.readOnly == false) {
                        GlasmioIconButton(onClick = { save() }, modifier = Modifier.size(48.dp), enabled = dirty && !saving) {
                            Icon(Icons.Rounded.Check, "حفظ", tint = if (dirty) Color(0xFF0A84FF) else Gray)
                        }
                    }
                }
                if (searching && editor != null) {
                    GlassSurface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(26.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Field(query, "بحث", Modifier.weight(1f)) { query = it; editor.clearMark() }
                                fun go(forward: Boolean) {
                                    if (!editor.find(query, forward)) Toast.makeText(context, "ماكو نتيجة", Toast.LENGTH_SHORT).show()
                                }
                                Tool(Icons.Rounded.KeyboardArrowUp, "السابق") { go(false) }
                                Tool(Icons.Rounded.KeyboardArrowDown, "التالي") { go(true) }
                                Tool(Icons.Rounded.Close, "إغلاق") { closeSearch() }
                            }
                            if (loaded?.readOnly == false) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Field(replacement, "استبدال بـ", Modifier.weight(1f)) { replacement = it }
                                    Tool(Icons.Rounded.FindReplace, "استبدال") { editor.replace(query, replacement) }
                                    Tool(Icons.Rounded.DoneAll, "استبدال الكل") { editor.replaceAll(query, replacement) }
                                }
                            }
                        }
                    }
                }
            }

            editor?.let { current ->
                GlassSurface(
                    Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    shape = CircleShape,
                ) {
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
