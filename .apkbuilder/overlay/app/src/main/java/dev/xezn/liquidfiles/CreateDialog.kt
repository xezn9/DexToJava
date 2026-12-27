package dev.xezn.liquidfiles

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CreateRequest(val folder: String, val isDir: Boolean)

private fun create(context: Context, folder: String, name: String, isDir: Boolean) {
    val inside = Archive.isInside(folder)
    check(!inside || (Archive.canRemove(folder) && !isRestricted(folder))) { "ما يمكن الإنشاء هنا" }
    val shell = !inside && isRestricted(folder)
    check(!shell || ShizukuAccess.ready) { "هذا المكان يحتاج شيزوكو" }
    check(name !in FileClipboard.names(context, folder)) { "الاسم موجود" }
    val target = File(folder, name)
    if (!inside && !shell) {
        check(if (isDir) target.mkdir() else target.createNewFile()) { "تعذّر الإنشاء" }
        return
    }
    // داخل أرشيف أو Android/data: ننشئه بالكاش وبعدين ننقله
    val stage = File(context.cacheDir, "create")
    stage.deleteRecursively()
    stage.mkdirs()
    try {
        val local = File(stage, name)
        check(if (isDir) local.mkdir() else local.createNewFile()) { "تعذّر الإنشاء" }
        when {
            inside -> Archive.add(context, folder, local, name)
            isDir -> ShizukuAccess.mkdir(target.path)
            else -> ShizukuAccess.write(local, target.path)
        }
    } finally {
        stage.deleteRecursively()
    }
}

/** نافذة اسم الملف أو المجلد الجديد */
@Composable
fun CreateDialog(request: CreateRequest?, onCreated: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(TextFieldValue()) }
    // نحتفظ بآخر طلب حتى تشتغل حركة الإغلاق
    var last by remember { mutableStateOf<CreateRequest?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(request) {
        if (request != null) {
            last = request
            name = TextFieldValue()
        }
    }
    val isDir = (request ?: last)?.isDir == true

    GlasmioAlertDialog(
        visible = request != null,
        onDismissRequest = onDismiss,
        title = if (isDir) "إنشاء مجلد" else "إنشاء ملف",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", onDismiss, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("إنشاء", {
                val target = request ?: return@GlasmioAlertButtonSpec
                val text = name.text.trim()
                if (text.isEmpty() || text == "." || text == ".." || '/' in text) {
                    GlassToast.show("اسم غير صالح")
                } else if (!busy) {
                    busy = true
                    scope.launch {
                        runCatching { withPassword { withContext(Dispatchers.IO) { create(context, target.folder, text, target.isDir) } } }
                            .onSuccess {
                                FileClipboard.touch()
                                GlassToast.show("تم الإنشاء")
                                onDismiss()
                                // الملف العادي ينفتح بالمحرر مباشرة
                                val folder = target.folder
                                if (!target.isDir && !Archive.isInside(folder) && !isRestricted(folder)) {
                                    val made = File(folder, text).path
                                    CreatedFiles.add(context, made)
                                    onCreated(made)
                                }
                            }
                            .onFailure { GlassToast.show(it.message ?: "تعذّر الإنشاء") }
                        busy = false
                    }
                }
            }),
        ),
    ) {
        GlasmioAlertFieldGroup {
            GlasmioAlertTextField(name, { name = it }, if (isDir) "اسم المجلد" else "اسم الملف")
        }
    }
}
