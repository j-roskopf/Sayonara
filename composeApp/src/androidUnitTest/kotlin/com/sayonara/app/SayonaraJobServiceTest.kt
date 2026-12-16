package com.sayonara.app

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.sayonara.app.platform.BackgroundJobAlert
import com.sayonara.app.platform.BackgroundJobAlertKind
import com.sayonara.app.platform.BackgroundJobProgress
import com.sayonara.app.platform.JobNotificationTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SayonaraJobServiceTest {
    @After
    fun tearDown() {
        AndroidBackgroundJobController.resetForTesting()
        SayonaraJobService.isRunning = false
    }

    @Test
    fun `parses job detail and jobs list notification intents`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val detailIntent = SayonaraJobNotifications.openTargetIntent(context, "job-123")
        assertEquals(JobNotificationTarget.JobDetail("job-123"), NotificationIntentParser.targetFrom(detailIntent))

        val listIntent = SayonaraJobNotifications.openTargetIntent(context, null)
        assertEquals(JobNotificationTarget.JobsList, NotificationIntentParser.targetFrom(listIntent))

        assertNull(NotificationIntentParser.targetFrom(Intent(Intent.ACTION_MAIN)))
        assertNull(NotificationIntentParser.targetFrom(null))
    }

    @Test
    fun `progress notification includes cancel action only when cancellable`() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        val running = BackgroundJobProgress(
            title = "Road Trip",
            detail = "4/20 · Downloading Track 5",
            completed = 4,
            total = 20,
            indeterminate = false,
            activeJobCount = 1,
            primaryJobId = "job-42",
            canCancelPrimaryJob = true,
        )
        val runningNotification = SayonaraJobNotifications.buildProgressNotification(context, running)
        assertEquals("Road Trip", runningNotification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("4/20 · Downloading Track 5", runningNotification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(1, runningNotification.actions?.size ?: 0)
        assertEquals("Cancel", runningNotification.actions[0].title)

        val resolving = BackgroundJobProgress(
            title = "Resolving Spotify playlist…",
            detail = "Resolving tracks on server…",
            completed = 0,
            total = 0,
            indeterminate = true,
            activeJobCount = 1,
            primaryJobId = null,
            canCancelPrimaryJob = false,
        )
        val resolvingNotification = SayonaraJobNotifications.buildProgressNotification(context, resolving)
        assertEquals(0, resolvingNotification.actions?.size ?: 0)
    }

    @Test
    fun `controller starts foreground service for active work and stops it when idle`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AndroidBackgroundJobController.install(app)

        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(manager.getNotificationChannel(SayonaraJobNotifications.ChannelProgress))
        assertNotNull(manager.getNotificationChannel(SayonaraJobNotifications.ChannelAlerts))

        val progress = BackgroundJobProgress(
            title = "Large Playlist",
            detail = "1/100 · Downloading Intro",
            completed = 1,
            total = 100,
            indeterminate = false,
            activeJobCount = 1,
            primaryJobId = "job-100",
            canCancelPrimaryJob = true,
        )
        AndroidBackgroundJobController.updateProgress(progress)
        val startedIntent = shadowOf(app).nextStartedService
        assertNotNull(startedIntent)
        assertEquals(SayonaraJobService.ActionSync, startedIntent.action)

        // Start the service under Robolectric and verify it enters foreground mode and stops on idle.
        val controller = Robolectric.buildService(SayonaraJobService::class.java, startedIntent)
            .create()
            .startCommand(0, 1)
        val service = controller.get()
        assertTrue(SayonaraJobService.isRunning)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertEquals(
            SayonaraJobNotifications.ProgressNotificationId,
            shadowOf(service).lastForegroundNotificationId,
        )

        AndroidBackgroundJobController.updateProgress(null)
        val stoppedIntent = shadowOf(app).nextStoppedService
        assertNotNull(stoppedIntent)
        controller.destroy()
    }

    @Test
    fun `alert notification includes title, body, and auto cancel`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val alert = BackgroundJobAlert(
            jobId = "job-7",
            kind = BackgroundJobAlertKind.NeedsReview,
            title = "Needs review",
            body = "Road Trip — 2 tracks waiting for review",
        )
        val notification = SayonaraJobNotifications.buildAlertNotification(context, alert)
        assertEquals("Needs review", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Road Trip — 2 tracks waiting for review", notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue((notification.flags and Notification.FLAG_AUTO_CANCEL) != 0)
    }
}
