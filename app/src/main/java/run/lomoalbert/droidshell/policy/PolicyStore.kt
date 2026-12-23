package run.lomoalbert.droidshell.policy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 策略持久化:JSON 文件存于应用私有目录(filesDir/policy.json)。
 * 文件很小,同步 IO 即可;若未来策略变大,移到 Dispatchers.IO。
 */
class PolicyStore(context: Context) {

    private val file = File(context.filesDir, "policy.json")

    fun load(): Policy {
        return try {
            if (!file.exists()) return Policy()
            val obj = JSONObject(file.readText())
            Policy(
                enabled = obj.optBoolean("enabled", true),
                whitelist = obj.optJSONArray("whitelist")?.let { arr ->
                    (0 until arr.length())
                        .mapNotNull { i -> arr.optString(i).ifEmpty { null } }
                        .toSet()
                } ?: emptySet(),
            )
        } catch (e: Exception) {
            // 损坏的策略文件按默认策略处理,避免应用无法启动
            Policy()
        }
    }

    fun save(policy: Policy) {
        val obj = JSONObject()
        obj.put("version", 1)
        obj.put("enabled", policy.enabled)
        obj.put("whitelist", JSONArray(policy.whitelist.toList()))
        file.writeText(obj.toString(2))
    }
}