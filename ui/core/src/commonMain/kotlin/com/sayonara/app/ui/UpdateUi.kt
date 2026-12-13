package com.sayonara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val SayonaraUpdateBlue = Color(0xFF3B82F6)

data class ShellUpdateIndicator(
    val versionName: String,
    val installing: Boolean,
    val progress: Float? = null,
)

@Composable
fun UpdateProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    if (progress == null) {
        CircularProgressIndicator(
            modifier = modifier,
            color = SayonaraUpdateBlue,
            strokeWidth = 2.dp,
            trackColor = SayonaraUpdateBlue.copy(alpha = 0.16f),
        )
    } else {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier,
            color = SayonaraUpdateBlue,
            strokeWidth = 2.dp,
            trackColor = SayonaraUpdateBlue.copy(alpha = 0.16f),
        )
    }
}

@Composable
fun UpdateInstallConfirmationDialog(
    versionName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SayonaraAppIcon(size = 32.dp)
                Text("Install Sayonara $versionName?")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "The update is downloaded and verified.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Sayonara will close and open the installer. After it finishes, Sayonara will relaunch when the platform allows it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Install now")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Later")
            }
        },
    )
}
