package dev.xezn.liquidfiles

import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile

private class Action(val title: String, val icon: ImageVector?, val color: Long, val symbol: String? = null, val run: () -> Unit)

private fun toast(context: Context, text: String) = GlassToast.show(text)

private fun uriOf(context: Context, file: File) =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun install(context: Context, file: File) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriOf(context, file), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }.onFailure { toast(context, "تعذّر التثبيت") }
}

/** ما يكتب فوق ملف موجود: name.zip ثم name (1).zip */
private fun freeName(parent: File, base: String, ext: String): File {
    var out = File(parent, "$base.$ext")
    var i = 1
    while (out.exists()) out = File(parent, "$base (${i++}).$ext")
    return out
}

/** ينضغط الكل بأرشيف واحد بنفس المكان */
private fun compress(files: List<File>, ext: String) {
    val first = files.first().absoluteFile
    val parent = first.parentFile!!
    val base = when {
        // اسم المجلد ينأخذ كامل حتى لو بيه نقطة
        files.size == 1 -> if (first.isDirectory) first.name else first.nameWithoutExtension
        parent.path == storageRoot.path -> "ملفات"
        else -> parent.name
    }
    val out = freeName(parent, base, ext)
    // المجلد ينضغط بكل اللي بداخله، وأي خطأ قراءة يوقف العملية
    val items = files.asSequence().flatMap { file -> file.walkTopDown().onFail { _, e -> throw e } }
    fun entryName(item: File) = item.absoluteFile.relativeTo(parent).invariantSeparatorsPath
    try {
        writeArchive(out, ext, items.map { it to entryName(it) })
    } catch (e: Throwable) {
        out.delete()
        throw e
    }
}

private val formats = listOf("zip", "7z", "tar", "tar.bz2", "tar.gz", "tar.xz")

private fun writeArchive(out: File, ext: String, items: Sequence<Pair<File, String>>) {
    if (ext == "zip") {
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for ((item, name) in items) {
                zip.putNextEntry(ZipEntry(if (item.isDirectory) "$name/" else name))
                if (item.isFile) item.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    } else if (ext == "7z") {
        SevenZOutputFile(out).use { seven ->
            val buffer = ByteArray(64 * 1024)
            for ((item, name) in items) {
                seven.putArchiveEntry(seven.createArchiveEntry(item, name))
                if (item.isFile) item.inputStream().use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        seven.write(buffer, 0, n)
                    }
                }
                seven.closeArchiveEntry()
            }
        }
    } else {
        val raw = out.outputStream().buffered()
        val packed: java.io.OutputStream = when (ext) {
            "tar.gz" -> GzipCompressorOutputStream(raw)
            "tar.bz2" -> BZip2CompressorOutputStream(raw)
            "tar.xz" -> XZCompressorOutputStream(raw)
            else -> raw
        }
        TarArchiveOutputStream(packed, "UTF-8").use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            for ((item, name) in items) {
                tar.putArchiveEntry(tar.createArchiveEntry(item, name))
                if (item.isFile) item.inputStream().use { it.copyTo(tar) }
                tar.closeArchiveEntry()
            }
        }
    }
}

/** زر ضغط واحد: الصف يطلب التأكيد، والزر الصغير يفتح قائمة الصيغ بنفس حركة زر + */
@Composable
private fun CompressRow(enabled: Boolean, onCompress: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("compress", Context.MODE_PRIVATE) }
    var format by remember { mutableStateOf(prefs.getString("format", "zip") ?: "zip") }
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val anchor = rememberGlasmioMenuAnchorState()
    // عنصر واحد بعمود القائمة: الـ Popup والنافذة ما ياخذن مسافة spacedBy إضافية
    Box {
        Column(Modifier.clip(RoundedCornerShape(32.dp)).background(Color(0xFF1C1C1E))) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = enabled) { confirm = true }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFFFF9F0A)), Alignment.Center) {
                    Icon(Icons.Rounded.FolderZip, null, Modifier.size(21.dp), Color.White)
                }
                Text("ضغط", Modifier.weight(1f).padding(horizontal = 14.dp), color = Color.White, fontSize = 17.sp)
                Row(
                    Modifier.onGloballyPositioned { bounds = it.boundsInWindow() }.glasmioMenuAnchor(anchor)
                        .clip(RoundedCornerShape(50)).background(Color(0xFF2C2C2E))
                        .clickable(enabled = enabled) { open = true }
                        .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(format, color = Color.White, fontSize = 15.sp)
                    Icon(Icons.Rounded.UnfoldMore, "صيغة الضغط", Modifier.size(20.dp), Color.White)
                }
            }
        }
        // القائمة تنرسم بجذر القائمة السفلية حتى تكون فوق كلشي وبدون Popup
        val overlay = LocalSheetOverlay.current
        val menu: @Composable () -> Unit = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                GlasmioCascadingMenu(
                    anchorBounds = bounds,
                    items = formats.map { choice ->
                        GlasmioCascadingMenuItem(
                            choice,
                            onClick = { format = choice; prefs.edit().putString("format", choice).apply() },
                            checked = choice == format,
                        )
                    },
                    title = "صيغة الضغط",
                    inWindow = overlay != null,
                    expandedDescription = "مفتوحة",
                    collapsedDescription = "مغلقة",
                    onDismiss = { open = false },
                    backdrop = rememberCanvasBackdrop { drawRect(Color(0xFF1C1C1E)) },
                    menuAnchorState = anchor,
                    useAccentIcons = false,
                    expandFromAnchor = Alignment.Start,
                    itemHeight = 40.dp,
                    runImmediately = true,
                    reopenFromAnchor = true,
                )
            }
        }
        if (open) {
            if (overlay == null) menu()
            else DisposableEffect(overlay) {
                overlay.value = menu
                onDispose { overlay.value = null }
            }
        }
        GlasmioAlertDialog(
            visible = confirm,
            onDismissRequest = { confirm = false },
            title = "تأكيد الضغط",
            message = "ينضغط بصيغة \u2066$format\u2069 بنفس المكان.",
            buttons = listOf(
                GlasmioAlertButtonSpec("إلغاء", { confirm = false }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec("ضغط", { confirm = false; onCompress(format) }),
            ),
        )
    }
}

/** يجهز نسخ تنقرا للمشاركة: المجلد تنشارك ملفاته، ومن الأرشيف أو Android/data ننسخ للكاش */
private fun shareable(context: Context, targets: List<ClipItem>, restricted: Boolean): List<File> =
    targets.flatMapIndexed { i, target ->
        val file = target.file
        when {
            Archive.isInside(file.path) -> if (target.isDir) emptyList() else listOf(Archive.extract(context, file.path))
            restricted -> if (target.isDir) emptyList() else {
                val dir = File(context.cacheDir, "share/$i").apply { deleteRecursively(); mkdirs() }
                listOf(File(dir, file.name).also { ShizukuAccess.copy(file, it) })
            }
            target.isDir -> file.walkTopDown().filter { it.isFile }.take(501).toList()
            else -> listOf(file)
        }
    }

private fun isSystemFolder(file: File) =
    file.path.removePrefix(storageRoot.path) in listOf("/Android", "/Android/data", "/Android/obb")

/** قائمة الضغط المطول على العناصر المحددة */
@Composable
fun SelectionMenu(
    targets: List<ClipItem>, folder: String,
    onChanged: () -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = remember { BottomMenuState() }
    var closing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val restricted = isRestricted(folder)
    val inside = Archive.isInside(folder)
    val removable = !restricted && (!inside || Archive.canRemove(folder))
    val system = targets.any { isSystemFolder(it.file) }
    val title = "المحدد: ${targets.size}"

    fun dismissThen(block: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            sheet.hide()
            onClose()
            block()
        }
    }

    /** بعد أي عملية ينلغي التحديد */
    fun finish() {
        Selection.clear()
        onChanged()
        dismissThen {}
    }

    fun archive(ext: String) {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { compress(targets.map { it.file }, ext) } }
                .onSuccess { toast(context, "تم الضغط") }
                .onFailure { toast(context, "فشل الضغط") }
            finish()
        }
    }

    fun delete() {
        busy = true
        scope.launch {
            var failed = 0
            for (target in targets) {
                runCatching {
                    withPassword {
                        withContext(Dispatchers.IO) {
                            if (inside) Archive.delete(context, target.file.path)
                            else check(target.file.deleteRecursively())
                        }
                    }
                }.onFailure { failed++ }
            }
            toast(context, if (failed == 0) "تم الحذف" else "تعذّر حذف $failed")
            finish()
        }
    }

    fun share() {
        busy = true
        scope.launch {
            runCatching { withPassword { withContext(Dispatchers.IO) { shareable(context, targets, restricted) } } }
                .onSuccess { files ->
                    busy = false
                    when {
                        files.isEmpty() -> toast(context, "ماكو ملفات للمشاركة")
                        files.size > 500 -> toast(context, "الملفات هواية، اضغطها أول")
                        else -> dismissThen {
                            Selection.clear()
                            Share.files(context, files)
                        }
                    }
                }
                .onFailure { busy = false; toast(context, "تعذّرت المشاركة") }
        }
    }

    fun clip(move: Boolean) = dismissThen {
        FileClipboard.set(targets, move)
        Selection.clear()
    }

    val copy = listOfNotNull(
        Action("نسخ", null, 0xFF0A84FF, "doc.on.doc") { clip(false) },
        Action("قص", null, 0xFFFF9F0A, "scissors") { clip(true) }.takeIf { removable && !system },
    )
    val send = listOf(Action("مشاركة", Icons.Rounded.IosShare, 0xFF5E6CF5) { share() })
    val danger = if (!removable || system) emptyList() else listOf(
        Action("حذف", Icons.Rounded.Delete, 0xFFFF375F) { deleting = true },
    )

    BottomMenu(sheet, onDismiss = { if (!busy) dismissThen {} }, locked = busy) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            }
            listOf(copy, send, danger).filter { it.isNotEmpty() }.forEachIndexed { index, group ->
                // صف الضغط يجي بعد المشاركة
                if (index == 2 && removable && !inside) CompressRow(!busy, ::archive)
                Column(Modifier.clip(RoundedCornerShape(32.dp)).background(Color(0xFF1C1C1E))) {
                    group.forEachIndexed { i, action ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), color = Color(0xFF333336))
                        ActionRow(action, enabled = !busy)
                    }
                }
            }
            if (removable && !inside && danger.isEmpty()) CompressRow(!busy, ::archive)
        }
    }

    GlasmioAlertDialog(
        visible = deleting,
        onDismissRequest = { deleting = false },
        title = "حذف المحدد؟",
        message = "ينحذف ${targets.size} من العناصر، وما يمكن استرجاعها.",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { deleting = false }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("حذف", { deleting = false; delete() }, GlasmioAlertButtonRole.Destructive),
        ),
    )
}

@Composable
fun FileMenu(
    file: File, isDir: Boolean, restricted: Boolean,
    onOpenFolder: () -> Unit, onBrowse: () -> Unit, onView: (String, Boolean) -> Unit,
    onChanged: () -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = remember { BottomMenuState() }
    var closing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var name by remember(file) { mutableStateOf(TextFieldValue(file.name)) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // ينزل القائمة بحركة، وبعدين ينفذ
    fun dismissThen(block: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch {
            sheet.hide()
            onClose()
            block()
        }
    }

    // ملفات Android/data ما تنقرا مباشرة، فننسخها للكاش أولاً
    fun withReadable(block: (Context, File) -> Unit) {
        val inside = Archive.isInside(file.path)
        if (!restricted && !inside) return dismissThen { block(context, file) }
        scope.launch {
            runCatching {
                withPassword {
                    withContext(Dispatchers.IO) { if (inside) Archive.extract(context, file.path) else copyToCache(context, file) }
                }
            }
                .onSuccess { copy -> dismissThen { block(context, copy) } }
                .onFailure { toast(context, "تعذّر فتح الملف") }
        }
    }

    // الأرشيف ينفتح كمجلد، والنص والصورة وHTML داخل التطبيق، والباقي بتطبيق خارجي
    fun openInside() {
        if (Archive.isArchive(file.name)) return dismissThen(onBrowse)
        withReadable { context, readable ->
            if (canView(readable)) onView(readable.path, restricted) else open(context, readable)
        }
    }

    fun archive(ext: String) {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { compress(listOf(file), ext) } }
                .onSuccess { toast(context, "تم الضغط"); onChanged() }
                .onFailure { toast(context, "فشل الضغط") }
            dismissThen {}
        }
    }

    // عمليات تاخذ وقت: تصير بالخلفية والقائمة تبقى لحد ما تخلص
    fun work(done: String, block: () -> Unit) {
        busy = true
        scope.launch {
            runCatching { withPassword { withContext(Dispatchers.IO) { block() } } }
                .onSuccess { toast(context, done); onChanged() }
                .onFailure { toast(context, it.message ?: "فشلت العملية") }
            dismissThen {}
        }
    }

    val main = if (isDir) {
        listOf(Action("فتح", Icons.Rounded.FolderOpen, 0xFF0A84FF) { dismissThen(onOpenFolder) })
    } else buildList {
        if (file.extension.equals("apk", true)) {
            add(Action("تثبيت", Icons.Rounded.InstallMobile, 0xFF30C759) { withReadable(::install) })
        }
        add(Action("فتح", Icons.Rounded.FileOpen, 0xFF0A84FF) { openInside() })
        add(Action("مشاركة", Icons.Rounded.IosShare, 0xFF5E6CF5) { withReadable(Share::file) })
        if (file.extension.equals("apk", true) && !restricted && !Archive.isInside(file.path)) {
            add(Action("توقيع APK", Icons.Rounded.VerifiedUser, 0xFF00C7BE) {
                work("تم التوقيع") {
                    var out = File(file.parentFile, "${file.nameWithoutExtension}_signed.apk")
                    var i = 1
                    while (out.exists()) out = File(file.parentFile, "${file.nameWithoutExtension}_signed (${i++}).apk")
                    ApkSign.sign(file, out)
                }
            })
        }
    }
    // شيزوكو للقراءة فقط، وداخل الأرشيف: تسمية وحذف (بدون ضغط)
    val inside = Archive.isInside(file.path)
    val removable = !restricted && (!inside || Archive.canRemove(file.path))
    val edit = if (!removable) emptyList() else listOfNotNull(
        Action("إعادة تسمية", Icons.Rounded.Edit, 0xFF32ADE6) {
            name = TextFieldValue(file.name, TextRange(file.name.length))
            renaming = true
        },
    )
    val systemFolder = isSystemFolder(file)
    val clip = listOfNotNull(
        Action("نسخ", null, 0xFF0A84FF, "doc.on.doc") { dismissThen { FileClipboard.set(file, isDir, false) } },
        Action("قص", null, 0xFFFF9F0A, "scissors") { dismissThen { FileClipboard.set(file, isDir, true) } }
            .takeIf { !systemFolder && (!inside || (!restricted && Archive.canRemove(file.path))) },
    )
    val danger = if (!removable) emptyList() else listOf(
        Action("حذف", Icons.Rounded.Delete, 0xFFFF375F) { deleting = true },
    )

    // أثناء الضغط أو الحذف ما تنسد القائمة
    BottomMenu(sheet, onDismiss = { if (!busy) dismissThen {} }, locked = busy) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp), Alignment.Center) { if (isDir) FolderIcon(file) else FileIcon(file) }
                Text(
                    file.name, Modifier.weight(1f).padding(horizontal = 14.dp),
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            }
            listOf(main, clip, edit, danger).filter { it.isNotEmpty() }.forEach { group ->
                if (group === edit && !inside) CompressRow(!busy, ::archive)
                Column(Modifier.clip(RoundedCornerShape(32.dp)).background(Color(0xFF1C1C1E))) {
                    group.forEachIndexed { i, action ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), color = Color(0xFF333336))
                        ActionRow(action, enabled = !busy)
                    }
                }
            }
        }
    }

    // النافذتين تبقى بالتركيب دائماً، حتى تشتغل حركة الإغلاق
    GlasmioAlertDialog(
        visible = renaming,
        onDismissRequest = { renaming = false },
        title = "إعادة تسمية",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { renaming = false }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("حفظ", {
                val newName = name.text.trim()
                val target = File(file.parentFile, newName)
                when {
                    newName.isEmpty() || newName == "." || newName == ".." || '/' in newName -> toast(context, "اسم غير صالح")
                    inside -> {
                        renaming = false
                        work("تمت التسمية") { Archive.rename(context, file.path, newName) }
                    }
                    target.exists() -> toast(context, "الاسم موجود")
                    file.renameTo(target) -> { renaming = false; onChanged(); dismissThen {} }
                    else -> toast(context, "تعذّرت التسمية")
                }
            }),
        ),
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(name, { name = it })
        }
    }
    GlasmioAlertDialog(
        visible = deleting,
        onDismissRequest = { deleting = false },
        title = if (isDir) "حذف المجلد؟" else "حذف الملف؟",
        // العلامة المخفية تخلي اسم الملف الإنكليزي يصطف لليمين
        message = "\u200F${file.name}\n" +
            if (isDir) "ينحذف كل اللي بداخله، وما يمكن استرجاعه." else "ما يمكن استرجاعه.",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { deleting = false }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("حذف", {
                deleting = false
                if (inside) {
                    work("تم الحذف") { Archive.delete(context, file.path) }
                } else {
                    busy = true
                    scope.launch {
                        // حذف المجلد الكبير ياخذ وقت، فيصير بالخلفية
                        val deleted = withContext(Dispatchers.IO) { file.deleteRecursively() }
                        if (!deleted) toast(context, "تعذّر الحذف")
                        onChanged()
                        dismissThen {}
                    }
                }
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )
}

@Composable
private fun ActionRow(action: Action, enabled: Boolean) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = action.run).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = Color(action.color)
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))
                .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.8f), color))),
            Alignment.Center,
        ) {
            if (action.symbol != null) SfIcon(action.symbol, null, tint = Color.White, size = 21.dp)
            else Icon(action.icon!!, null, Modifier.size(21.dp), Color.White)
        }
        Text(action.title, Modifier.weight(1f).padding(horizontal = 14.dp), color = Color.White, fontSize = 17.sp)
        Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(22.dp), Color(0xFF636366))
    }
}
