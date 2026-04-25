package com.pofsensor.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pofsensor.app.analysis.AnalysisViewModel
import com.pofsensor.app.ui.screens.AnalysisScreen
import com.pofsensor.app.ui.screens.CalibrationFlowScreen
import com.pofsensor.app.ui.screens.DetectionFlowScreen
import com.pofsensor.app.ui.screens.GraphsAndResultsScreen
import com.pofsensor.app.ui.screens.MainMenuScreen
import com.pofsensor.app.ui.screens.MakePhotoScreen
import com.pofsensor.app.ui.screens.RoiSetupScreen

@Composable
fun POFNavHost() {
    val navController = rememberNavController()
    val analysisViewModel: AnalysisViewModel = viewModel()

    NavHost(
        navController = navController,
        startDestination = Routes.MAIN_MENU
    ) {
        composable(Routes.MAIN_MENU) {
            MainMenuScreen(
                onOpenRoiSetup = { navController.navigate(Routes.ROI_SETUP) },
                onOpenCapture = { navController.navigate(Routes.CAPTURE) },
                onOpenAnalysis = { navController.navigate(Routes.ANALYSIS) }
            )
        }
        composable(Routes.ROI_SETUP) {
            RoiSetupScreen(onDone = { navController.popBackStack() })
        }
        composable(Routes.CAPTURE) {
            MakePhotoScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ANALYSIS) {
            AnalysisScreen(
                onBack = { navController.popBackStack() },
                onStartCalibration = { navController.navigate(Routes.CALIBRATION_FLOW) },
                onStartDetection = { navController.navigate(Routes.DETECTION_FLOW) }
            )
        }
        
        composable(Routes.CALIBRATION_FLOW) {
            CalibrationFlowScreen(
                onBack = { navController.popBackStack() },
                onNavigateToResults = { 
                    navController.navigate(Routes.SESSIONS) // SESSIONS is used for Graphs/Results in existing code
                },
                analysisViewModel = analysisViewModel
            )
        }
        
        composable(Routes.DETECTION_FLOW) {
            DetectionFlowScreen(
                onBack = { navController.popBackStack() },
                onNavigateToResults = { 
                    navController.navigate(Routes.SESSIONS) 
                },
                analysisViewModel = analysisViewModel
            )
        }

        // Mapping Routes.SESSIONS to the actual GraphsAndResultsScreen for this module
        composable(Routes.SESSIONS) {
            GraphsAndResultsScreen(
                onBack = { navController.popBackStack() },
                analysisViewModel = analysisViewModel
            )
        }
    }
}
