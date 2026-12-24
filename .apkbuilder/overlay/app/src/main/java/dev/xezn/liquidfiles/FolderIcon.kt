package dev.xezn.liquidfiles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** أيقونات المجلدات المعروفة حسب الاسم */
private val named = mapOf(
    "Android" to R.drawable.ic_folder_android,
    "DCIM" to R.drawable.ic_folder_dcim,
    "Documents" to R.drawable.ic_folder_documents,
    "Download" to R.drawable.ic_folder_download,
    "Movies" to R.drawable.ic_folder_movies,
    "Music" to R.drawable.ic_folder_music,
    "Notifications" to R.drawable.ic_folder_notifications,
    "Pictures" to R.drawable.ic_folder_pictures,
)

private val appIcons = ConcurrentHashMap<String, ImageBitmap>()

/** null إذا التطبيق مو منصب */
private fun loadAppIcon(context: Context, name: String): ImageBitmap? = runCatching {
    val drawable = context.packageManager.getApplicationIcon(name)
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, 96, 96)
    drawable.draw(Canvas(bitmap))
    bitmap.asImageBitmap().also { appIcons[name] = it }
}.getOrNull()

@Composable
fun FolderIcon(folder: File) {
    val context = LocalContext.current
    val parent = folder.parentFile
    // المجلدات داخل Android/data و Android/obb أسماؤها هي أسماء حزم التطبيقات
    val isApp = parent?.name in listOf("data", "obb") && parent?.parentFile == File(storageRoot, "Android")
    // حجم المجلد: صغّر أو كبّر هذا الرقم
    Box(Modifier.size(44.dp), Alignment.Center) {
        Image(painterResource(R.drawable.folder), null, Modifier.fillMaxSize())
        // أسفل يمين المجلد. absoluteOffset حتى ما تنعكس ويه اتجاه العربي
        val badge = Modifier.absoluteOffset(x = 8.5.dp, y = 7.dp).size(15.dp)
        if (isApp) {
            val icon by produceState(appIcons[folder.name], folder.name) {
                if (value == null) value = withContext(Dispatchers.IO) { loadAppIcon(context, folder.name) }
            }
            icon?.let { Image(it, null, badge) }
        } else {
            named[folder.name]?.let { Image(painterResource(it), null, badge) }
        }
    }
}
