package com.sayonara.app.data.server

import com.sayonara.app.api.JobDto
import com.sayonara.app.api.PublishedTrackDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LibraryRepository(private val api: SayonaraApi) {
    private val _tracks = MutableStateFlow<List<PublishedTrackDto>>(emptyList())
    val tracks: StateFlow<List<PublishedTrackDto>> = _tracks.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private var nextCursor: String? = null

    suspend fun load(query: String = _query.value) {
        _query.value = query
        val page = api.listPublished(query.ifBlank { null }, null, 100)
        _tracks.value = page.items
        nextCursor = page.nextCursor
    }

    suspend fun loadMore() {
        val cursor = nextCursor ?: return
        val page = api.listPublished(_query.value.ifBlank { null }, cursor, 100)
        _tracks.value = _tracks.value + page.items
        nextCursor = page.nextCursor
    }

    suspend fun delete(trackId: String) {
        api.deletePublished(trackId)
        _tracks.value = _tracks.value.filterNot { it.id == trackId }
    }

    suspend fun redownload(trackId: String): JobDto = api.redownload(trackId)
}
