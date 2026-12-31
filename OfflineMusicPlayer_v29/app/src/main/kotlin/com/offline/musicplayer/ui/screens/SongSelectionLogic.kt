package com.offline.musicplayer.ui.screens

import com.offline.musicplayer.core.model.Song

enum class SelectAllState {
    NONE,
    PARTIAL,
    ALL_SELECTED
}

/**
 * Pure-Kotlin state transitions for multi-selection across Songs, Playlists, Albums, Folders,
 * and Collection Detail screens.
 */
object SongSelectionLogic {

    fun startSelection(current: Set<Long>, songId: Long): Set<Long> = current + songId

    fun toggleSelection(current: Set<Long>, songId: Long): Set<Long> =
        if (songId in current) current - songId else current + songId

    fun selectAll(songs: List<Song>): Set<Long> =
        songs.mapTo(LinkedHashSet(songs.size)) { it.id }

    fun clearSelection(): Set<Long> = emptySet()

    fun computeSelectAllState(selectedCount: Int, totalCount: Int): SelectAllState = when {
        totalCount <= 0 || selectedCount <= 0 -> SelectAllState.NONE
        selectedCount >= totalCount -> SelectAllState.ALL_SELECTED
        else -> SelectAllState.PARTIAL
    }

    fun <T> toggleSelectAll(current: Set<T>, allKeys: Collection<T>): Set<T> {
        if (allKeys.isEmpty()) return emptySet()
        return if (allKeys.all { it in current }) {
            emptySet()
        } else {
            allKeys.toCollection(LinkedHashSet(allKeys.size))
        }
    }

    fun pruneSelection(current: Set<Long>, visibleSongs: List<Song>): Set<Long> {
        if (current.isEmpty()) return emptySet()
        val validIds = visibleSongs.asSequence().map { it.id }.toHashSet()
        return current.filterTo(LinkedHashSet()) { it in validIds }
    }

    fun resolveSelectedSongs(visibleSongs: List<Song>, selectedIds: Set<Long>): List<Song> {
        if (selectedIds.isEmpty()) return emptyList()
        return visibleSongs.filter { it.id in selectedIds }
    }

    fun shouldAddToFavorites(selectedSongs: List<Song>): Boolean =
        selectedSongs.isNotEmpty() && selectedSongs.any { !it.isFavorite }

    fun filterByQuery(songs: List<Song>, query: String): List<Song> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return songs
        return songs.filter { song ->
            song.title.contains(trimmed, ignoreCase = true) ||
                song.artist.contains(trimmed, ignoreCase = true) ||
                song.album.contains(trimmed, ignoreCase = true)
        }
    }
}
