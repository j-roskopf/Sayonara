package com.sayonara.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import com.sayonara.app.platform.AndroidBackgroundJobHost
import com.sayonara.app.platform.AndroidContextHolder
import com.sayonara.app.platform.AndroidFilePickerHolder
import com.sayonara.app.platform.JobNavigationInbox
import com.sayonara.app.platform.PickedFile
import com.sayonara.app.platform.SharedLinkInbox
import kotlinx.coroutines.CompletableDeferred

private class PendingPick {
    var value: CompletableDeferred<PickedFile?>? = null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidContextHolder.install(application)
        AndroidBackgroundJobController.install(application)
        consumeIntent(intent)
        setContent {
            SayonaraApp()
            AndroidFilePickerHost(this)
            AndroidNotificationPermissionHost(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        ShareIntentParser.sourceFrom(intent)?.let(SharedLinkInbox::publish)
        NotificationIntentParser.targetFrom(intent)?.let(JobNavigationInbox::open)
    }
}

internal object ShareIntentParser {
    fun sourceFrom(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return null
        if (text.isEmpty()) return null
        return Regex("https?://\\S+").find(text)?.value ?: text
    }
}

@Composable
private fun AndroidFilePickerHost(activity: ComponentActivity) {
    val holder = remember { PendingPick() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val deferred = holder.value
        holder.value = null
        if (uri == null) {
            deferred?.complete(null)
        } else {
            val name = activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: "upload.csv"
            val bytes = runCatching {
                activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            deferred?.complete(bytes?.let { PickedFile(name, it) })
        }
    }
    DisposableEffect(Unit) {
        AndroidFilePickerHolder.pick = {
            val deferred = CompletableDeferred<PickedFile?>()
            holder.value = deferred
            launcher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain"))
            deferred.await()
        }
        onDispose { AndroidFilePickerHolder.pick = null }
    }
}

@Composable
private fun AndroidNotificationPermissionHost(activity: ComponentActivity) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val requested = remember { booleanArrayOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }
    DisposableEffect(activity) {
        AndroidBackgroundJobHost.requestNotificationPermission = {
            val alreadyGranted = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!alreadyGranted && !requested[0]) {
                requested[0] = true
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        onDispose {
            AndroidBackgroundJobHost.requestNotificationPermission = null
        }
    }
}
