package dev.xezn.liquidfiles

import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.system.exitProcess

const val PAGE_SIZE = 500

/** تشتغل بعملية منفصلة بصلاحيات شيزوكو (shell أو root) */
class FileService : IFileService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun list(path: String, offset: Int): Array<String> =
        File(path).list().orEmpty().sorted().drop(offset).take(PAGE_SIZE).map {
            val f = File(path, it)
            "${if (f.isDirectory) "d" else "f"}|${f.length()}|${f.lastModified()}|$it"
        }.toTypedArray()

    override fun open(path: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
}
