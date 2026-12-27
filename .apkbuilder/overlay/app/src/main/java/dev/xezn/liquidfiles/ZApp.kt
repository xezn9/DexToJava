package dev.xezn.liquidfiles

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** مسجل الأخطاء: أي كراش ينكتب بملف txt في التنزيلات */
class ZApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // فشل الكتابة ما لازم يغطي على الكراش الأصلي
            runCatching { save(thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun save(thread: Thread, error: Throwable) {
        val now = Date()
        val name = "ZArchiver_crash_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS", Locale.US).format(now)}.txt"
        val root = generateSequence(error) { it.cause }.take(20).last()
        val place = root.stackTrace.firstOrNull { it.className.startsWith("dev.xezn.") || it.className.startsWith("io.github.neoruaa.") }
            ?: root.stackTrace.firstOrNull()
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        val report = buildString {
            appendLine("الوقت: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)}")
            appendLine("السبب: ${root.javaClass.name}: ${root.message}")
            appendLine("المكان: ${place ?: "غير معروف"}")
            appendLine("الخيط: ${thread.name}")
            appendLine("الإصدار: $version")
            appendLine("الجهاز: ${Build.MANUFACTURER} ${Build.MODEL} - Android ${Build.VERSION.RELEASE}")
            appendLine()
            append(error.stackTraceToString())
        }
        // الكتابة المباشرة تحتاج إذن كل الملفات، وبدونه نكتب عن طريق MediaStore
        runCatching {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name).writeText(report)
        }.onFailure {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray()) }
        }
    }
}
