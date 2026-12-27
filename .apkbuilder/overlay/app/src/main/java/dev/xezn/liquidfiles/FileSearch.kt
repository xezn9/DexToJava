package dev.xezn.liquidfiles

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import java.io.File
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** المهلة بعد آخر حرف قبل ما يبدي البحث: كبّرها أو صغّرها من هنا */
private const val TYPING_DELAY_MS = 900L
private const val MIN_ANIMATION_MS = 700L
private const val MAX_RESULTS = 300
private val SearchBlue = Color(0xFF0A84FF)

/** العنصر اللي نروحله من نتائج البحث ونضويه */
object Reveal {
    var path by mutableStateOf<String?>(null)
}

private class Hit(val file: File, val isDir: Boolean)

private fun children(context: Context, dir: String): List<Hit> = runCatching {
    when {
        Archive.isInside(dir) -> Archive.list(context, dir).map { Hit(File(dir, it.name), it.isDir) }
        isRestricted(dir) ->
            if (ShizukuAccess.ready) ShizukuAccess.list(dir).map { Hit(File(dir, it.name), it.isDir) } else emptyList()
        else -> File(dir).listFiles().orEmpty().map { Hit(it, it.isDirectory) }
    }
}.getOrDefault(emptyList()).filterNot { !Archive.isInside(dir) && it.file.name.startsWith(".") }

/** يبحث بالمجلد الحالي وكل اللي جوّاه، الأقرب أولاً، ويرسل النتائج أول بأول */
private fun search(context: Context, root: String, wanted: String): Flow<List<Hit>> = flow {
    val queue = ArrayDeque(listOf(root))
    val found = ArrayList<Hit>()
    var sent = 0
    var stamp = 0L
    while (queue.isNotEmpty() && found.size < MAX_RESULTS) {
        currentCoroutineContext().ensureActive()
        for (hit in children(context, queue.removeFirst())) {
            if (found.size < MAX_RESULTS && hit.file.name.contains(wanted, true)) found.add(hit)
            if (hit.isDir) queue.add(hit.file.path)
        }
        if (found.size != sent && SystemClock.uptimeMillis() - stamp > 150) {
            sent = found.size
            stamp = SystemClock.uptimeMillis()
            emit(found.toList())
        }
    }
    emit(found.toList())
}.flowOn(Dispatchers.IO)

/** عدسة تدور داخل موجات */
@Composable
private fun Radar(modifier: Modifier) {
    val loop = rememberInfiniteTransition(label = "radar")
    val t by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "t")
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            repeat(3) { i ->
                val p = (t + i / 3f) % 1f
                val radius = size.minDimension / 2f * (.2f + .8f * p)
                drawCircle(SearchBlue.copy(alpha = .22f * (1f - p)), radius)
                drawCircle(SearchBlue.copy(alpha = .8f * (1f - p)), radius, style = Stroke(1.5.dp.toPx()))
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val angle = t * 2f * Math.PI.toFloat()
            val orbit = maxWidth * .09f
            SfIcon(
                SfSymbol.Search, null,
                Modifier.offset(orbit * cos(angle), orbit * sin(angle)),
                tint = Color.White, size = maxWidth * .26f,
            )
        }
    }
}

@Composable
fun SearchScreen(folder: String, onPick: (File, Boolean) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Hit>()) }
    var searching by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    // زر البحث بالكيبورد يتخطى المهلة
    var now by remember { mutableIntStateOf(0) }
    var usedNow by remember { mutableIntStateOf(0) }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focus.requestFocus()
        keyboard?.show()
    }
    LaunchedEffect(query, now) {
        results = emptyList()
        searching = false
        done = false
        val wanted = query.trim()
        if (wanted.isEmpty()) return@LaunchedEffect
        if (now == usedNow) delay(TYPING_DELAY_MS)
        usedNow = now
        searching = true
        val start = SystemClock.uptimeMillis()
        search(context, folder, wanted).collect { results = it }
        delay(MIN_ANIMATION_MS - (SystemClock.uptimeMillis() - start))
        searching = false
        done = true
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        val place = if (folder == storageRoot.path) "هاتفي" else File(folder).name.removeSuffix("!")
        Text(
            when {
                done -> "${results.size} نتيجة في $place"
                searching -> "جاري البحث… ${results.size}"
                else -> "البحث في $place"
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            color = Color.White, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            when {
                searching && results.isEmpty() -> Radar(Modifier.size(180.dp))
                done && results.isEmpty() -> Text("ما لكينا شي", color = Gray, fontSize = 16.sp)
                results.isEmpty() -> Text("اكتب اسم الملف أو المجلد", color = Gray, fontSize = 15.sp)
                else -> Column(Modifier.fillMaxSize()) {
                    if (searching) Radar(Modifier.size(56.dp).align(Alignment.CenterHorizontally))
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(results) { hit ->
                            Row(
                                Modifier.fillMaxWidth().clickable { keyboard?.hide(); onPick(hit.file, hit.isDir) }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(48.dp), Alignment.Center) {
                                    if (hit.isDir) FolderIcon(hit.file) else FileIcon(hit.file)
                                }
                                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                    Text(hit.file.name, color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        hit.file.parent.orEmpty().removePrefix("/storage/"),
                                        color = Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(52.dp).background(Color(0xFF1C1C1E), CircleShape).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SfIcon(SfSymbol.Search, null, tint = SearchBlue, size = 22.dp)
                Box(Modifier.weight(1f).padding(start = 10.dp)) {
                    if (query.isEmpty()) Text("بحث", color = Gray, fontSize = 17.sp)
                    BasicTextField(
                        query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus),
                        textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                        cursorBrush = SolidColor(SearchBlue), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { now++; keyboard?.hide() }),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(52.dp).background(Color(0xFF1C1C1E), CircleShape)
                    .clickable { keyboard?.hide(); onClose() },
                Alignment.Center,
            ) { SfIcon("xmark", "إغلاق", tint = Color.White, size = 20.dp) }
        }
    }
}
