package com.berg.airapp.day9.di

import androidx.room.Room
import com.berg.airapp.day9.agent.ContextAgent
import com.berg.airapp.day9.api.ContextApi
import com.berg.airapp.day9.db.AppDatabase
import com.berg.airapp.day9.db.ContextStorage
import com.berg.airapp.day9.db.ContextStorageImpl
import com.berg.airapp.day9.presentation.ContextViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun contextModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "day9_context.db"
        ).build()
    }

    single { get<AppDatabase>().messageDao() }
    single { get<AppDatabase>().summaryDao() }
    single<ContextStorage> { ContextStorageImpl(get(), get()) }
    single { ContextApi(get(), get(), apiKey) }
    single { ContextAgent(get(), get()) }
    viewModel { ContextViewModel(get(), get()) }
}
