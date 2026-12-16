package com.sayonara.app.di

import com.sayonara.app.data.network.createPublicHttpClient
import com.sayonara.app.data.network.createSayonaraHttpClient
import com.sayonara.app.data.server.BackgroundJobMonitor
import com.sayonara.app.data.server.JobSubmissionManager
import com.sayonara.app.data.server.JobsRepository
import com.sayonara.app.data.server.LibraryRepository
import com.sayonara.app.data.server.SayonaraApi
import com.sayonara.app.data.server.ServerRepository
import com.sayonara.app.data.server.SettingsRepository
import com.sayonara.app.data.settings.LocalPreferences
import com.sayonara.app.data.settings.ServerConfig
import com.sayonara.app.platform.BackgroundJobPlatform
import com.sayonara.app.platform.PlatformStorage
import com.sayonara.app.platform.SecureCredentialStore
import com.sayonara.app.platform.createBackgroundJobPlatform
import com.sayonara.app.updates.AppUpdateService
import com.sayonara.app.updates.GitHubReleaseUpdateRepository
import com.sayonara.app.updates.PlatformUpdateInstaller
import com.sayonara.app.updates.createPlatformUpdateInstaller
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraphFactory
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@ContributesTo(AppScope::class)
interface SayonaraAppProviders {
    @Provides
    @SingleIn(AppScope::class)
    fun provideAppScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @SingleIn(AppScope::class)
    fun provideServerConfig(storage: PlatformStorage, secure: SecureCredentialStore): ServerConfig =
        ServerConfig(storage, secure)

    @Provides
    @SingleIn(AppScope::class)
    fun providePreferences(storage: PlatformStorage): LocalPreferences = LocalPreferences(storage)

    @Provides
    @SingleIn(AppScope::class)
    fun provideHttpClient(config: ServerConfig, scope: CoroutineScope): HttpClient =
        createSayonaraHttpClient(
            tokenProvider = { config.token.value },
            onUnauthorized = { com.sayonara.app.data.network.SessionEvents.notifyUnauthorized() },
        )

    @Provides
    @SingleIn(AppScope::class)
    fun provideApi(client: HttpClient, config: ServerConfig): SayonaraApi = SayonaraApi(client, config)

    @Provides
    @SingleIn(AppScope::class)
    fun provideJobsRepository(
        api: SayonaraApi,
        config: ServerConfig,
        scope: CoroutineScope,
        client: HttpClient,
    ): JobsRepository = JobsRepository(api, config, scope, client)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBackgroundJobPlatform(): BackgroundJobPlatform = createBackgroundJobPlatform()

    @Provides
    @SingleIn(AppScope::class)
    fun provideJobSubmissionManager(
        jobs: JobsRepository,
        scope: CoroutineScope,
        platform: BackgroundJobPlatform,
    ): JobSubmissionManager = JobSubmissionManager(jobs, scope, platform)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBackgroundJobMonitor(
        jobs: JobsRepository,
        submissions: JobSubmissionManager,
        platform: BackgroundJobPlatform,
        scope: CoroutineScope,
    ): BackgroundJobMonitor = BackgroundJobMonitor(jobs, submissions, platform, scope)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSettingsRepository(api: SayonaraApi): SettingsRepository = SettingsRepository(api)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLibraryRepository(api: SayonaraApi): LibraryRepository = LibraryRepository(api)

    @Provides
    @SingleIn(AppScope::class)
    fun provideServerRepository(api: SayonaraApi, config: ServerConfig): ServerRepository =
        ServerRepository(api, config)

    @Provides
    @SingleIn(AppScope::class)
    fun provideUpdateInstaller(): PlatformUpdateInstaller = createPlatformUpdateInstaller()

    @Provides
    @SingleIn(AppScope::class)
    fun provideUpdateRepository(
        installer: PlatformUpdateInstaller,
    ): GitHubReleaseUpdateRepository =
        GitHubReleaseUpdateRepository(
            httpClient = createPublicHttpClient(),
            installer = installer,
        )
}

@DependencyGraph(AppScope::class)
interface AppGraph : SayonaraAppProviders {
    val serverConfig: ServerConfig
    val preferences: LocalPreferences
    val httpClient: HttpClient
    val api: SayonaraApi
    val jobsRepository: JobsRepository
    val jobSubmissionManager: JobSubmissionManager
    val backgroundJobMonitor: BackgroundJobMonitor
    val settingsRepository: SettingsRepository
    val libraryRepository: LibraryRepository
    val serverRepository: ServerRepository
    val appUpdateService: AppUpdateService

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(
            @Provides storage: PlatformStorage,
            @Provides secure: SecureCredentialStore,
        ): AppGraph
    }
}

fun createSayonaraAppGraph(
    storage: PlatformStorage,
    secure: SecureCredentialStore,
): AppGraph = createGraphFactory<AppGraph.Factory>().create(storage, secure)
