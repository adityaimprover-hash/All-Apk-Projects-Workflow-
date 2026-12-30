package com.offline.musicplayer.ui.screens

import com.offline.musicplayer.core.model.Song

/**
 * Pure-Kotlin state transitions for Songs multi-selection mode.
 */
object SongSelectionLogic {

    fun startSelection(current: Set<Long>, songId: Long): Set<Long> = current + songId

    fun toggleSelection(current: Set<Long>, songId: Long): Set<Long> =
        if (songId in current) current - songId else current + songId

    fun selectAll(songs: List<Song>): Set<Long> =
        songs.mapTo(LinkedHashSet(songs.size)) { it.id }

    fun clearSelection(): Set<Long> = emptySet()

    fun pruneSelection(current: Set<Long>, visibleSongs: List<Song>): Set<Long> {
        if (current.isEmpty()) return emptySet()
        val validIds = visibleSongs.asSequence().map { it.id }.toHashSet()
        return current.filterTo(LinkedHashSet()) { it in validIds }
    }

    fun resolveSelectedSongs(visibleSongs: List<Song>, selectedIds: Set<Long>): List<Song> {
        if (selectedIds.isEmpty()) return emptyList()
        return visibleSongs.filter { it.id in selectedIds }
    }

    /**
     * Returns true when tapping the bulk Favorites action should add all selected songs
     * to Favorites, and false when every selected song is already a favorite (remove all).
     */
    fun shouldAddToFavorites(selectedSongs: List<Song>): Boolean =
        selectedSongs.isNotEmpty() && selectedSongs.any { !it.isFavorite }
}
