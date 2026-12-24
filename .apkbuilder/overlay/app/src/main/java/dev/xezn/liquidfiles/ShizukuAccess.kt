package dev.xezn.liquidfiles

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rikka.shizuku.Shizuku

object ShizukuAccess {
    private const val REQUEST = 1

    /** null يعني بعد ما متصلين */
    var service by mutableStateOf<IFileService?>(null)
        private set

    private var args: Shizuku.UserServiceArgs? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IFileService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    // ينادى من يشتغل شيزوكو، حتى لو اشتغل بعد فتح التطبيق
    private val received = Shizuku.OnBinderReceivedListener { connect() }
    private val dead = Shizuku.OnBinderDeadListener { service = null }
    private val result = Shizuku.OnRequestPermissionResultListener { _, grant ->
        if (grant == PackageManager.PERMISSION_GRANTED) connect()
    }

    fun start(context: Context) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        args = Shizuku.UserServiceArgs(ComponentName(context.packageName, FileService::class.java.name))
            .daemon(false)
            .processNameSuffix("files")
            .version(version)
        Shizuku.addRequestPermissionResultListener(result)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addBinderReceivedListenerSticky(received)
    }

    fun stop() {
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(result)
    }

    /** يطلب الصلاحية إذا ما ممنوحة، وإلا يشغّل خدمة الملفات. يرجع false إذا شيزوكو مو شغال. */
    fun connect(): Boolean {
        if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
        runCatching {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(REQUEST)
            } else if (service == null) {
                args?.let { Shizuku.bindUserService(it, connection) }
            }
        }
        return true
    }
}
