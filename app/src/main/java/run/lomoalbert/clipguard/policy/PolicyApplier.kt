package run.lomoalbert.clipguard.policy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import run.lomoalbert.clipguard.shizuku.ShizukuClient

/**
 * 应用白名单策略:加载策略 → 枚举应用 → 回读实际状态 → 仅对待生效应用生成脚本 → 经 Shizuku 执行 → 汇总输出。
 * UI(MainViewModel)与包变更广播(PackageChangeReceiver)共用此入口。
 *
 * 优化:不再每次对全部范围内应用下发 2N 条 appops 命令,
 * 先回读实际 appop 模式,只对"期望状态 ≠ 实际状态"的应用下发。
 */
object PolicyApplier {

    suspend fun apply(context: Context): String {
        val policy = withContext(Dispatchers.IO) { PolicyStore(context).load() }
        val apps = withContext(Dispatchers.IO) { AppRepository.load(context) }
        val inScope = apps.filter { it.inScope }
        if (inScope.isEmpty()) return "没有可管理的应用(全部为系统或受保护应用)"

        val client = ShizukuClient(context)

        // 回读实际 appop 模式;失败(null)时回退为全量下发,保证正确性
        val modes = client.clipboardModes(
            packages = inScope.map { it.packageName },
            uids = inScope.map { it.uid },
        )
        val targets: List<AppEntry> = if (modes == null) {
            inScope
        } else {
            inScope.filterIndexed { index, app ->
                val parsed = ClipboardPolicy.parseClipboardModes(
                    modes.getOrNull(index).orEmpty(),
                )
                if (parsed == null) {
                    true // 状态未知 → 保守下发
                } else {
                    val desiredBlocked = policy.enabled && app.packageName !in policy.whitelist
                    ClipboardPolicy.isClipboardBlocked(parsed.first, parsed.second) != desiredBlocked
                }
            }
        }
        if (targets.isEmpty()) return "没有待生效的改动"

        val script = ClipboardPolicy.buildScript(policy, targets)
        if (script.isBlank()) return "没有待生效的改动"

        val output = client.exec(script)
            ?: return "Shizuku User Service 未就绪:请确认 Shizuku 正在运行且已授权本应用"

        val failed = output.lineSequence()
            .filter { it.startsWith("Exception") || it.contains("Error") || it.contains("error") }
            .take(5)
            .toList()

        return buildString {
            append("已下发 ${script.lineSequence().count { it.isNotBlank() }} 条 appops 命令")
            append("(待生效应用 ${targets.size} 个,范围内共 ${inScope.size} 个)")
            if (failed.isEmpty()) {
                append(",输出无错误")
            } else {
                append(",疑似错误:\n")
                failed.forEach { append("  · $it\n") }
            }
            append("\n---\n$output")
        }
    }
}