package com.berg.airapp.day12.di

import androidx.room.Room
import com.berg.airapp.day12.api.PersonaApi
import com.berg.airapp.day12.db.PersonaDatabase
import com.berg.airapp.day12.memory.PersonaExtractor
import com.berg.airapp.day12.presentation.PersonaViewModel
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun personaModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            PersonaDatabase::class.java,
            "day12_persona.db"
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    single { get<PersonaDatabase>().sessionDao() }
    single { get<PersonaDatabase>().messageDao() }
    single { get<PersonaDatabase>().profileFactDao() }
    single { get<PersonaDatabase>().workingFactDao() }

    single { PersonaApi(get<HttpClient>(), get<Json>(), apiKey) }
    single { PersonaExtractor(get()) }

    viewModel { PersonaViewModel(get(), get(), get(), get(), get(), get()) }
}
