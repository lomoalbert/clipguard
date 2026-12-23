package run.lomoalbert.droidshell.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import run.lomoalbert.droidshell.policy.AppEntry
import run.lomoalbert.droidshell.policy.AppRepository
import run.lomoalbert.droidshell.policy.Policy
import run.lomoalbert.droidshell.policy.PolicyApplier
import run.lomoalbert.droidshell.policy.PolicyStore
import run.lomoalbert.droidshell.shizuku.ShizukuClient
import run.lomoalbert.droidshell.shizuku.ShizukuState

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
        viewModelScope.launch {
            _apps.value = AppRepository.load(getApplication())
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
        }
    }
}