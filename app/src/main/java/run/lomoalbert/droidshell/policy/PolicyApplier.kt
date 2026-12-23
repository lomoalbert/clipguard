package run.lomoalbert.droidshell.policy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import run.lomoalbert.droidshell.shizuku.ShizukuClient

/**
 * 应用白名单策略:加载策略 → 枚举应用 → 生成脚本 → 经 Shizuku 执行 → 汇总输出。
 * UI(MainViewModel)与包变更广播(PackageChangeReceiver)共用此入口。
 */
object PolicyApplier {

    suspend fun apply(context: Context): String {
        val policy = withContext(Dispatchers.IO) { PolicyStore(context).load() }
        val apps = withContext(Dispatchers.IO) { AppRepository.load(context) }
        val script = ClipboardPolicy.buildScript(policy, apps)
        if (script.isBlank()) return "没有可管理的应用(全部为系统或受保护应用)"

        val output = ShizukuClient(context).exec(script)
            ?: return "Shizuku User Service 未就绪:请确认 Shizuku 正在运行且已授权本应用"

        val failed = output.lineSequence()
            .filter { it.startsWith("Exception") || it.contains("Error") || it.contains("error") }
            .take(5)
            .toList()

        return buildString {
            append("已下发 ${script.lineSequence().count()} 条 appops 命令")
            append("(范围内应用 ${apps.count { it.inScope }} 个)")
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