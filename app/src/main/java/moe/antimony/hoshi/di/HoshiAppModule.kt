package moe.antimony.hoshi.di

import android.content.ContentResolver
import android.content.Context
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import moe.antimony.hoshi.BuildConfig
import moe.antimony.hoshi.features.ai.AiSettingsRepository
import moe.antimony.hoshi.features.ai.AiTransport
import moe.antimony.hoshi.features.ai.HttpAiTransport
import moe.antimony.hoshi.features.ai.aiSettingsRepository
import moe.antimony.hoshi.features.anki.AnkiSettingsRepository
import moe.antimony.hoshi.features.anki.ankiSettingsRepository
import moe.antimony.hoshi.features.audio.AudioSettingsRepository
import moe.antimony.hoshi.features.audio.audioSettingsRepository
import moe.antimony.hoshi.features.bookshelf.BookshelfSettingsRepository
import moe.antimony.hoshi.features.bookshelf.bookshelfSettingsRepository
import moe.antimony.hoshi.features.dictionary.DictionarySettingsRepository
import moe.antimony.hoshi.features.dictionary.dictionarySettingsRepository
import moe.antimony.hoshi.features.manga.MangaCropSettingsRepository
import moe.antimony.hoshi.features.manga.mangaCropSettingsRepository
import moe.antimony.hoshi.features.reader.ReaderSettingsRepository
import moe.antimony.hoshi.features.reader.readerSettingsRepository
import moe.antimony.hoshi.features.sasayaki.SasayakiSettingsRepository
import moe.antimony.hoshi.features.sasayaki.sasayakiSettingsRepository
import moe.antimony.hoshi.features.statistics.StatisticsSettingsRepository
import moe.antimony.hoshi.features.statistics.statisticsSettingsRepository
import moe.antimony.hoshi.features.sync.DriveSyncDataSource
import moe.antimony.hoshi.features.sync.SyncSettingsRepository
import moe.antimony.hoshi.features.sync.syncSettingsRepository
import moe.antimony.hoshi.features.update.UpdateDownloadStore
import moe.antimony.hoshi.features.update.UpdateSettingsRepository
import moe.antimony.hoshi.features.update.updateDownloadStore
import moe.antimony.hoshi.features.update.updateSettingsRepository
import moe.antimony.hoshi.features.wallpaper.AndroidBookCoverExportTarget
import moe.antimony.hoshi.features.wallpaper.AndroidBookCoverImageRenderer
import moe.antimony.hoshi.features.wallpaper.AndroidBookCoverLockScreenTarget
import moe.antimony.hoshi.features.wallpaper.AndroidBookCoverScreenSizeProvider
import moe.antimony.hoshi.features.wallpaper.AndroidIReaderBookCoverTarget
import moe.antimony.hoshi.features.wallpaper.BookCoverPublisher
import moe.antimony.hoshi.features.wallpaper.BookCoverScreenSizeProvider
import moe.antimony.hoshi.features.wallpaper.BookCoverWallpaperCapabilityProvider
import moe.antimony.hoshi.features.wallpaper.BookCoverWallpaperSettingsRepository
import moe.antimony.hoshi.features.wallpaper.DefaultBookCoverPublisher
import moe.antimony.hoshi.features.wallpaper.IReaderBookCoverCapabilityProvider
import moe.antimony.hoshi.features.wallpaper.bookCoverWallpaperSettingsRepository
import moe.antimony.hoshi.features.watch.JellyfinSettingsRepository
import moe.antimony.hoshi.features.watch.jellyfinSettingsRepository
import moe.antimony.hoshi.features.watch.WatchDownloadStore
import moe.antimony.hoshi.features.watch.WatchFileDownloader
import moe.antimony.hoshi.features.watch.WatchPreferencesRepository
import moe.antimony.hoshi.features.furigana.KnownWordsSettingsRepository
import moe.antimony.hoshi.features.furigana.knownWordsSettingsRepository
import moe.antimony.hoshi.features.watch.watchPreferencesRepository
import moe.antimony.hoshi.profiles.ProfileRepository

@Module
@InstallIn(SingletonComponent::class)
internal object HoshiAppModule {
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(
        @MainDispatcher mainDispatcher: CoroutineDispatcher,
    ): CoroutineScope = CoroutineScope(SupervisorJob() + mainDispatcher)

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @MainDispatcher
    fun provideMainDispatcher(): CoroutineDispatcher = Dispatchers.Main.immediate

    @Provides
    @Singleton
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver =
        context.contentResolver

    @Provides
    @Singleton
    @FilesDir
    fun provideFilesDir(@ApplicationContext context: Context): File = context.filesDir

    @Provides
    @Singleton
    @CacheDir
    fun provideCacheDir(@ApplicationContext context: Context): File = context.cacheDir

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideReaderSettingsRepository(
        @ApplicationContext context: Context,
        profileRepository: ProfileRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): ReaderSettingsRepository =
        context.readerSettingsRepository(profileRepository, ioDispatcher)

    @Provides
    @Singleton
    fun provideDictionarySettingsRepository(
        @ApplicationContext context: Context,
        profileRepository: ProfileRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): DictionarySettingsRepository =
        context.dictionarySettingsRepository(profileRepository, ioDispatcher)

    @Provides
    @Singleton
    fun provideAudioSettingsRepository(@ApplicationContext context: Context): AudioSettingsRepository =
        context.audioSettingsRepository()

    @Provides
    @Singleton
    fun provideAnkiSettingsRepository(
        @ApplicationContext context: Context,
        profileRepository: ProfileRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): AnkiSettingsRepository =
        context.ankiSettingsRepository(profileRepository, ioDispatcher)

    @Provides
    @Singleton
    fun provideSasayakiSettingsRepository(@ApplicationContext context: Context): SasayakiSettingsRepository =
        context.sasayakiSettingsRepository()

    @Provides
    @Singleton
    fun provideAiSettingsRepository(@ApplicationContext context: Context): AiSettingsRepository =
        context.aiSettingsRepository()

    @Provides
    @Singleton
    fun provideJellyfinSettingsRepository(@ApplicationContext context: Context): JellyfinSettingsRepository =
        context.jellyfinSettingsRepository()

    @Provides
    @Singleton
    fun provideKnownWordsSettingsRepository(@ApplicationContext context: Context): KnownWordsSettingsRepository =
        context.knownWordsSettingsRepository()

    @Provides
    @Singleton
    fun provideWatchPreferencesRepository(@ApplicationContext context: Context): WatchPreferencesRepository =
        context.watchPreferencesRepository()

    /** Downloaded videos live in no-backup storage: they are large and can be downloaded again. */
    @Provides
    @Singleton
    fun provideWatchDownloadStore(@ApplicationContext context: Context): WatchDownloadStore =
        WatchDownloadStore(File(context.noBackupFilesDir, "watch-downloads"))

    @Provides
    @Singleton
    fun provideWatchFileDownloader(): WatchFileDownloader = WatchFileDownloader()

    @Provides
    @Singleton
    fun provideMangaCropSettingsRepository(@ApplicationContext context: Context): MangaCropSettingsRepository =
        context.mangaCropSettingsRepository()

    @Provides
    fun provideAiTransport(): AiTransport = HttpAiTransport()

    @Provides
    @Singleton
    fun provideSyncSettingsRepository(
        @ApplicationContext context: Context,
        drive: DriveSyncDataSource,
    ): SyncSettingsRepository =
        context.syncSettingsRepository(drive)

    @Provides
    @Singleton
    fun provideBookshelfSettingsRepository(@ApplicationContext context: Context): BookshelfSettingsRepository =
        context.bookshelfSettingsRepository()

    @Provides
    @Singleton
    fun provideStatisticsSettingsRepository(@ApplicationContext context: Context): StatisticsSettingsRepository =
        context.statisticsSettingsRepository()

    @Provides
    @Singleton
    fun provideUpdateSettingsRepository(@ApplicationContext context: Context): UpdateSettingsRepository =
        context.updateSettingsRepository()

    @Provides
    @Singleton
    fun provideBookCoverWallpaperSettingsRepository(
        @ApplicationContext context: Context,
    ): BookCoverWallpaperSettingsRepository = context.bookCoverWallpaperSettingsRepository()

    @Provides
    @Singleton
    fun provideBookCoverPublisher(
        settingsRepository: BookCoverWallpaperSettingsRepository,
        renderer: AndroidBookCoverImageRenderer,
        lockScreenTarget: AndroidBookCoverLockScreenTarget,
        exportTarget: AndroidBookCoverExportTarget,
        iReaderTarget: AndroidIReaderBookCoverTarget,
    ): BookCoverPublisher = DefaultBookCoverPublisher(
        settings = settingsRepository.settings,
        renderer = renderer,
        lockScreenTarget = lockScreenTarget,
        exportTarget = exportTarget,
        iReaderTarget = iReaderTarget,
    )

    @Provides
    fun provideBookCoverWallpaperCapabilityProvider(
        target: AndroidBookCoverLockScreenTarget,
    ): BookCoverWallpaperCapabilityProvider = target

    @Provides
    fun provideIReaderBookCoverCapabilityProvider(
        target: AndroidIReaderBookCoverTarget,
    ): IReaderBookCoverCapabilityProvider = target

    @Provides
    fun provideBookCoverScreenSizeProvider(
        provider: AndroidBookCoverScreenSizeProvider,
    ): BookCoverScreenSizeProvider = provider

    @Provides
    @Singleton
    fun provideUpdateDownloadStore(@ApplicationContext context: Context): UpdateDownloadStore =
        context.updateDownloadStore()

    @Provides
    @CurrentVersionName
    fun provideCurrentVersionName(): String = BuildConfig.VERSION_NAME
}
