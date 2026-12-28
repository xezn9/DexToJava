package dev.xezn.liquidfiles

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AppItem(val label: String, val version: String, val packageName: String, val system: Boolean) {
    val iconKey get() = "$packageName:$version"
}

/**
 * قائمة التطبيقات وأيقوناتها تبقى بالذاكرة، ونسخة من الأسماء تنحفظ بالكاش،
 * فتطلع فوراً حتى بعد إغلاق التطبيق، وتتحدث بالخلفية.
 */
object AppList {
    var apps by mutableStateOf<List<AppItem>?>(null)
        private set
    val icons = LruCache<String, ImageBitmap>(600)
    private val lock = Mutex()

    private fun cacheFile(context: Context) = File(context.cacheDir, "apps.tsv")

    private fun restore(context: Context): List<AppItem>? = runCatching {
        cacheFile(context).readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size == 4) AppItem(p[0], p[1], p[2], p[3] == "1") else null
        }.ifEmpty { null }
    }.getOrNull()

    private fun scan(context: Context): List<AppItem> {
        val pm = context.packageManager
        val clean = Regex("[\\t\\r\\n]")
        return pm.getInstalledPackages(0).mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            AppItem(
                app.loadLabel(pm).toString().replace(clean, " "),
                (info.versionName ?: "1").replace(clean, " "),
                info.packageName,
                app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun loadIcon(context: Context, app: AppItem): ImageBitmap? = icons.get(app.iconKey) ?: runCatching {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        context.packageManager.getApplicationIcon(app.packageName)
            .apply { setBounds(0, 0, 128, 128) }.draw(Canvas(bitmap))
        bitmap.asImageBitmap().also { icons.put(app.iconKey, it) }
    }.getOrNull()

    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        lock.withLock {
            if (apps == null) withContext(Dispatchers.IO) { restore(app) }?.let { apps = it }
            val fresh = withContext(Dispatchers.IO) { runCatching { scan(app) }.getOrNull() } ?: return
            apps = fresh
            withContext(Dispatchers.IO) {
                runCatching {
                    cacheFile(app).writeText(fresh.joinToString("\n") {
                        "${it.label}\t${it.version}\t${it.packageName}\t${if (it.system) 1 else 0}"
                    })
                }
                // الأيقونات تتجهز مسبقاً حتى ما تظهر وحدة وحدة
                fresh.forEach {
                    ensureActive()
                    loadIcon(app, it)
                }
            }
        }
    }
}

/** يحفظ التطبيق بمجلد MT2، والتطبيق المقسّم ينحفظ كل أجزائه بملف apks */
private fun extract(context: Context, app: AppItem): File {
    val info = context.packageManager.getApplicationInfo(app.packageName, 0)
    val folder = File(storageRoot, "MT2").apply { mkdirs() }
    val splits = info.splitSourceDirs.orEmpty()
    val name = "${app.label}_${app.version}".replace(Regex("[\\\\/:*?\"<>|\\n]"), "_")
    val out = File(folder, name + if (splits.isEmpty()) ".apk" else ".apks")
    val temp = File(folder, "${app.packageName}.tmp")
    try {
        if (splits.isEmpty()) File(info.sourceDir).copyTo(temp, overwrite = true)
        else ZipOutputStream(temp.outputStream().buffered()).use { zip ->
            (listOf(info.sourceDir) + splits).map(::File).forEach { part ->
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

private const val STAGGER_MS = 650

/** واجهة استخراج APK: تنمو من زر النقاط الثلاث، والتطبيقات تدخل وحدة ورا وحدة */
@Composable
fun ApkPage(visible: Boolean, query: String, onChoose: (AppItem) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val grow = remember { Animatable(0f) }
    val stagger = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) grow.animateTo(1f, spring(dampingRatio = .8f, stiffness = 240f))
        else grow.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(visible) {
        if (visible) {
            stagger.snapTo(0f)
            stagger.animateTo(1f, tween(STAGGER_MS, easing = LinearEasing))
        }
    }
    // يبقى مرسوم لحد ما تخلص حركة الخروج
    val gone by remember { derivedStateOf { grow.value <= .001f } }
    if (!visible && gone) return

    // تحديث بالخلفية كل ما تنفتح، والقائمة القديمة ظاهرة
    LaunchedEffect(Unit) { AppList.refresh(context) }
    BackHandler(visible, onBack)

    val apps = AppList.apps
    val list = remember(apps, query) {
        apps?.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(query) { scroll.scrollToItem(0) }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.ime.union(WindowInsets.navigationBars).asPaddingValues().calculateBottomPadding()

    // تعتيم اللي جوّا أثناء الحركة
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = grow.value.coerceIn(0f, 1f) }
            .background(Color.Black.copy(alpha = .7f)),
    )
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val p = grow.value
                val scale = .55f + .45f * p
                scaleX = scale
                scaleY = scale
                // مكان زر النقاط الثلاث
                transformOrigin = TransformOrigin(.12f, .06f)
                alpha = (p * 2.5f).coerceIn(0f, 1f)
                shape = RoundedCornerShape(48.dp * (1f - p).coerceIn(0f, 1f))
                clip = p < 1f
            }
            .drawWithContent {
                drawContent()
                // حافة زجاجية خفيفة حتى يبين شكل الصفحة على الأسود
                val edge = (1f - grow.value).coerceIn(0f, 1f)
                if (edge > .01f) drawRoundRect(
                    Color.White.copy(alpha = .35f * edge),
                    cornerRadius = CornerRadius(48.dp.toPx() * edge),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        TopBlur(height = 64.dp) {
            if (list == null) Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            else if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("ماكو نتائج", color = Color.Gray)
            }
            else LazyColumn(
                Modifier.fillMaxSize(), scroll,
                contentPadding = PaddingValues(top = statusTop + 64.dp, bottom = bottom + 96.dp),
            ) {
                itemsIndexed(list, key = { _, app -> app.packageName }) { index, app ->
                    val icon by produceState<ImageBitmap?>(AppList.icons.get(app.iconKey), app.iconKey) {
                        if (value == null) value = withContext(Dispatchers.IO) { AppList.loadIcon(context, app) }
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .graphicsLayer {
                                // بس الصفوف الأولى الظاهرة تتحرك
                                if (index < 12) {
                                    val x = ((stagger.value * STAGGER_MS - 60f - index * 30f) / 240f).coerceIn(0f, 1f)
                                    val e = 1f - (1f - x) * (1f - x) * (1f - x)
                                    alpha = e
                                    translationY = (1f - e) * 40.dp.toPx()
                                }
                            }
                            .clickable { onChoose(app) }.padding(20.dp, 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(46.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        Column(Modifier.padding(horizontal = 14.dp)) {
                            Text(app.label, color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                app.packageName + if (app.system) " • نظام" else "",
                                color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        // العنوان بجنب زر الرجوع، مثل واجهة المجلدات
        Box(
            Modifier.fillMaxWidth().statusBarsPadding()
                .padding(start = 18.dp + 48.dp + 10.dp, end = 18.dp, top = 8.dp).height(48.dp),
            Alignment.CenterStart,
        ) {
            Text("استخراج APK", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** تأكيد الاستخراج ورسالة النجاح، [chosen] = null يعني مخفي */
@Composable
fun ApkDialogs(chosen: AppItem?, onDismiss: () -> Unit, onOpen: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<File?>(null) }
    GlasmioAlertDialog(
        visible = chosen != null,
        onDismissRequest = { if (!busy) onDismiss() },
        title = if (busy) "جاري الاستخراج…" else "استخراج التطبيق؟",
        message = chosen?.label,
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { if (!busy) onDismiss() }, GlasmioAlertButtonRole.Cancel, !busy),
            GlasmioAlertButtonSpec("استخراج", {
                val app = chosen
                if (app != null && !busy) {
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { extract(context, app) } }
                            .onSuccess { saved = it }
                            .onFailure { GlassToast.show("تعذّر الاستخراج، تأكد من إذن الملفات والمساحة") }
                        onDismiss()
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
            GlasmioAlertButtonSpec("الذهاب للمكان", { val file = saved; saved = null; file?.let(onOpen) }),
        ),
    )
}
