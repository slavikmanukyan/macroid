package dev.macroid.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.macroid.ui.screens.PairingScreen
import dev.macroid.ui.screens.SettingsScreen
import dev.macroid.ui.screens.StatusScreen

object Routes {
    const val STATUS = "status"
    const val PAIRING = "pairing"
    const val SETTINGS = "settings"
}

@Composable
fun MacroidNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.STATUS) {
        composable(Routes.STATUS) {
            StatusScreen(
                onPair = { navController.navigate(Routes.PAIRING) },
                onSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }
        composable(Routes.PAIRING) {
            PairingScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
