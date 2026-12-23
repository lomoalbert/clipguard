package run.lomoalbert.clipguard.shizuku

import android.app.AppOpsManager
import android.content.Context
import android.util.Log

/**
 * Shizuku User Service 实现:运行在 Shizuku 服务器派生的进程中,
 * 身份为 shell(uid 2000)或 root(uid 0)。
 *
 * 该类由 Shizuku 服务器按类名加载,**不要**在 AndroidManifest 中声明 <service>,
 * 也**不要**让 R8 混淆/移除它(见 proguard-rules.pro)。
 *
 * 构造器:
 * - 无参构造:所有 Shizuku 版本可用
 * - Context 构造:Shizuku v13+ 优先使用,Context 由 createPackageContextAsUser 创建,
 *   用于访问 AppOpsManager 等系统服务
 */
class ShellService @JvmOverloads constructor(
    private val context: Context? = null,
) : IShellService.Stub() {

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            "exit=$code\n$output"
        } catch (e: Exception) {
            Log.w(TAG, "exec failed: $command", e)
            "exit=-1\n${Log.getStackTraceString(e)}"
        }
    }

    /**
     * 批量读取剪贴板 appop 模式(READ_CLIPBOARD / WRITE_CLIPBOARD)。
     *
     * 走 AppOpsManager.unsafeCheckOpNoThrow 的 binder 调用,一次调用查完全部包;
     * 对比逐包 spawn `appops get` 进程(128 个包约 10~20 秒)快几个数量级。
     *
     * 注意:Context 构造器在 Shizuku v13+ 才有;旧版本 context 为 null,
     * 返回空串数组(UI 显示为未知状态)。
     */
    override fun getClipboardModes(packages: Array<String>, uids: IntArray): Array<String> {
        val appOps = context?.getSystemService(AppOpsManager::class.java)
            ?: return Array(packages.size) { "" }
        return Array(packages.size) { i ->
            try {
                val uid = uids.getOrElse(i) { -1 }
                val read = appOps.unsafeCheckOpNoThrow(OP_READ, uid, packages[i])
                val write = appOps.unsafeCheckOpNoThrow(OP_WRITE, uid, packages[i])
                "$read,$write"
            } catch (e: Exception) {
                Log.w(TAG, "getClipboardModes failed: ${packages[i]}", e)
                ""
            }
        }
    }

    override fun destroy() {
        // Shizuku 服务器在 User Service 版本变化/解绑时调用;
        // 清理后必须退出进程(官方 README 要求)
        System.exit(0)
    }

    private companion object {
        const val TAG = "ShellService"

        // unsafeCheckOpNoThrow 走 AppOpsManager.strOpToOp,只认 OPSTR_* 全名
        // (CLI 的 READ_CLIPBOARD 短名是 strDebugOpToOp 回退才识别的)
        const val OP_READ = "android:read_clipboard"
        const val OP_WRITE = "android:write_clipboard"
    }
}