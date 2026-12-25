package dev.xezn.liquidfiles

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** تأكيد حفظ تعديلات الـ APK عند الخروج منه، [apk] = null يعني مخفي */
@Composable
fun ApkSaveDialog(apk: File?, onCancel: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("apk", Context.MODE_PRIVATE) }
    // اختيار التوقيع يبقى محفوظ للمرة الجاية
    var sign by remember { mutableStateOf(prefs.getBoolean("autoSign", false)) }
    var saving by remember { mutableStateOf(false) }
    // الاسم يبقى ظاهر أثناء حركة الإغلاق
    var name by remember { mutableStateOf("") }
    if (apk != null) name = apk.name

    fun save() {
        val target = apk ?: return
        if (saving) return
        saving = true
        val signing = sign
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Archive.commit(context, target, signing) } }
                .onSuccess {
                    Toast.makeText(context, if (signing) "تم الحفظ والتوقيع" else "تم الحفظ", Toast.LENGTH_SHORT).show()
                    onDone()
                }
                .onFailure { Toast.makeText(context, it.message ?: "تعذّر الحفظ", Toast.LENGTH_LONG).show() }
            saving = false
        }
    }

    // لون خلفية الصف، حتى عدسة الزر الزجاجي تنكسر عليه داخل النافذة
    val behind = rememberCanvasBackdrop { drawRect(Color(0xFF3A3A3C)) }
    GlasmioAlertDialog(
        visible = apk != null,
        onDismissRequest = { if (!saving) onCancel() },
        title = "حفظ التعديلات؟",
        // العلامة المخفية تخلي اسم الملف الإنكليزي يصطف لليمين
        message = "\u200F$name",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { if (!saving) onCancel() }, GlasmioAlertButtonRole.Cancel, !saving),
            GlasmioAlertButtonSpec("تجاهل", {
                if (!saving && apk != null) {
                    Archive.discard(context, apk)
                    onDone()
                }
            }, GlasmioAlertButtonRole.Destructive, !saving),
            GlasmioAlertButtonSpec("حفظ", ::save, enabled = !saving),
        ),
    ) {
        GlasmioAlertFieldGroup {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (!saving) "توقيع تلقائي" else if (sign) "جاري الحفظ والتوقيع…" else "جاري الحفظ…",
                    Modifier.weight(1f), color = Color.White, fontSize = 17.sp,
                )
                if (saving) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                } else {
                    GlasmioSwitch(
                        checked = sign,
                        onCheckedChange = {
                            sign = it
                            prefs.edit().putBoolean("autoSign", it).apply()
                        },
                        backdrop = behind,
                    )
                }
            }
        }
    }
}
