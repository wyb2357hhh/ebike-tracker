package com.ebike.tracker.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ebike.tracker.ui.screens.CompareScreen
import com.ebike.tracker.ui.screens.HomeScreen
import com.ebike.tracker.ui.screens.RecordingScreen
import com.ebike.tracker.ui.screens.RideDetailScreen

@Composable
fun AppNav() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpenRecording = { navController.navigate("recording") },
                onOpenRide = { rideId -> navController.navigate("ride/$rideId") }
            )
        }

        composable("recording") {
            RecordingScreen(
                onFinished = { rideId ->
                    navController.navigate("ride/$rideId") {
                        popUpTo("home")
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = "ride/{rideId}",
            arguments = listOf(navArgument("rideId") { type = NavType.LongType })
        ) { entry ->
            RideDetailScreen(
                rideId = entry.arguments?.getLong("rideId") ?: 0L,
                onBack = { navController.popBackStack() },
                onOpenCompare = { groupId -> navController.navigate("compare/$groupId") }
            )
        }

        composable(
            route = "compare/{groupId}",
            arguments = listOf(navArgument("groupId") { type = NavType.LongType })
        ) { entry ->
            CompareScreen(
                groupId = entry.arguments?.getLong("groupId") ?: 0L,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
