package com.offline.musicplayer.core.audio.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAudioParamsTest {

    @Test
    fun defaults_areValidAndSpatialAudioIsOffByDefault() {
        val p = SpatialAudioParams.DEFAULT
        assertFalse("Spatial Audio must be OFF by default so playback is untouched", p.enabled)
        assertNull(p.activePreset)
        assertEquals(p, p.sanitized())
        assertEquals(0.5f, p.stereoWidth, 0.0001f)
    }

    @Test
    fun sanitized_clampsEveryParameterIntoItsRange() {
        val wild = SpatialAudioParams(
            intensity = 7f,
            stereoWidth = -3f,
            surroundDepth = Float.NaN,
            bassEnhance = 1.5f,
            crossfeed = Float.NaN,
            azimuthDeg = 400f
        ).sanitized()

        assertEquals(1f, wild.intensity, 0f)
        assertEquals(0f, wild.stereoWidth, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_SURROUND_DEPTH, wild.surroundDepth, 0f)
        assertEquals(1f, wild.bassEnhance, 0f)
        assertEquals(SpatialAudioParams.DEFAULT_CROSSFEED, wild.crossfeed, 0f)
        assertEquals(90f, wild.azimuthDeg, 0f)
    }

    @Test
    fun everyPreset_isWithinRangeAndDiffersFromTheOthers() {
        val seen = mutableSetOf<String>()
        SpatialPreset.entries.forEach { preset ->
            val p = SpatialAudioParams.fromPreset(preset)
            assertTrue("${preset.name} must be enabled", p.enabled)
            assertEquals(preset, p.activePreset)
            assertTrue(p.intensity in 0f..1f)
            assertTrue(p.stereoWidth in 0f..1f)
            assertTrue(p.surroundDepth in 0f..1f)
            assertTrue(p.bassEnhance in 0f..1f)
            assertTrue(p.crossfeed in 0f..1f)
            val key = listOf(p.intensity, p.stereoWidth, p.surroundDepth, p.bassEnhance, p.crossfeed).joinToString()
            assertTrue("Preset ${preset.name} duplicates another preset", seen.add(key))
        }
        assertEquals(5, SpatialPreset.entries.size)
    }

    @Test
    fun withParam_changesOnlyTheRequestedParameterAndLeavesPresetMode() {
        val base = SpatialAudioParams.fromPreset(SpatialPreset.CINEMA)
        val updated = base.withParam(SpatialParam.INTENSITY, 0.1f)

        assertEquals(0.1f, updated.intensity, 0f)
        assertEquals(base.stereoWidth, updated.stereoWidth, 0f)
        assertEquals(base.surroundDepth, updated.surroundDepth, 0f)
        assertEquals(base.bassEnhance, updated.bassEnhance, 0f)
        assertEquals(base.crossfeed, updated.crossfeed, 0f)
        assertNull("Moving a slider must leave preset mode", updated.activePreset)
    }

    @Test
    fun withParam_clampsSliderValues() {
        val base = SpatialAudioParams.DEFAULT
        assertEquals(1f, base.withParam(SpatialParam.BASS_ENHANCE, 2f).bassEnhance, 0f)
        assertEquals(0f, base.withParam(SpatialParam.CROSSFEED, -1f).crossfeed, 0f)
        assertEquals(-90f, base.withParam(SpatialParam.AZIMUTH, -500f).azimuthDeg, 0f)
        assertEquals(90f, base.withParam(SpatialParam.AZIMUTH, 500f).azimuthDeg, 0f)
    }

    @Test
    fun valueOf_returnsTheParameterThatWithParamSets() {
        val base = SpatialAudioParams.DEFAULT
        SpatialParam.entries.forEach { param ->
            val v = base.valueOf(param)
            val updated = base.withParam(param, v)
            assertEquals("valueOf/withParam mismatch for $param", v, updated.valueOf(param), 0f)
        }
    }
}
