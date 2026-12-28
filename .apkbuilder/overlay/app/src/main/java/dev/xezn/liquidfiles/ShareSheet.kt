package dev.xezn.liquidfiles

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.neoruaa.glasmio.icons.SfIcon
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Target(val label: String, val component: ComponentName, val icon: ImageBitmap)

private class ShareData(val intent: Intent, val title: String, val detail: String, val symbol: String)

/** أي مشاركة بالتطبيق تمر من هنا */
object Share {
    private var current by mutableStateOf<Any?>(null)

    fun file(context: Context, file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(file.name, uri) }
            current = ShareData(intent, file.name, Formatter.formatShortFileSize(context, file.length()), "doc.text")
        }.onFailure { GlassToast.show("تعذّرت المشاركة") }
    }

    fun files(context: Context, files: List<File>) {
        if (files.size == 1) return file(context, files.first())
        runCatching {
            val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
            val clip = ClipData.newRawUri("files", uris.first())
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = clip }
            val size = Formatter.formatShortFileSize(context, files.sumOf { it.length() })
            current = ShareData(intent, "الملفات: ${files.size}", size, "doc.on.doc")
        }.onFailure { GlassToast.show("تعذّرت المشاركة") }
    }

    fun text(text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        current = ShareData(intent, "مشاركة النص", text.trim().take(120), "doc.on.doc")
    }

    @Composable
    fun Host() {
        val data = current as? ShareData ?: return
        key(data) { ShareSheet(data) { current = null } }
    }
}

/** كل التطبيقات اللي تقبل هذي المشاركة */
private fun targets(context: Context, intent: Intent): List<Target> {
    val manager = context.packageManager
    return manager.queryIntentActivities(intent, 0)
        .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
        .map { info ->
            val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
            info.loadIcon(manager).apply {
                setBounds(0, 0, 144, 144)
                draw(Canvas(bitmap))
            }
            Target(
                info.loadLabel(manager).toString(),
                ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                bitmap.asImageBitmap(),
            )
        }
}

/** ورقة المشاركة بنفس شكل قائمة الملف */
@Composable
private fun ShareSheet(data: ShareData, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = remember { BottomMenuState() }
    val apps by produceState<List<Target>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { targets(context, data.intent) }.getOrDefault(emptyList()) }
    }

    fun close() {
        if (sheet.closing) return
        scope.launch {
            sheet.hide()
            onDismiss()
        }
    }

    BottomMenu(sheet, onDismiss = ::close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2C2C2E)),
                Alignment.Center,
            ) { SfIcon(data.symbol, null, size = 26.dp, tint = Color.White) }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(data.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(data.detail, color = Gray, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(32.dp)).background(Color(0xFF1C1C1E)).padding(8.dp),
        ) {
            val list = apps
            if (list == null || list.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) {
                    Text(if (list == null) "جاري التحميل…" else "ماكو تطبيق يقبل هذي المشاركة", color = Gray)
                }
            } else {
                list.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { app ->
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable {
                                    runCatching { context.startActivity(Intent(data.intent).setComponent(app.component)) }
                                        .onFailure { GlassToast.show("تعذّرت المشاركة") }
                                    close()
                                }.padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Image(app.icon, app.label, Modifier.size(56.dp))
                                Text(
                                    app.label, Modifier.padding(top = 6.dp), color = Color.White, fontSize = 12.sp,
                                    textAlign = TextAlign.Center, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
