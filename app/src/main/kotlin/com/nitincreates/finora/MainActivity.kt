package com.nitincreates.finora

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nitincreates.finora.ui.AppRoot
import com.nitincreates.finora.ui.FinoraVm
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val vm: FinoraVm by viewModels()
    private var unlocked by mutableStateOf(false)
    private var leftAt = 0L
    private var route by mutableStateOf<String?>(null)

    override fun onCreate(state: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(state)
        splash.setKeepOnScreenCondition { vm.prefs.value == null }
        enableEdgeToEdge()
        // The unlocked state is never restored from saved state: a recreated process asks for the PIN again.
        if (state == null) read(intent)
        lifecycleScope.launch { vm.prefs.filterNotNull().first(); vm.startup() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.prefs.filterNotNull().collect { p ->
                    val hide = p.blockScreenshots
                    if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    // Blank preview in the app switcher whenever balances are private, without blocking screenshots.
                    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!(p.locked || p.hideBalances))
                }
            }
        }
        setContent { AppRoot(vm, unlocked, { unlocked = true }, route) { route = null } }
    }

    override fun onStop() { super.onStop(); leftAt = System.currentTimeMillis(); val p = vm.prefs.value; if (Build.VERSION.SDK_INT < 33 && p != null && (p.locked || p.hideBalances)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    override fun onStart() { super.onStart(); val p = vm.prefs.value; if (p != null && leftAt > 0 && System.currentTimeMillis() - leftAt > p.lockAfterSec * 1000L) unlocked = false }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); read(i) }

    private fun read(i: Intent?) {
        val r = i?.getStringExtra("route") ?: i?.data?.takeIf { it.scheme == "finora" }?.host ?: return
        // Only known in-app destinations are accepted, because other apps can start this activity.
        if (r in setOf("home", "add", "assistant", "planned", "budgets", "debts") || Regex("(deal|account|tx)/\\d+").matches(r)) route = r
    }
}
