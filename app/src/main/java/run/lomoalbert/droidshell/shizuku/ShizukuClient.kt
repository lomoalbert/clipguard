package run.lomoalbert.droidshell.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import run.lomoalbert.droidshell.BuildConfig

/** Shizuku 连接状态 */
sealed interface ShizukuState {
    /** Shizuku/Sui 服务器未运行 */
    data object ServerNotRunning : ShizukuState

    /** 服务器版本过旧(v11 以下不支持) */
    data object PreV11 : ShizukuState

    /** 服务器已连接,但本应用未被授权 */
    data object PermissionRequired : ShizukuState

    /** 就绪;uid 0 = root,2000 = adb shell */
    data class Ready(val uid: Int) : ShizukuState {
        val isRoot: Boolean get() = uid == 0
    }
}

/**
 * Shizuku 客户端封装:状态查询、权限请求、User Service 绑定与命令执行。
 *
 * 注意:Shizuku 13 起 [Shizuku.newProcess] 不再公开,官方指定用
 * UserService 执行特权代码,本类即基于该机制。
 */
class ShizukuClient(private val context: Context) {

    private val _state = MutableStateFlow<ShizukuState>(ShizukuState.ServerNotRunning)
    val state: StateFlow<ShizukuState> = _state

    private val _service = MutableStateFlow<IShellService?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder) {
            _service.value = IShellService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            _service.value = null
        }
    }

    fun refreshState() {
        _state.value = runCatching {
            when {
                !Shizuku.pingBinder() -> ShizukuState.ServerNotRunning
                Shizuku.isPreV11() -> ShizukuState.PreV11
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                    ShizukuState.PermissionRequired

                else -> ShizukuState.Ready(Shizuku.getUid())
            }
        }.getOrDefault(ShizukuState.ServerNotRunning)
    }

    fun requestPermission() {
        Shizuku.requestPermission(REQUEST_CODE)
    }

    private fun userServiceArgs() = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShellService::class.java.name),
    ).tag("droidshell")
        // version 变化时服务器会重启 User Service,避免加载到旧代码
        .version(BuildConfig.VERSION_CODE)
        .debuggable(BuildConfig.DEBUG)

    private fun bindIfNeeded() {
        if (_service.value != null) return
        if (!Shizuku.pingBinder()) return
        runCatching { Shizuku.bindUserService(userServiceArgs(), connection) }
    }

    /**
     * 在 Shizuku 进程中执行 shell 脚本,返回合并了 stdout/stderr 的输出。
     * 服务未就绪或执行超时返回 null。
     */
    suspend fun exec(script: String, timeoutMs: Long = EXEC_TIMEOUT_MS): String? {
        bindIfNeeded()
        val service = withTimeoutOrNull(BIND_TIMEOUT_MS) {
            _service.first { it != null }
        }
        if (service == null) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(timeoutMs) { service.exec(script) }
            }.getOrNull()
        }
    }

    private companion object {
        const val REQUEST_CODE = 1000
        const val BIND_TIMEOUT_MS = 15_000L
        const val EXEC_TIMEOUT_MS = 60_000L
    }
}