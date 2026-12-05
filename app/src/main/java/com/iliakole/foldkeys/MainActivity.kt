package com.iliakole.foldkeys

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.iliakole.foldkeys.ui.FoldKeysApp
import com.iliakole.foldkeys.ui.FoldKeysTheme

class MainActivity : ComponentActivity() {
    private val vm: SynthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Full window, no bars: the hinge position WindowManager reports is in
        // window coordinates, and the bottom edge is a keyboard, not a nav bar.
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { FoldKeysTheme { FoldKeysApp(vm, this) } }
    }

    override fun onStart() {
        super.onStart()
        vm.startAudio()
    }

    override fun onStop() {
        vm.stopAudio()
        super.onStop()
    }
}
