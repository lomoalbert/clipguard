package run.lomoalbert.clipguard.policy

import android.app.AppOpsManager

/**
 * 根据策略生成 appops 命令脚本。
 *
 * 机制(已对照 AOSP 源码验证):
 * - ClipboardService.clipboardAccessAllowed() 的最后一步是
 *   `return appOpsResult == AppOpsManager.MODE_ALLOWED`,
 *   即 READ_CLIPBOARD / WRITE_CLIPBOARD appop 是剪贴板读写的最终门禁;
 * - 设为 ignore 后,该应用的剪贴板读返回 null、写被静默丢弃(不崩溃、无提示);
 * - 设为 default 恢复系统默认行为(默认即 ALLOWED)。
 *
 * 注意:appops 命令按当前用户生效;多用户/分身/工作资料需 --user 分别处理(TODO)。
 */
object ClipboardPolicy {

    const val OP_READ = "READ_CLIPBOARD"
    const val OP_WRITE = "WRITE_CLIPBOARD"

    /** 生成对全部范围内应用下发规则的 shell 脚本 */
    fun buildScript(policy: Policy, apps: List<AppEntry>): String {
        val sb = StringBuilder()
        for (app in apps) {
            if (!app.inScope) continue
            val mode = if (!policy.enabled || app.packageName in policy.whitelist) {
                "default"
            } else {
                "ignore"
            }
            sb.append("appops set '${app.packageName}' $OP_READ $mode\n")
            sb.append("appops set '${app.packageName}' $OP_WRITE $mode\n")
        }
        return sb.toString()
    }

    /** appop 模式值是否属于"拦截"(ignore/error) */
    fun isBlockedMode(mode: Int?): Boolean =
        mode == AppOpsManager.MODE_IGNORED || mode == AppOpsManager.MODE_ERRORED

    /**
     * 解析 UserService 返回的 "<readMode>,<writeMode>" 模式串。
     * 返回 null 表示未知(查询失败/旧版 Shizuku 无 Context)。
     */
    fun parseClipboardModes(raw: String): Pair<Int?, Int?>? {
        val parts = raw.split(',')
        val read = parts.getOrNull(0)?.toIntOrNull()
        val write = parts.getOrNull(1)?.toIntOrNull()
        if (read == null && write == null) return null
        return read to write
    }

    /** 读或写任一被拦截即视为被拦截 */
    fun isClipboardBlocked(read: Int?, write: Int?): Boolean =
        isBlockedMode(read) || isBlockedMode(write)
}