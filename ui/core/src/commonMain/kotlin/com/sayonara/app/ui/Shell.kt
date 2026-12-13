package com.sayonara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Settings
import com.sayonara.app.domain.ConnectionState

enum class ShellDestination(val label: String, val icon: ImageVector) {
    NewJob("New Job", Lucide.Plus),
    Jobs("Jobs", Lucide.ListChecks),
    Downloaded("Downloaded", Lucide.Download),
    Settings("Settings", Lucide.Settings),
}

@Composable
fun SayonaraShell(
    current: ShellDestination?,
    runningCount: Int,
    reviewCount: Int,
    connection: ConnectionState,
    onNavigate: (ShellDestination) -> Unit,
    updateIndicator: ShellUpdateIndicator? = null,
    onInstallUpdate: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints {
        val wide = maxWidth >= 840.dp
        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                Sidebar(current, runningCount, reviewCount, connection, onNavigate, updateIndicator, onInstallUpdate)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (connection != ConnectionState.Connected) {
                        ConnectionBanner(connection)
                    }
                    content()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                if (connection != ConnectionState.Connected) {
                    ConnectionBanner(connection)
                }
                Box(Modifier.weight(1f)) { content() }
                BottomBar(current, runningCount, reviewCount, updateIndicator != null, onNavigate)
            }
        }
    }
}

@Composable
private fun Sidebar(
    current: ShellDestination?,
    runningCount: Int,
    reviewCount: Int,
    connection: ConnectionState,
    onNavigate: (ShellDestination) -> Unit,
    updateIndicator: ShellUpdateIndicator? = null,
    onInstallUpdate: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .width(232.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SayonaraAppIcon(size = 32.dp)
            Text(
                text = "Sayonara",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f),
            )
            if (updateIndicator != null) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            SayonaraUpdateBlue.copy(alpha = if (updateIndicator.installing) 0.10f else 0.16f),
                        )
                        .clickable(
                            enabled = !updateIndicator.installing,
                            onClickLabel = "Update to ${updateIndicator.versionName}",
                            onClick = onInstallUpdate,
                        )
                        .semantics {
                            contentDescription = if (updateIndicator.installing) {
                                "Updating to ${updateIndicator.versionName}"
                            } else {
                                "Update available: ${updateIndicator.versionName}"
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (updateIndicator.installing) {
                        UpdateProgressRing(
                            progress = updateIndicator.progress,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Lucide.Download,
                            contentDescription = null,
                            tint = SayonaraUpdateBlue,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = "NAS music downloader",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(20.dp))
        ShellDestination.entries.forEach { destination ->
            val selected = destination == current
            val badge = when (destination) {
                ShellDestination.Jobs -> runningCount + reviewCount
                else -> 0
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        onClickLabel = "Open ${destination.label}",
                    ) { onNavigate(destination) }
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    destination.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                )
                if (badge > 0) {
                    Spacer(Modifier.weight(1f))
                    Badge { Text(badge.toString()) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        ConnectionDot(connection)
    }
}

@Composable
private fun BottomBar(
    current: ShellDestination?,
    runningCount: Int,
    reviewCount: Int,
    hasUpdate: Boolean,
    onNavigate: (ShellDestination) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShellDestination.entries.forEach { destination ->
                val selected = destination == current
                val badge = when (destination) {
                    ShellDestination.Jobs -> runningCount + reviewCount
                    else -> 0
                }
                val showUpdateDot = hasUpdate && destination == ShellDestination.Settings
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            onClickLabel = "Open ${destination.label}",
                        ) { onNavigate(destination) }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                        if (badge > 0) {
                            Badge(modifier = Modifier.align(Alignment.TopEnd).size(14.dp)) {
                                Text(badge.toString(), style = MaterialTheme.typography.labelSmall)
                            }
                        } else if (showUpdateDot) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(SayonaraUpdateBlue),
                            )
                        }
                    }
                    Text(
                        destination.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionDot(connection: ConnectionState) {
    val label = when (connection) {
        ConnectionState.Connected -> "Connected"
        ConnectionState.Reconnecting -> "Reconnecting"
        ConnectionState.Offline -> "Offline"
    }
    val color = when (connection) {
        ConnectionState.Connected -> Color(0xFF2E9E6B)
        ConnectionState.Reconnecting -> Color(0xFFD08A00)
        ConnectionState.Offline -> MaterialTheme.colorScheme.error
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(12.dp)
            .semantics { contentDescription = "Connection: $label" },
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ConnectionBanner(connection: ConnectionState) {
    val text = when (connection) {
        ConnectionState.Connected -> return
        ConnectionState.Reconnecting -> "Reconnecting to the server…"
        ConnectionState.Offline -> "Offline. Showing the last state received; retrying."
    }
    Surface(color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
fun StateChip(text: String, tone: ChipTone = ChipTone.Neutral) {
    val colors = when (tone) {
        ChipTone.Neutral -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ChipTone.Accent -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ChipTone.Success -> Color(0xFF1F7A4D).copy(alpha = 0.16f) to Color(0xFF1F7A4D)
        ChipTone.Warning -> Color(0xFFB26A00).copy(alpha = 0.18f) to Color(0xFF8A5200)
        ChipTone.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.16f) to MaterialTheme.colorScheme.error
    }
    Surface(color = colors.first, contentColor = colors.second, shape = RoundedCornerShape(999.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

enum class ChipTone { Neutral, Accent, Success, Warning, Error }

@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        actions()
    }
}

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun ErrorBanner(message: String, hint: String? = null) {
    Surface(
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        contentColor = MaterialTheme.colorScheme.error,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun EmptyMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun MonospacePath(path: String) {
    Text(
        shortenMiddle(path, 72),
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

fun shortenMiddle(value: String, maxChars: Int): String {
    if (value.length <= maxChars) return value
    val head = (maxChars - 3) / 2
    val tail = maxChars - 3 - head
    return value.take(head) + "…" + value.takeLast(tail)
}

fun formatDurationMs(ms: Long?): String {
    if (ms == null || ms <= 0) return "—"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
