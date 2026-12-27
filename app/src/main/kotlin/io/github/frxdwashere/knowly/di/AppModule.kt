package io.github.frxdwashere.knowly.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.frxdwashere.knowly.auth.AccountAuthGateway
import io.github.frxdwashere.knowly.backup.NotebooksBackupParticipant
import io.github.frxdwashere.knowly.backup.ProductivityBackupParticipant
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.RoomKnowlyRepository
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.settings.DataStoreDeviceSettingsStore
import javax.inject.Singleton

/**
 * App wiring: the Room database, the repository the shell consumes,
 * the device-local settings store, and the optional account-login
 * gateway. Constructing this graph makes no network request: with a
 * valid Supabase public client config compiled in, account/sync/
 * social are live for signed-in users (gates removed 2026-12-27;
 * docs/SUPABASE-AUTH.md), and demo/local study never
 * touches it, which keeps the demo profile's zero-network boundary
 * structural.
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
    fun provideKnowlyRepository(
        @ApplicationContext context: Context,
        database: KnowlyDatabase,
    ): KnowlyRepository = RoomKnowlyRepository(
        database,
        // Wave 3: productivity + notebooks live in per-profile file
        // trees; registering both participants is what makes backup
        // export/restore carry journal, daily goal, notebooks and
        // media instead of silently dropping them.
        backupParticipants = listOf(
            ProductivityBackupParticipant(context.filesDir),
            NotebooksBackupParticipant(context.filesDir),
        ),
    )

    @Provides
    @Singleton
    fun provideAccountAuthGateway(
        @ApplicationContext context: Context,
    ): AccountAuthGateway = AccountAuthGateway.create(context)

    @Provides
    @Singleton
    fun provideDeviceSettingsStore(
        @ApplicationContext context: Context,
    ): DeviceSettingsStore = DataStoreDeviceSettingsStore(context)
}
