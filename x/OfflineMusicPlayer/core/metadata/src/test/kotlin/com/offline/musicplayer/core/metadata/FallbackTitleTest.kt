package com.offline.musicplayer.core.metadata

import com.offline.musicplayer.core.model.AudioFormatSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackTitleTest {
    @Test
    fun missingMetadataUsesCleanFilenameAsFallbackTitle() {
        assertEquals("01 - Moonlight Sonata", AudioFormatSupport.fallbackTitleFromFileName("01 - Moonlight Sonata.flac"))
        assertEquals("Track.Live.2025", AudioFormatSupport.fallbackTitleFromFileName("/Music/Concert/Track.Live.2025.ape"))
        assertEquals("Unknown Track", AudioFormatSupport.fallbackTitleFromFileName(""))
    }

    @Test
    fun allTargetFormatsAreRecognizedForStorageDiscovery() {
        val required = listOf(
            "a.mp3", "b.flac", "c.wav", "d.aac", "e.m4a", "f.ogg", "g.opus",
            "h.wma", "i.aiff", "j.alac", "k.ape", "l.ac3", "m.dts", "n.amr", "o.mid", "p.midi"
        )
        required.forEach { fileName ->
            assertTrue("Expected $fileName to be discovered", AudioFormatSupport.isSupportedDiscoveryFile(fileName))
        }
    }
}
