package dev.xezn.liquidfiles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class FileType(val label: String, val color: Long)

/** لإضافة نوع جديد: ضيف سطر هنا */
private fun typeOf(ext: String): FileType = when (ext) {
    "apk", "apks", "xapk", "apkm" -> FileType("APK", 0xFF34A853)
    "pdf" -> FileType("PDF", 0xFFD32F2F)
    "dex" -> FileType("DEX", 0xFF00897B)
    "xml" -> FileType("XML", 0xFFEF6C00)
    "txt", "log" -> FileType("TXT", 0xFF78909C)
    "html", "htm" -> FileType("HTML", 0xFFE44D26)
    "css" -> FileType("CSS", 0xFF2965F1)
    "js" -> FileType("JS", 0xFFC9A400)
    "yml", "yaml" -> FileType("YML", 0xFFD81B60)
    "so", "a", "aar", "lib" -> FileType("LIB", 0xFF8D6E63)
    "jar" -> FileType("JAR", 0xFFB5651D)
    "zip" -> FileType("ZIP", 0xFFF9A825)
    "rar" -> FileType("RAR", 0xFF7B1FA2)
    "tar", "tgz", "tbz2", "txz" -> FileType("TAR", 0xFF6D4C41)
    "gz", "bz2", "xz" -> FileType(ext.uppercase(), 0xFF00695C)
    // باقي الملفات النصية
    "java" -> FileType("JAVA", 0xFFE76F00)
    "kt", "kts" -> FileType("KT", 0xFF7F52FF)
    "json" -> FileType("JSON", 0xFF5C6BC0)
    "md" -> FileType("MD", 0xFF546E7A)
    "gradle", "properties", "pro", "toml", "ini", "cfg", "conf", "prop" -> FileType("CFG", 0xFF607D8B)
    "sh", "py", "c", "cpp", "h", "php", "ts", "sql", "csv" -> FileType(ext.uppercase(), 0xFF3949AB)
    else -> FileType("", 0xFF5F6368)
}

// المفتاح يتغير إذا انبدل الملف
private val apkIcons = LruCache<String, ImageBitmap>(80)

private fun loadApkIcon(context: Context, file: File): ImageBitmap? = runCatching {
    val pm = context.packageManager
    val app = pm.getPackageArchiveInfo(file.path, 0)!!.applicationInfo!!
    app.sourceDir = file.path
    app.publicSourceDir = file.path
    val drawable = app.loadIcon(pm)
    val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, 128, 128)
    drawable.draw(AndroidCanvas(bitmap))
    bitmap.asImageBitmap()
}.getOrNull()

private val thumbnails = LruCache<String, ImageBitmap>(120)

private fun loadThumbnail(context: Context, file: File): ImageBitmap? = runCatching {
    val source = when {
        !Archive.isInside(file.path) -> file
        // استخراج من 7z لكل صورة بطيء، فنبقي الأيقونة العادية
        ".7z!" in file.path.lowercase() -> return@runCatching null
        else -> Archive.extract(context, file.path)
    }
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
        var sample = 1
        while (minOf(info.size.width, info.size.height) / (sample * 2) >= 128) sample *= 2
        decoder.setTargetSampleSize(sample)
    }.asImageBitmap()
}.getOrNull()

@Composable
fun FileIcon(file: File) {
    val context = LocalContext.current
    val ext = file.extension.lowercase()
    if (ext == "smali") {
        ClassIcon()
        return
    }
    if (ext == "apk") {
        val key = "${file.path}:${file.lastModified()}"
        val icon by produceState(apkIcons[key], key) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { loadApkIcon(context, file) }?.also { apkIcons.put(key, it) }
            }
        }
        icon?.let {
            Image(it, null, Modifier.size(42.dp))
            return
        }
    }
    // الصور تعرض مصغرة من الصورة نفسها
    if (isImage(file.name)) {
        val key = "${file.path}:${file.lastModified()}"
        val thumb by produceState(thumbnails[key], key) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { loadThumbnail(context, file) }?.also { thumbnails.put(key, it) }
            }
        }
        thumb?.let {
            Image(it, null, Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            return
        }
    }
    // أيقونات جاهزة من صور
    val picture = when (ext) {
        "html", "htm" -> R.drawable.ic_file_html
        "css" -> R.drawable.ic_file_css
        "js" -> R.drawable.ic_file_js
        else -> null
    }
    if (picture != null) {
        Image(painterResource(picture), null, Modifier.size(46.dp))
        return
    }
    if (ext == "zip") return ZipIcon()
    if (ext == "7z") return SevenZIcon()
    val type = typeOf(ext)
    Box(Modifier.size(36.dp, 44.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val fold = w * 0.3f
            val r = 4.dp.toPx()
            val page = Path().apply {
                moveTo(r, 0f)
                lineTo(w - fold, 0f)
                lineTo(w, fold)
                lineTo(w, h - r)
                quadraticTo(w, h, w - r, h)
                lineTo(r, h)
                quadraticTo(0f, h, 0f, h - r)
                lineTo(0f, r)
                quadraticTo(0f, 0f, r, 0f)
                close()
            }
            drawPath(page, Color(0xFFD9D9DE))
            val corner = Path().apply {
                moveTo(w - fold, 0f)
                lineTo(w - fold, fold)
                lineTo(w, fold)
                close()
            }
            drawPath(corner, Color(0xFF9A9AA0))
            if (type.label.isEmpty()) {
                // ملف غير معروف: خطوط فقط
                for (i in 0..2) drawRect(Color(0xFF8E8E93), Offset(w * 0.2f, h * (0.45f + i * 0.15f)), Size(w * 0.6f, h * 0.05f))
            } else {
                drawRoundRect(Color(type.color), Offset(0f, h * 0.52f), Size(w, h * 0.34f), CornerRadius(2.dp.toPx()))
            }
        }
        if (type.label.isNotEmpty()) {
            // حجم ثابت حتى ما يكبر ويه خط النظام
            val textSize = with(LocalDensity.current) { (if (type.label.length > 4) 8.dp else 10.dp).toSp() }
            Box(Modifier.fillMaxWidth().offset(y = 23.dp).height(15.dp), Alignment.Center) {
                Text(type.label, color = Color.White, fontSize = textSize, lineHeight = textSize, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** zip: مجلد أصفر بسحّاب */
@Composable
private fun ZipIcon() = Canvas(Modifier.size(44.dp, 38.dp)) {
    val w = size.width
    val h = size.height
    val r = CornerRadius(w * 0.1f)
    drawRoundRect(Color(0xFFE09B12), Offset.Zero, Size(w * 0.5f, h * 0.35f), r)
    drawRoundRect(Color(0xFFFFC233), Offset(0f, h * 0.14f), Size(w, h * 0.86f), r)
    val tooth = Size(w * 0.09f, h * 0.07f)
    for (i in 0..5) drawRect(Color(0xFF5D4300), Offset(w * if (i % 2 == 0) 0.56f else 0.65f, h * (0.14f + i * 0.085f)), tooth)
    drawRoundRect(Color(0xFF5D4300), Offset(w * 0.57f, h * 0.66f), Size(w * 0.16f, h * 0.22f), CornerRadius(w * 0.04f))
}

/** 7z: صندوق بنفسجي مكتوب عليه */
@Composable
private fun SevenZIcon() {
    val textSize = with(LocalDensity.current) { 14.dp.toSp() }
    Box(Modifier.size(42.dp), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRoundRect(Color(0xFF7E3FB2), Offset(0f, h * 0.04f), Size(w, h * 0.24f), CornerRadius(w * 0.08f))
            drawRoundRect(Color(0xFFAF52DE), Offset(w * 0.06f, h * 0.32f), Size(w * 0.88f, h * 0.64f), CornerRadius(w * 0.1f))
        }
        Text("7z", Modifier.offset(y = 6.dp), color = Color.White, fontSize = textSize, lineHeight = textSize, fontWeight = FontWeight.Black)
    }
}
