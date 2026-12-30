package com.offline.musicplayer.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class ArtworkCacheThreadSafetyTest {

    @Test
    fun sha256Hex_isDeterministicUniqueAndThreadSafe() {
        val sampleA = "album-artwork-bytes-A".toByteArray()
        val sampleB = "album-artwork-bytes-B".toByteArray()

        val hashA = ArtworkCacheManager.sha256Hex(sampleA)
        val hashB = ArtworkCacheManager.sha256Hex(sampleB)

        assertEquals(64, hashA.length)
        assertEquals(64, hashB.length)
        assertNotEquals(hashA, hashB)
        assertEquals(hashA, hashA.lowercase())

        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..32).map { idx ->
                Callable {
                    if (idx % 2 == 0) ArtworkCacheManager.sha256Hex(sampleA)
                    else ArtworkCacheManager.sha256Hex(sampleB)
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            results.forEachIndexed { idx, value ->
                val expected = if ((idx + 1) % 2 == 0) hashA else hashB
                assertEquals(expected, value)
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
