package com.floppywing.game.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ParticleKind {
    FEATHER,
    SPARK,
    DUST
}

class Particle(
    var active: Boolean = false,
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var size: Float = 4f,
    var life: Float = 0f,
    var maxLife: Float = 1f,
    var rotation: Float = 0f,
    var vRot: Float = 0f,
    var color: Int = 0xFFFFFFFF.toInt(),
    var kind: ParticleKind = ParticleKind.FEATHER
)

/**
 * Zero-allocation pre-allocated particle ring buffer for smooth 60-120 FPS gameplay.
 */
class ParticlePool(capacity: Int = 128) {
    val items = Array(capacity) { Particle() }
    private var cursor = 0

    private val sunburstFeathers = intArrayOf(
        0xFFFFF7D6.toInt(),
        0xFFFDE047.toInt(),
        0xFFF59E0B.toInt(),
        0xFFFFFFFF.toInt()
    )

    private val cobaltFeathers = intArrayOf(
        0xFFE0F2FE.toInt(),
        0xFF7DD3FC.toInt(),
        0xFF38BDF8.toInt(),
        0xFFFFFFFF.toInt()
    )

    private val scarletFeathers = intArrayOf(
        0xFFFEE2E2.toInt(),
        0xFFFCA5A5.toInt(),
        0xFFF87171.toInt(),
        0xFFFFFFFF.toInt()
    )

    private val sparkColors = intArrayOf(
        0xFFFDE047.toInt(),
        0xFFFEF08A.toInt(),
        0xFF38BDF8.toInt(),
        0xFFFFFFFF.toInt()
    )

    private fun featherPaletteFor(skin: BirdSkin): IntArray = when (skin) {
        BirdSkin.SUNBURST -> sunburstFeathers
        BirdSkin.COBALT -> cobaltFeathers
        BirdSkin.SCARLET -> scarletFeathers
    }

    fun clear() {
        for (p in items) {
            p.active = false
        }
    }

    fun update(dt: Float) {
        for (p in items) {
            if (!p.active) continue
            p.life -= dt
            if (p.life <= 0f) {
                p.active = false
                continue
            }
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.vy += (if (p.kind == ParticleKind.FEATHER) 220f else 480f) * dt
            p.rotation += p.vRot * dt
        }
    }

    fun spawnFeatherBurst(x: Float, y: Float, count: Int, skin: BirdSkin = BirdSkin.SUNBURST) {
        val colors = featherPaletteFor(skin)
        for (i in 0 until count) {
            spawn(
                x = x + (Random.nextFloat() - 0.5f) * 10f,
                y = y + (Random.nextFloat() - 0.5f) * 10f,
                vx = -70f - Random.nextFloat() * 110f,
                vy = 40f + Random.nextFloat() * 120f,
                size = 4f + Random.nextFloat() * 4f,
                maxLife = 0.38f + Random.nextFloat() * 0.25f,
                color = colors[i % colors.size],
                kind = ParticleKind.FEATHER
            )
        }
    }

    fun spawnScoreSparks(x: Float, y: Float) {
        for (i in 0 until 14) {
            val angle = (i / 14f) * (2f * PI.toFloat()) + Random.nextFloat() * 0.3f
            val speed = 90f + Random.nextFloat() * 150f
            spawn(
                x = x,
                y = y,
                vx = cos(angle) * speed,
                vy = sin(angle) * speed - 30f,
                size = 3.5f + Random.nextFloat() * 3.5f,
                maxLife = 0.45f + Random.nextFloat() * 0.25f,
                color = sparkColors[i % sparkColors.size],
                kind = ParticleKind.SPARK
            )
        }
    }

    fun spawnCrashBurst(x: Float, y: Float, skin: BirdSkin = BirdSkin.SUNBURST) {
        val colors = featherPaletteFor(skin)
        for (i in 0 until 24) {
            val angle = Random.nextFloat() * (2f * PI.toFloat())
            val speed = 70f + Random.nextFloat() * 250f
            spawn(
                x = x,
                y = y,
                vx = cos(angle) * speed,
                vy = sin(angle) * speed - 60f,
                size = 4.5f + Random.nextFloat() * 5f,
                maxLife = 0.45f + Random.nextFloat() * 0.35f,
                color = colors[i % colors.size],
                kind = if (i % 2 == 0) ParticleKind.DUST else ParticleKind.FEATHER
            )
        }
    }

    private fun spawn(
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        size: Float,
        maxLife: Float,
        color: Int,
        kind: ParticleKind
    ) {
        val p = items[cursor]
        cursor = (cursor + 1) % items.size
        p.active = true
        p.x = x
        p.y = y
        p.vx = vx
        p.vy = vy
        p.size = size
        p.life = maxLife
        p.maxLife = maxLife
        p.rotation = Random.nextFloat() * (2f * PI.toFloat())
        p.vRot = (Random.nextFloat() - 0.5f) * 9f
        p.color = color
        p.kind = kind
    }
}
