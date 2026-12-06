package com.floppywing.game.engine

import android.content.Context
import android.graphics.Color
import com.floppywing.game.audio.HapticEngine
import com.floppywing.game.audio.SoundSynthEngine
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Frame-rate independent 60-120 FPS arcade flight simulation engine.
 */
class GameEngine(
    context: Context,
    val sound: SoundSynthEngine,
    val haptics: HapticEngine
) {
    companion object {
        const val WORLD_HEIGHT = 800f
        const val GROUND_HEIGHT = 114f
        const val PLAYABLE_HEIGHT = WORLD_HEIGHT - GROUND_HEIGHT

        private const val GRAVITY = 2120f
        private const val FLAP_VELOCITY = -630f
        private const val MAX_FALL_SPEED = 960f

        const val BIRD_RADIUS = 20f
        private const val HITBOX_RADIUS = 15.0f
        const val PIPE_WIDTH = 80f
        const val PIPE_COLLAR_OVERHANG = 10f
        const val PIPE_COLLAR_HEIGHT = 42f
        private const val PIPE_SPACING = 296f

        private const val PREFS_NAME = "floppy_wing_prefs"
        private const val KEY_BEST_SCORE = "best_score"
        private const val KEY_SKIN = "bird_skin"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var worldWidth: Float = 450f
        private set

    var safeTopWorld: Float = 20f
        private set

    var state: GameState = GameState.TITLE_MENU
        private set

    var score: Int = 0
        private set

    var bestScore: Int = prefs.getInt(KEY_BEST_SCORE, 0)
        private set

    var isNewBest: Boolean = false
        private set

    var ringsCollected: Int = 0
        private set

    var skin: BirdSkin = loadSkin()
        private set

    var birdX: Float = 135f
        private set
    var birdY: Float = PLAYABLE_HEIGHT * 0.44f
        private set
    var birdVy: Float = 0f
        private set
    var birdAngle: Float = 0f
        private set
    var wingPhase: Float = 0f
        private set
    var squashX: Float = 1f
        private set
    var squashY: Float = 1f
        private set
    var isBlinking: Boolean = false
        private set
    private var blinkTimer: Float = 2.4f
    private var deadGrounded: Boolean = false

    var elapsedTime: Float = 0f
        private set
    var bgScroll: Float = 0f
        private set
    var groundScroll: Float = 0f
        private set
    private var hitstopTimer: Float = 0f
    var shakeTimer: Float = 0f
        private set
    var shakeIntensity: Float = 0f
        private set
    var flashAlpha: Float = 0f
        private set
    private var flapBufferTimer: Float = 0f
    var skyBlend: Float = 0f
        private set
    var scorePopTimer: Float = 0f
        private set

    val pipes = ArrayList<PipePair>(6)
    val clouds = ArrayList<CloudItem>(8)
    val stars = ArrayList<StarItem>(55)
    val particles = ParticlePool(128)
    val popups = Array(16) { FloatingPopup() }
    private var popupCursor = 0

    init {
        for (i in 0 until 55) {
            stars.add(
                StarItem(
                    nx = ((i * 73 + 19) % 100) / 100f,
                    ny = ((i * 41 + 7) % 62) / 100f,
                    radius = 1f + (i % 3) * 0.65f,
                    phase = i * 0.9f
                )
            )
        }
        initClouds()
    }

    private fun loadSkin(): BirdSkin {
        val name = prefs.getString(KEY_SKIN, BirdSkin.SUNBURST.name) ?: BirdSkin.SUNBURST.name
        return runCatching { BirdSkin.valueOf(name) }.getOrDefault(BirdSkin.SUNBURST)
    }

    fun selectSkin(next: BirdSkin) {
        skin = next
        prefs.edit().putString(KEY_SKIN, next.name).apply()
        sound.playClick()
        haptics.playFlap()
    }

    fun setViewportSize(widthPx: Int, heightPx: Int, safeTopPx: Int = 0) {
        if (widthPx <= 0 || heightPx <= 0) return
        val scale = heightPx.toFloat() / WORLD_HEIGHT
        worldWidth = WORLD_HEIGHT * (widthPx.toFloat() / heightPx.toFloat())
        safeTopWorld = max(18f, safeTopPx / scale + 12f)
        birdX = max(112f, min(worldWidth * 0.28f, 340f))
        if (clouds.isEmpty()) {
            initClouds()
        }
    }

    private fun initClouds() {
        clouds.clear()
        val count = max(6, (worldWidth / 220f).toInt())
        for (i in 0 until count) {
            clouds.add(
                CloudItem(
                    x = (i.toFloat() / count) * (worldWidth + 280f) - 100f,
                    y = 85f + ((i * 67) % 210),
                    scale = 0.72f + (i % 4) * 0.20f,
                    speed = 18f + (i % 3) * 9f,
                    alpha = 0.45f + (i % 2) * 0.18f
                )
            )
        }
    }

    fun beginFromTitle() {
        sound.playClick()
        resetWorld(GameState.READY)
    }

    fun restart() {
        sound.playClick()
        resetWorld(GameState.READY)
    }

    fun returnToTitle() {
        sound.playClick()
        resetWorld(GameState.TITLE_MENU)
    }

    fun togglePause() {
        when (state) {
            GameState.PLAYING -> {
                state = GameState.PAUSED
                sound.playClick()
            }
            GameState.PAUSED -> {
                state = GameState.PLAYING
                sound.playClick()
            }
            else -> Unit
        }
    }

    fun pauseIfPlaying() {
        if (state == GameState.PLAYING) {
            state = GameState.PAUSED
        }
    }

    fun triggerFlap() {
        when (state) {
            GameState.READY -> {
                state = GameState.PLAYING
                spawnInitialPipes()
                executeFlap()
            }
            GameState.PLAYING -> {
                flapBufferTimer = 0.085f
            }
            else -> Unit
        }
    }

    private fun executeFlap() {
        birdVy = FLAP_VELOCITY
        wingPhase = (PI * 0.25).toFloat()
        squashX = 1.24f
        squashY = 0.78f
        flapBufferTimer = 0f
        sound.playFlap()
        haptics.playFlap()
        particles.spawnFeatherBurst(birdX - 10f, birdY + 6f, 5)
    }

    private fun resetWorld(targetState: GameState) {
        state = targetState
        score = 0
        ringsCollected = 0
        isNewBest = false
        skyBlend = 0f
        birdY = PLAYABLE_HEIGHT * 0.44f
        birdVy = 0f
        birdAngle = 0f
        squashX = 1f
        squashY = 1f
        deadGrounded = false
        hitstopTimer = 0f
        shakeTimer = 0f
        flashAlpha = 0f
        flapBufferTimer = 0f
        scorePopTimer = 0f
        pipes.clear()
        particles.clear()
        for (p in popups) p.active = false
    }

    private fun getCurrentScrollSpeed(): Float {
        val t = min(score / 55f, 1f)
        return 242f + (368f - 242f) * t
    }

    private fun getCurrentGapHeight(): Float {
        val t = min(score / 50f, 1f)
        return 188f + (148f - 188f) * t
    }

    private fun spawnInitialPipes() {
        pipes.clear()
        val firstX = max(birdX + 410f, worldWidth * 0.85f)
        val needed = ((worldWidth + 420f - firstX) / PIPE_SPACING).toInt().coerceAtLeast(3) + 2
        for (i in 0 until needed) {
            val pair = PipePair()
            configurePipe(pair, firstX + i * PIPE_SPACING, i)
            pipes.add(pair)
        }
    }

    private fun configurePipe(pipe: PipePair, x: Float, indexHint: Int) {
        val gapHeight = getCurrentGapHeight()
        val minCenter = 118f + gapHeight * 0.5f
        val maxCenter = PLAYABLE_HEIGHT - 118f - gapHeight * 0.5f
        val gapY = minCenter + Random.nextFloat() * max(40f, maxCenter - minCenter)
        val allowMotion = score >= 15 && Random.nextFloat() < min(0.45f, (score - 12) * 0.03f)
        val hasRing = (indexHint % 3 == 2) || (score >= 3 && Random.nextFloat() < 0.34f)

        pipe.x = x
        pipe.gapY = gapY
        pipe.baseGapY = gapY
        pipe.gapHeight = gapHeight
        pipe.oscillationAmp = if (allowMotion) 24f + Random.nextFloat() * 18f else 0f
        pipe.oscillationSpeed = if (allowMotion) 1.5f + Random.nextFloat() * 0.8f else 0f
        pipe.oscillationPhase = Random.nextFloat() * (2f * PI.toFloat())
        pipe.passed = false
        pipe.hasRing = hasRing
        pipe.ringCollected = false
        pipe.ringOffsetY = (Random.nextFloat() - 0.5f) * (gapHeight * 0.32f)
    }

    private fun spawnPopup(x: Float, y: Float, text: String, color: Int) {
        val p = popups[popupCursor]
        popupCursor = (popupCursor + 1) % popups.size
        p.active = true
        p.x = x
        p.y = y
        p.vy = -54f
        p.text = text
        p.color = color
        p.life = 0.72f
        p.maxLife = 0.72f
    }

    fun update(rawDt: Float) {
        if (state == GameState.PAUSED) return
        val dt = rawDt.coerceIn(0f, 0.05f)

        if (hitstopTimer > 0f) {
            hitstopTimer = max(0f, hitstopTimer - dt)
            flashAlpha = max(0f, flashAlpha - dt * 3.2f)
            return
        }

        elapsedTime += dt
        flashAlpha = max(0f, flashAlpha - dt * 2.8f)
        scorePopTimer = max(0f, scorePopTimer - dt)
        if (shakeTimer > 0f) {
            shakeTimer = max(0f, shakeTimer - dt)
        }

        squashX += (1f - squashX) * min(1f, dt * 14f)
        squashY += (1f - squashY) * min(1f, dt * 14f)

        blinkTimer -= dt
        if (blinkTimer <= 0f) {
            if (isBlinking) {
                isBlinking = false
                blinkTimer = 2.2f + Random.nextFloat() * 2.8f
            } else {
                isBlinking = true
                blinkTimer = 0.11f
            }
        }

        val targetSky = (score / 25).toFloat()
        skyBlend += (targetSky - skyBlend) * min(1f, dt * 0.55f)

        val worldSpeed = if (state == GameState.GAME_OVER) 0f else getCurrentScrollSpeed()
        if (state != GameState.GAME_OVER) {
            val bgStep = if (state == GameState.PLAYING) worldSpeed * 0.16f else 26f
            bgScroll += bgStep * dt
        }

        for (c in clouds) {
            c.x -= (c.speed + worldSpeed * 0.08f) * dt
            if (c.x < -220f) {
                c.x = worldWidth + 200f + Random.nextFloat() * 120f
                c.y = 75f + Random.nextFloat() * 215f
            }
        }

        particles.update(dt)

        for (pop in popups) {
            if (!pop.active) continue
            pop.life -= dt
            if (pop.life <= 0f) {
                pop.active = false
                continue
            }
            pop.y += pop.vy * dt
            pop.vy *= 0.96f
        }

        if (state == GameState.TITLE_MENU || state == GameState.READY) {
            groundScroll += 165f * dt
            wingPhase += dt * 10f
            val idleCenter = if (state == GameState.TITLE_MENU) PLAYABLE_HEIGHT * 0.36f else PLAYABLE_HEIGHT * 0.44f
            birdY = idleCenter + sin(elapsedTime * 3.8f) * 11f
            birdAngle = sin(elapsedTime * 3.8f - 0.5f) * 0.08f
            return
        }

        if (state == GameState.PLAYING) {
            if (flapBufferTimer > 0f) {
                flapBufferTimer = max(0f, flapBufferTimer - dt)
                executeFlap()
            }

            groundScroll += worldSpeed * dt
            birdVy = min(MAX_FALL_SPEED, birdVy + GRAVITY * dt)
            birdY += birdVy * dt

            val wingRate = if (birdVy < 0f) 22f else 9f
            wingPhase += dt * wingRate

            val targetAngle = if (birdVy < 110f) {
                -0.44f
            } else {
                min(PI.toFloat() * 0.46f, ((birdVy - 110f) / (MAX_FALL_SPEED - 110f)) * 1.45f)
            }
            birdAngle += (targetAngle - birdAngle) * min(1f, dt * if (birdVy < 0f) 16f else 7.5f)

            if (birdY < BIRD_RADIUS + 4f) {
                birdY = BIRD_RADIUS + 4f
                if (birdVy < 0f) birdVy = 0f
            }

            if (birdY + HITBOX_RADIUS >= PLAYABLE_HEIGHT) {
                birdY = PLAYABLE_HEIGHT - HITBOX_RADIUS
                triggerGameOver(hitGround = true)
                return
            }

            var rightmostX = Float.NEGATIVE_INFINITY
            for (pipe in pipes) {
                pipe.x -= worldSpeed * dt
                if (pipe.oscillationAmp > 0f) {
                    pipe.oscillationPhase += pipe.oscillationSpeed * dt
                    pipe.gapY = pipe.baseGapY + sin(pipe.oscillationPhase) * pipe.oscillationAmp
                }
                if (pipe.x > rightmostX) rightmostX = pipe.x
            }

            for (i in pipes.indices) {
                val pipe = pipes[i]
                if (pipe.x + pipe.width + 30f < 0f) {
                    configurePipe(pipe, rightmostX + PIPE_SPACING, i)
                    rightmostX = pipe.x
                }
            }

            for (pipe in pipes) {
                val pipeCenter = pipe.x + pipe.width * 0.5f

                if (pipe.hasRing && !pipe.ringCollected) {
                    val ringY = pipe.gapY + pipe.ringOffsetY
                    val dx = birdX - pipeCenter
                    val dy = birdY - ringY
                    if (dx * dx + dy * dy <= 34f * 34f) {
                        pipe.ringCollected = true
                        ringsCollected += 1
                        incrementScore(2)
                        sound.playRingBonus()
                        haptics.playScore()
                        particles.spawnScoreSparks(pipeCenter, ringY)
                        spawnPopup(pipeCenter, ringY - 26f, "+2 RING", Color.rgb(253, 224, 71))
                    }
                }

                if (!pipe.passed && pipeCenter < birdX) {
                    pipe.passed = true
                    incrementScore(1)
                    sound.playScore(score)
                    haptics.playScore()
                    particles.spawnScoreSparks(birdX + 12f, birdY - 12f)
                    spawnPopup(birdX + 10f, birdY - 34f, "+1", Color.WHITE)
                }

                if (checkPipeCollision(pipe)) {
                    triggerGameOver(hitGround = false)
                    return
                }
            }
            return
        }

        if (state == GameState.GAME_OVER && !deadGrounded) {
            birdVy = min(MAX_FALL_SPEED, birdVy + GRAVITY * dt)
            birdY += birdVy * dt
            birdAngle = min(PI.toFloat() * 0.5f, birdAngle + dt * 5.2f)
            if (birdY + HITBOX_RADIUS >= PLAYABLE_HEIGHT) {
                birdY = PLAYABLE_HEIGHT - HITBOX_RADIUS
                deadGrounded = true
            }
        }
    }

    private fun incrementScore(points: Int) {
        score += points
        scorePopTimer = 0.22f
        if (score > bestScore) {
            bestScore = score
            isNewBest = true
            prefs.edit().putInt(KEY_BEST_SCORE, bestScore).apply()
        }
    }

    private fun checkPipeCollision(pipe: PipePair): Boolean {
        val gapTop = pipe.gapY - pipe.gapHeight * 0.5f
        val gapBottom = pipe.gapY + pipe.gapHeight * 0.5f

        if (circleIntersectsRect(birdX, birdY, HITBOX_RADIUS, pipe.x, -400f, pipe.width, gapTop + 400f)) return true
        if (circleIntersectsRect(
                birdX, birdY, HITBOX_RADIUS,
                pipe.x - PIPE_COLLAR_OVERHANG, gapTop - PIPE_COLLAR_HEIGHT,
                pipe.width + PIPE_COLLAR_OVERHANG * 2f, PIPE_COLLAR_HEIGHT
            )
        ) return true

        if (circleIntersectsRect(birdX, birdY, HITBOX_RADIUS, pipe.x, gapBottom, pipe.width, PLAYABLE_HEIGHT - gapBottom)) return true
        if (circleIntersectsRect(
                birdX, birdY, HITBOX_RADIUS,
                pipe.x - PIPE_COLLAR_OVERHANG, gapBottom,
                pipe.width + PIPE_COLLAR_OVERHANG * 2f, PIPE_COLLAR_HEIGHT
            )
        ) return true

        return false
    }

    private fun circleIntersectsRect(
        cx: Float, cy: Float, r: Float,
        rx: Float, ry: Float, rw: Float, rh: Float
    ): Boolean {
        val closestX = max(rx, min(cx, rx + rw))
        val closestY = max(ry, min(cy, ry + rh))
        val dx = cx - closestX
        val dy = cy - closestY
        return dx * dx + dy * dy < r * r
    }

    private fun triggerGameOver(hitGround: Boolean) {
        state = GameState.GAME_OVER
        deadGrounded = hitGround
        birdVy = if (hitGround) 0f else -180f
        hitstopTimer = 0.055f
        shakeTimer = 0.28f
        shakeIntensity = 12f
        flashAlpha = 0.65f
        sound.playHit()
        haptics.playCrash()
        particles.spawnCrashBurst(birdX, birdY)
    }
}
