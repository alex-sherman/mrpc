package io.asherman.enlight.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import io.asherman.enlight.wear.data.WearJson
import io.asherman.enlight.wear.ui.ColorDetailScreen
import io.asherman.enlight.wear.ui.ControlsScreen
import io.asherman.enlight.wear.ui.EnlightViewModel
import io.asherman.enlight.wear.ui.SliderDetailScreen
import io.asherman.enlight.wear.ui.theme.AshermanWearTheme

class MainActivity : ComponentActivity() {
    private val viewModel: EnlightViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AshermanWearTheme {
                EnlightWearNav(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.startListening()
    }

    override fun onStop() {
        viewModel.stopListening()
        super.onStop()
    }
}

@Composable
private fun EnlightWearNav(viewModel: EnlightViewModel) {
    val navController = rememberSwipeDismissableNavController()
    val uiState by viewModel.uiState.collectAsState()

    SwipeDismissableNavHost(
        navController = navController,
        startDestination = "controls"
    ) {
        composable("controls") {
            ControlsScreen(
                uiState = uiState,
                onToggle = { viewModel.toggleControl(it) },
                onButton = { viewModel.triggerButton(it) },
                onSliderStep = { item, value -> viewModel.updateSlider(item, value, finalUpdate = true) },
                onOpenSlider = { index -> navController.navigate("slider/$index") },
                onOpenColor = { index -> navController.navigate("color/$index") },
                onRefresh = { viewModel.syncAndRefresh() },
                onDismissStatus = { viewModel.dismissStatus() }
            )
        }

        composable(
            route = "slider/{index}",
            arguments = listOf(navArgument("index") { type = NavType.IntType })
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: -1
            val item = uiState.controls.getOrNull(index)
            if (item == null) {
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            val currentProgress = WearJson.asFloatState(uiState.states[item.path]) ?: 0f
            SliderDetailScreen(
                item = item,
                initialProgress = currentProgress,
                onValueChange = { value, finalUpdate ->
                    viewModel.updateSlider(item, value, finalUpdate)
                }
            )
        }

        composable(
            route = "color/{index}",
            arguments = listOf(navArgument("index") { type = NavType.IntType })
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: -1
            val item = uiState.controls.getOrNull(index)
            if (item == null) {
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            val currentRgb = WearJson.asRgbState(uiState.states[item.path])
            ColorDetailScreen(
                item = item,
                currentRgb = currentRgb,
                onSelectPreset = { preset ->
                    viewModel.setColor(item, preset)
                }
            )
        }
    }
}
