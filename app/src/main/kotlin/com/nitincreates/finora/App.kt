package com.nitincreates.finora

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.hilt.work.HiltWorkerFactory
import androidx.room.Room
import androidx.work.Configuration
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.DailyWorker
import com.nitincreates.finora.services.KeystoreSealer
import com.nitincreates.finora.services.Sealer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class App : Application(), Configuration.Provider {
    @Inject lateinit var workers: HiltWorkerFactory
    override val workManagerConfiguration get() = Configuration.Builder().setWorkerFactory(workers).setMinimumLoggingLevel(android.util.Log.ERROR).build()
    override fun onCreate() { super.onCreate(); File(cacheDir, "shared").deleteRecursively(); DailyWorker.schedule(this) }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun db(@ApplicationContext c: Context): FinoraDb {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(c, FinoraDb::class.java, "finora.db").openHelperFactory(SupportOpenHelperFactory(Vault.databaseKey(c))).build()
    }
    @Provides @Singleton fun settings(@ApplicationContext c: Context) = SettingsStore(PreferenceDataStoreFactory.create { c.preferencesDataStoreFile("settings") })
    @Provides @Singleton fun sealer(): Sealer = KeystoreSealer
    @Provides @Singleton fun http() = OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).callTimeout(20, TimeUnit.SECONDS).build()
}
