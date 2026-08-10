package dev.livora.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.livora.LivoraApp
import dev.livora.ui.screens.HomeScreen
import dev.livora.ui.screens.ProbeScreen
import dev.livora.ui.theme.BackgroundDeep
import dev.livora.ui.theme.LivoraTheme
import dev.livora.ui.viewmodel.MainViewModel
import dev.livora.ui.viewmodel.MainViewModelFactory

/**
 * Single activity. Navigation between screens is handled via
 * [MainViewModel.uiState] — no navigation library for this phase
 * since we only have two screens (probe loading and home).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as LivoraApp

        setContent {
            LivoraTheme {
                val viewModel: MainViewModel = viewModel(
                    factory = MainViewModelFactory(app.deviceProfileStore)
                )
                val uiState by viewModel.uiState.collectAsState()

                Scaffold { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BackgroundDeep)
                            .padding(innerPadding)
                    ) {
                        when {
                            uiState.isProbeRunning -> ProbeScreen()
                            uiState.probeError != null -> ProbeScreen(error = uiState.probeError)
                            uiState.deviceProfile != null -> HomeScreen(
                                deviceProfile = uiState.deviceProfile!!
                            )
                        }
                    }
                }
            }
        }
    }
}
