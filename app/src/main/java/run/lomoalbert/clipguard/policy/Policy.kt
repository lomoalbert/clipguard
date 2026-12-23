package run.lomoalbert.clipguard.policy

/**
 * 白名单策略模型。
 *
 * 语义:enabled 时,「范围内」且不在白名单中的应用,其剪贴板读取 appop
 * 被设为 ignore(静默拦截);白名单内及范围外的应用保持 default。
 * 不涉及写权限(复制始终可用)。
 *
 * 范围 = 用户安装的应用(排除系统应用/被更新系统应用),
 * 且排除受保护应用(本应用、输入法、自动填充、内容抓取)。
 */
data class Policy(
    val enabled: Boolean = true,
    val whitelist: Set<String> = emptySet(),
)