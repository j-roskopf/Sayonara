@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.sayonara.app.platform

import kotlin.concurrent.AtomicInt
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual fun createBackgroundJobPlatform(): BackgroundJobPlatform = IosBackgroundJobPlatform()

private class IosBackgroundJobPlatform : BackgroundJobPlatform {
    private val permissionRequested = AtomicInt(0)

    override fun prepareForBackgroundWork() {
        if (!permissionRequested.compareAndSet(0, 1)) return
        val center = UNUserNotificationCenter.currentNotificationCenter()
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge
        center.requestAuthorizationWithOptions(options) { _, _ -> }
    }

    override fun updateProgress(progress: BackgroundJobProgress?) {
        // iOS does not support indefinite background foreground-service notifications for remote
        // NAS jobs; progress is reflected in-app and via local alerts on completion/review.
    }

    override fun postAlert(alert: BackgroundJobAlert) {
        val content = UNMutableNotificationContent().apply {
            setTitle(alert.title)
            setBody(alert.body)
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(mapOf("jobId" to alert.jobId))
        }
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier = "sayonara-job-${alert.jobId}-${alert.kind.name}",
            content = content,
            trigger = null,
        )
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request) { _ -> }
    }

    override fun beginShortBackgroundWork(name: String): () -> Unit {
        val ended = AtomicInt(0)
        var taskId = UIBackgroundTaskInvalid
        val finish: () -> Unit = {
            if (ended.compareAndSet(0, 1)) {
                dispatch_async(dispatch_get_main_queue()) {
                    val id = taskId
                    if (id != UIBackgroundTaskInvalid) {
                        taskId = UIBackgroundTaskInvalid
                        UIApplication.sharedApplication.endBackgroundTask(id)
                    }
                }
            }
        }
        dispatch_async(dispatch_get_main_queue()) {
            if (ended.value != 0) return@dispatch_async
            taskId = UIApplication.sharedApplication.beginBackgroundTaskWithName(name) {
                finish()
            }
            if (ended.value != 0 && taskId != UIBackgroundTaskInvalid) {
                val id = taskId
                taskId = UIBackgroundTaskInvalid
                UIApplication.sharedApplication.endBackgroundTask(id)
            }
        }
        return finish
    }
}
