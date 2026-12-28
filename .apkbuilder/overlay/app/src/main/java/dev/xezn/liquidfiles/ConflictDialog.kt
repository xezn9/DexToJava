package dev.xezn.liquidfiles

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.ui.*

/** نفس الاسم موجود: استبدال أو نسخة ثانية. الاختيار ينحفظ */
@Composable
fun ConflictDialog() {
    val context = LocalContext.current
    val folder = FileClipboard.conflict
    val prefs = remember { context.getSharedPreferences("paste", Context.MODE_PRIVATE) }
    var replace by remember { mutableStateOf(prefs.getBoolean("replace", false)) }
    GlasmioAlertDialog(
        visible = folder != null,
        onDismissRequest = { FileClipboard.conflict = null },
        title = "الاسم موجود",
        message = "\u200F${FileClipboard.conflictName}",
        buttons = listOf(
            GlasmioAlertButtonSpec("إلغاء", { FileClipboard.conflict = null }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("متابعة", {
                prefs.edit().putBoolean("replace", replace).apply()
                FileClipboard.conflict = null
                FileClipboard.paste(context, folder, replace)
            }),
        ),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("استبدال الملف القديم", Modifier.weight(1f), color = Color.White, fontSize = 17.sp)
            GlasmioSwitch(replace, { replace = it }, lensColor = Color(0xFF1F1F1F))
        }
    }
}
