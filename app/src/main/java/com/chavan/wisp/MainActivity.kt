package com.chavan.wisp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chavan.wisp.core.designsystem.theme.WispTheme
import com.chavan.wisp.feature.agent.service.RunState
import com.chavan.wisp.feature.agent.service.WispService
import com.chavan.wisp.navigation.WispNavHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { WispTheme { WispNavHost(BuildConfig.DEBUG && intent.getBooleanExtra("wisp_settings", false)) } }
        if (savedInstanceState == null) runTestGoal(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        runTestGoal(intent)
    }

    /** Debug builds only: `am start -n <pkg>/com.chavan.wisp.MainActivity --es wisp_goal "…"` runs a task (`--es wisp_answer "…"` answers its question), so device tests need no taps. */
    private fun runTestGoal(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val runner = WispService.connected.value
        if (intent.getBooleanExtra("wisp_stop", false)) {
            runner?.stop()
            moveTaskToBack(true)
            return
        }
        intent.getStringExtra("wisp_answer")?.let { (runner?.state?.value as? RunState.Ask)?.answer?.complete(it) }
        intent.getStringExtra("wisp_goal")?.let { runner?.start(it, plannerVerification = intent.getBooleanExtra("wisp_planner_verify", false)) }
        if (!intent.hasExtra("wisp_goal") && !intent.hasExtra("wisp_answer")) return
        // Always step aside, even if a task was already running and this one was refused.
        moveTaskToBack(true)
    }
}
