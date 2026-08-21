package com.berg.airapp.day8.di

import androidx.room.Room
import com.berg.airapp.day8.agent.TokenAgent
import com.berg.airapp.day8.api.TokensApi
import com.berg.airapp.day8.db.AppDatabase
import com.berg.airapp.day8.db.MessageStorage
import com.berg.airapp.day8.db.MessageStorageImpl
import com.berg.airapp.day8.presentation.ComparisonViewModel
import com.berg.airapp.day8.presentation.TokensViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun tokensModule(apiKey: String) = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "day8_tokens.db"
        ).build()
    }

    single { get<AppDatabase>().messageDao() }
    single<MessageStorage> { MessageStorageImpl(get()) }
    single { TokensApi(get(), get(), apiKey) }
    single { TokenAgent(get()) }
    viewModel { TokensViewModel(get(), get()) }
    viewModel { ComparisonViewModel(get()) }
}
