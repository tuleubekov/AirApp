package com.berg.airapp.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.berg.airapp.day1.presentation.ChatScreen
import com.berg.airapp.day2.presentation.ComparisonScreen
import com.berg.airapp.presentation.home.HomeScreen
import com.berg.airapp.day5.presentation.ModelsScreen
import com.berg.airapp.day6.presentation.AgentScreen
import com.berg.airapp.day7.presentation.MemoryScreen
import com.berg.airapp.day8.presentation.TokensScreen
import com.berg.airapp.day3.presentation.ReasoningScreen
import com.berg.airapp.day4.presentation.TemperatureScreen

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpenChat = { navController.navigate("chat") },
                onOpenComparison = { navController.navigate("comparison") },
                onOpenReasoning = { navController.navigate("reasoning") },
                onOpenTemperature = { navController.navigate("temperature") },
                onOpenModels = { navController.navigate("models") },
                onOpenAgent = { navController.navigate("agent") },
                onOpenMemory = { navController.navigate("memory") },
                onOpenTokens = { navController.navigate("tokens") }
            )
        }
        composable("chat") {
            ChatScreen()
        }
        composable("comparison") {
            ComparisonScreen(onBack = { navController.popBackStack() })
        }
        composable("reasoning") {
            ReasoningScreen(onBack = { navController.popBackStack() })
        }
        composable("temperature") {
            TemperatureScreen(onBack = { navController.popBackStack() })
        }
        composable("models") {
            ModelsScreen(onBack = { navController.popBackStack() })
        }
        composable("agent") {
            AgentScreen(onBack = { navController.popBackStack() })
        }
        composable("memory") {
            MemoryScreen(onBack = { navController.popBackStack() })
        }
        composable("tokens") {
            TokensScreen(onBack = { navController.popBackStack() })
        }
    }
}
