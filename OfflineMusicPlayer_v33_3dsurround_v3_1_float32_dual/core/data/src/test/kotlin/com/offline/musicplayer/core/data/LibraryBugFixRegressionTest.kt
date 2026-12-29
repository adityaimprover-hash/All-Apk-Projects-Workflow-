package com.offline.musicplayer.core.data

import com.offline.musicplayer.core.data.local.dao.SongScanFingerprint
import com.offline.musicplayer.core.data.local.dao.SqlSearchUtils
import com.offline.musicplayer.core.data.scanner.ArtworkRecoveryAction
import com.offline.musicplayer.core.data.scanner.ArtworkRecoveryPolicy
import com.offline.musicplayer.core.data.scanner.LibraryScannerHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBugFixRegressionTest {

    @Test
    fun artworkRecoveryPolicy_recoversBothInvalidNonNullAndNullPaths_withoutRepeatingOnResume() {
        val modSec = 1_700_000_000L
        val sizeBytes = 8_000_000L
        val fp = ArtworkRecoveryPolicy.fingerprint(modSec, sizeBytes)

        // 1. Valid persistent artwork -> skip immediately
        assertEquals(
            ArtworkRecoveryAction.SKIP_VALID,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = "/files/artwork/valid.jpg",
                dateModifiedSec = modSec,
                fileSizeBytes = sizeBytes,
                isPersistentArtworkValid = true,
                confirmedNoArtworkFingerprint = null,
                isSessionInaccessible = false
            )
        )

        // 2. Invalid non-null artwork path (e.g., wiped cacheDir or deleted file) -> ALWAYS recover
        assertEquals(
            ArtworkRecoveryAction.RECOVER_INVALID_PATH,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = "/cache/embedded_artwork/wiped.jpg",
                dateModifiedSec = modSec,
                fileSizeBytes = sizeBytes,
                isPersistentArtworkValid = false,
                confirmedNoArtworkFingerprint = fp, // even if stale marker existed
                isSessionInaccessible = false
            )
        )

        // 3. Null artwork path, not yet checked -> attempts recovery so embedded artwork is discovered!
        assertEquals(
            ArtworkRecoveryAction.RECOVER_NULL_PATH,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = null,
                dateModifiedSec = modSec,
                fileSizeBytes = sizeBytes,
                isPersistentArtworkValid = false,
                confirmedNoArtworkFingerprint = null,
                isSessionInaccessible = false
            )
        )

        // 4. Null artwork path AFTER confirmed no artwork for this exact file version -> skipped on every resume!
        assertEquals(
            ArtworkRecoveryAction.SKIP_CONFIRMED_NO_ARTWORK,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = null,
                dateModifiedSec = modSec,
                fileSizeBytes = sizeBytes,
                isPersistentArtworkValid = false,
                confirmedNoArtworkFingerprint = fp,
                isSessionInaccessible = false
            )
        )

        // 5. Same song edited (dateModifiedSec changed, e.g., user embedded a cover) -> re-triggers recovery!
        assertEquals(
            ArtworkRecoveryAction.RECOVER_NULL_PATH,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = null,
                dateModifiedSec = modSec + 60L,
                fileSizeBytes = sizeBytes + 50_000L,
                isPersistentArtworkValid = false,
                confirmedNoArtworkFingerprint = fp,
                isSessionInaccessible = false
            )
        )

        // 6. Transiently inaccessible file -> skipped for remainder of session to prevent resume thrashing
        assertEquals(
            ArtworkRecoveryAction.SKIP_SESSION_INACCESSIBLE,
            ArtworkRecoveryPolicy.evaluate(
                artworkPath = null,
                dateModifiedSec = modSec,
                fileSizeBytes = sizeBytes,
                isPersistentArtworkValid = false,
                confirmedNoArtworkFingerprint = null,
                isSessionInaccessible = true
            )
        )
    }

    @Test
    fun sqlSearchEscaping_escapesWildcardsAndBackslashesSafely() {
        assertEquals("100\\% Pure", SqlSearchUtils.escapeLikeQuery("100% Pure"))
        assertEquals("track\\_01", SqlSearchUtils.escapeLikeQuery("track_01"))
        assertEquals("AC\\\\DC", SqlSearchUtils.escapeLikeQuery("AC\\DC"))
        assertEquals("\\%\\_\\\\", SqlSearchUtils.escapeLikeQuery("%_\\"))
        assertEquals("O'Brien (Live) [2025]", SqlSearchUtils.escapeLikeQuery("O'Brien (Live) [2025]"))
    }

    @Test
    fun stableSafSongId_isDeterministicNegativeAndDistinct() {
        val id1 = LibraryScannerHelper.stableSafSongId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/a.flac")
        val id1Again = LibraryScannerHelper.stableSafSongId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/a.flac")
        val id2 = LibraryScannerHelper.stableSafSongId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/b.flac")

        assertEquals(id1, id1Again)
        assertNotEquals(id1, id2)
        assertTrue("SAF ID must be <= -10_000L", id1 <= -10_000L)
        assertTrue("SAF ID must be <= -10_000L", id2 <= -10_000L)
    }

    @Test
    fun dedupSignature_normalizesCaseAndWhitespace() {
        assertEquals(
            LibraryScannerHelper.dedupSignature("  Track 01.FLAC ", 12_345_678L),
            LibraryScannerHelper.dedupSignature("track 01.flac", 12_345_678L)
        )
        assertNotEquals(
            LibraryScannerHelper.dedupSignature("track 01.flac", 12_345_678L),
            LibraryScannerHelper.dedupSignature("track 01.flac", 99_999_999L)
        )
    }

    @Test
    fun selectStaleIds_neverWipesDatabaseWhenMediaStoreOrSafScanFails() {
        val existing = listOf(
            SongScanFingerprint(1L, "content://media/external/audio/media/1", 100L, 5000L, true, 0L, "/files/artwork/a.jpg"),
            SongScanFingerprint(2L, "content://media/external/audio/media/2", 100L, 6000L, false, 0L, null),
            SongScanFingerprint(-50_001L, "content://saf/doc/3", 100L, 7000L, false, 0L, null)
        )

        val whenBothFailed = LibraryScannerHelper.selectStaleIds(
            existing = existing,
            discoveredUris = emptySet(),
            mediaStoreSucceeded = false,
            allSafAccessible = false
        )
        assertTrue(whenBothFailed.isEmpty())

        val whenOnlySafInaccessible = LibraryScannerHelper.selectStaleIds(
            existing = existing,
            discoveredUris = setOf("content://media/external/audio/media/1"),
            mediaStoreSucceeded = true,
            allSafAccessible = false
        )
        assertEquals(listOf(2L), whenOnlySafInaccessible)

        val whenBothSucceeded = LibraryScannerHelper.selectStaleIds(
            existing = existing,
            discoveredUris = setOf("content://media/external/audio/media/1"),
            mediaStoreSucceeded = true,
            allSafAccessible = true
        )
        assertEquals(listOf(2L, -50_001L), whenBothSucceeded)
    }
}
