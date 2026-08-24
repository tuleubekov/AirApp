package com.berg.airapp.day13.di

import androidx.room.Room
import com.berg.airapp.day13.api.StatefulApi
import com.berg.airapp.day13.db.StatefulDatabase
import com.berg.airapp.day13.memory.StatefulExtractor
import com.berg.airapp.day13.presentation.StatefulViewModel
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun statefulModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            StatefulDatabase::class.java,
            "day13_stateful.db"
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    single { get<StatefulDatabase>().taskDao() }
    single { get<StatefulDatabase>().messageDao() }
    single { get<StatefulDatabase>().profileFactDao() }
    single { get<StatefulDatabase>().workingFactDao() }

    single { StatefulApi(get<HttpClient>(), get<Json>(), apiKey) }
    single { StatefulExtractor(get()) }

    viewModel { StatefulViewModel(get(), get(), get(), get(), get(), get()) }
}
