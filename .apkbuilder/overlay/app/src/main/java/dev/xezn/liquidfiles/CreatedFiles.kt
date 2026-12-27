package dev.xezn.liquidfiles

import android.content.Context

/** الملفات اللي انصنعت بزر +: تنفتح بالمحرر مباشرة مهما كانت صيغتها */
object CreatedFiles {
    private fun prefs(context: Context) = context.getSharedPreferences("created", Context.MODE_PRIVATE)
    fun add(context: Context, path: String) = prefs(context).edit().putBoolean(path, true).apply()
    fun has(context: Context, path: String) = prefs(context).contains(path)
}
