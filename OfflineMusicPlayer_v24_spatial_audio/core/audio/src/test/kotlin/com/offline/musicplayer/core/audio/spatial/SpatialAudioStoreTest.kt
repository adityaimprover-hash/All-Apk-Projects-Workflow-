package com.offline.musicplayer.core.audio.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAudioStoreTest {

    @Test
    fun setEnabled_togglesAndPersists() {
        val store = InMemorySpatialAudioStore()
        assertFalse(store.params.value.enabled)

        store.setEnabled(true)
        assertTrue(store.params.value.enabled)
        assertTrue("enabled state must be persisted", store.lastPersisted().enabled)

        store.setEnabled(false)
        assertFalse(store.params.value.enabled)
        assertFalse(store.lastPersisted().enabled)
    }

    @Test
    fun setParam_updatesValueClearsPresetAndPersists() {
        val store = InMemorySpatialAudioStore()
        store.applyPreset(SpatialPreset.DEEP_SPACE)
        assertEquals(SpatialPreset.DEEP_SPACE, store.params.value.activePreset)

        store.setParam(SpatialParam.CROSSFEED, 0.9f)
        assertEquals(0.9f, store.params.value.crossfeed, 0f)
        assertNull(store.params.value.activePreset)
        assertEquals(0.9f, store.lastPersisted().crossfeed, 0f)
    }

    @Test
    fun applyPreset_setsAllFiveParametersAndKeepsEnabledFlag() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        store.applyPreset(SpatialPreset.CINEMA)

        val p = store.params.value
        assertTrue(p.enabled)
        assertEquals(SpatialPreset.CINEMA, p.activePreset)
        assertEquals(SpatialPreset.CINEMA.intensity, p.intensity, 0f)
        assertEquals(SpatialPreset.CINEMA.stereoWidth, p.stereoWidth, 0f)
        assertEquals(SpatialPreset.CINEMA.surroundDepth, p.surroundDepth, 0f)
        assertEquals(SpatialPreset.CINEMA.bassEnhance, p.bassEnhance, 0f)
        assertEquals(SpatialPreset.CINEMA.crossfeed, p.crossfeed, 0f)
        assertEquals(0f, p.azimuthDeg, 0f)
    }

    @Test
    fun resetToDefault_restoresEveryParameterButKeepsMasterSwitch() {
        val store = InMemorySpatialAudioStore()
        store.setEnabled(true)
        store.applyPreset(SpatialPreset.DEEP_SPACE)
        store.setParam(SpatialParam.AZIMUTH, 45f)

        store.resetToDefault()
        val p = store.params.value
        assertEquals(SpatialAudioParams.DEFAULT_INTENSITY, p.intensity, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_STEREO_WIDTH, p.stereoWidth, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_SURROUND_DEPTH, p.surroundDepth, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_BASS_ENHANCE, p.bassEnhance, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_CROSSFEED, p.crossfeed, 0f)
        assertEquals(0f, p.azimuthDeg, 0f)
        assertNull(p.activePreset)
        assertTrue("Reset keeps the master switch on", p.enabled)
    }

    @Test
    fun update_withoutChangeDoesNotPersistAgain() {
        val store = InMemorySpatialAudioStore()
        var persistCount = 0
        val counting = object : BaseSpatialAudioStore() {
            override fun persist(params: SpatialAudioParams) {
                persistCount++
            }
        }
        counting.update { it }            // no change
        assertEquals(0, persistCount)
        counting.setParam(SpatialParam.INTENSITY, 0.9f)
        assertEquals(1, persistCount)
        counting.setParam(SpatialParam.INTENSITY, 0.9f) // same value again
        assertEquals(1, persistCount)
        assertEquals(0.9f, counting.params.value.intensity, 0f)
    }

    @Test
    fun inMemoryStore_startsWithProvidedInitialState() {
        val initial = SpatialAudioParams.fromPreset(SpatialPreset.WIDE_STEREO)
        val store = InMemorySpatialAudioStore(initial)
        assertEquals(SpatialPreset.WIDE_STEREO, store.params.value.activePreset)
        assertEquals(initial.stereoWidth, store.params.value.stereoWidth, 0f)
    }
}
