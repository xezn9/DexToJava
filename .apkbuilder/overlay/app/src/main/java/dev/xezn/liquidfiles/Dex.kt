package dev.xezn.liquidfiles

import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.util.StringUtils
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.util.ReferenceUtil
import com.android.tools.smali.dexlib2.writer.io.FileDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** ملف dex يتصفح كمجلد: كل كلاس ملف smali، والحفظ يجمعه ويرجعه للـ dex */
object Dex {
    private fun load(file: File) = DexFileFactory.loadDexFile(file, null)

    private fun nameOf(type: String) = type.removePrefix("L").removeSuffix(";") + ".smali"

    fun classes(file: File): List<String> = load(file).classes.map { nameOf(it.type) }

    /** الكلاسات اللي بكودها نص أو اسم دالة يطابق البحث */
    fun search(file: File, query: String): List<String> = load(file).classes.filter { c ->
        c.methods.any { m ->
            m.implementation?.instructions?.any {
                it is ReferenceInstruction && ReferenceUtil.getReferenceString(it.reference)?.contains(query, true) == true
            } == true
        }
    }.map { nameOf(it.type) }

    @Synchronized
    fun remove(file: File, name: String) {
        val dex = load(file)
        val pool = DexPool(dex.opcodes)
        dex.classes.filter { nameOf(it.type) != name }.forEach { pool.internClass(it) }
        val work = temp(file)
        try {
            val output = File(work, "out.dex")
            pool.writeTo(FileDataStore(output))
            LargeText.rewrite(file) { out -> output.inputStream().use { it.copyTo(out) } }
        } finally {
            work.deleteRecursively()
        }
    }

    fun strings(file: File): List<String> = load(file).classes.flatMap { c ->
        c.methods.flatMap { m ->
            m.implementation?.instructions?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }?.toList().orEmpty()
        }
    }.distinct().sorted()

    /** يبدل نص بكل الكلاسات اللي تستعمله */
    fun replaceString(file: File, old: String, new: String) {
        fun quoted(s: String) = "\"" + StringUtils.escapeString(s) + "\""
        search(file, old).forEach { name ->
            val smali = File(file.absoluteFile.parentFile, ".string.smali")
            try {
                disassemble(file, name, smali)
                val text = smali.readText()
                val changed = text.replace(quoted(old), quoted(new))
                if (changed != text) {
                    smali.writeText(changed)
                    replace(file, name, smali)
                }
            } finally {
                smali.delete()
            }
        }
    }

    private fun temp(file: File) = File(file.absoluteFile.parentFile, ".dex-work").apply {
        deleteRecursively()
        mkdirs()
    }

    fun disassemble(file: File, name: String, target: File) {
        val dex = load(file)
        val type = dex.classes.first { nameOf(it.type) == name }.type
        val work = temp(target)
        try {
            check(Baksmali.disassembleDexFile(dex, work, 1, BaksmaliOptions(), listOf(type))) { "تعذّر التفكيك" }
            work.walk().first { it.isFile }.copyTo(target, overwrite = true)
        } finally {
            work.deleteRecursively()
        }
    }

    /** يجمع ملف smali ويبدل الكلاس مالته داخل ‎file */
    @Synchronized
    fun replace(file: File, name: String, smali: File) {
        val dex = load(file)
        val work = temp(smali)
        try {
            val compiled = File(work, "class.dex")
            val options = SmaliOptions().apply {
                apiLevel = dex.opcodes.api
                outputDexFile = compiled.path
                jobs = 1
            }
            // أخطاء smali تنطبع على stderr فنمسكها حتى نعرضها
            val errors = ByteArrayOutputStream()
            val previous = System.err
            val ok = try {
                System.setErr(PrintStream(errors, true))
                Smali.assemble(options, listOf(smali.path))
            } finally {
                System.setErr(previous)
            }
            require(ok) { errors.toString().replace(smali.path, "سطر").take(600).ifBlank { "خطأ بكود smali" } }
            val edited = load(compiled).classes
            val removed = dex.classes.filter { nameOf(it.type) == name }.map { it.type }.toSet()
            val pool = DexPool(dex.opcodes)
            val added = edited.map { it.type }.toSet()
            dex.classes.filter { it.type !in removed && it.type !in added }.forEach { pool.internClass(it) }
            edited.forEach { pool.internClass(it) }
            val output = File(work, "out.dex")
            pool.writeTo(FileDataStore(output))
            LargeText.rewrite(file) { out -> output.inputStream().use { it.copyTo(out) } }
        } finally {
            work.deleteRecursively()
        }
    }
}
