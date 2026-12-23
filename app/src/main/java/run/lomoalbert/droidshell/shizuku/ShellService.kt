package run.lomoalbert.droidshell.shizuku

import android.util.Log

/**
 * Shizuku User Service 实现:运行在 Shizuku 服务器派生的进程中,
 * 身份为 shell(uid 2000)或 root(uid 0)。
 *
 * 该类由 Shizuku 服务器按类名加载,**不要**在 AndroidManifest 中声明 <service>,
 * 也**不要**让 R8 混淆/移除它(见 proguard-rules.pro)。
 */
class ShellService : IShellService.Stub() {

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

    override fun destroy() {
        // Shizuku 服务器在 User Service 版本变化/解绑时调用;
        // 清理后必须退出进程(官方 README 要求)
        System.exit(0)
    }

    private companion object {
        const val TAG = "ShellService"
    }
}