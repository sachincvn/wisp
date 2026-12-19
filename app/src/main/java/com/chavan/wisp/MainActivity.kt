package com.chavan.wisp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chavan.wisp.core.designsystem.theme.WispTheme
import com.chavan.wisp.feature.agent.service.WispService
import com.chavan.wisp.navigation.WispNavHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { WispTheme { WispNavHost() } }
        if (savedInstanceState == null) runTestGoal(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        runTestGoal(intent)
    }

    /** Debug builds only: `am start -n <pkg>/com.chavan.wisp.MainActivity --es wisp_goal "…"` runs a task, so device tests need no taps. */
    private fun runTestGoal(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val goal = intent.getStringExtra("wisp_goal") ?: return
        val runner = WispService.connected.value ?: return
        runner.start(goal)
        moveTaskToBack(true)
    }
}
