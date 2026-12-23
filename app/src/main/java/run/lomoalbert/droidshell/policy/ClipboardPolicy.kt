package run.lomoalbert.droidshell.policy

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
}