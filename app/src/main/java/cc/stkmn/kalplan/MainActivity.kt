package cc.stkmn.kalplan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import cc.stkmn.kalplan.ui.KalPlanApp
import cc.stkmn.kalplan.ui.theme.KalPlanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val dispatcher = androidx.lifecycle.ViewModelProvider(this)[cc.stkmn.kalplan.ui.Dispatcher::class.java]
        setContent {
            KalPlanTheme(choice = dispatcher.theme) {
                KalPlanApp(dispatcher)
            }
        }
    }
}
