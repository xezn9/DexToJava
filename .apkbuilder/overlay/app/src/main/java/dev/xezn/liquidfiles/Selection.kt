package dev.xezn.liquidfiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** التحديد المتعدد داخل المجلد الحالي. طول ما بيه شي محدد ما ينفتح ملف ولا مجلد */
object Selection {
    var paths by mutableStateOf(emptySet<String>())
        private set
    /** كل عناصر المجلد اللي بيه التحديد، لزر "تحديد الكل" */
    var visible: List<String> = emptyList()

    val active get() = paths.isNotEmpty()

    fun toggle(path: String) {
        paths = if (path in paths) paths - path else paths + path
    }

    fun add(path: String) {
        paths = paths + path
    }

    fun selectAll() {
        paths = visible.toSet()
    }

    fun clear() {
        paths = emptySet()
    }
}
