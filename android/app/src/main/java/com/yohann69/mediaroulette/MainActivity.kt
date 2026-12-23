package com.yohann69.mediaroulette

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.yohann69.mediaroulette.ui.Root
import com.yohann69.mediaroulette.ui.screens.pinFrom

class MainActivity : ComponentActivity() {
    /** PIN of the invitation the app was opened with, until it's used. */
    private var invite by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Players watch more than they touch: the screen mustn't go dark during a game.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) invite = pin(intent)
        setContent { Root(application as App, invite) { invite = null } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        invite = pin(intent)
    }

    private fun pin(intent: Intent?): String? = intent?.data?.let(Uri::toString)?.let(::pinFrom)
}
