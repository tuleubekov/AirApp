package com.berg.airapp.day10.di

import androidx.room.Room
import com.berg.airapp.day10.api.StrategyApi
import com.berg.airapp.day10.db.AppDatabase
import com.berg.airapp.day10.presentation.branching.BranchingViewModel
import com.berg.airapp.day10.presentation.facts.FactsViewModel
import com.berg.airapp.day10.presentation.sliding.SlidingViewModel
import com.berg.airapp.day10.strategy.BranchingStrategy
import com.berg.airapp.day10.strategy.SlidingWindowStrategy
import com.berg.airapp.day10.strategy.StickyFactsStrategy
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun strategyModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "day10_strategies.db"
        ).build()
    }

    single { get<AppDatabase>().messageDao() }
    single { get<AppDatabase>().factsDao() }
    single { get<AppDatabase>().branchDao() }

    single { StrategyApi(get<HttpClient>(), get<Json>(), apiKey) }

    single { SlidingWindowStrategy(get(), get()) }
    single { StickyFactsStrategy(get(), get(), get()) }
    single { BranchingStrategy(get(), get()) }

    viewModel { SlidingViewModel(get()) }
    viewModel { FactsViewModel(get()) }
    viewModel { BranchingViewModel(get()) }
}
