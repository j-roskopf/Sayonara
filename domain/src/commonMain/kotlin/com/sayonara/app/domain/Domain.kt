package com.sayonara.app.domain

import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackState

enum class ConnectionState {
    Connected,
    Reconnecting,
    Offline,
}

enum class ThemePreference {
    System,
    Light,
    Dark,
}

data class UserMessage(
    val text: String,
    val hint: String? = null,
)

data class ServerConnection(
    val serverUrl: String,
    val token: String,
)

enum class SettingsCategory(val routeId: String, val title: String) {
    Server("server", "Server"),
    Layout("layout", "Layout"),
    Downloads("downloads", "Downloads"),
    Matching("matching", "Matching"),
    Credentials("credentials", "Credentials"),
    Plex("plex", "Plex"),
    YtDlp("ytdlp", "yt-dlp"),
    Appearance("appearance", "Appearance"),
    About("about", "About"),
}

fun List<JobTrackDto>.toTrackCounts(): TrackCounts {
    var pending = 0
    var matching = 0
    var needsReview = 0
    var downloading = 0
    var tagging = 0
    var publishing = 0
    var published = 0
    var skipped = 0
    var failed = 0
    var cancelled = 0
    forEach { track ->
        when (track.state) {
            TrackState.Pending -> pending++
            TrackState.Matching -> matching++
            is TrackState.NeedsReview -> needsReview++
            is TrackState.Downloading -> downloading++
            TrackState.Tagging -> tagging++
            TrackState.Publishing -> publishing++
            is TrackState.Published -> published++
            is TrackState.Skipped -> skipped++
            is TrackState.Failed -> failed++
            TrackState.Cancelled -> cancelled++
        }
    }
    return TrackCounts(
        total = size,
        pending = pending,
        matching = matching,
        needsReview = needsReview,
        downloading = downloading,
        tagging = tagging,
        publishing = publishing,
        published = published,
        skipped = skipped,
        failed = failed,
        cancelled = cancelled,
    )
}
