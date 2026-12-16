package com.sayonara.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sayonara.app.platform.AndroidBackgroundJobHost
import com.sayonara.app.platform.AndroidContextHolder
import com.sayonara.app.platform.BackgroundJobAlert
import com.sayonara.app.platform.BackgroundJobPlatform
import com.sayonara.app.platform.BackgroundJobProgress
import com.sayonara.app.platform.JobNotificationTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android implementation of [BackgroundJobPlatform] backed by [SayonaraJobService]
 * (a `dataSync` foreground service) and silent/alert notification channels.
 */
object AndroidBackgroundJobController : BackgroundJobPlatform {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    internal var latestProgress: BackgroundJobProgress? = null

    fun install(application: Application) {
        appContext = application.applicationContext
        AndroidBackgroundJobHost.delegate = this
        ensureNotificationChannels(application.applicationContext)
    }

    internal fun resetForTesting() {
        latestProgress = null
        appContext = null
    }

    override fun updateProgress(progress: BackgroundJobProgress?) {
        val context = appContext ?: AndroidContextHolder.applicationOrNull ?: return
        latestProgress = progress
        ensureNotificationChannels(context)
        if (progress != null) {
            if (SayonaraJobService.isRunning) {
                postProgressNotification(context, progress)
            } else {
                try {
                    ContextCompat.startForegroundService(context, SayonaraJobService.syncIntent(context))
                } catch (_: IllegalStateException) {
                    // Android 12+ may restrict starting a foreground service if the app is
                    // already backgrounded; fall back to a standard progress notification.
                    postProgressNotification(context, progress)
                }
            }
        } else {
            if (SayonaraJobService.isRunning) {
                context.stopService(Intent(context, SayonaraJobService::class.java))
            }
            NotificationManagerCompat.from(context).cancel(SayonaraJobNotifications.ProgressNotificationId)
        }
    }

    override fun postAlert(alert: BackgroundJobAlert) {
        val context = appContext ?: AndroidContextHolder.applicationOrNull ?: return
        ensureNotificationChannels(context)
        if (!canPostNotifications(context)) return
        val notification = SayonaraJobNotifications.buildAlertNotification(context, alert)
        @SuppressLint("MissingPermission")
        NotificationManagerCompat.from(context).notify(
            SayonaraJobNotifications.alertNotificationId(alert.jobId),
            notification,
        )
    }

    @SuppressLint("MissingPermission")
    private fun postProgressNotification(context: Context, progress: BackgroundJobProgress) {
        if (!canPostNotifications(context)) return
        NotificationManagerCompat.from(context).notify(
            SayonaraJobNotifications.ProgressNotificationId,
            SayonaraJobNotifications.buildProgressNotification(context, progress),
        )
    }

    internal fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    internal fun ensureNotificationChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(SayonaraJobNotifications.ChannelProgress) == null) {
            val progressChannel = NotificationChannel(
                SayonaraJobNotifications.ChannelProgress,
                "Active downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Live progress while Sayonara resolves or downloads jobs on your server."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(progressChannel)
        }
        if (manager.getNotificationChannel(SayonaraJobNotifications.ChannelAlerts) == null) {
            val alertChannel = NotificationChannel(
                SayonaraJobNotifications.ChannelAlerts,
                "Download alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts when a job finishes, fails, or needs manual review."
            }
            manager.createNotificationChannel(alertChannel)
        }
    }
}

class SayonaraJobService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        AndroidContextHolder.install(application)
        AndroidBackgroundJobController.install(application)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val progress = AndroidBackgroundJobController.latestProgress
        val notification = if (progress != null) {
            SayonaraJobNotifications.buildProgressNotification(this, progress)
        } else {
            SayonaraJobNotifications.buildPlaceholderNotification(this)
        }
        ServiceCompat.startForeground(
            this,
            SayonaraJobNotifications.ProgressNotificationId,
            notification,
            foregroundServiceType(),
        )

        when (intent?.action) {
            ActionCancelJob -> {
                val jobId = intent.getStringExtra(ExtraJobId)
                if (!jobId.isNullOrBlank()) {
                    serviceScope.launch {
                        try {
                            val graph = SayonaraAppHost.ensureLoaded()
                            graph.backgroundJobMonitor.cancelJob(jobId)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            // Server or network failure; the user can retry from the app.
                        }
                    }
                }
            }
            else -> {
                if (progress == null) {
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf(startId)
    }

    override fun onDestroy() {
        isRunning = false
        serviceScope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun foregroundServiceType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }

    companion object {
        @Volatile
        internal var isRunning: Boolean = false

        const val ActionSync = "com.sayonara.app.action.SYNC_JOB_SERVICE"
        const val ActionCancelJob = "com.sayonara.app.action.CANCEL_JOB"
        const val ExtraJobId = "com.sayonara.app.extra.JOB_ID"

        fun syncIntent(context: Context): Intent =
            Intent(context, SayonaraJobService::class.java).setAction(ActionSync)

        fun cancelJobIntent(context: Context, jobId: String): Intent =
            Intent(context, SayonaraJobService::class.java)
                .setAction(ActionCancelJob)
                .putExtra(ExtraJobId, jobId)
    }
}

internal object SayonaraJobNotifications {
    const val ChannelProgress = "sayonara_job_progress"
    const val ChannelAlerts = "sayonara_job_alerts"
    const val ProgressNotificationId = 4101
    private const val AlertNotificationIdBase = 4200

    const val ExtraOpenJobId = "com.sayonara.app.extra.OPEN_JOB_ID"
    const val ExtraOpenJobs = "com.sayonara.app.extra.OPEN_JOBS"

    fun alertNotificationId(jobId: String): Int =
        AlertNotificationIdBase + (jobId.hashCode() and 0x7FFF)

    fun buildProgressNotification(context: Context, progress: BackgroundJobProgress): Notification {
        val builder = NotificationCompat.Builder(context, ChannelProgress)
            .setSmallIcon(R.drawable.ic_sayonara_notification)
            .setContentTitle(progress.title)
            .setContentText(progress.detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openTargetPendingIntent(context, progress.primaryJobId))
            .setProgress(
                progress.total.coerceAtLeast(0),
                progress.completed.coerceAtLeast(0),
                progress.indeterminate,
            )

        val primaryJobId = progress.primaryJobId
        if (progress.canCancelPrimaryJob && !primaryJobId.isNullOrBlank()) {
            val cancelIntent = SayonaraJobService.cancelJobIntent(context, primaryJobId)
            val cancelPendingIntent = PendingIntent.getService(
                context,
                alertNotificationId(primaryJobId),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Cancel", cancelPendingIntent)
        }
        return builder.build()
    }

    fun buildPlaceholderNotification(context: Context): Notification =
        NotificationCompat.Builder(context, ChannelProgress)
            .setSmallIcon(R.drawable.ic_sayonara_notification)
            .setContentTitle("Sayonara")
            .setContentText("Syncing active downloads…")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openTargetPendingIntent(context, jobId = null))
            .setProgress(0, 0, true)
            .build()

    fun buildAlertNotification(context: Context, alert: BackgroundJobAlert): Notification =
        NotificationCompat.Builder(context, ChannelAlerts)
            .setSmallIcon(R.drawable.ic_sayonara_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openTargetPendingIntent(context, alert.jobId))
            .build()

    fun openTargetIntent(context: Context, jobId: String?): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!jobId.isNullOrBlank()) {
                putExtra(ExtraOpenJobId, jobId)
            } else {
                putExtra(ExtraOpenJobs, true)
            }
        }

    private fun openTargetPendingIntent(context: Context, jobId: String?): PendingIntent {
        val requestCode = if (jobId.isNullOrBlank()) ProgressNotificationId else alertNotificationId(jobId)
        return PendingIntent.getActivity(
            context,
            requestCode,
            openTargetIntent(context, jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

internal object NotificationIntentParser {
    fun targetFrom(intent: Intent?): JobNotificationTarget? {
        if (intent == null) return null
        val jobId = intent.getStringExtra(SayonaraJobNotifications.ExtraOpenJobId)?.trim()
        if (!jobId.isNullOrEmpty()) return JobNotificationTarget.JobDetail(jobId)
        if (intent.getBooleanExtra(SayonaraJobNotifications.ExtraOpenJobs, false)) {
            return JobNotificationTarget.JobsList
        }
        return null
    }
}
