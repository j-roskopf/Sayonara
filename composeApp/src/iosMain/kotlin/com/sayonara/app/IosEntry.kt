package com.sayonara.app

import androidx.compose.ui.window.ComposeUIViewController
import com.sayonara.app.platform.JobNavigationInbox
import com.sayonara.app.platform.JobNotificationTarget
import com.sayonara.app.platform.SharedLinkInbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.UIKit.UIViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private val iosBridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

fun MainViewController(): UIViewController = ComposeUIViewController { SayonaraApp() }

/** Called by the iOS app when it consumes an App Group pending share. */
fun publishSharedLink(text: String) {
    SharedLinkInbox.publish(text)
}

/** Called by the iOS notification delegate when the user taps a job alert. */
fun openJobNotification(jobId: String) {
    val trimmed = jobId.trim()
    if (trimmed.isNotEmpty()) {
        JobNavigationInbox.open(JobNotificationTarget.JobDetail(trimmed))
    } else {
        JobNavigationInbox.open(JobNotificationTarget.JobsList)
    }
}

/** Returns true when there are active server jobs or in-flight submissions to monitor. */
fun hasActiveBackgroundJobs(): Boolean =
    SayonaraAppHost.getOrCreate().backgroundJobMonitor.hasActiveWork

/**
 * Triggered by iOS `BGAppRefreshTask` to check active server jobs, deliver any local
 * completion/review alerts, and report whether active jobs still remain.
 */
fun refreshActiveJobsForBackground(onComplete: (Boolean) -> Unit) {
    iosBridgeScope.launch {
        val stillActive = try {
            val graph = SayonaraAppHost.ensureLoaded()
            if (!graph.serverConfig.isConnected) {
                false
            } else {
                graph.backgroundJobMonitor.refreshOnce()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
        dispatch_async(dispatch_get_main_queue()) {
            onComplete(stillActive)
        }
    }
}
