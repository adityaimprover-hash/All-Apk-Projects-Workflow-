package com.offline.musicplayer.ui.screens.graffiti

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

enum class CharacterAnimState {
    IDLE,
    LOOK_AROUND,
    SPRAY_SHAKE,
    SPRAY_PAINT,
    JUMP,
    LANDING,
    PAUSE
}

enum class TrackChangeDirection(val sign: Float) {
    NEXT(-1f),
    PREVIOUS(1f)
}

data class SpriteCell(
    val sheetIndex: Int, // 0 = graffiti_dj_sheet_idle, 1 = graffiti_dj_sheet_action
    val col: Int,
    val row: Int
)

/**
 * Verified cell coordinates matching the packed 4x2 PNG sprite sheets:
 * - Sheet 0 (`graffiti_dj_sheet_idle.png`, 1440x768, 360x384/cell)
 * - Sheet 1 (`graffiti_dj_sheet_action.png`, 1440x768, 360x384/cell)
 */
object GraffitiSpriteFrames {
    // Sheet 0 (Idle, Look Around, Spray Shake, Pause)
    val IDLE_STAND = SpriteCell(sheetIndex = 0, col = 0, row = 0)
    val IDLE_BOB = SpriteCell(sheetIndex = 0, col = 1, row = 0)
    val LOOK_LEFT = SpriteCell(sheetIndex = 0, col = 2, row = 0)
    val LOOK_RIGHT = SpriteCell(sheetIndex = 0, col = 3, row = 0)
    val SHAKE_LIFT = SpriteCell(sheetIndex = 0, col = 0, row = 1)
    val SHAKE_UP = SpriteCell(sheetIndex = 0, col = 1, row = 1)
    val SHAKE_DOWN = SpriteCell(sheetIndex = 0, col = 2, row = 1)
    val PAUSE_RELAXED = SpriteCell(sheetIndex = 0, col = 3, row = 1)

    // Sheet 1 (Spray Painting, Jump, Landing)
    val SPRAY_AIM = SpriteCell(sheetIndex = 1, col = 0, row = 0)
    val SPRAY_BURST = SpriteCell(sheetIndex = 1, col = 1, row = 0)
    val SPRAY_ARC = SpriteCell(sheetIndex = 1, col = 2, row = 0)
    val SPRAY_FINISH = SpriteCell(sheetIndex = 1, col = 3, row = 0)
    val JUMP_CROUCH = SpriteCell(sheetIndex = 1, col = 0, row = 1)
    val JUMP_LAUNCH = SpriteCell(sheetIndex = 1, col = 1, row = 1)
    val JUMP_AIR_SPRAY = SpriteCell(sheetIndex = 1, col = 2, row = 1)
    val LANDING_CROUCH = SpriteCell(sheetIndex = 1, col = 3, row = 1)
}

class SprayParticle(
    var active: Boolean = false,
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var life: Float = 0f,
    var maxLife: Float = 0.45f,
    var scale: Float = 1f,
    var vfxCol: Int = 0,
    var vfxRow: Int = 0
)

@Stable
class GraffitiTrainAnimationEngine(
    private val scope: CoroutineScope
) {
    companion object {
        const val TRANSITION_DURATION_SEC = 0.76f // 760 ms (within 600-900 ms target)
        private const val PARTICLE_POOL_SIZE = 32
    }

    var currentSongKey by mutableStateOf<Any?>(null)
        private set
    var currentArtwork by mutableStateOf<ImageBitmap?>(null)
        private set
    var outgoingArtwork by mutableStateOf<ImageBitmap?>(null)
        private set

    var incomingTrainOffsetX by mutableFloatStateOf(0f)
        private set
    var outgoingTrainOffsetX by mutableFloatStateOf(-2f)
        private set
    var isTrainTransitionActive by mutableStateOf(false)
        private set
    var trainBlurRadiusPx by mutableFloatStateOf(0f)
        private set
    var backdropParallaxPx by mutableFloatStateOf(0f)
        private set

    var characterState by mutableStateOf(CharacterAnimState.IDLE)
        private set
    var activeSpriteCell by mutableStateOf(GraffitiSpriteFrames.IDLE_STAND)
        private set
    var characterJumpOffsetY by mutableFloatStateOf(0f)
        private set
    var characterScaleX by mutableFloatStateOf(1f)
        private set
    var characterScaleY by mutableFloatStateOf(1f)
        private set

    var particleFrameTick by mutableIntStateOf(0)
        private set
    val particles: Array<SprayParticle> = Array(PARTICLE_POOL_SIZE) { SprayParticle() }

    internal var transitionGeneration: Long = 0L
        private set

    private var isPlayingState: Boolean = false
    private var transitionJob: Job? = null
    private var ambientJob: Job? = null
    private var ambientElapsedSec: Float = 0f
    private var nextIdleAccentSec: Float = 3.2f
    private var activeAccentMode: CharacterAnimState? = null
    private var accentTimerSec: Float = 0f

    fun startLoop() {
        if (ambientJob?.isActive == true) return
        ambientJob = scope.launch {
            var lastNanos = 0L
            while (isActive) {
                // Uses withInfiniteAnimationFrameNanos so Compose UI test clocks can idle cleanly.
                withInfiniteAnimationFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) 0.016f
                    else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = frameNanos
                    stepAmbientAndParticles(dt)
                }
            }
        }
    }

    fun stopLoop() {
        ambientJob?.cancel()
        ambientJob = null
        transitionJob?.cancel()
        transitionJob = null
        if (isTrainTransitionActive) {
            finishTransition(TrackChangeDirection.NEXT.sign)
        }
    }

    fun syncPlaybackState(isPlaying: Boolean) {
        isPlayingState = isPlaying
        if (!isTrainTransitionActive) {
            if (!isPlaying) {
                characterState = CharacterAnimState.PAUSE
                activeSpriteCell = GraffitiSpriteFrames.PAUSE_RELAXED
                activeAccentMode = null
                characterScaleX = 1f
                characterScaleY = 1f
                characterJumpOffsetY = 0f
            } else if (characterState == CharacterAnimState.PAUSE) {
                characterState = CharacterAnimState.IDLE
                activeSpriteCell = GraffitiSpriteFrames.IDLE_STAND
                ambientElapsedSec = 0f
            }
        }
    }

    /**
     * Binds song identity and decoded artwork to the stage:
     * - Null [songKey] resets the stage without running a ghost transition.
     * - Initial bind or `animateTransition = false` (preview mode) snaps directly without sweeping.
     * - Same [songKey] updates [currentArtwork] in-place (for async IO decode completion).
     * - New [songKey] launches a 760 ms directional train pass-by transition, canceling any prior one.
     */
    fun bindInitialOrUpdatedArtwork(
        songKey: Any?,
        artwork: ImageBitmap?,
        direction: TrackChangeDirection,
        animateTransition: Boolean = true
    ) {
        if (songKey == null) {
            transitionGeneration++
            transitionJob?.cancel()
            transitionJob = null
            currentSongKey = null
            currentArtwork = null
            outgoingArtwork = null
            incomingTrainOffsetX = 0f
            outgoingTrainOffsetX = -2f
            isTrainTransitionActive = false
            trainBlurRadiusPx = 0f
            backdropParallaxPx = 0f
            characterJumpOffsetY = 0f
            characterScaleX = 1f
            characterScaleY = 1f
            return
        }

        if (currentSongKey == null || !animateTransition) {
            transitionGeneration++
            transitionJob?.cancel()
            transitionJob = null
            currentSongKey = songKey
            currentArtwork = artwork
            outgoingArtwork = null
            incomingTrainOffsetX = 0f
            isTrainTransitionActive = false
            trainBlurRadiusPx = 0f
            backdropParallaxPx = 0f
            return
        }

        if (currentSongKey == songKey) {
            currentArtwork = artwork
            return
        }

        triggerTrackTransition(songKey, artwork, direction)
    }

    fun triggerTrackTransition(
        newSongKey: Any?,
        newArtwork: ImageBitmap?,
        direction: TrackChangeDirection
    ) {
        val generation = ++transitionGeneration
        transitionJob?.cancel()

        outgoingArtwork = currentArtwork
        currentSongKey = newSongKey
        currentArtwork = newArtwork

        isTrainTransitionActive = true
        activeAccentMode = null
        val dir = direction.sign

        transitionJob = scope.launch {
            var elapsed = 0f
            var lastNanos = 0L
            var sprayBurstEmitted = false

            while (isActive && generation == transitionGeneration && elapsed < TRANSITION_DURATION_SEC) {
                withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) 0.016f
                    else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = frameNanos
                    elapsed += dt

                    val t = (elapsed / TRANSITION_DURATION_SEC).coerceIn(0f, 1f)
                    evaluateTransitionAt(t = t, dir = dir)
                    if (t >= 0.18f && !sprayBurstEmitted) {
                        sprayBurstEmitted = true
                        spawnSprayBurst(count = 10, dir = dir)
                    }
                    if (t in 0.20f..0.72f) {
                        spawnSpeedStreak(dir = dir)
                    }
                }
            }

            if (generation == transitionGeneration) {
                finishTransition(dir)
            }
        }
    }

    internal fun evaluateTransitionAt(t: Float, dir: Float) {
        val clamped = t.coerceIn(0f, 1f)
        val easedTrain = cubicInOut(clamped)
        outgoingTrainOffsetX = dir * 1.45f * easeInQuad((clamped / 0.58f).coerceIn(0f, 1f))
        val inProgress = ((clamped - 0.24f) / 0.76f).coerceIn(0f, 1f)
        incomingTrainOffsetX = -dir * 1.45f * (1f - easeOutCubic(inProgress))

        val velocityEnvelope = sin(clamped * PI).toFloat().coerceIn(0f, 1f)
        trainBlurRadiusPx = velocityEnvelope * 26f
        backdropParallaxPx = dir * sin(easedTrain * PI).toFloat() * 18f

        when {
            clamped < 0.15f -> {
                val p = clamped / 0.15f
                characterState = CharacterAnimState.JUMP
                activeSpriteCell = GraffitiSpriteFrames.JUMP_CROUCH
                characterJumpOffsetY = 6f * p
                characterScaleX = 1f + 0.07f * p
                characterScaleY = 1f - 0.08f * p
            }
            clamped < 0.34f -> {
                val p = (clamped - 0.15f) / 0.19f
                characterState = CharacterAnimState.JUMP
                activeSpriteCell = GraffitiSpriteFrames.JUMP_LAUNCH
                characterJumpOffsetY = -125f * sin(p * (PI / 2.0)).toFloat()
                characterScaleX = 0.94f
                characterScaleY = 1.07f
            }
            clamped < 0.64f -> {
                val p = (clamped - 0.34f) / 0.30f
                characterState = CharacterAnimState.SPRAY_PAINT
                // Stays on the airborne spray sprite throughout mid-air hangtime for visual continuity
                activeSpriteCell = GraffitiSpriteFrames.JUMP_AIR_SPRAY
                characterJumpOffsetY = -125f + 48f * p
                characterScaleX = 1.02f
                characterScaleY = 0.99f
            }
            clamped < 0.85f -> {
                val p = (clamped - 0.64f) / 0.21f
                characterState = CharacterAnimState.LANDING
                activeSpriteCell = GraffitiSpriteFrames.LANDING_CROUCH
                characterJumpOffsetY = (-77f * (1f - p)).coerceAtMost(4f)
                characterScaleX = 1f + 0.09f * sin(p * PI).toFloat()
                characterScaleY = 1f - 0.10f * sin(p * PI).toFloat()
            }
            else -> {
                val p = (clamped - 0.85f) / 0.15f
                characterState = CharacterAnimState.LANDING
                activeSpriteCell = GraffitiSpriteFrames.SPRAY_FINISH
                characterJumpOffsetY = 4f * (1f - p)
                characterScaleX = 1f
                characterScaleY = 1f
            }
        }
    }

    internal fun finishTransition(dir: Float) {
        incomingTrainOffsetX = 0f
        outgoingTrainOffsetX = dir * 2.2f
        trainBlurRadiusPx = 0f
        backdropParallaxPx = 0f
        characterJumpOffsetY = 0f
        characterScaleX = 1f
        characterScaleY = 1f
        isTrainTransitionActive = false
        characterState = if (isPlayingState) CharacterAnimState.IDLE else CharacterAnimState.PAUSE
        activeSpriteCell = if (isPlayingState) {
            GraffitiSpriteFrames.IDLE_STAND
        } else {
            GraffitiSpriteFrames.PAUSE_RELAXED
        }
    }

    internal fun startAmbientAccentForTest(mode: CharacterAnimState) {
        activeAccentMode = mode
        accentTimerSec = 0f
    }

    internal fun stepAmbientAndParticles(dt: Float) {
        var anyActiveParticles = false
        for (p in particles) {
            if (!p.active) continue
            p.life += dt
            if (p.life >= p.maxLife) {
                p.active = false
            } else {
                p.x += p.vx * dt
                p.y += p.vy * dt
                anyActiveParticles = true
            }
        }
        if (anyActiveParticles) particleFrameTick++

        if (isTrainTransitionActive) return

        if (!isPlayingState) {
            characterState = CharacterAnimState.PAUSE
            activeSpriteCell = GraffitiSpriteFrames.PAUSE_RELAXED
            val slowBreath = sin(ambientElapsedSec * 1.6f)
            characterScaleY = 1f + slowBreath * 0.012f
            characterScaleX = 1f - slowBreath * 0.006f
            ambientElapsedSec += dt
            return
        }

        ambientElapsedSec += dt

        if (activeAccentMode == null && ambientElapsedSec >= nextIdleAccentSec) {
            activeAccentMode = when (Random.nextInt(3)) {
                0 -> CharacterAnimState.LOOK_AROUND
                1 -> CharacterAnimState.SPRAY_SHAKE
                else -> CharacterAnimState.SPRAY_PAINT
            }
            accentTimerSec = 0f
            nextIdleAccentSec = ambientElapsedSec + Random.nextFloat() * 3.5f + 3.0f
        }

        when (activeAccentMode) {
            CharacterAnimState.LOOK_AROUND -> {
                accentTimerSec += dt
                characterState = CharacterAnimState.LOOK_AROUND
                activeSpriteCell = when {
                    accentTimerSec < 0.65f -> GraffitiSpriteFrames.LOOK_LEFT
                    accentTimerSec < 1.30f -> GraffitiSpriteFrames.LOOK_RIGHT
                    else -> {
                        activeAccentMode = null
                        GraffitiSpriteFrames.IDLE_STAND
                    }
                }
            }
            CharacterAnimState.SPRAY_SHAKE -> {
                accentTimerSec += dt
                characterState = CharacterAnimState.SPRAY_SHAKE
                val step = (accentTimerSec / 0.14f).toInt()
                activeSpriteCell = when {
                    accentTimerSec > 1.15f -> {
                        activeAccentMode = null
                        GraffitiSpriteFrames.IDLE_STAND
                    }
                    step == 0 -> GraffitiSpriteFrames.SHAKE_LIFT
                    step % 2 == 1 -> GraffitiSpriteFrames.SHAKE_UP
                    else -> GraffitiSpriteFrames.SHAKE_DOWN
                }
            }
            CharacterAnimState.SPRAY_PAINT -> {
                accentTimerSec += dt
                characterState = CharacterAnimState.SPRAY_PAINT
                activeSpriteCell = when {
                    accentTimerSec < 0.22f -> GraffitiSpriteFrames.SPRAY_AIM
                    accentTimerSec < 0.50f -> {
                        if (Random.nextFloat() < 0.35f) spawnSprayBurst(count = 2, dir = 1f)
                        GraffitiSpriteFrames.SPRAY_BURST
                    }
                    accentTimerSec < 0.85f -> GraffitiSpriteFrames.SPRAY_ARC
                    accentTimerSec < 1.10f -> GraffitiSpriteFrames.SPRAY_FINISH
                    else -> {
                        activeAccentMode = null
                        GraffitiSpriteFrames.IDLE_STAND
                    }
                }
            }
            else -> {
                characterState = CharacterAnimState.IDLE
                val beatPhase = (ambientElapsedSec * 2.1f) % 1f
                activeSpriteCell = if (beatPhase < 0.5f) {
                    GraffitiSpriteFrames.IDLE_STAND
                } else {
                    GraffitiSpriteFrames.IDLE_BOB
                }
                val groove = sin(ambientElapsedSec * 4.2f)
                characterScaleY = 1f + groove * 0.022f
                characterScaleX = 1f - groove * 0.012f
                characterJumpOffsetY = abs(groove) * -3f
            }
        }
    }

    private fun spawnSprayBurst(count: Int, dir: Float) {
        var spawned = 0
        for (p in particles) {
            if (p.active) continue
            p.active = true
            p.x = 0.34f + Random.nextFloat() * 0.08f
            p.y = 0.50f + Random.nextFloat() * 0.06f
            p.vx = (0.18f + Random.nextFloat() * 0.35f) * if (dir == 0f) 1f else -dir
            p.vy = -0.18f + Random.nextFloat() * 0.26f
            p.life = 0f
            p.maxLife = 0.32f + Random.nextFloat() * 0.22f
            p.scale = 0.65f + Random.nextFloat() * 0.65f
            p.vfxRow = if (Random.nextBoolean()) 0 else 1
            p.vfxCol = Random.nextInt(6)
            spawned++
            if (spawned >= count) break
        }
        particleFrameTick++
    }

    private fun spawnSpeedStreak(dir: Float) {
        for (p in particles) {
            if (p.active) continue
            p.active = true
            p.x = if (dir < 0f) 1.05f else -0.05f
            p.y = 0.30f + Random.nextFloat() * 0.22f
            p.vx = dir * (2.6f + Random.nextFloat() * 1.4f)
            p.vy = 0f
            p.life = 0f
            p.maxLife = 0.24f
            p.scale = 0.85f + Random.nextFloat() * 0.5f
            p.vfxRow = 3
            p.vfxCol = Random.nextInt(6)
            break
        }
        particleFrameTick++
    }

    private fun easeInQuad(x: Float): Float = x * x
    private fun easeOutCubic(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun cubicInOut(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - ((-2f * x + 2f).let { it * it * it } / 2f)
}
