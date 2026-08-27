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
import com.berg.airapp.day7.presentation.MemoryScreen as Day7MemoryScreen
import com.berg.airapp.day8.presentation.TokensComparisonScreen
import com.berg.airapp.day9.presentation.ContextScreen
import com.berg.airapp.day8.presentation.Day8MenuScreen
import com.berg.airapp.day10.presentation.menu.Day10MenuScreen
import com.berg.airapp.day10.presentation.sliding.SlidingScreen
import com.berg.airapp.day10.presentation.facts.FactsScreen
import com.berg.airapp.day10.presentation.branching.BranchingScreen
import com.berg.airapp.day11.presentation.MemoryScreen as Day11MemoryScreen
import com.berg.airapp.day12.presentation.PersonaScreen
import com.berg.airapp.day12.presentation.ProfileEditScreen
import com.berg.airapp.day13.presentation.StatefulScreen
import com.berg.airapp.day14.presentation.InvariantScreen
import com.berg.airapp.day15.presentation.TransitionScreen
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
                onOpenTokens = { navController.navigate("tokens") },
                onOpenContext = { navController.navigate("context") },
                onOpenStrategies = { navController.navigate("strategies") },
                onOpenMemory11 = { navController.navigate("memory11") },
                onOpenPersona = { navController.navigate("persona") },
                onOpenStateful = { navController.navigate("stateful") },
                onOpenInvariants = { navController.navigate("invariants") },
                onOpenTransitions = { navController.navigate("transitions") }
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
            Day7MemoryScreen(onBack = { navController.popBackStack() })
        }
        composable("tokens") {
            Day8MenuScreen(
                onBack = { navController.popBackStack() },
                onOpenChat = { navController.navigate("tokens_chat") },
                onOpenComparison = { navController.navigate("tokens_comparison") }
            )
        }
        composable("tokens_chat") {
            TokensScreen(onBack = { navController.popBackStack() })
        }
        composable("tokens_comparison") {
            TokensComparisonScreen(onBack = { navController.popBackStack() })
        }
        composable("context") {
            ContextScreen(onBack = { navController.popBackStack() })
        }
        composable("strategies") {
            Day10MenuScreen(
                onBack = { navController.popBackStack() },
                onSliding = { navController.navigate("strategies_sliding") },
                onFacts = { navController.navigate("strategies_facts") },
                onBranching = { navController.navigate("strategies_branching") }
            )
        }
        composable("strategies_sliding") {
            SlidingScreen(onBack = { navController.popBackStack() })
        }
        composable("strategies_facts") {
            FactsScreen(onBack = { navController.popBackStack() })
        }
        composable("strategies_branching") {
            BranchingScreen(onBack = { navController.popBackStack() })
        }
        composable("memory11") {
            Day11MemoryScreen(onBack = { navController.popBackStack() })
        }
        composable("persona") {
            PersonaScreen(
                onBack = { navController.popBackStack() },
                onEditProfile = { navController.navigate("persona_edit") }
            )
        }
        composable("persona_edit") {
            ProfileEditScreen(onBack = { navController.popBackStack() })
        }
        composable("stateful") {
            StatefulScreen(onBack = { navController.popBackStack() })
        }
        composable("invariants") {
            InvariantScreen(onBack = { navController.popBackStack() })
        }
        composable("transitions") {
            TransitionScreen(onBack = { navController.popBackStack() })
        }
    }
}
