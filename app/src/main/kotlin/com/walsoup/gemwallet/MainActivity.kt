package com.walsoup.gemwallet

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.walsoup.gemwallet.data.EXPENSE
import com.walsoup.gemwallet.data.INCOME
import com.walsoup.gemwallet.ui.App
import com.walsoup.gemwallet.ui.GemViewModel
import com.walsoup.gemwallet.ui.Phase
import com.walsoup.gemwallet.ui.theme.GemTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: GemViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.phase.value == Phase.Loading }
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforcedCompat(false)
        if (savedInstanceState == null) handle(intent)

        // With a lock on, keep the ledger out of screenshots and the recent-apps preview too.
        lifecycleScope.launch {
            vm.secrets.hasPin.collect { locked ->
                if (locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        val prefs = (application as GemApp).prefs.prefs
        setContent {
            val current by prefs.collectAsStateWithLifecycle()
            GemTheme(current) { App(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        vm.onReturn()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.onLeave()
    }

    /** gemwallet://add/expense and gemwallet://add/income, from the launcher shortcuts. */
    private fun handle(intent: Intent?) {
        val link = intent?.data?.takeIf { it.scheme == "gemwallet" && it.host == "add" } ?: return
        vm.requestAdd(if (link.lastPathSegment == INCOME) INCOME else EXPENSE)
    }

    private fun android.view.Window.isNavigationBarContrastEnforcedCompat(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = on
    }
}
