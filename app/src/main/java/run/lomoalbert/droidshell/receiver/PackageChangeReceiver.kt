package run.lomoalbert.droidshell.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import run.lomoalbert.droidshell.policy.PolicyApplier

/**
 * 安装/卸载/更新软件包时重新应用白名单。
 *
 * 新装应用的 appop 默认为 ALLOWED,不补一次规则就会绕过白名单;
 * 卸载的应用其 appop 记录随包清除,重新应用可保持一致性。
 *
 * 尽力而为:Shizuku 未就绪时静默跳过,用户之后可在应用内手动「应用规则」。
 */
class PackageChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val shizukuReady = runCatching {
            Shizuku.pingBinder() &&
                !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!shizukuReady) {
            Log.d(TAG, "Shizuku 未就绪,跳过重新应用策略")
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                PolicyApplier.apply(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "重新应用策略失败", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "PackageChangeReceiver"
    }
}