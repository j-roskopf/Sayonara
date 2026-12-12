package com.sayonara.app.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface SayonaraRoute : NavKey {
    @Serializable
    data object Connect : SayonaraRoute

    @Serializable
    data object NewJob : SayonaraRoute

    @Serializable
    data object Jobs : SayonaraRoute

    @Serializable
    data class JobDetail(val jobId: String) : SayonaraRoute

    @Serializable
    data object Downloaded : SayonaraRoute

    @Serializable
    data class Settings(val category: String = "server") : SayonaraRoute
}

object SayonaraRoutes {
    const val NewJobPath = "/new"
    const val JobsPath = "/jobs"
    const val DownloadedPath = "/downloaded"
    const val SettingsPath = "/settings"

    fun pathFor(route: SayonaraRoute): String = when (route) {
        SayonaraRoute.Connect -> "/"
        SayonaraRoute.NewJob -> NewJobPath
        SayonaraRoute.Jobs -> JobsPath
        is SayonaraRoute.JobDetail -> "/jobs/${route.jobId}"
        SayonaraRoute.Downloaded -> DownloadedPath
        is SayonaraRoute.Settings -> "$SettingsPath/${route.category}"
    }

    fun routeFor(path: String): SayonaraRoute? {
        val clean = path.substringBefore('?').trimEnd('/').ifEmpty { "/" }
        return when {
            clean == "/" -> SayonaraRoute.Connect
            clean == NewJobPath -> SayonaraRoute.NewJob
            clean == JobsPath -> SayonaraRoute.Jobs
            clean.startsWith("$JobsPath/") -> SayonaraRoute.JobDetail(clean.removePrefix("$JobsPath/"))
            clean == DownloadedPath -> SayonaraRoute.Downloaded
            clean == SettingsPath -> SayonaraRoute.Settings()
            clean.startsWith("$SettingsPath/") -> SayonaraRoute.Settings(clean.removePrefix("$SettingsPath/"))
            else -> null
        }
    }
}
