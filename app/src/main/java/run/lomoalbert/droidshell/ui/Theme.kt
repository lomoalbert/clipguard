package run.lomoalbert.droidshell.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * 应用主题:跟随系统深色/浅色模式。
 * 窗口背景由 AndroidManifest 的 DeviceDefault 主题(跟随系统)决定,
 * 这里必须同步选择对应的 Material3 配色,否则会出现"深底黑字"的对比度问题。
 */
@Composable
fun DroidShellTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}