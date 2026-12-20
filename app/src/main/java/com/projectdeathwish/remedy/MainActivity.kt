package com.projectdeathwish.remedy

import com.projectdeathwish.remedy.ui.glass.glassFrostFor
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.projectdeathwish.remedy.ui.RemedyRoot
import com.projectdeathwish.remedy.ui.screens.settings.SettingsViewModel
import com.projectdeathwish.remedy.ui.theme.DeathwishTheme
import com.projectdeathwish.remedy.ui.theme.toAccentSource

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val app = application as RemedyApp
            val dynamicAccent by app.dynamicAccent.color.collectAsStateWithLifecycle()

            DeathwishTheme(
                accentSource = settings.toAccentSource(),
                dynamicAccent = dynamicAccent,
                glassDepth = settings.glassDepth,
                glassFrost = glassFrostFor(settings.glassDepth),
            ) {
                RemedyRoot(settingsViewModel)
            }
        }
    }
}
