package org.daemonlogic.scry

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.ui.screens.PredictionScreen
import org.daemonlogic.scry.ui.screens.ScryStartScreen
import org.daemonlogic.scry.ui.theme.MyApplicationTheme
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel

/**
 * The app's front door.
 *
 * Launch always shows only the coin selector (Scry PRD Feature 2). Choosing a
 * coin starts inference and moves to the PRICE PREDICTION results tab (Feature 3).
 * The header asset pill returns to the selector to switch coins.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: AlphaPulseViewModel by viewModels()
    private val predictionViewModel: PredictionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                LaunchedEffect(Unit) { viewModel.ensureBooted() }
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var showResults by rememberSaveable { mutableStateOf(false) }

                if (!showResults || uiState.selectedSymbol.isBlank()) {
                    ScryStartScreen(
                        viewModel = viewModel,
                        predictionViewModel = predictionViewModel,
                        onCoinSelected = { showResults = true },
                    )
                } else {
                    PredictionScreen(
                        viewModel = viewModel,
                        predictionViewModel = predictionViewModel,
                        onChangeCoin = { showResults = false },
                    )
                }
            }
        }
    }
}
