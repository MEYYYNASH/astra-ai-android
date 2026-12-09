package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.feature.AstraViewModel
import com.example.navigation.AstraAppShell
import com.example.ui.theme.AstraTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as AstraApplication).container

        setContent {
            val viewModel: AstraViewModel = viewModel(
                factory = AstraViewModel.factory(appContainer, applicationContext)
            )
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()

            AstraTheme(themePreference = preferences.themePreference) {
                AstraAppShell(viewModel = viewModel)
            }
        }
    }
}
