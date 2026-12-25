package dev.xezn.liquidfiles

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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

private fun sendIntent(context: Context, file: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    return Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(file.name, uri) }
}

/** كل التطبيقات اللي تقبل هذا النوع من الملفات */
private fun targets(context: Context, file: File): List<Target> {
    val manager = context.packageManager
    return manager.queryIntentActivities(sendIntent(context, file), 0)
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

/** ورقة المشاركة من الأسفل: اسم الملف وتحته التطبيقات. تنسحب للأسفل حتى تنسد */
@Composable
fun ShareSheet(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    val apps by produceState<List<Target>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { targets(context, file) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(Unit) { shown.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 380f)) }

    fun close() {
        scope.launch {
            shown.animateTo(0f, tween(220))
            onDismiss()
        }
    }

    fun send(target: Target) {
        runCatching { context.startActivity(sendIntent(context, file).setComponent(target.component)) }
            .onFailure { Toast.makeText(context, "تعذّرت المشاركة", Toast.LENGTH_SHORT).show() }
        close()
    }
    BackHandler { close() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.4f))
                .pointerInput(Unit) { detectTapGestures { close() } },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { translationY = (1f - shown.value) * size.height + drag }
                .clip(RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp))
                .background(Color(0xFF1A1A1A))
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding(),
        ) {
            Column(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag > 100.dp.toPx()) close() else drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { _, amount -> drag = (drag + amount).coerceAtLeast(0f) }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(top = 12.dp, bottom = 18.dp).size(68.dp, 7.dp).clip(CircleShape).background(Color.White))
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2C2C2E)),
                        Alignment.Center,
                    ) { SfIcon("doc.text", null, size = 24.dp, tint = Color.White) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(file.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Formatter.formatShortFileSize(context, file.length()), color = Gray, fontSize = 13.sp)
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp).height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            }
            val list = apps
            if (list == null || list.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) {
                    Text(if (list == null) "جاري التحميل…" else "ماكو تطبيق يقبل هذا الملف", color = Gray)
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Fixed(4), Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                ) {
                    items(list) { app ->
                        Column(
                            Modifier.clip(RoundedCornerShape(18.dp)).clickable { send(app) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(app.icon, app.label, Modifier.size(56.dp))
                            Text(
                                app.label, Modifier.padding(top = 6.dp), color = Color.White, fontSize = 12.sp,
                                textAlign = TextAlign.Center, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
