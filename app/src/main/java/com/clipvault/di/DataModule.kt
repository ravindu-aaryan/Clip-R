package com.clipvault.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.clipvault.data.db.ClipDao
import com.clipvault.data.db.ClipVaultDatabase
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.repo.ClipRepositoryImpl
import com.clipvault.data.security.DbKeyManager
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.data.settings.SettingsRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindClipRepository(impl: ClipRepositoryImpl): ClipRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    companion object {

        @Provides
        @Singleton
        fun provideDatabase(
            @ApplicationContext context: Context,
            keyManager: DbKeyManager,
        ): ClipVaultDatabase {
            val passphrase = keyManager.getOrCreatePassphrase()
            return Room.databaseBuilder(context, ClipVaultDatabase::class.java, ClipVaultDatabase.NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
        }

        @Provides
        @Singleton
        fun provideClipDao(db: ClipVaultDatabase): ClipDao = db.clipDao()

        @Provides
        @Singleton
        fun provideDataStore(
            @ApplicationContext context: Context,
            @ApplicationScope scope: CoroutineScope,
            @IoDispatcher io: CoroutineDispatcher,
        ): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(scope = CoroutineScope(scope.coroutineContext + io)) {
                context.preferencesDataStoreFile("settings")
            }
    }
}
