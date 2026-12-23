package run.lomoalbert.droidshell

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import run.lomoalbert.droidshell.ui.MainScreen
import run.lomoalbert.droidshell.ui.MainViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // targetSdk 35+ 强制 edge-to-edge:显式启用并让状态栏图标/
        // 导航栏颜色跟随系统深浅色,避免浅色模式下状态栏图标不可见
        enableEdgeToEdge()
        setContent {
            MainScreen(viewModel = viewModel())
        }
    }
}