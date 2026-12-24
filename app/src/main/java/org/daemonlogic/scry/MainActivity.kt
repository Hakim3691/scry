package org.daemonlogic.scry

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.ui.screens.PredictionScreen
import org.daemonlogic.scry.ui.screens.ScryStartScreen
import org.daemonlogic.scry.ui.theme.MyApplicationTheme
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel

/**
 * The app's front door.
 *
 * Launch shows only the coin selector (Scry PRD Feature 2). Choosing a coin starts
 * inference and moves to the PRICE PREDICTION results tab (Feature 3).
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AlphaPulseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                LaunchedEffect(Unit) { viewModel.ensureBooted() }
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                if (uiState.selectedSymbol.isBlank()) {
                    ScryStartScreen(viewModel = viewModel)
                } else {
                    PredictionScreen(viewModel = viewModel)
                }
            }
        }
    }
}
