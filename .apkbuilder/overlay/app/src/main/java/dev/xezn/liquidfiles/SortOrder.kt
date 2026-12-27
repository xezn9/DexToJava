package dev.xezn.liquidfiles

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class SortKey(val title: String, val icon: String, val ascendingFirst: Boolean) {
    Name("الأسم", "textformat", true),
    Size("الحجم", "internaldrive", false),
    Date("التاريخ", "calendar", false),
}

/** طريقة الفرز الحالية، وتنحفظ حتى بعد إغلاق التطبيق */
object SortOrder {
    var key by mutableStateOf(SortKey.Name)
        private set
    var ascending by mutableStateOf(true)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("sort", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val saved = prefs(context)
        key = SortKey.entries.firstOrNull { it.name == saved.getString("key", null) } ?: SortKey.Name
        ascending = saved.getBoolean("ascending", key.ascendingFirst)
    }

    /** ضغطة على نفس الخيار تعكس الترتيب */
    fun select(context: Context, choice: SortKey) {
        ascending = if (choice == key) !ascending else choice.ascendingFirst
        key = choice
        prefs(context).edit().putString("key", key.name).putBoolean("ascending", ascending).apply()
    }
}
