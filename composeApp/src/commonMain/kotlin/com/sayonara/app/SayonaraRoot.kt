package com.sayonara.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.sayonara.app.api.JobState
import com.sayonara.app.data.network.SessionEvents
import com.sayonara.app.data.settings.ServerConfig
import com.sayonara.app.di.AppGraph
import com.sayonara.app.domain.ConnectionState
import com.sayonara.app.feature.connect.ConnectRoute
import com.sayonara.app.feature.connect.ConnectViewModel
import com.sayonara.app.feature.jobs.JobDetailRoute
import com.sayonara.app.feature.jobs.JobDetailViewModel
import com.sayonara.app.feature.jobs.JobsListRoute
import com.sayonara.app.feature.jobs.JobsListViewModel
import com.sayonara.app.feature.library.DownloadedRoute
import com.sayonara.app.feature.library.LibraryViewModel
import com.sayonara.app.feature.newjob.NewJobRoute
import com.sayonara.app.feature.newjob.NewJobViewModel
import com.sayonara.app.feature.settings.SettingsRoute
import com.sayonara.app.feature.settings.SettingsViewModel
import com.sayonara.app.navigation.SayonaraNavigator
import com.sayonara.app.navigation.SayonaraRoute
import com.sayonara.app.navigation.SayonaraRoutes
import com.sayonara.app.platform.JobNavigationInbox
import com.sayonara.app.platform.JobNotificationTarget
import com.sayonara.app.platform.SharedLinkInbox
import com.sayonara.app.platform.initialRoutePath
import com.sayonara.app.platform.isDebugBuild
import com.sayonara.app.platform.updateRoutePath
import com.sayonara.app.ui.SayonaraShell
import com.sayonara.app.ui.SayonaraTheme
import com.sayonara.app.ui.ShellDestination
import com.sayonara.app.ui.ShellUpdateIndicator
import com.sayonara.app.ui.UpdateInstallConfirmationDialog
import com.sayonara.app.updates.AppUpdateState
import kotlinx.coroutines.launch

@Composable
fun SayonaraApp(graph: AppGraph? = null) {
    val actualGraph = graph ?: remember { SayonaraAppHost.getOrCreate() }
    var ready by remember { mutableStateOf(false) }
    val theme by actualGraph.preferences.theme.collectAsState()

    LaunchedEffect(actualGraph) {
        if (graph == null) {
            SayonaraAppHost.ensureLoaded()
        } else {
            actualGraph.serverConfig.load()
            actualGraph.preferences.load()
        }
        ready = true
    }
    LaunchedEffect(actualGraph) {
        if (!isDebugBuild()) {
            actualGraph.appUpdateService.checkForUpdates()
        }
    }

    SayonaraTheme(preference = theme) {
        if (!ready) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            AppContent(actualGraph)
        }
    }
}

@Composable
private fun AppContent(graph: AppGraph) {
    val config = graph.serverConfig
    val serverUrl by config.serverUrl.collectAsState()
    val token by config.token.collectAsState()
    val isConnected = !serverUrl.isNullOrBlank() && !token.isNullOrBlank()
    val initialRoute = remember(isConnected) {
        val deepLink = initialRoutePath()?.let(SayonaraRoutes::routeFor)
        when {
            !isConnected -> SayonaraRoute.Connect
            deepLink != null && deepLink != SayonaraRoute.Connect -> deepLink
            else -> SayonaraRoute.NewJob
        }
    }
    val navigator = remember { SayonaraNavigator(initialRoute) }
    val jobs by graph.jobsRepository.jobs.collectAsState()
    val connection by graph.jobsRepository.connection.collectAsState()
    val appUpdateState by graph.appUpdateService.state.collectAsState()
    val pendingInstallConfirmation by graph.appUpdateService.pendingInstallConfirmation.collectAsState()
    val appScope = rememberCoroutineScope()
    val current = navigator.current

    DisposableEffect(graph) {
        graph.backgroundJobMonitor.attachUi(config.isConnected)
        onDispose {
            graph.backgroundJobMonitor.detachUi()
        }
    }
    LaunchedEffect(Unit) {
        SharedLinkInbox.links.collect {
            navigator.replaceRoot(SayonaraRoute.NewJob)
        }
    }
    LaunchedEffect(isConnected) {
        if (!isConnected) return@LaunchedEffect
        JobNavigationInbox.targets.collect { target ->
            when (target) {
                JobNotificationTarget.JobsList -> navigator.replaceRoot(SayonaraRoute.Jobs)
                is JobNotificationTarget.JobDetail -> {
                    navigator.replaceRoot(SayonaraRoute.Jobs)
                    navigator.push(SayonaraRoute.JobDetail(target.jobId))
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        SessionEvents.unauthorized.collect {
            graph.backgroundJobMonitor.onDisconnected()
            navigator.replaceRoot(SayonaraRoute.Connect)
        }
    }
    LaunchedEffect(current) {
        updateRoutePath(SayonaraRoutes.pathFor(current))
    }

    val runningCount = jobs.count { it.state == JobState.Running || it.state == JobState.Queued }
    val reviewCount = jobs.sumOf { it.counts.needsReview }

    val navigate: (ShellDestination) -> Unit = { destination ->
        val route = when (destination) {
            ShellDestination.NewJob -> SayonaraRoute.NewJob
            ShellDestination.Jobs -> SayonaraRoute.Jobs
            ShellDestination.Downloaded -> SayonaraRoute.Downloaded
            ShellDestination.Settings -> SayonaraRoute.Settings()
        }
        navigator.replaceRoot(route)
    }

    @Composable
    fun NavHost() {
        NavDisplay(
            backStack = navigator.backStack,
            onBack = { navigator.pop() },
            entryProvider = entryProvider {
                entry<SayonaraRoute.Connect> {
                    ConnectRoute(
                        viewModel = viewModel(key = "connect") {
                            ConnectViewModel(graph.serverConfig, graph.serverRepository)
                        },
                        onConnected = {
                            graph.backgroundJobMonitor.onConnected()
                            navigator.replaceRoot(SayonaraRoute.NewJob)
                        },
                    )
                }
                entry<SayonaraRoute.NewJob> {
                    NewJobRoute(
                        viewModel = viewModel(key = "new-job") {
                            NewJobViewModel(
                                graph.jobsRepository,
                                graph.jobSubmissionManager,
                                graph.settingsRepository,
                                graph.preferences,
                            )
                        },
                        onJobStarted = { jobId -> navigator.push(SayonaraRoute.JobDetail(jobId)) },
                    )
                }
                entry<SayonaraRoute.Jobs> {
                    JobsListRoute(
                        viewModel = viewModel(key = "jobs") { JobsListViewModel(graph.jobsRepository) },
                        onOpenJob = { jobId -> navigator.push(SayonaraRoute.JobDetail(jobId)) },
                    )
                }
                entry<SayonaraRoute.JobDetail> { route ->
                    JobDetailRoute(
                        viewModel = viewModel(key = "job-${route.jobId}") {
                            JobDetailViewModel(route.jobId, graph.jobsRepository)
                        },
                        onBack = { navigator.pop() },
                    )
                }
                entry<SayonaraRoute.Downloaded> {
                    DownloadedRoute(
                        viewModel = viewModel(key = "library") {
                            LibraryViewModel(graph.libraryRepository, graph.jobsRepository)
                        },
                        onOpenJob = { jobId -> navigator.push(SayonaraRoute.JobDetail(jobId)) },
                    )
                }
                entry<SayonaraRoute.Settings> { route ->
                    SettingsRoute(
                        viewModel = viewModel(key = "settings") {
                            SettingsViewModel(
                                graph.settingsRepository,
                                graph.serverRepository,
                                graph.serverConfig,
                                graph.preferences,
                                graph.appUpdateService,
                                com.sayonara.app.domain.SettingsCategory.entries
                                    .firstOrNull { it.routeId == route.category }
                                    ?: com.sayonara.app.domain.SettingsCategory.Server,
                            )
                        },
                        onDisconnected = {
                            graph.backgroundJobMonitor.onDisconnected()
                            navigator.replaceRoot(SayonaraRoute.Connect)
                        },
                    )
                }
            },
        )
    }

    val updateIndicator = when (val updateState = appUpdateState) {
        is AppUpdateState.Available -> ShellUpdateIndicator(
            versionName = updateState.update.versionName,
            installing = false,
        )
        is AppUpdateState.Installing -> ShellUpdateIndicator(
            versionName = updateState.update.versionName,
            installing = true,
            progress = updateState.progress,
        )
        is AppUpdateState.Failed -> updateState.lastKnownUpdate?.let { update ->
            ShellUpdateIndicator(
                versionName = update.versionName,
                installing = false,
            )
        }
        AppUpdateState.Idle,
        AppUpdateState.Checking,
        AppUpdateState.Current,
        -> null
    }
    val onInstallUpdate: () -> Unit = {
        appScope.launch { graph.appUpdateService.installAvailableUpdate() }
    }

    if (current == SayonaraRoute.Connect) {
        NavHost()
    } else {
        SayonaraShell(
            current = when (current) {
                SayonaraRoute.NewJob -> ShellDestination.NewJob
                SayonaraRoute.Jobs, is SayonaraRoute.JobDetail -> ShellDestination.Jobs
                SayonaraRoute.Downloaded -> ShellDestination.Downloaded
                is SayonaraRoute.Settings -> ShellDestination.Settings
                SayonaraRoute.Connect -> null
            },
            runningCount = runningCount,
            reviewCount = reviewCount,
            connection = connection,
            onNavigate = navigate,
            updateIndicator = updateIndicator,
            onInstallUpdate = onInstallUpdate,
        ) {
            NavHost()
        }
    }

    pendingInstallConfirmation?.let { update ->
        UpdateInstallConfirmationDialog(
            versionName = update.versionName,
            onDismiss = { graph.appUpdateService.respondToInstallConfirmation(false) },
            onConfirm = { graph.appUpdateService.respondToInstallConfirmation(true) },
        )
    }
}
