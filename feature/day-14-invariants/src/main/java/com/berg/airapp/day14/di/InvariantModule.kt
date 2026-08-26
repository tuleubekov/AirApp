package com.berg.airapp.day14.di

import androidx.room.Room
import com.berg.airapp.day14.api.InvariantApi
import com.berg.airapp.day14.db.InvariantDatabase
import com.berg.airapp.day14.memory.InvariantExtractor
import com.berg.airapp.day14.presentation.InvariantViewModel
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun invariantModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            InvariantDatabase::class.java,
            "day14_invariants.db"
        )
            .fallbackToDestructiveMigration(true)
            .build()
    }

    single { get<InvariantDatabase>().taskDao() }
    single { get<InvariantDatabase>().messageDao() }
    single { get<InvariantDatabase>().profileFactDao() }
    single { get<InvariantDatabase>().workingFactDao() }
    single { get<InvariantDatabase>().invariantDao() }

    single { InvariantApi(get<HttpClient>(), get<Json>(), apiKey) }
    single { InvariantExtractor(get()) }

    viewModel {
        InvariantViewModel(get(), get(), get(), get(), get(), get(), get())
    }
}
