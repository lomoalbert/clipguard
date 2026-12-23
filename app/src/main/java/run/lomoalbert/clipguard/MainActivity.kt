package run.lomoalbert.clipguard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import run.lomoalbert.clipguard.ui.MainScreen
import run.lomoalbert.clipguard.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // targetSdk 35+ 强制 edge-to-edge:显式启用并让状态栏图标/
        // 导航栏颜色跟随系统深浅色,避免浅色模式下状态栏图标不可见
        enableEdgeToEdge()
        setContent {
            MainScreen(viewModel = viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台时回读实际 appop 状态(别的工具改过也能反映出来)
        viewModel.onScreenResumed()
    }
}