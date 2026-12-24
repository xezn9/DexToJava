package dev.xezn.liquidfiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ‎/storage/emulated/0 */
val storageRoot: File = Environment.getExternalStorageDirectory()

private val HEADER_HEIGHT = 80.dp

private class Entry(val file: File, val isDir: Boolean, val info: String)

// آخر محتوى لكل مجلد، حتى ما تطلع الواجهة فارغة أثناء حركة الرجوع
private val cache = HashMap<String, List<Entry>>()

/** أندرويد يمنع هذني المجلدين حتى ويه إذن كل الملفات */
private fun isRestricted(path: String) = listOf("data", "obb").any {
    val dir = "${storageRoot.path}/Android/$it"
    path == dir || path.startsWith("$dir/")
}

private fun entry(context: Context, file: File, isDir: Boolean, size: Long, modified: Long): Entry {
    val date = DateFormat.format("yyyy/MM/dd", modified)
    val info = if (isDir) "$date" else "$date  •  ${Formatter.formatShortFileSize(context, size)}"
    return Entry(file, isDir, info)
}

/** يرجع null إذا فشلت القراءة عن طريق شيزوكو */
private fun load(context: Context, path: String, service: IFileService?): List<Entry>? {
    val all = if (isRestricted(path)) {
        runCatching {
            val rows = mutableListOf<String>()
            do {
                val page = service!!.list(path, rows.size)
                rows += page
            } while (page.size == PAGE_SIZE)
            rows.map {
                val (type, size, modified, name) = it.split("|", limit = 4)
                entry(context, File(path, name), type == "d", size.toLong(), modified.toLong())
            }
        }.getOrNull() ?: return null
    } else {
        File(path).listFiles().orEmpty().map { entry(context, it, it.isDirectory, it.length(), it.lastModified()) }
    }
    return all.filterNot { it.file.name.startsWith(".") }
        .sortedWith(compareBy<Entry> { !it.isDir }.thenBy { it.file.name.lowercase() })
}

/** التطبيقات الثانية ما تكدر تقرا Android/data، فننسخ الملف للكاش ونفتح النسخة */
private fun copyToCache(context: Context, file: File, service: IFileService): File {
    val dir = File(context.cacheDir, "shizuku")
    dir.deleteRecursively()
    dir.mkdirs()
    val copy = File(dir, file.name)
    ParcelFileDescriptor.AutoCloseInputStream(service.open(file.path)).use { input ->
        copy.outputStream().use { input.copyTo(it) }
    }
    return copy
}

private fun open(context: Context, file: File) {
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.onFailure { Toast.makeText(context, "لا يوجد تطبيق يفتح هذا الملف", Toast.LENGTH_SHORT).show() }
}

@Composable
fun BrowserScreen(path: String, resumes: Int, onOpenFolder: (String) -> Unit) {
    val context = LocalContext.current
    val allowed = remember(resumes) { Environment.isExternalStorageManager() }
    // null = جاري التحميل
    val restricted = isRestricted(path)
    val service = ShizukuAccess.service
    val scope = rememberCoroutineScope()
    val entries by key(path) {
        produceState(cache[path], resumes, allowed, service) {
            if (allowed && (!restricted || service != null)) {
                withContext(Dispatchers.IO) { load(context, path, service) }?.let {
                    cache[path] = it
                    value = it
                }
            }
        }
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // المساحة فوق أول عنصر، والقائمة تمر من تحتها عند التمرير
    val headerSpace = statusTop + HEADER_HEIGHT
    Box(Modifier.fillMaxSize()) {
        TopBlur(height = HEADER_HEIGHT) {
        val list = entries
        when {
            !allowed -> Column(
                Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = headerSpace, bottom = 32.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Text("يحتاج التطبيق إذن الوصول لكل الملفات", color = Color.White, fontSize = 17.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }) { Text("منح الإذن") }
            }
            restricted && service == null && list == null -> Column(
                Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = headerSpace, bottom = 32.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Text("هذا المجلد يحتاج شيزوكو", color = Color.White, fontSize = 17.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    if (!ShizukuAccess.connect()) {
                        Toast.makeText(context, "شغّل تطبيق شيزوكو أولاً", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("اتصال") }
            }
            list == null -> {}
            list.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("المجلد فارغ", color = Gray) }
            else -> key(path) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = headerSpace,
                        bottom = 110.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                ) {
                    items(list, key = { it.file.path }) { entry ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    when {
                                        entry.isDir -> onOpenFolder(entry.file.path)
                                        !restricted -> open(context, entry.file)
                                        service != null -> scope.launch {
                                            Toast.makeText(context, "جاري الفتح…", Toast.LENGTH_SHORT).show()
                                            runCatching {
                                                withContext(Dispatchers.IO) { copyToCache(context, entry.file, service) }
                                            }.onSuccess { open(context, it) }.onFailure {
                                                Toast.makeText(context, "تعذّر فتح الملف", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(52.dp), Alignment.Center) {
                                if (entry.isDir) Image(painterResource(R.drawable.folder), null, Modifier.fillMaxSize())
                                else Icon(Icons.Outlined.InsertDriveFile, null, Modifier.size(36.dp), Gray)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(entry.file.name, color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.info, color = Gray, fontSize = 13.sp)
                            }
                        }
                        HorizontalDivider(Modifier.padding(start = 86.dp, end = 20.dp), color = Color(0xFF242426))
                    }
                }
            }
        }
        }
        // العنوان والمسار بين زر الرجوع والزر الثنائي
        Column(
            Modifier.fillMaxWidth().statusBarsPadding()
                .padding(start = 18.dp + 48.dp + 10.dp, end = 18.dp + DUAL_WIDTH + 10.dp, top = 8.dp)
                .heightIn(min = 48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                if (path == storageRoot.path) "هاتفي" else File(path).name,
                color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                path.removePrefix("/storage/"),
                color = Gray, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                // المسار من اليسار لليمين، فتصير النقاط بنهايته
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            )
        }
    }
}
