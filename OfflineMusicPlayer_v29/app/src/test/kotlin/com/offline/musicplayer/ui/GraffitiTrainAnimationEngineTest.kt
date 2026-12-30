package com.offline.musicplayer.ui

import com.offline.musicplayer.ui.screens.graffiti.ByteSizedLruCache
import com.offline.musicplayer.ui.screens.graffiti.CharacterAnimState
import com.offline.musicplayer.ui.screens.graffiti.GraffitiSpriteFrames
import com.offline.musicplayer.ui.screens.graffiti.GraffitiThemeAssets
import com.offline.musicplayer.ui.screens.graffiti.GraffitiTrainAnimationEngine
import com.offline.musicplayer.ui.screens.graffiti.TrackChangeDirection
import com.offline.musicplayer.ui.screens.graffiti.computeCenterCropSrc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GraffitiTrainAnimationEngineTest {

    @Test
    fun transitionDuration_staysWithin600to900msSpec() {
        val ms = GraffitiTrainAnimationEngine.TRANSITION_DURATION_SEC * 1000f
        assertTrue("Expected 600..900ms, got $ms", ms in 600f..900f)
    }

    @Test
    fun transitionKeyframes_selectVerifiedSpritesAndBidirectionalTrainMotion() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = GraffitiTrainAnimationEngine(scope)
            engine.syncPlaybackState(true)

            // NEXT transition: outgoing exits left (< 0), incoming enters from right (> 0)
            engine.evaluateTransitionAt(0.08f, TrackChangeDirection.NEXT.sign)
            assertEquals(CharacterAnimState.JUMP, engine.characterState)
            assertEquals(GraffitiSpriteFrames.JUMP_CROUCH, engine.activeSpriteCell)

            engine.evaluateTransitionAt(0.24f, TrackChangeDirection.NEXT.sign)
            assertEquals(CharacterAnimState.JUMP, engine.characterState)
            assertEquals(GraffitiSpriteFrames.JUMP_LAUNCH, engine.activeSpriteCell)
            assertTrue("Character must lift upward during launch", engine.characterJumpOffsetY < -30f)

            engine.evaluateTransitionAt(0.50f, TrackChangeDirection.NEXT.sign)
            assertEquals(CharacterAnimState.SPRAY_PAINT, engine.characterState)
            assertEquals(GraffitiSpriteFrames.JUMP_AIR_SPRAY, engine.activeSpriteCell)
            assertTrue("Peak train motion blur must be active", engine.trainBlurRadiusPx > 20f)
            assertTrue("Outgoing train must move left on NEXT", engine.outgoingTrainOffsetX < -0.5f)
            assertTrue("Incoming train must enter from right on NEXT", engine.incomingTrainOffsetX > 0f)

            engine.evaluateTransitionAt(0.75f, TrackChangeDirection.NEXT.sign)
            assertEquals(CharacterAnimState.LANDING, engine.characterState)
            assertEquals(GraffitiSpriteFrames.LANDING_CROUCH, engine.activeSpriteCell)

            engine.evaluateTransitionAt(0.92f, TrackChangeDirection.NEXT.sign)
            assertEquals(CharacterAnimState.LANDING, engine.characterState)
            assertEquals(GraffitiSpriteFrames.SPRAY_FINISH, engine.activeSpriteCell)

            engine.finishTransition(TrackChangeDirection.NEXT.sign)
            assertEquals(0f, engine.incomingTrainOffsetX, 0.001f)
            assertEquals(0f, engine.trainBlurRadiusPx, 0.001f)
            assertEquals(CharacterAnimState.IDLE, engine.characterState)
            assertEquals(GraffitiSpriteFrames.IDLE_STAND, engine.activeSpriteCell)

            // PREVIOUS transition: outgoing exits right (> 0), incoming enters from left (< 0)
            engine.evaluateTransitionAt(0.50f, TrackChangeDirection.PREVIOUS.sign)
            assertTrue("Outgoing train must move right on PREVIOUS", engine.outgoingTrainOffsetX > 0.5f)
            assertTrue("Incoming train must enter from left on PREVIOUS", engine.incomingTrainOffsetX < 0f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun rapidTransitionInterruption_incrementsGenerationAndSupersedesPriorTransition() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = GraffitiTrainAnimationEngine(scope)
            engine.syncPlaybackState(true)

            // Initial bind snaps without transition
            engine.bindInitialOrUpdatedArtwork(songKey = 1L, artwork = null, direction = TrackChangeDirection.NEXT)
            assertFalse(engine.isTrainTransitionActive)
            assertEquals(1L, engine.currentSongKey)

            // Rapid skip 1 -> 2 -> 3 -> 4
            engine.bindInitialOrUpdatedArtwork(songKey = 2L, artwork = null, direction = TrackChangeDirection.NEXT)
            val gen2 = engine.transitionGeneration
            assertTrue(engine.isTrainTransitionActive)
            assertEquals(2L, engine.currentSongKey)

            engine.bindInitialOrUpdatedArtwork(songKey = 3L, artwork = null, direction = TrackChangeDirection.NEXT)
            val gen3 = engine.transitionGeneration
            assertTrue("Generation must strictly increase on interruption", gen3 > gen2)
            assertEquals(3L, engine.currentSongKey)

            engine.bindInitialOrUpdatedArtwork(songKey = 4L, artwork = null, direction = TrackChangeDirection.PREVIOUS)
            val gen4 = engine.transitionGeneration
            assertTrue(gen4 > gen3)
            assertEquals(4L, engine.currentSongKey)

            // Screen disposal cancels active transition and resets cleanly
            engine.stopLoop()
            assertFalse(engine.isTrainTransitionActive)
            assertEquals(0f, engine.incomingTrainOffsetX, 0.001f)
            assertEquals(0f, engine.trainBlurRadiusPx, 0.001f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun sameSongArtworkUpdate_doesNotRestartTransition_andNullSongResetsStage() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = GraffitiTrainAnimationEngine(scope)
            engine.bindInitialOrUpdatedArtwork(songKey = 10L, artwork = null, direction = TrackChangeDirection.NEXT)
            val genInitial = engine.transitionGeneration
            assertFalse(engine.isTrainTransitionActive)

            // Async artwork arrival for the same song must NOT trigger a new train pass-by
            engine.bindInitialOrUpdatedArtwork(songKey = 10L, artwork = null, direction = TrackChangeDirection.NEXT)
            assertEquals(genInitial, engine.transitionGeneration)
            assertFalse(engine.isTrainTransitionActive)

            // Preview mode (animateTransition = false) swaps song key without launching transition
            engine.bindInitialOrUpdatedArtwork(
                songKey = 11L,
                artwork = null,
                direction = TrackChangeDirection.NEXT,
                animateTransition = false
            )
            assertEquals(11L, engine.currentSongKey)
            assertFalse(engine.isTrainTransitionActive)

            // Queue cleared (songKey = null) resets cleanly
            engine.bindInitialOrUpdatedArtwork(songKey = null, artwork = null, direction = TrackChangeDirection.NEXT)
            assertNull(engine.currentSongKey)
            assertFalse(engine.isTrainTransitionActive)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ambientSpriteSelection_coversIdleLookAroundSprayShakeSprayPaintAndPause() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = GraffitiTrainAnimationEngine(scope)

            // Pause pose
            engine.syncPlaybackState(false)
            assertEquals(CharacterAnimState.PAUSE, engine.characterState)
            assertEquals(GraffitiSpriteFrames.PAUSE_RELAXED, engine.activeSpriteCell)

            // Resume -> Idle stand / bob
            engine.syncPlaybackState(true)
            assertEquals(CharacterAnimState.IDLE, engine.characterState)
            engine.stepAmbientAndParticles(0.05f)
            assertEquals(GraffitiSpriteFrames.IDLE_STAND, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.25f)
            assertEquals(GraffitiSpriteFrames.IDLE_BOB, engine.activeSpriteCell)

            // Look Around left -> right
            engine.startAmbientAccentForTest(CharacterAnimState.LOOK_AROUND)
            engine.stepAmbientAndParticles(0.20f)
            assertEquals(GraffitiSpriteFrames.LOOK_LEFT, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.60f)
            assertEquals(GraffitiSpriteFrames.LOOK_RIGHT, engine.activeSpriteCell)

            // Spray Shake lift -> up -> down
            engine.startAmbientAccentForTest(CharacterAnimState.SPRAY_SHAKE)
            engine.stepAmbientAndParticles(0.05f)
            assertEquals(GraffitiSpriteFrames.SHAKE_LIFT, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.14f)
            assertEquals(GraffitiSpriteFrames.SHAKE_UP, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.14f)
            assertEquals(GraffitiSpriteFrames.SHAKE_DOWN, engine.activeSpriteCell)

            // Grounded Spray Paint aim -> burst -> arc -> finish
            engine.startAmbientAccentForTest(CharacterAnimState.SPRAY_PAINT)
            engine.stepAmbientAndParticles(0.10f)
            assertEquals(GraffitiSpriteFrames.SPRAY_AIM, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.25f)
            assertEquals(GraffitiSpriteFrames.SPRAY_BURST, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.30f)
            assertEquals(GraffitiSpriteFrames.SPRAY_ARC, engine.activeSpriteCell)
            engine.stepAmbientAndParticles(0.30f)
            assertEquals(GraffitiSpriteFrames.SPRAY_FINISH, engine.activeSpriteCell)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun byteSizedLruCache_enforcesByteBudgetEvictionOrderAndThreadSafety() {
        val cache = ByteSizedLruCache<String, String>(maxSizeBytes = 1024)

        assertTrue(cache.put("a", "A", 400))
        assertTrue(cache.put("b", "B", 400))
        assertEquals(800, cache.sizeBytes())
        assertEquals(2, cache.entryCount())

        // Touch "a" so "b" becomes least-recently-used
        assertEquals("A", cache.get("a"))

        // Adding "c" (400B -> 1200B > 1024B) must evict "b", keeping "a" and "c"
        assertTrue(cache.put("c", "C", 400))
        assertNull(cache.get("b"))
        assertEquals("A", cache.get("a"))
        assertEquals("C", cache.get("c"))
        assertEquals(800, cache.sizeBytes())

        // Overwriting existing key updates byte total accurately
        assertTrue(cache.put("a", "A2", 600))
        assertEquals("A2", cache.get("a"))
        assertEquals(1000, cache.sizeBytes())

        // Oversized single entry (> maxSizeBytes) must be rejected without wiping valid entries
        assertFalse(cache.put("huge", "HUGE", 2048))
        assertNull(cache.get("huge"))
        assertEquals(1000, cache.sizeBytes())

        // Concurrent multi-threaded stress check
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(4)
        try {
            repeat(4) { worker ->
                pool.submit {
                    try {
                        repeat(100) { i ->
                            val key = "k_${(worker * 17 + i) % 12}"
                            cache.put(key, "v_$i", 256)
                            cache.get(key)
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertTrue("Cache size must never exceed maxSizeBytes", cache.sizeBytes() <= cache.maxSizeBytes)
        } finally {
            pool.shutdownNow()
        }

        cache.clear()
        assertEquals(0, cache.sizeBytes())
        assertEquals(0, cache.entryCount())
    }

    @Test
    fun centerCropAndTrainArtworkSlot_preserveAspectRatioAndBounds() {
        val (wideOff, wideSize) = computeCenterCropSrc(1600, 900, 1.0f)
        assertEquals(350, wideOff.x)
        assertEquals(900, wideSize.width)
        assertEquals(900, wideSize.height)

        val (tallOff, tallSize) = computeCenterCropSrc(800, 1200, 1.0f)
        assertEquals(200, tallOff.y)
        assertEquals(800, tallSize.width)
        assertEquals(800, tallSize.height)

        val (sqOff, sqSize) = computeCenterCropSrc(600, 600, 1.0f)
        assertEquals(0, sqOff.x)
        assertEquals(0, sqOff.y)
        assertEquals(600, sqSize.width)
        assertEquals(600, sqSize.height)

        val slot = GraffitiThemeAssets.TRAIN_ARTWORK_SLOT
        assertTrue(slot.left in 0.40f..0.42f)
        assertTrue(slot.right in 0.58f..0.60f)
        assertTrue(slot.top in 0.21f..0.23f)
        assertTrue(slot.bottom in 0.69f..0.71f)
    }
}
