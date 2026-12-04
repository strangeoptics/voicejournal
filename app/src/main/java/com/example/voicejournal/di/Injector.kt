package com.example.voicejournal.di

import android.content.Context
import com.example.voicejournal.data.AppDatabase
import com.example.voicejournal.data.FilePendingSpeechQueueStore
import com.example.voicejournal.data.JournalBackupManager
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.PendingSpeechQueue
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.util.GeminiDescriptionGenerator
import com.example.voicejournal.util.HttpGoogleCloudSpeechClient
import com.example.voicejournal.util.HybridGeminiDescriptionGenerator
import com.example.voicejournal.worker.PendingSpeechProcessor
import com.example.voicejournal.worker.RepositoryPendingSpeechEntrySink

object Injector {

    @Volatile
    private var journalRepositoryInstance: JournalRepository? = null

    @Volatile
    private var settingsRepositoryInstance: SettingsRepository? = null

    @Volatile
    private var pendingSpeechQueueInstance: PendingSpeechQueue? = null

    @Volatile
    private var pendingSpeechProcessorInstance: PendingSpeechProcessor? = null

    private fun getDatabase(context: Context): AppDatabase {
        return AppDatabase.getDatabase(context.applicationContext)
    }

    fun provideJournalRepository(context: Context): JournalRepository {
        return journalRepositoryInstance ?: synchronized(this) {
            journalRepositoryInstance ?: run {
                val appContext = context.applicationContext
                val database = getDatabase(appContext)
                val entryDao = database.journalEntryDao()
                val categoryDao = database.categoryDao()
                val glossaryDao = database.glossaryDao()
                val backupManager = JournalBackupManager(
                    database = database,
                    entryDao = entryDao,
                    categoryDao = categoryDao,
                    glossaryDao = glossaryDao,
                    context = appContext
                )
                JournalRepository(
                    database = database,
                    entryDao = entryDao,
                    categoryDao = categoryDao,
                    gpsTrackPointDao = database.gpsTrackPointDao(),
                    glossaryDao = glossaryDao,
                    backupManager = backupManager
                ).also { journalRepositoryInstance = it }
            }
        }
    }

    fun provideSettingsRepository(context: Context): SettingsRepository {
        return settingsRepositoryInstance ?: synchronized(this) {
            settingsRepositoryInstance ?: SettingsRepository(context.applicationContext).also {
                settingsRepositoryInstance = it
            }
        }
    }

    fun providePendingSpeechQueue(context: Context): PendingSpeechQueue {
        return pendingSpeechQueueInstance ?: synchronized(this) {
            pendingSpeechQueueInstance ?: FilePendingSpeechQueueStore(context.applicationContext).also {
                pendingSpeechQueueInstance = it
            }
        }
    }

    fun providePendingSpeechProcessor(context: Context): PendingSpeechProcessor {
        return pendingSpeechProcessorInstance ?: synchronized(this) {
            pendingSpeechProcessorInstance ?: run {
                val appContext = context.applicationContext
                val journalRepository = provideJournalRepository(appContext)
                val settingsRepository = provideSettingsRepository(appContext)
                PendingSpeechProcessor(
                    queue = providePendingSpeechQueue(appContext),
                    transcriber = HttpGoogleCloudSpeechClient(),
                    entrySink = RepositoryPendingSpeechEntrySink(journalRepository, settingsRepository),
                    apiKeyProvider = { settingsRepository.googleCloudApiKey.value }
                ).also { pendingSpeechProcessorInstance = it }
            }
        }
    }

    fun provideGeminiDescriptionGenerator(): GeminiDescriptionGenerator {
        return HybridGeminiDescriptionGenerator()
    }
}
