package com.offline.musicplayer.core.metadata

data class RawTrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val composer: String,
    val discNumber: String,
    val audioCodec: String,
    val year: Int,
    val trackNumber: Int,
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val artworkBytes: ByteArray?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawTrackMetadata) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            albumArtist == other.albumArtist &&
            genre == other.genre &&
            composer == other.composer &&
            discNumber == other.discNumber &&
            audioCodec == other.audioCodec &&
            year == other.year &&
            trackNumber == other.trackNumber &&
            durationMs == other.durationMs &&
            bitrateKbps == other.bitrateKbps &&
            sampleRateHz == other.sampleRateHz &&
            artworkBytes.contentEquals(other.artworkBytes)
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + (artworkBytes?.contentHashCode() ?: 0)
        return result
    }
}
