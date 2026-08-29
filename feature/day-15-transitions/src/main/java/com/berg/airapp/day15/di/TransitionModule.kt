package com.berg.airapp.day15.di

import androidx.room.Room
import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.TransitionApi
import com.berg.airapp.day15.data.RoomTaskRepository
import com.berg.airapp.day15.data.TaskRepository
import com.berg.airapp.day15.db.MIGRATION_1_2
import com.berg.airapp.day15.db.MIGRATION_2_3
import com.berg.airapp.day15.db.TransitionDatabase
import com.berg.airapp.day15.domain.LogSharer
import com.berg.airapp.day15.memory.InvariantExtractor
import com.berg.airapp.day15.platform.AndroidLogSharer
import com.berg.airapp.day15.presentation.TransitionViewModel
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun transitionModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            TransitionDatabase::class.java,
            "day15_transitions.db"
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration(true)
            .build()
    }

    single { get<TransitionDatabase>().taskDao() }
    single { get<TransitionDatabase>().messageDao() }
    single { get<TransitionDatabase>().profileFactDao() }
    single { get<TransitionDatabase>().workingFactDao() }
    single { get<TransitionDatabase>().invariantDao() }

    single<TaskRepository> { RoomTaskRepository(get(), get(), get(), get(), get(), get()) }
    // Application context, not the Activity's: the sharer is used from a coroutine that
    // outlives a configuration change.
    single<LogSharer> { AndroidLogSharer(androidContext()) }

    single<LlmClient> { TransitionApi(get<HttpClient>(), get<Json>(), apiKey) }
    single { InvariantExtractor(get()) }

    viewModel {
        TransitionViewModel(get(), get(), get(), get())
    }
}
