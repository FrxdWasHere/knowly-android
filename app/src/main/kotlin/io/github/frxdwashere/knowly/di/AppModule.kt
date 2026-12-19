package io.github.frxdwashere.knowly.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.RoomKnowlyRepository
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.settings.DataStoreDeviceSettingsStore
import javax.inject.Singleton

/**
 * App wiring (Wave 3 slice A): the Room database, the repository the
 * shell consumes, and the device-local settings store. Everything is
 * local — constructing this graph builds no network client (there is
 * none in 0.1), which is what makes the demo profile's zero-network
 * boundary structural.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideKnowlyDatabase(
        @ApplicationContext context: Context,
    ): KnowlyDatabase = KnowlyDatabaseFactory.create(context)

    @Provides
    @Singleton
    fun provideKnowlyRepository(database: KnowlyDatabase): KnowlyRepository =
        RoomKnowlyRepository(database)

    @Provides
    @Singleton
    fun provideDeviceSettingsStore(
        @ApplicationContext context: Context,
    ): DeviceSettingsStore = DataStoreDeviceSettingsStore(context)
}
