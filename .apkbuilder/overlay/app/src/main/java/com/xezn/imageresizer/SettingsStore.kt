package com.xezn.imageresizer

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

val AccentColors: List<Color> = listOf(
    Color(0xFF2D6BFF), Color(0xFF7C3AED), Color(0xFFEC4899), Color(0xFFEF4444),
    Color(0xFFF97316), Color(0xFFF59E0B), Color(0xFF10B981), Color(0xFF14B8A6),
    Color(0xFF06B6D4), Color(0xFF4F46E5), Color(0xFF84CC16), Color(0xFFF43F5E),
    Color(0xFF64748B), Color(0xFF92400E),
    // ألوان إضافية
    Color(0xFF0EA5E9), Color(0xFFD946EF), Color(0xFFA855F7), Color(0xFFEAB308),
    Color(0xFF22C55E), Color(0xFF2DD4BF), Color(0xFFFF6B6B), Color(0xFFFDBA74),
    Color(0xFF1E3A8A), Color(0xFF9F1239), Color(0xFF65A30D), Color(0xFFD6B88A),
    Color(0xFFE5E7EB), Color(0xFFFACC15)
)

/** عدد الأيقونات: 0 الاسفنجية (الأساسية)، 1 الوردية الزجاجية، 2 البكسل، 3 الحمراء، 4 السوداء. بس الطول يُستخدم. */
val IconBackgrounds: List<Color> = listOf(
    Color(0xFF0A14B8), Color(0xFFF08A9C), Color(0xFF2E8BFF),
    Color(0xFFB80000), Color(0xFF111111)
)

data class ExportPrefs(
    val format: String,
    val useCustomName: Boolean,
    val customName: String,
    val useCustomFolder: Boolean,
    val folderUri: String,
    val folderPath: String = ""
)

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var format by mutableStateOf(prefs.getString("format", "JPG") ?: "JPG")
        private set
    var useCustomName by mutableStateOf(prefs.getBoolean("use_custom_name", false))
        private set
    var customName by mutableStateOf(prefs.getString("custom_name", "") ?: "")
        private set
    var useCustomFolder by mutableStateOf(prefs.getBoolean("use_custom_folder", false))
        private set
    var folderUri by mutableStateOf(prefs.getString("folder_uri", "") ?: "")
        private set
    /** مسار المجلد المختار من المستعرض المدمج (له الأولوية على folderUri القديم المختار من مستعرض النظام) */
    var folderPath by mutableStateOf(prefs.getString("folder_path", "") ?: "")
        private set
    var darkMode by mutableStateOf(prefs.getBoolean("dark_mode", true))
        private set
    /** true = خلفية منقطة (الافتراضي)، false = خلفية سوداء سادة */
    var dotsBackground by mutableStateOf(prefs.getBoolean("bg_dots", true))
        private set
    /** true = الشريط السفلي يصغر شوي لما تنزل بالصفحة ويرجع لما تطلع (الافتراضي) */
    var barShrinkEnabled by mutableStateOf(prefs.getBoolean("bar_shrink", true))
        private set
    var accentIndex by mutableIntStateOf(prefs.getInt("accent_index", 0).coerceIn(0, AccentColors.size - 1))
        private set
    var customAccent by mutableStateOf(prefs.getBoolean("accent_custom", false))
        private set
    var accentHue by mutableFloatStateOf(prefs.getFloat("accent_h", 210f))
        private set
    var accentSat by mutableFloatStateOf(prefs.getFloat("accent_s", 0.85f))
        private set
    var accentVal by mutableFloatStateOf(prefs.getFloat("accent_v", 1f))
        private set
    var iconIndex by mutableIntStateOf(prefs.getInt("icon_index", 0).coerceIn(0, IconBackgrounds.size - 1))
        private set

    init {
        // التحديث من النسخة القديمة (6 أيقونات): لو المحفوظ كان خارج الخمس الجديدات، فعّل أقرب أيقونة صالحة
        // عشان ما يختفي التطبيق من الشاشة الرئيسية.
        if (prefs.getInt("icon_index", 0) > IconBackgrounds.size - 1) updateIcon(iconIndex)
        // لو اللون المستخدم جاهز (مو مخصص)، نسب اللون المخصص تتطابق معه
        if (!customAccent) syncCustomFromPreset(accentIndex)
    }

    /** يحط نسب (الدرجة/التشبّع/السطوع) حق اللون المخصص مساوية للون جاهز، بدون ما يفعّل اللون المخصص */
    private fun syncCustomFromPreset(index: Int) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(AccentColors[index].toArgb(), hsv)
        accentHue = hsv[0].coerceIn(0f, 359.9f)
        accentSat = hsv[1].coerceIn(0f, 1f)
        accentVal = hsv[2].coerceIn(0f, 1f)
    }
    var refraction by mutableFloatStateOf(prefs.getFloat("glass_refraction", 0.5f))
        private set
    var blurLevel by mutableFloatStateOf(prefs.getFloat("glass_blur", 1f / 3f))
        private set
    var transparency by mutableFloatStateOf(prefs.getFloat("glass_transparency", 0.5f))
        private set
    var iridescence by mutableFloatStateOf(prefs.getFloat("iridescence", 0.35f))
        private set

    fun updateFormat(value: String) {
        format = value
        prefs.edit().putString("format", value).apply()
    }

    fun updateUseCustomName(value: Boolean) {
        useCustomName = value
        prefs.edit().putBoolean("use_custom_name", value).apply()
    }

    fun updateCustomName(value: String) {
        customName = value
        prefs.edit().putString("custom_name", value).apply()
    }

    fun updateUseCustomFolder(value: Boolean) {
        useCustomFolder = value
        prefs.edit().putBoolean("use_custom_folder", value).apply()
    }

    fun updateFolderUri(value: String) {
        folderUri = value
        prefs.edit().putString("folder_uri", value).apply()
    }

    fun updateFolderPath(value: String) {
        folderPath = value
        prefs.edit().putString("folder_path", value).apply()
    }

    fun updateDotsBackground(value: Boolean) {
        dotsBackground = value
        prefs.edit().putBoolean("bg_dots", value).apply()
    }

    fun updateBarShrink(value: Boolean) {
        barShrinkEnabled = value
        prefs.edit().putBoolean("bar_shrink", value).apply()
    }

    fun updateDarkMode(value: Boolean) {
        darkMode = value
        prefs.edit().putBoolean("dark_mode", value).apply()
    }

    /** لون التطبيق الحالي: الجاهز المختار، أو اللون المخصص (HSV) لو فعّله المستخدم */
    val accentColor: Color
        get() = if (customAccent) hsvColor(accentHue, accentSat, accentVal)
        else AccentColors[accentIndex]

    fun updateAccent(value: Int) {
        accentIndex = value
        customAccent = false
        // اللون المخصص ياخذ نفس اللون اللي اخترته (النسب تتغير وتصير مثله)
        syncCustomFromPreset(value)
        prefs.edit()
            .putInt("accent_index", value)
            .putBoolean("accent_custom", false)
            .putFloat("accent_h", accentHue)
            .putFloat("accent_s", accentSat)
            .putFloat("accent_v", accentVal)
            .apply()
    }

    fun updateCustomAccent(h: Float = accentHue, s: Float = accentSat, v: Float = accentVal) {
        accentHue = h.coerceIn(0f, 359.9f)
        accentSat = s.coerceIn(0f, 1f)
        accentVal = v.coerceIn(0f, 1f)
        customAccent = true
        prefs.edit()
            .putFloat("accent_h", accentHue)
            .putFloat("accent_s", accentSat)
            .putFloat("accent_v", accentVal)
            .putBoolean("accent_custom", true)
            .apply()
    }

    fun updateRefraction(value: Float) {
        refraction = value
        prefs.edit().putFloat("glass_refraction", value).apply()
    }

    fun updateBlur(value: Float) {
        blurLevel = value
        prefs.edit().putFloat("glass_blur", value).apply()
    }

    fun updateIridescence(value: Float) {
        iridescence = value
        prefs.edit().putFloat("iridescence", value).apply()
    }

    fun updateTransparency(value: Float) {
        transparency = value
        prefs.edit().putFloat("glass_transparency", value).apply()
    }

    /** يرجّع الشفافية والضبابية والانكسار للقيم الافتراضية */
    fun resetBarControls() {
        updateTransparency(0.5f)
        updateBlur(1f / 3f)
        updateRefraction(0.5f)
        updateIridescence(0.35f)
    }

    fun updateIcon(index: Int) {
        iconIndex = index
        prefs.edit().putInt("icon_index", index).apply()
        val pm = appContext.packageManager
        // فعّل الأيقونة الجديدة أولاً ثم عطّل الباقي
        pm.setComponentEnabledSetting(
            ComponentName(appContext.packageName, "com.xezn.imageresizer.Icon$index"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        for (i in IconBackgrounds.indices) {
            if (i != index) {
                pm.setComponentEnabledSetting(
                    ComponentName(appContext.packageName, "com.xezn.imageresizer.Icon$i"),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    fun exportPrefs(): ExportPrefs = ExportPrefs(
        format = format,
        useCustomName = useCustomName,
        customName = customName,
        useCustomFolder = useCustomFolder,
        folderUri = folderUri,
        folderPath = folderPath
    )
}
