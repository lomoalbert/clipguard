package run.lomoalbert.droidshell.ui

// TODO: 界面文案目前硬编码为中文,后续迁移到 res/values*/strings.xml 以支持 i18n
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import run.lomoalbert.droidshell.policy.AppEntry
import run.lomoalbert.droidshell.shizuku.ShizukuState

/** 预设的包名正则过滤:点选 Chip 填入过滤框,配合「全部允许/全部取消」快速批量勾选 */
private val PRESET_FILTERS = listOf(
    "^com\\.android\\.",
    "^com\\.google\\.",
    "^android\\.",
    "^android$",
    "^org\\.telegram\\.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: MainViewModel) {
    val apps by viewModel.apps.collectAsState()
    val policy by viewModel.policy.collectAsState()
    val shizukuState by viewModel.shizukuState.collectAsState()
    val applying by viewModel.applying.collectAsState()
    val log by viewModel.log.collectAsState()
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

    DroidShellTheme {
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
                    "DroidShell · 剪贴板权限白名单",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(12.dp))

                ShizukuStatusRow(shizukuState, viewModel::requestShizukuPermission)
                Spacer(Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("启用白名单", modifier = Modifier.weight(1f))
                    Switch(checked = policy.enabled, onCheckedChange = viewModel::setEnabled)
                }
                Text(
                    "启用后,名单外的应用(含预装但已更新的应用,如 Chrome)将被静默拦截剪贴板读写;" +
                        "纯系统应用、输入法、自动填充与本应用永不拦截。",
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
                            onCheckedChange = { viewModel.setInWhitelist(app.packageName, it) },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::applyPolicy,
                    enabled = !applying && shizukuState is ShizukuState.Ready,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (applying) "正在应用…" else "应用规则")
                }
                log?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ShizukuStatusRow(state: ShizukuState, onRequestPermission: () -> Unit) {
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
        if (state is ShizukuState.PermissionRequired) {
            Button(onClick = onRequestPermission) { Text("去授权") }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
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
        Text(
            if (checked) "允许" else "拦截",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}