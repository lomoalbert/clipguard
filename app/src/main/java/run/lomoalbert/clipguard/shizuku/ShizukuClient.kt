package run.lomoalbert.clipguard.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import run.lomoalbert.clipguard.BuildConfig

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
            Log.d(TAG, "onServiceConnected: $name")
            _service.value = IShellService.Stub.asInterface(binder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.d(TAG, "onServiceDisconnected: $name")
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

    private fun userServiceArgs(): Shizuku.UserServiceArgs {
        // version 变化时服务器会销毁旧服务并重启,避免加载到旧代码。
        // 用 APK 的 lastUpdateTime 而不是 VERSION_CODE:每次重装都能触发重启。
        val lastUpdate = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        return Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShellService::class.java.name),
        ).tag("clipguard")
            .processNameSuffix("service")
            .version((lastUpdate % Int.MAX_VALUE).toInt().takeIf { it != 0 } ?: BuildConfig.VERSION_CODE)
            .debuggable(BuildConfig.DEBUG)
    }

    private fun bindIfNeeded() {
        if (_service.value != null) return
        if (!Shizuku.pingBinder()) return
        val result = runCatching { Shizuku.bindUserService(userServiceArgs(), connection) }
        Log.d(TAG, "bindUserService: ${result.exceptionOrNull() ?: "ok"}")
    }

    /**
     * 在 Shizuku 进程中执行 shell 脚本,返回合并了 stdout/stderr 的输出。
     * 服务未就绪或执行超时返回 null。
     */
    suspend fun exec(script: String, timeoutMs: Long = EXEC_TIMEOUT_MS): String? {
        val service = awaitService() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(timeoutMs) { service.exec(script) }
            }.getOrNull()
        }
    }

    /**
     * 批量读取剪贴板 appop 模式:返回与输入等长的数组,
     * 元素为 "<readMode>,<writeMode>"(AppOpsManager.MODE_* 整数值,失败为 "")。
     * Shizuku 服务未就绪/绑定失败返回 null。
     */
    suspend fun clipboardModes(packages: List<String>, uids: List<Int>): Array<String>? {
        val service = awaitService() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                service.getClipboardModes(packages.toTypedArray(), uids.toIntArray())
            }.getOrNull()
        }
    }

    private suspend fun awaitService(): IShellService? {
        bindIfNeeded()
        return withTimeoutOrNull(BIND_TIMEOUT_MS) {
            _service.first { it != null }
        }
    }

    private companion object {
        const val TAG = "ClipGuard"
        const val REQUEST_CODE = 1000
        const val BIND_TIMEOUT_MS = 15_000L
        const val EXEC_TIMEOUT_MS = 60_000L
    }
}