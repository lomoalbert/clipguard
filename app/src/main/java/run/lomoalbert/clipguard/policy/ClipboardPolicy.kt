package run.lomoalbert.clipguard.policy

import android.app.AppOpsManager

/**
 * 根据策略生成 appops 命令脚本。
 *
 * 机制(已对照 AOSP 源码验证):
 * - ClipboardService.clipboardAccessAllowed() 的最后一步是
 *   `return appOpsResult == AppOpsManager.MODE_ALLOWED`,
 *   即 READ_CLIPBOARD appop 是剪贴板读取的最终门禁;
 * - 设为 ignore 后,该应用读剪贴板返回 null(静默,不崩溃、无提示);
 * - 放行必须写 allow,不能写 default:`appops set ... default` 会存入 MODE_DEFAULT(3),
 *   而 noteOp 只认 MODE_ALLOWED(0),显式 default 记录反而会被拒。
 *   READ_CLIPBOARD 的默认模式就是 MODE_ALLOWED,写 allow 时 setPackageMode 会删掉该记录,
 *   等于恢复干净的默认状态。
 *
 * 只管理 READ_CLIPBOARD(不操作写权限):写入是用户主动复制行为,
 * 拦截它会让非白名单应用的「复制」静默失效(剪贴板不更新,输入法剪贴板建议也不出现)。
 *
 * 注意:appops 命令按当前用户生效;多用户/分身/工作资料需 --user 分别处理(TODO)。
 */
object ClipboardPolicy {

    const val OP_READ = "READ_CLIPBOARD"

    /** 生成对指定应用下发读取规则的 shell 脚本 */
    fun buildScript(policy: Policy, apps: List<AppEntry>): String {
        val sb = StringBuilder()
        for (app in apps) {
            if (!app.inScope) continue
            val mode = if (!policy.enabled || app.packageName in policy.whitelist) {
                "allow"
            } else {
                "ignore"
            }
            sb.append("appops set '${app.packageName}' $OP_READ $mode\n")
        }
        return sb.toString()
    }

    /** 是否拦截:appops 门禁只放行 MODE_ALLOWED,其余(ignore/error/显式 default)都会被拒 */
    fun isBlockedMode(mode: Int?): Boolean =
        mode != null && mode != AppOpsManager.MODE_ALLOWED

    /** 解析 UserService 返回的读取模式串,返回 null 表示未知(查询失败/旧版 Shizuku 无 Context) */
    fun parseReadMode(raw: String): Int? = raw.trim().toIntOrNull()

    /** 读取模式被拦截即视为被拦截 */
    fun isClipboardBlocked(read: Int?): Boolean = isBlockedMode(read)
}
