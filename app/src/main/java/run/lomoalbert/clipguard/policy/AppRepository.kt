package run.lomoalbert.clipguard.policy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings

/** 已安装应用的策略属性 */
data class AppEntry(
    val packageName: String,
    val label: String,
    /** 应用 uid(查询 appop 用) */
    val uid: Int,
    /** 纯系统应用(预装且从未被更新):不在本工具管理范围内 */
    val isSystem: Boolean,
    /** 受保护应用(本应用/输入法/自动填充/内容抓取):永不拦截 */
    val isProtected: Boolean,
) {
    /** 是否属于白名单管理范围 */
    val inScope: Boolean get() = !isSystem && !isProtected
}

/**
 * 枚举已安装应用并标记系统/受保护状态。
 *
 * 受保护判定依据(AOSP ClipboardService 源码):
 * - 默认输入法:粘贴功能依赖读剪贴板,拦截会导致全机粘贴瘫痪
 * - 提供 IME / 自动填充 / 内容抓取服务的应用:同上,且它们本就豁免焦点检查
 * - 本应用:避免自锁
 */
object AppRepository {

    private val PROTECTED_SERVICE_ACTIONS = listOf(
        "android.view.InputMethod",
        "android.service.autofill.AutofillService",
        "android.view.contentcapture.ContentCaptureService",
    )

    fun load(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val protectedPackages = buildSet {
            add(context.packageName)
            // 默认输入法(值形如 "包名/类名")
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD,
            )?.let { ComponentName.unflattenFromString(it)?.packageName }?.let(::add)
            // 所有提供受保护服务的应用(含非默认输入法,如用户安装的第三方输入法)
            for (action in PROTECTED_SERVICE_ACTIONS) {
                pm.queryIntentServices(Intent(action), 0)
                    .forEach { add(it.serviceInfo.packageName) }
            }
        }

        return pm.getInstalledPackages(0).mapNotNull { pkg ->
            val ai = pkg.applicationInfo ?: return@mapNotNull null
            val flags = ai.flags
            // “预装但被更新过”的应用(Chrome/GMS/YouTube 等,SYSTEM + UPDATED_SYSTEM_APP)
            // 本质上就是普通应用,纳入管理;只有从未更新的纯系统应用才排除
            val isPureSystem = flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
            AppEntry(
                packageName = pkg.packageName,
                label = ai.loadLabel(pm).toString(),
                uid = ai.uid,
                isSystem = isPureSystem,
                isProtected = pkg.packageName in protectedPackages,
            )
        }.sortedWith(compareBy({ !it.inScope }, { it.label.lowercase() }))
    }
}