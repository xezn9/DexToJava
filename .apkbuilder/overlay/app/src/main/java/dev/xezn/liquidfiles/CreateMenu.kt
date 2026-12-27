package dev.xezn.liquidfiles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.icons.SfIcon

/** ارتفاع محتوى قائمة + : حشوة + عنصرين + فاصل + العنوان */
val CREATE_MENU_HEIGHT = 177.dp

/** محتوى قائمة زر +. العنوان بالأسفل لأنه يقع فوق مكان الزر */
@Composable
fun CreateMenu(onCreate: (isDir: Boolean) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
            listOf(
                Triple(false, "doc.badge.plus", "إنشاء ملف"),
                Triple(true, "folder.badge.plus", "إنشاء مجلد"),
            ).forEach { (isDir, icon, label) ->
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clickable { onCreate(isDir) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SfIcon(icon, null, size = 22.dp, tint = Color.White)
                    Spacer(Modifier.width(14.dp))
                    Text(label, color = Color.White, fontSize = 17.sp)
                }
            }
            Box(Modifier.fillMaxWidth().height(9.dp).padding(horizontal = 16.dp), Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            }
            Box(Modifier.fillMaxWidth().height(56.dp), Alignment.Center) {
                Text("إنشاء", color = Gray, fontSize = 14.sp)
            }
        }
    }
}
