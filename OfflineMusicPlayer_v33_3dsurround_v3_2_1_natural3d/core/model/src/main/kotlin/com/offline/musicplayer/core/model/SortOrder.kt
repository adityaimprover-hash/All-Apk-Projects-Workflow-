package com.offline.musicplayer.core.model

enum class SortOrder(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    DURATION("Duration")
}

enum class SortDirection {
    ASC,
    DESC
}

enum class LibraryFilter(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    RECENTLY_ADDED("Recently Added"),
    RECENTLY_PLAYED("Recently Played")
}
