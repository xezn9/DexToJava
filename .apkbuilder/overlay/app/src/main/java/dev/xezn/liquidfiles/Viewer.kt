package dev.xezn.liquidfiles

import io.github.neoruaa.glasmio.icons.SfIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.zIndex
import android.graphics.ImageDecoder
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.GlassSurface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val imageTypes = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")

fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in imageTypes

private fun isHtml(name: String) = name.substringAfterLast('.', "").lowercase() in setOf("html", "htm")

/** نعرف الملف النصي من محتواه مو من صيغته: ما بيه بايت صفري */
private fun isText(file: File): Boolean = runCatching {
    file.inputStream().use { input ->
        val head = ByteArray(8192)
        val n = input.read(head)
        n <= 0 || BinaryXml.matches(head.copyOf(n)) || (0 until n).none { head[it] == 0.toByte() }
    }
}.getOrDefault(false)

/** ملف فارغ أو نصي: ينفع يتعدل بالمحرر */
fun isEditable(file: File) = file.length() == 0L || isText(file)

fun canView(file: File) = isImage(file.name) || isHtml(file.name) || isText(file)

/** واجهة العرض: صورة، أو معاينة HTML، أو محرر النصوص */
@Composable
fun Viewer(path: String, readOnly: Boolean, onClose: () -> Unit) {
    if (File(path).extension.equals("dex", true) && !CreatedFiles.has(LocalContext.current, path)) return DexScreen(File(path), readOnly, onClose)
    val file = File(path)
    val state = remember(path) { CodeState() }
    val context = LocalContext.current
    // الملف الفارغ أو المصنوع بزر + يروح للمحرر. نقرر مرة وحدة حتى ما يتبدل بعد الحفظ
    val plain = remember(path) {
        file.length() == 0L || (!isHtml(file.name) && CreatedFiles.has(context, path) && isText(file))
    }
    when {
        plain -> TextEditor(file, readOnly, state, onClose)
        isImage(file.name) -> Page(file.name, onClose) { ImageView(file) }
        isHtml(file.name) -> HtmlViewer(file, readOnly, state, onClose)
        else -> TextEditor(file, readOnly, state, onClose)
    }
}

/** إذا اكو تعديلات ما انحفظت ناخذ نسخة مؤقتة بيها، والملف الأصلي ما يتغير */
private fun latest(context: android.content.Context, file: File, state: CodeState): File =
    if (!state.dirty) file
    else File(context.cacheDir, "share/${file.name}").also {
        it.parentFile!!.mkdirs()
        it.writeText(state.text())
    }

private fun openInChrome(context: android.content.Context, file: File) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(uri, "text/html")
                .setPackage("com.android.chrome")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.onFailure { GlassToast.show("تعذّر الفتح بكروم") }
}

/** استعراض وكود بنفس الزر، وتعديلاتك تبقى بين الوضعين */
@Composable
private fun HtmlViewer(file: File, readOnly: Boolean, state: CodeState, onClose: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf(false) }
    var run by remember { mutableIntStateOf(0) }
    var request by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val backdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    var running by remember { mutableStateOf(false) }
    // الزر يتحول بعد ما تخلص حركة القائمة، حتى تندمج بنفس شكله وبعدين يتمدد أو ينكمش
    var single by remember { mutableStateOf(code) }
    LaunchedEffect(running, code) { if (!running) single = code }
    val anchor = with(density) {
        DualAnchor(18.dp.toPx(), top + 8.dp.toPx(), (if (single) DUAL_HEIGHT else DUAL_WIDTH).toPx(), DUAL_HEIGHT.toPx())
    }
    Box(Modifier.fillMaxSize()) {
        BackHandler(!code && state.dirty) { code = true; state.asking = true }
        if (code) TextEditor(file, readOnly, state, onClose)
        else Page(file.name, { if (state.dirty) { code = true; state.asking = true } else onClose() }, false,
            action = { Spacer(Modifier.width(DUAL_WIDTH)) },
        ) {
            key(run) { HtmlView(file, if (state.dirty) state.text() else null) }
        }
        GlasmioBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop))
            Box(Modifier.fillMaxSize(), androidx.compose.ui.AbsoluteAlignment.TopLeft) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    DualButton(
                        expanded = !single, hidden = menu, onClick = { request++ },
                        modifier = Modifier.absoluteOffset { IntOffset(anchor.left.toInt(), anchor.top.toInt()) },
                        second = { c, k, color -> reload(c, k, color) },
                        onSecond = { run++ },
                    )
                }
            }
            MenuMorph(anchor, request, menuHeight = 233.dp, onRunning = { running = it }, pillIcons = { l, cy, w, k, a ->
                val color = Color.White.copy(alpha = a.coerceIn(0f, 1f))
                val x = l + w * if (single) 0.5f else 0.232f
                for (i in -1..1) drawCircle(color, 2.dp.toPx() * k, Offset(x, cy + i * 6.dp.toPx() * k))
                if (!single) reload(Offset(l + w * 0.778f, cy), k, color)
            }, items = { close ->
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Column(Modifier.padding(8.dp)) {
                    listOf(false to "استعراض", true to "كود").forEach { (value, label) ->
                        Row(
                            Modifier.fillMaxWidth().height(52.dp).clickable { code = value; close() }.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SfIcon(if (value) "chevron.left.forwardslash.chevron.right" else "eye", null, size = 22.dp, tint = Color.White)
                            Spacer(Modifier.width(14.dp))
                            Text(label, Modifier.weight(1f), color = Color.White, fontSize = 17.sp)
                            if (code == value) SfIcon("checkmark", null, size = 18.dp, tint = Color(0xFF34C759))
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(9.dp).padding(horizontal = 16.dp), Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
                    }
                    listOf(
                        Triple("square.and.arrow.up", "مشاركة") { Share.file(context, latest(context, file, state)) },
                        Triple("safari", "فتح في المتصفح") { openInChrome(context, latest(context, file, state)) },
                    ).forEach { (icon, label, action) ->
                        Row(
                            Modifier.fillMaxWidth().height(52.dp).clickable { close(); action() }.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SfIcon(icon, null, size = 22.dp, tint = Color.White)
                            Spacer(Modifier.width(14.dp))
                            Text(label, color = Color.White, fontSize = 17.sp)
                        }
                    }
                }
            } }) { menu = it }
        }
    }
}

fun DrawScope.reload(c: Offset, k: Float, color: Color) {
    val r = 8.dp.toPx() * k
    val line = 2.dp.toPx() * k
    drawArc(color, -50f, 290f, false, c - Offset(r, r), Size(r * 2, r * 2), style = Stroke(line, cap = StrokeCap.Round))
    val tip = c + Offset(r * 0.64f, -r * 0.77f)
    drawLine(color, tip, tip + Offset(0f, -r * 0.6f), line, StrokeCap.Round)
    drawLine(color, tip, tip + Offset(-r * 0.6f, 0f), line, StrokeCap.Round)
}

/** رأس الصفحة: رجوع وعنوان وزر اختياري */
@Composable
private fun Page(
    title: String, onClose: () -> Unit, glassOverContent: Boolean = true,
    action: @Composable () -> Unit = {}, content: @Composable () -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    GlasmioBackdropProvider(backdrop) {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
            // صفحة الويب ما نلتقطها للزجاج، لأن رسمها مرتين يسبب لاق قوي
            if (glassOverContent) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black)) { content() }
            } else {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black))
                content()
            }
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(visible = true, onClick = onClose, modifier = Modifier.size(48.dp))
                Text(
                    title, Modifier.weight(1f).padding(horizontal = 12.dp), color = Color.White,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                action()
            }
        }
    }
}

@Composable
private fun ImageView(file: File) {
    var failed by remember(file) { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    // الصور الضخمة نصغرها حتى ما تخلص الذاكرة
                    var sample = 1
                    while (maxOf(info.size.width, info.size.height) / sample > 4096) sample *= 2
                    decoder.setTargetSampleSize(sample)
                }.asImageBitmap()
            }.getOrNull()
        }
        failed = value == null
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            // تكبير بإصبعين، وضغطتين ترجعها
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    val x = size.width * (scale - 1f) / 2f
                    val y = size.height * (scale - 1f) / 2f
                    offset = if (scale == 1f) Offset.Zero
                    else Offset((offset.x + pan.x * scale).coerceIn(-x, x), (offset.y + pan.y * scale).coerceIn(-y, y))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = if (scale > 1f) 1f else 2.5f
                    offset = Offset.Zero
                })
            },
        Alignment.Center,
    ) {
        image?.let {
            Image(
                it, null,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
                contentScale = ContentScale.Fit,
            )
        }
        if (failed) Text("تعذّر عرض الصورة", color = Gray)
    }
}

// عنوان https وهمي: الصفحة تشتغل مثل ما بالمتصفح، وصور الإنترنت ما تنحظر بسبب file://
private const val LOCAL_HOST = "appassets.androidplatform.net"

private val webTypes = setOf(
    "html", "htm", "css", "js", "mjs", "json", "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico",
    "woff", "woff2", "ttf", "otf", "mp4", "webm", "mp3", "ogg", "wav", "glb", "gltf", "wasm",
)

private fun eager(html: String) = html.replace("loading=\"lazy\"", "loading=\"eager\"")

/** ملفات مجلد الصفحة فقط، وبس أنواع الويب */
private fun local(page: File, path: String, draft: String?): android.webkit.WebResourceResponse {
    val root = page.absoluteFile.parentFile!!.canonicalFile
    val target = File(root, path.removePrefix("/")).canonicalFile
    val isPage = target == page.canonicalFile
    val type = target.extension.lowercase()
    val mime = when {
        isPage -> "text/html"
        type == "js" || type == "mjs" -> "text/javascript"
        type == "wasm" -> "application/wasm"
        else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(type) ?: "application/octet-stream"
    }
    if (isPage && draft != null) return android.webkit.WebResourceResponse(mime, "UTF-8", eager(draft).byteInputStream())
    val allowed = isPage || (type in webTypes && target.path.startsWith(root.path.trimEnd('/') + "/"))
    val stream: java.io.InputStream? = if (!allowed) null else runCatching {
        // بايت ببايت (Latin-1) حتى ما يتغير ترميز الملف
        if (isPage) eager(target.readText(Charsets.ISO_8859_1)).byteInputStream(Charsets.ISO_8859_1) else target.inputStream()
    }.getOrNull()
    return android.webkit.WebResourceResponse(mime, null, stream ?: "".byteInputStream()).apply {
        if (stream == null) setStatusCodeAndReasonPhrase(404, "Not Found")
    }
}

@Composable
private fun HtmlView(file: File, draft: String?) {
    val context = LocalContext.current
    val ready by produceState(WebCache.ready(context, file), file) {
        if (value) return@produceState
        withContext(Dispatchers.IO) { runCatching { WebCache.prefetch(context, file, draft ?: file.readText()) } }
        value = true
    }
    if (!ready) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = Color.White)
                Text("جاري تحميل الصور…", Modifier.padding(top = 14.dp), color = Gray)
            }
        }
        return
    }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // بدون هذا يصير ارتفاع الصفحة صفر (height:100% و vh و vmin)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest) =
                        if (request.url.host == LOCAL_HOST) local(file, request.url.path.orEmpty(), draft)
                        else if (request.method == "GET" && request.requestHeaders.any { it.key.equals("Accept", true) && it.value.startsWith("image/") })
                            WebCache.get(view.context, request.url.toString())
                        else null

                    // إذا انهار محرك الصفحة ما ينغلق التطبيق وياه
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        (view.parent as? ViewGroup)?.removeView(view)
                        GlassToast.show("الصفحة أثقل من المعاينة، افتحها ككود")
                        return true
                    }
                }
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // مثل المتصفح
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.userAgentString = settings.userAgentString.replace("; wv", "")
                webChromeClient = android.webkit.WebChromeClient()
                // صفحة محلية تكدر تحمل ملفاتها من الإنترنت
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                loadUrl("https://$LOCAL_HOST/${android.net.Uri.encode(file.name)}")
            }
        },
        onRelease = { it.destroy() },
        // تحت الرأس حتى ما ينغطي أعلى الصفحة
        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp).navigationBarsPadding(),
    )
}

fun DrawScope.dots(c: Offset, k: Float, color: Color) {
    for (i in -1..1) drawCircle(color, 2.dp.toPx() * k, c + Offset(i * 6.dp.toPx() * k, 0f))
}
