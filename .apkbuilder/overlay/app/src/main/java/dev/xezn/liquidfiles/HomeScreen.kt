package dev.xezn.liquidfiles

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

val CardColor = Color(0xFF1C1C1E)
val Blue = Color(0xFF1E7CF5)
val Gray = Color(0xFF8E8E93)

@Composable
fun Title(text: String) = Text(
    text, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
)

@Composable
fun EmptyScreen(title: String) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp)) {
        Title(title)
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("قريباً", color = Gray, fontSize = 18.sp) }
    }
}

private fun Modifier.card() = fillMaxWidth().padding(horizontal = 16.dp)
    .clip(RoundedCornerShape(24.dp)).background(CardColor)

private class Category(val name: String, val icon: ImageVector, val color: Long)

private val categories = listOf(
    Category("الصور", Icons.Rounded.Image, 0xFF0A9BF0),
    Category("مقاطع فيديو", Icons.Rounded.Videocam, 0xFF6673E8),
    Category("المستندات", Icons.Rounded.Description, 0xFFFDBA12),
    Category("مقطع صوتي", Icons.Rounded.MusicNote, 0xFFF4504A),
    Category("ملفات APK", Icons.Rounded.Android, 0xFF45D375),
    Category("الملفات المضغوطة", Icons.Rounded.Layers, 0xFF1C7FE6),
    Category("المستلمة", Icons.Rounded.ExitToApp, 0xFF17A6F7),
    Category("التنزيلات", Icons.Rounded.FileDownload, 0xFFFF9B3D),
)

@Composable
fun HomeScreen(onPhone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .statusBarsPadding().padding(top = 60.dp, bottom = 110.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Title("التصفح")
        StorageCard()
        Column(Modifier.card().padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            categories.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    row.forEach { c ->
                        Column(Modifier.weight(1f).clickable {}, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(42.dp).background(Color(c.color), RoundedCornerShape(11.dp)),
                                Alignment.Center,
                            ) { Icon(c.icon, null, Modifier.size(28.dp), Color.White) }
                            Text(
                                c.name, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        Text("المواقع", color = Gray, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp))
        Column(Modifier.card()) {
            Place("هاتفي", Icons.Outlined.PhoneAndroid, onPhone)
            Place("تم حذفه مؤخرًا", Icons.Outlined.Delete)
            Place("المفضلات", Icons.Outlined.FavoriteBorder)
            Place("XHide", Icons.Outlined.Shield)
            Place("Joy Connect", Icons.Outlined.Link, last = true)
        }
    }
}

@Composable
private fun StorageCard() {
    val (used, total) = remember {
        val s = StatFs(Environment.getDataDirectory().path)
        (s.totalBytes - s.availableBytes) / 1e9 to s.totalBytes / 1e9
    }
    Column(Modifier.card().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("التخزين المحلي", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("إدارة", color = Blue, fontSize = 15.sp)
        }
        Row {
            Text(
                String.format(Locale.US, "%.2f", used), color = Color.White, fontSize = 32.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline(),
            )
            Text(
                String.format(Locale.US, " غ.ب / %.0f غ.ب", total), color = Gray, fontSize = 14.sp,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(Color(0xFF172A4A))) {
            Box(Modifier.fillMaxWidth((used / total).toFloat()).fillMaxHeight().background(Blue, CircleShape))
        }
    }
}

@Composable
private fun Place(name: String, icon: ImageVector, onClick: () -> Unit = {}, last: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).height(60.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), Color(0xFFB0B0B5))
        Text(name, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
        Icon(Icons.Rounded.ChevronLeft, null, tint = Gray)
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 60.dp, end = 20.dp), color = Color(0xFF343437))
}
