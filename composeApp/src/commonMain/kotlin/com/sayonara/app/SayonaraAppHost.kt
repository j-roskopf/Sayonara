package com.sayonara.app

import com.sayonara.app.di.AppGraph
import com.sayonara.app.di.createSayonaraAppGraph
import com.sayonara.app.platform.PlatformStorage
import com.sayonara.app.platform.createSecureCredentialStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-scoped holder for the production [AppGraph] so platform background services
 * (Android foreground service, iOS background refresh, Desktop tray) share the exact
 * same repositories, SSE stream, and in-flight submissions as the Compose UI.
 */
object SayonaraAppHost {
    private val graph: AppGraph by lazy {
        createSayonaraAppGraph(PlatformStorage(), createSecureCredentialStore())
    }
    private val loadMutex = Mutex()
    private var loaded = false

    fun getOrCreate(): AppGraph = graph

    suspend fun ensureLoaded(): AppGraph {
        val current = getOrCreate()
        if (loaded) return current
        loadMutex.withLock {
            if (!loaded) {
                current.serverConfig.load()
                current.preferences.load()
                loaded = true
            }
        }
        return current
    }
}
