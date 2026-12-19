package com.chavan.wisp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.chavan.wisp.core.designsystem.theme.WispTheme
import com.chavan.wisp.feature.setup.presentation.SetupScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { WispTheme { SetupScreen() } }
    }
}
