package com.berg.airapp.day11.di

import androidx.room.Room
import com.berg.airapp.day11.api.MemoryApi
import com.berg.airapp.day11.db.MemoryDatabase
import com.berg.airapp.day11.memory.MemoryExtractor
import com.berg.airapp.day11.presentation.MemoryViewModel
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun memoryModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            MemoryDatabase::class.java,
            "day11_memory.db"
        ).build()
    }

    single { get<MemoryDatabase>().profileFactDao() }
    single { get<MemoryDatabase>().workingFactDao() }

    single { MemoryApi(get<HttpClient>(), get<Json>(), apiKey) }
    single { MemoryExtractor(get(), get(), get()) }

    viewModel { MemoryViewModel(get(), get(), get(), get()) }
}
