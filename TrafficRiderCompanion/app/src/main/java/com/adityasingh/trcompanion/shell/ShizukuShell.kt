package com.adityasingh.trcompanion.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.adityasingh.trcompanion.IFileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import rikka.shizuku.Shizuku

data class ShellState(
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val connected: Boolean = false,
    val uid: Int = -1,
    val shizukuVersion: Int = -1,
    val error: String? = null
) {
    val isRoot: Boolean get() = uid == 0
    val isShell: Boolean get() = uid == 2000
}

/**
 * Owns the Shizuku connection: permission state, the user service binding and the
 * IFileService proxy. Shizuku over ADB runs as uid 2000 (shell); it is NOT root.
 */
object ShizukuShell {

    private const val REQUEST_CODE = 4242
    private const val SERVICE_VERSION = 1

    private val _state = MutableStateFlow(ShellState())
    val state: StateFlow<ShellState> = _state

    private var appContext: Context? = null
    private var service: IFileService? = null
    private var initialised = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                service = IFileService.Stub.asInterface(binder)
                _state.update { it.copy(connected = true, error = null) }
            } else {
                service = null
                _state.update { it.copy(connected = false, error = "Shizuku returned an invalid binder") }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            _state.update { it.copy(connected = false) }
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        refresh()
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        service = null
        _state.update { it.copy(binderAlive = false, permissionGranted = false, connected = false, uid = -1) }
    }

    fun init(context: Context) {
        if (initialised) return
        initialised = true
        appContext = context.applicationContext
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderReceivedListener(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.toString()) }
        }
        refresh()
    }

    fun refresh() {
        try {
            val alive = Shizuku.pingBinder()
            val granted = alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            val uid = if (alive) Shizuku.getUid() else -1
            val version = if (alive) Shizuku.getVersion() else -1
            _state.update {
                it.copy(
                    binderAlive = alive,
                    permissionGranted = granted,
                    uid = uid,
                    shizukuVersion = version
                )
            }
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.toString()) }
        }
    }

    fun requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.toString()) }
        }
    }

    private fun args(): Shizuku.UserServiceArgs? {
        val ctx = appContext ?: return null
        return Shizuku.UserServiceArgs(ComponentName(ctx.packageName, UserService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .version(SERVICE_VERSION)
    }

    fun bind() {
        val a = args() ?: return
        try {
            Shizuku.bindUserService(a, connection)
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.toString()) }
        }
    }

    fun unbind() {
        val a = args()
        try {
            if (a != null) Shizuku.unbindUserService(a, connection, true)
        } catch (t: Throwable) {
            _state.update { it.copy(error = t.toString()) }
        }
        service = null
        _state.update { it.copy(connected = false) }
    }

    fun service(): IFileService? = service

    fun isReady(): Boolean = service != null
}
