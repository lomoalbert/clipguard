package run.lomoalbert.clipguard.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import run.lomoalbert.clipguard.policy.AppEntry
import run.lomoalbert.clipguard.policy.AppRepository
import run.lomoalbert.clipguard.policy.ClipboardPolicy
import run.lomoalbert.clipguard.policy.Policy
import run.lomoalbert.clipguard.policy.PolicyApplier
import run.lomoalbert.clipguard.policy.PolicyStore
import run.lomoalbert.clipguard.shizuku.ShizukuClient
import run.lomoalbert.clipguard.shizuku.ShizukuState

/** 应用在设备上的实际剪贴板权限状态(从 appops 回读) */
enum class ActualClipboardState {
    /** 读/写 appop 均未拦截(allow/default) */
    ALLOWED,

    /** 读或写 appop 为 ignore/error */
    BLOCKED,

    /** 未能查询(Shizuku 未就绪/旧版本不支持 Context 构造) */
    UNKNOWN,
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = PolicyStore(app)
    private val shizukuClient = ShizukuClient(app)

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    private val _policy = MutableStateFlow(store.load())
    val policy: StateFlow<Policy> = _policy.asStateFlow()

    val shizukuState: StateFlow<ShizukuState> = shizukuClient.state

    private val _applying = MutableStateFlow(false)
    val applying: StateFlow<Boolean> = _applying.asStateFlow()

    private val _log = MutableStateFlow<String?>(null)
    val log: StateFlow<String?> = _log.asStateFlow()

    /** 包名 → 设备上的实际 appop 状态(回读结果,不是勾选状态) */
    private val _actualStates = MutableStateFlow<Map<String, ActualClipboardState>>(emptyMap())
    val actualStates: StateFlow<Map<String, ActualClipboardState>> = _actualStates.asStateFlow()

    private var refreshJob: Job? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        shizukuClient.refreshState()
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shizukuClient.refreshState()
    }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ ->
            shizukuClient.refreshState()
        }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        reloadAppsAndStates()
        // Shizuku 就绪/重连后自动回读实际状态
        viewModelScope.launch {
            shizukuClient.state.collect { state ->
                if (state is ShizukuState.Ready) refreshActualStates()
            }
        }
    }

    /** 重新加载应用清单并回读实际状态(应用启动/回到前台时调用) */
    private fun reloadAppsAndStates() {
        viewModelScope.launch {
            _apps.value = withContext(Dispatchers.IO) { AppRepository.load(getApplication()) }
            refreshActualStates()
        }
    }

    override fun onCleared() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        super.onCleared()
    }

    fun requestShizukuPermission() {
        shizukuClient.requestPermission()
    }

    fun setEnabled(enabled: Boolean) {
        _policy.value = _policy.value.copy(enabled = enabled)
        store.save(_policy.value)
    }

    fun setInWhitelist(packageName: String, allowed: Boolean) {
        val current = _policy.value.whitelist
        _policy.value = _policy.value.copy(
            whitelist = if (allowed) current + packageName else current - packageName,
        )
        store.save(_policy.value)
    }

    /** 批量设置白名单(供“全部允许/全部取消”使用) */
    fun setManyInWhitelist(packageNames: Collection<String>, allowed: Boolean) {
        if (packageNames.isEmpty()) return
        val current = _policy.value.whitelist
        _policy.value = _policy.value.copy(
            whitelist = if (allowed) current + packageNames else current - packageNames.toSet(),
        )
        store.save(_policy.value)
    }

    fun applyPolicy() {
        if (_applying.value) return
        _applying.value = true
        _log.value = null
        viewModelScope.launch {
            _log.value = runCatching { PolicyApplier.apply(getApplication()) }
                .getOrElse { "应用失败:${it.message}" }
            _applying.value = false
            refreshActualStates()
        }
    }

    /** 回到前台时刷新应用清单与实际状态(用户在别的工具里改过 appops 也能反映出来) */
    fun onScreenResumed() {
        reloadAppsAndStates()
    }

    /**
     * 通过 Shizuku UserService 批量回读范围内应用的实际剪贴板 appop 状态。
     * 用 AppOpsManager 一次 binder 调用查完,不逐包 spawn appops 进程。
     */
    fun refreshActualStates() {
        if (shizukuClient.state.value !is ShizukuState.Ready) return
        val apps = _apps.value.filter { it.inScope }
        if (apps.isEmpty()) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val modes = shizukuClient.clipboardModes(
                packages = apps.map { it.packageName },
                uids = apps.map { it.uid },
            ) ?: return@launch
            val result = HashMap<String, ActualClipboardState>(apps.size)
            apps.forEachIndexed { index, app ->
                val parsed = ClipboardPolicy.parseClipboardModes(
                    modes.getOrNull(index).orEmpty(),
                )
                result[app.packageName] = when {
                    parsed == null -> ActualClipboardState.UNKNOWN
                    ClipboardPolicy.isClipboardBlocked(parsed.first, parsed.second) ->
                        ActualClipboardState.BLOCKED

                    else -> ActualClipboardState.ALLOWED
                }
            }
            _actualStates.value = result
        }
    }
}