package run.lomoalbert.clipguard.ui

// TODO: 界面文案目前硬编码为中文,后续迁移到 res/values*/strings.xml 以支持 i18n
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import run.lomoalbert.clipguard.policy.AppEntry
import run.lomoalbert.clipguard.policy.Policy
import run.lomoalbert.clipguard.shizuku.ShizukuState

/** 预设的包名正则过滤:点选 Chip 填入过滤框,配合「全部允许/全部取消」快速批量勾选 */
private val PRESET_FILTERS = listOf(
    "^com\\.android\\.",
    "^com\\.google\\.",
    "^android\\.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: MainViewModel) {
    val apps by viewModel.apps.collectAsState()
    val policy by viewModel.policy.collectAsState()
    val shizukuState by viewModel.shizukuState.collectAsState()
    val applying by viewModel.applying.collectAsState()
    val log by viewModel.log.collectAsState()
    val actualStates by viewModel.actualStates.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }

    val filterRegex = remember(query) {
        query.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it) }.getOrNull() }
    }
    val filterInvalid = query.isNotBlank() && filterRegex == null

    val inScopeApps = remember(apps) { apps.filter { it.inScope } }
    val visibleApps = remember(inScopeApps, query, filterRegex) {
        when {
            query.isBlank() -> inScopeApps
            filterRegex == null -> emptyList()
            else -> inScopeApps.filter {
                filterRegex.containsMatchIn(it.packageName) ||
                    filterRegex.containsMatchIn(it.label)
            }
        }
    }

    // 待生效改动:期望状态(策略)与设备实际状态不一致的应用
    val pendingApps = remember(inScopeApps, policy, actualStates) {
        inScopeApps.filter { app ->
            val actual = actualStates[app.packageName]
            actual != null &&
                actual != ActualClipboardState.UNKNOWN &&
                (actual == ActualClipboardState.BLOCKED) !=
                (policy.enabled && app.packageName !in policy.whitelist)
        }
    }
    val pendingCount = pendingApps.size
    var showPendingDialog by rememberSaveable { mutableStateOf(false) }

    ClipGuardTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(16.dp),
            ) {
                Text(
                    "ClipGuard · 剪贴板权限白名单",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(12.dp))

                ShizukuStatusRow(
                    state = shizukuState,
                    onRequestPermission = viewModel::requestShizukuPermission,
                    onRefreshStates = viewModel::refreshActualStates,
                )
                Spacer(Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("启用白名单", modifier = Modifier.weight(1f))
                    Switch(checked = policy.enabled, onCheckedChange = viewModel::setEnabled)
                }
                Text(
                    "启用后,名单外的应用(含预装但已更新的应用,如 Chrome)读取剪贴板会被静默拦截;" +
                        "写入不拦截,复制始终可用;纯系统应用、输入法、自动填充与本应用永不拦截。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("正则过滤(包名/应用名)") },
                    isError = filterInvalid,
                    supportingText = if (filterInvalid) {
                        { Text("无效的正则表达式") }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (preset in PRESET_FILTERS) {
                        FilterChip(
                            selected = query == preset,
                            onClick = { query = if (query == preset) "" else preset },
                            label = { Text(preset) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))

                if (query.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "匹配 ${visibleApps.size} 个",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(
                            onClick = {
                                viewModel.setManyInWhitelist(
                                    visibleApps.map { it.packageName },
                                    allowed = true,
                                )
                            },
                            enabled = visibleApps.isNotEmpty(),
                        ) { Text("全部允许") }
                        TextButton(
                            onClick = {
                                viewModel.setManyInWhitelist(
                                    visibleApps.map { it.packageName },
                                    allowed = false,
                                )
                            },
                            enabled = visibleApps.isNotEmpty(),
                        ) { Text("全部取消") }
                    }
                } else {
                    Text(
                        "共 ${visibleApps.size} 个应用",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))

                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(visibleApps, key = { it.packageName }) { app ->
                        AppRow(
                            app = app,
                            checked = app.packageName in policy.whitelist,
                            actual = actualStates[app.packageName],
                            desiredBlocked = policy.enabled &&
                                app.packageName !in policy.whitelist,
                            onCheckedChange = { viewModel.setInWhitelist(app.packageName, it) },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 购物车:角标显示待生效改动数,点击弹出待生效清单
                    BadgedBox(
                        badge = {
                            if (pendingCount > 0) {
                                Badge { Text("$pendingCount") }
                            }
                        },
                    ) {
                        IconButton(onClick = { showPendingDialog = true }) {
                            Icon(
                                imageVector = Icons.Filled.ShoppingCart,
                                contentDescription = "待生效清单",
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = viewModel::applyPolicy,
                        enabled = !applying && shizukuState is ShizukuState.Ready,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (applying) "正在应用…" else "应用规则")
                    }
                }
                log?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (showPendingDialog) {
            PendingDialog(
                pendingApps = pendingApps,
                actualStates = actualStates,
                policy = policy,
                onDismiss = { showPendingDialog = false },
            )
        }
    }
}

@Composable
private fun PendingDialog(
    pendingApps: List<AppEntry>,
    actualStates: Map<String, ActualClipboardState>,
    policy: Policy,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("待生效改动(${pendingApps.size})") },
        text = {
            if (pendingApps.isEmpty()) {
                Text("没有待生效的改动")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(pendingApps, key = { it.packageName }) { app ->
                        val actual = actualStates[app.packageName]
                        val toBlocked = policy.enabled && app.packageName !in policy.whitelist
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                when {
                                    actual == null || actual == ActualClipboardState.UNKNOWN -> "?"
                                    actual == ActualClipboardState.BLOCKED && !toBlocked -> "拦截 → 允许"
                                    else -> "允许 → 拦截"
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun ShizukuStatusRow(
    state: ShizukuState,
    onRequestPermission: () -> Unit,
    onRefreshStates: () -> Unit,
) {
    val (title, detail) = when (state) {
        is ShizukuState.Ready -> if (state.isRoot) {
            "Shizuku 已连接" to "以 root 身份运行"
        } else {
            "Shizuku 已连接" to "以 ADB shell 身份运行"
        }

        ShizukuState.ServerNotRunning ->
            "Shizuku 未运行" to "请先启动 Shizuku(无线调试或 root)"

        ShizukuState.PreV11 ->
            "Shizuku 版本过旧" to "需要 v11 及以上版本"

        ShizukuState.PermissionRequired ->
            "尚未授权" to "点击下方按钮授予本应用访问权限"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        when (state) {
            is ShizukuState.PermissionRequired -> {
                Button(onClick = onRequestPermission) { Text("去授权") }
            }

            is ShizukuState.Ready -> {
                TextButton(onClick = onRefreshStates) { Text("刷新状态") }
            }

            else -> Unit
        }
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    checked: Boolean,
    actual: ActualClipboardState?,
    desiredBlocked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Column(Modifier.weight(1f)) {
            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            // 实际状态:从设备 appop 回读,而不是勾选状态
            Text(
                when (actual) {
                    ActualClipboardState.BLOCKED -> "拦截"
                    ActualClipboardState.ALLOWED -> "允许"
                    ActualClipboardState.UNKNOWN, null -> "—"
                },
                style = MaterialTheme.typography.labelSmall,
            )
            val pending = actual != null &&
                actual != ActualClipboardState.UNKNOWN &&
                (actual == ActualClipboardState.BLOCKED) != desiredBlocked
            if (pending) {
                Text(
                    "待应用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}