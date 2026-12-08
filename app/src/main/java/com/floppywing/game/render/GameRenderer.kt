package com.floppywing.game.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.floppywing.game.R
import com.floppywing.game.engine.BirdSkin
import com.floppywing.game.engine.GameEngine
import com.floppywing.game.engine.GameState
import com.floppywing.game.engine.MedalTier
import com.floppywing.game.engine.ParticleKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hardware-accelerated HD Canvas renderer with synchronized biome transitions across
 * sky backdrops, carved monolith pillars, and ground materials, using pre-baked Bitmap caches.
 */
class GameRenderer(context: Context) {

    private companion object {
        /** A ground strip is drawn barely wider than its height, so a 640 px copy is already oversampled. */
        const val GROUND_TEXTURE_WIDTH = 640

        /** The ground art's top band is sky above its surface; the strip is cropped past it. */
        const val GROUND_TRIM_TOP = 0.055f

        /** Width of one ground tile as a multiple of the walkway height, so the art keeps its shape. */
        const val GROUND_TILE_ASPECT = 1.6f
    }

    private class BiomePalette(
        val skyMid: Int,
        val pillarEdgeDark: Int,
        val pillarMid: Int,
        val pillarHighlight: Int,
        val pillarShadow: Int,
        val pillarTrim: Int,
        val capDark: Int,
        val capMid: Int,
        val capHighlight: Int,
        val runeColor: Int,
        val outlineColor: Int
    )

    private val palettes = arrayOf(
        // 0: Meadows
        BiomePalette(
            skyMid = Color.rgb(134, 218, 242),
            pillarEdgeDark = Color.rgb(88, 70, 50),
            pillarMid = Color.rgb(222, 198, 160),
            pillarHighlight = Color.rgb(249, 240, 218),
            pillarShadow = Color.rgb(162, 136, 100),
            pillarTrim = Color.rgb(22, 163, 74),
            capDark = Color.rgb(72, 46, 22),
            capMid = Color.rgb(217, 119, 6),
            capHighlight = Color.rgb(251, 191, 36),
            runeColor = Color.rgb(52, 211, 153),
            outlineColor = Color.rgb(42, 30, 18)
        ),
        // 1: Mountains
        BiomePalette(
            skyMid = Color.rgb(142, 184, 224),
            pillarEdgeDark = Color.rgb(44, 56, 76),
            pillarMid = Color.rgb(148, 168, 192),
            pillarHighlight = Color.rgb(220, 232, 246),
            pillarShadow = Color.rgb(96, 116, 140),
            pillarTrim = Color.rgb(59, 130, 246),
            capDark = Color.rgb(30, 41, 59),
            capMid = Color.rgb(71, 85, 105),
            capHighlight = Color.rgb(191, 219, 254),
            runeColor = Color.rgb(56, 189, 248),
            outlineColor = Color.rgb(20, 30, 48)
        ),
        // 2: Deserts
        BiomePalette(
            skyMid = Color.rgb(236, 154, 118),
            pillarEdgeDark = Color.rgb(88, 36, 24),
            pillarMid = Color.rgb(214, 122, 82),
            pillarHighlight = Color.rgb(248, 178, 136),
            pillarShadow = Color.rgb(160, 76, 48),
            pillarTrim = Color.rgb(217, 119, 6),
            capDark = Color.rgb(68, 24, 14),
            capMid = Color.rgb(194, 65, 12),
            capHighlight = Color.rgb(251, 146, 60),
            runeColor = Color.rgb(253, 224, 71),
            outlineColor = Color.rgb(52, 20, 12)
        ),
        // 3: Iceland
        BiomePalette(
            skyMid = Color.rgb(22, 86, 104),
            pillarEdgeDark = Color.rgb(15, 23, 42),
            pillarMid = Color.rgb(76, 98, 122),
            pillarHighlight = Color.rgb(168, 198, 222),
            pillarShadow = Color.rgb(42, 58, 82),
            pillarTrim = Color.rgb(45, 212, 191),
            capDark = Color.rgb(15, 23, 42),
            capMid = Color.rgb(100, 124, 148),
            capHighlight = Color.rgb(224, 242, 254),
            runeColor = Color.rgb(52, 211, 153),
            outlineColor = Color.rgb(10, 18, 34)
        )
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val textStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    /** Cached face gradient for the round HUD buttons, so drawing allocates nothing. */
    private val chipFaceShader = LinearGradient(
        0f, 0f, 0f, 44f,
        intArrayOf(Color.rgb(71, 85, 105), Color.rgb(30, 41, 59), Color.rgb(15, 23, 42)),
        floatArrayOf(0f, 0.42f, 1f),
        Shader.TileMode.CLAMP
    )

    /**
     * One shading pass for the whole ground wall: a lit lip, a contact shadow under it, then a falloff
     * into depth. A single multi-stop gradient keeps it free of the banding that stacked overlays leave.
     */
    private val groundShadeShader = LinearGradient(
        0f, GameEngine.PLAYABLE_HEIGHT, 0f, GameEngine.WORLD_HEIGHT + 4f,
        intArrayOf(
            Color.argb(104, 255, 240, 200),
            Color.TRANSPARENT,
            Color.argb(138, 6, 9, 14),
            Color.argb(40, 6, 9, 14),
            Color.argb(168, 6, 9, 14)
        ),
        floatArrayOf(0f, 0.055f, 0.20f, 0.52f, 1f),
        Shader.TileMode.CLAMP
    )

    private val workPath = Path()
    private val birdTorsoPath = Path()
    private val birdWingPath = Path()
    private val birdFarWingPath = Path()
    private val workRect = RectF()
    private val srcRect = Rect()

    // Original HD raster assets (4 biomes + monolith stone), made to wrap without a seam
    private val skyMeadowsBmp: Bitmap? = decodeSafe(context, R.drawable.biome_meadows_sky)?.let { makeSeamlessTile(it) }
    private val skyMountainsBmp: Bitmap? = decodeSafe(context, R.drawable.biome_mountains_sky)?.let { makeSeamlessTile(it) }
    private val skyDesertsBmp: Bitmap? = decodeSafe(context, R.drawable.biome_deserts_sky)?.let { makeSeamlessTile(it) }
    private val skyIcelandBmp: Bitmap? = decodeSafe(context, R.drawable.biome_iceland_sky)?.let { makeSeamlessTile(it) }
    private val pillarStoneBmp: Bitmap? = decodeSafe(context, R.drawable.pillar_stone_copper)
    private val groundMeadowsBmp: Bitmap? = decodeSafe(context, R.drawable.valley_ground_grass, GROUND_TEXTURE_WIDTH)
        ?.let { makeSeamlessTile(it) }
    private val groundMountainsBmp: Bitmap? = decodeSafe(context, R.drawable.mountains_ground_stone, GROUND_TEXTURE_WIDTH)
        ?.let { makeSeamlessTile(it) }
    private val groundDesertsBmp: Bitmap? = decodeSafe(context, R.drawable.canyon_ground_terracotta, GROUND_TEXTURE_WIDTH)
        ?.let { makeSeamlessTile(it) }
    private val groundIcelandBmp: Bitmap? = decodeSafe(context, R.drawable.aurora_ground_frost, GROUND_TEXTURE_WIDTH)
        ?.let { makeSeamlessTile(it) }

    // Hoisted per-frame lookups, so drawing allocates nothing
    private val skyBitmaps = arrayOf(skyMeadowsBmp, skyMountainsBmp, skyDesertsBmp, skyIcelandBmp)
    private val groundBitmaps = arrayOf(groundMeadowsBmp, groundMountainsBmp, groundDesertsBmp, groundIcelandBmp)
    private var cachedScore = -1
    private var cachedScoreText = "0"
    private var cachedBest = -1
    private var cachedBestText = "0"
    private var released = false

    // Pre-baked per-biome pillar shaft, top/bottom sculpted capitals & plinth Bitmaps (zero per-frame Shader allocations)
    private val shaftBitmaps = Array(palettes.size) { i -> bakeMonolithShaftBitmap(palettes[i]) }
    private val capitalTopBitmaps = Array(palettes.size) { i -> bakeMonolithCapitalBitmap(palettes[i], isTop = true) }
    private val capitalBottomBitmaps = Array(palettes.size) { i -> bakeMonolithCapitalBitmap(palettes[i], isTop = false) }
    private val plinthBitmaps = Array(palettes.size) { i -> bakeMonolithPlinthBitmap(palettes[i]) }

    private var cachedBirdSkin: BirdSkin? = null
    private var cachedBirdBodyShader: RadialGradient? = null
    private var cachedBirdWingShader: LinearGradient? = null
    private var cachedBirdFarWingShader: LinearGradient? = null
    private var cachedBirdTailShader: LinearGradient? = null
    private var cachedBirdCrestShader: LinearGradient? = null
    private var cachedBirdBellyShader: RadialGradient? = null
    private var cachedBirdIrisShader: RadialGradient? = null
    private var cachedBeakUpperShader: LinearGradient? = null
    private var cachedBeakLowerShader: LinearGradient? = null

    val startButtonRect = RectF()
    val pauseButtonRect = RectF()
    val muteButtonRect = RectF()
    val hapticButtonRect = RectF()
    val resumeButtonRect = RectF()
    val restartButtonRect = RectF()
    val homeButtonRect = RectF()
    val skinRects = Array(BirdSkin.entries.size) { RectF() }

    private fun decodeSafe(context: Context, resId: Int, maxWidth: Int = Int.MAX_VALUE): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, bounds)

        // A ground strip is drawn only about 130 world pixels wide, so its HD source is downscaled
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxWidth && sampleSize < 8) {
            sampleSize *= 2
        }

        BitmapFactory.decodeResource(
            context.resources,
            resId,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }.getOrNull()

    /**
     * Blends a backdrop's left edge over its right edge, so copies laid side by side meet with a soft
     * gradient instead of a visible vertical line, including while two biomes cross-fade.
     */
    private fun makeSeamlessTile(src: Bitmap): Bitmap = runCatching {
        val w = src.width
        val h = src.height
        val blend = (w / 6).coerceIn(8, w / 2)

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val resultCanvas = Canvas(result)
        resultCanvas.drawBitmap(src, 0f, 0f, null)

        val band = Bitmap.createBitmap(blend, h, Bitmap.Config.ARGB_8888)
        val bandCanvas = Canvas(band)
        bandCanvas.drawBitmap(src, Rect(0, 0, blend, h), Rect(0, 0, blend, h), null)
        val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, blend.toFloat(), 0f,
                intArrayOf(Color.TRANSPARENT, Color.BLACK), null, Shader.TileMode.CLAMP
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        bandCanvas.drawRect(0f, 0f, blend.toFloat(), h.toFloat(), fade)

        resultCanvas.drawBitmap(band, (w - blend).toFloat(), 0f, null)
        band.recycle()
        src.recycle()
        result
    }.getOrElse { src }

    private fun buildChamferedPath(x: Float, y: Float, w: Float, h: Float, c: Float): Path {
        return Path().apply {
            moveTo(x + c, y)
            lineTo(x + w - c, y)
            lineTo(x + w, y + c)
            lineTo(x + w, y + h - c)
            lineTo(x + w - c, y + h)
            lineTo(x + c, y + h)
            lineTo(x, y + h - c)
            lineTo(x, y + c)
            close()
        }
    }

    private fun bakeMonolithShaftBitmap(pal: BiomePalette): Bitmap {
        val w = GameEngine.PIPE_WIDTH.toInt()
        val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val colors = intArrayOf(
            pal.pillarEdgeDark,
            pal.pillarMid,
            pal.pillarHighlight,
            pal.pillarShadow,
            pal.pillarEdgeDark
        )
        val stops = floatArrayOf(0f, 0.18f, 0.34f, 0.68f, 1f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, colors, stops, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null

        // The prebuilt stone texture takes the biome's own colour, so the whole pillar shifts with it
        pillarStoneBmp?.let { tex ->
            p.alpha = 190
            p.colorFilter = PorterDuffColorFilter(pal.pillarMid, PorterDuff.Mode.MULTIPLY)
            p.shader = BitmapShader(tex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            p.colorFilter = null
            p.alpha = 255
        }

        // Metallic trim inlays & catchlight
        p.color = Color.argb(185, Color.red(pal.pillarTrim), Color.green(pal.pillarTrim), Color.blue(pal.pillarTrim))
        c.drawRect(4f, 0f, 8f, h.toFloat(), p)
        c.drawRect(w - 8f, 0f, w - 4f, h.toFloat(), p)

        p.color = Color.argb(64, 255, 255, 255)
        c.drawRect(10f, 0f, 12.5f, h.toFloat(), p)

        p.color = pal.outlineColor
        c.drawRect(0f, 0f, 2.5f, h.toFloat(), p)
        c.drawRect(w - 2.5f, 0f, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    private fun bakeMonolithCapitalBitmap(pal: BiomePalette, isTop: Boolean): Bitmap {
        val w = (GameEngine.PIPE_WIDTH + GameEngine.PIPE_COLLAR_OVERHANG * 2f).toInt()
        val h = GameEngine.PIPE_COLLAR_HEIGHT.toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val neckH = 8f
        val lipH = 7f
        val crownH = h - neckH - lipH
        val neckY = if (isTop) 0f else lipH + crownH
        val crownY = if (isTop) neckH else lipH
        val lipY = if (isTop) neckH + crownH else 0f

        // 1. Stepped necking astragal collar
        val neckLeft = GameEngine.PIPE_COLLAR_OVERHANG - 4f
        val neckRight = w - GameEngine.PIPE_COLLAR_OVERHANG + 4f
        val neckPath = buildChamferedPath(neckLeft, neckY + 0.5f, neckRight - neckLeft, neckH - 1f, 2.5f)
        p.shader = LinearGradient(
            neckLeft, 0f, neckRight, 0f,
            intArrayOf(pal.pillarEdgeDark, pal.pillarTrim, pal.pillarHighlight, pal.pillarTrim, pal.pillarEdgeDark),
            floatArrayOf(0f, 0.25f, 0.4f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(neckPath, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = pal.outlineColor
        c.drawPath(neckPath, p)

        // 2. Main chamfered octagonal crown
        val crownPath = buildChamferedPath(1.5f, crownY + 0.5f, w - 3f, crownH - 1f, 5f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(pal.capDark, pal.capMid, pal.capHighlight, pal.capMid, pal.capDark),
            floatArrayOf(0f, 0.20f, 0.35f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(crownPath, p)
        p.shader = null

        p.color = Color.argb(96, 255, 255, 255)
        c.drawRect(7f, crownY + 1.8f, w - 7f, crownY + 3.8f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.4f
        p.color = pal.outlineColor
        c.drawPath(crownPath, p)

        // 3. Recessed medallion plaque + filigree wings + faceted rune gem
        val plaqueW = w - 26f
        val plaqueH = 16f
        val plaqueX = 13f
        val plaqueY = crownY + (crownH - plaqueH) * 0.5f
        val plaquePath = buildChamferedPath(plaqueX, plaqueY, plaqueW, plaqueH, 3.5f)

        p.style = Paint.Style.FILL
        p.color = Color.rgb(15, 23, 42)
        c.drawPath(plaquePath, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.2f
        p.color = pal.capHighlight
        c.drawPath(plaquePath, p)

        val cx = w * 0.5f
        val cy = crownY + crownH * 0.5f
        p.style = Paint.Style.FILL
        p.color = pal.pillarTrim
        c.drawRect(plaqueX + 6f, cy - 1.5f, cx - 11f, cy + 1.5f, p)
        c.drawRect(cx + 11f, cy - 1.5f, plaqueX + plaqueW - 6f, cy + 1.5f, p)

        p.shader = RadialGradient(
            cx, cy, 14f,
            Color.argb(145, Color.red(pal.runeColor), Color.green(pal.runeColor), Color.blue(pal.runeColor)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, 14f, p)
        p.shader = null

        val gem = Path().apply {
            moveTo(cx, cy - 6.5f)
            lineTo(cx + 9.5f, cy)
            lineTo(cx, cy + 6.5f)
            lineTo(cx - 9.5f, cy)
            close()
        }
        p.color = pal.runeColor
        c.drawPath(gem, p)

        val gemHi = Path().apply {
            moveTo(cx, cy - 6.5f)
            lineTo(cx, cy)
            lineTo(cx - 9.5f, cy)
            close()
        }
        p.color = Color.argb(148, 255, 255, 255)
        c.drawPath(gemHi, p)

        val gemLo = Path().apply {
            moveTo(cx + 9.5f, cy)
            lineTo(cx, cy + 6.5f)
            lineTo(cx, cy)
            close()
        }
        p.color = Color.argb(72, 15, 23, 42)
        c.drawPath(gemLo, p)

        p.color = Color.rgb(254, 243, 199)
        c.drawCircle(7f, crownY + 6f, 1.7f, p)
        c.drawCircle(w - 7f, crownY + 6f, 1.7f, p)
        c.drawCircle(7f, crownY + crownH - 6f, 1.7f, p)
        c.drawCircle(w - 7f, crownY + crownH - 6f, 1.7f, p)

        // 4. Stepped gap-facing mouth lip cornice
        val lipLeft = GameEngine.PIPE_COLLAR_OVERHANG - 6f
        val lipRight = w - GameEngine.PIPE_COLLAR_OVERHANG + 6f
        val lipPath = buildChamferedPath(lipLeft, lipY + 0.5f, lipRight - lipLeft, lipH - 1f, 2.5f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            lipLeft, 0f, lipRight, 0f,
            intArrayOf(pal.pillarEdgeDark, pal.pillarMid, pal.pillarHighlight, pal.pillarShadow, pal.pillarEdgeDark),
            floatArrayOf(0f, 0.22f, 0.36f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(lipPath, p)
        p.shader = null

        p.color = Color.argb(108, 255, 255, 255)
        c.drawRect(lipLeft + 5f, lipY + 1.5f, lipRight - 5f, lipY + 3.2f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = pal.outlineColor
        c.drawPath(lipPath, p)
        return bmp
    }

    private fun bakeMonolithPlinthBitmap(pal: BiomePalette): Bitmap {
        val w = (GameEngine.PIPE_WIDTH + 16f).toInt()
        val h = 24
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Torus molding collar
        val collarPath = buildChamferedPath(4f, 1f, w - 8f, 7f, 2.5f)
        p.style = Paint.Style.FILL
        p.color = pal.pillarTrim
        c.drawPath(collarPath, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = pal.outlineColor
        c.drawPath(collarPath, p)

        // Chamfered pedestal block
        val basePath = buildChamferedPath(1.5f, 7f, w - 3f, 15.5f, 4f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(pal.capDark, pal.capMid, pal.capHighlight, pal.capMid, pal.capDark),
            floatArrayOf(0f, 0.22f, 0.36f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(basePath, p)
        p.shader = null

        p.color = Color.argb(90, 255, 255, 255)
        c.drawRect(6f, 9f, w - 6f, 11f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f
        p.color = pal.outlineColor
        c.drawPath(basePath, p)
        return bmp
    }

    fun release() {
        if (released) return
        released = true
        skyMeadowsBmp?.recycle()
        skyMountainsBmp?.recycle()
        skyDesertsBmp?.recycle()
        skyIcelandBmp?.recycle()
        pillarStoneBmp?.recycle()
        groundMeadowsBmp?.recycle()
        groundMountainsBmp?.recycle()
        groundDesertsBmp?.recycle()
        groundIcelandBmp?.recycle()
        for (bmp in shaftBitmaps) bmp.recycle()
        for (bmp in capitalTopBitmaps) bmp.recycle()
        for (bmp in capitalBottomBitmaps) bmp.recycle()
        for (bmp in plinthBitmaps) bmp.recycle()
    }

    fun render(canvas: Canvas, engine: GameEngine, viewWidth: Int, viewHeight: Int) {
        if (released || viewWidth <= 0 || viewHeight <= 0) return

        val scale = viewHeight.toFloat() / GameEngine.WORLD_HEIGHT
        val worldW = engine.worldWidth

        canvas.save()
        canvas.scale(scale, scale)

        if (engine.shakeTimer > 0f) {
            val mag = engine.shakeIntensity * (engine.shakeTimer / 0.28f)
            canvas.translate(
                (Random.nextFloat() - 0.5f) * 2f * mag,
                (Random.nextFloat() - 0.5f) * 2f * mag
            )
        }

        val safeBlend = max(0f, engine.skyBlend)
        val idxA = floor(safeBlend).toInt() % palettes.size
        val idxB = (idxA + 1) % palettes.size
        val t = safeBlend - floor(safeBlend)
        val pA = palettes[idxA]
        val pB = palettes[idxB]

        drawSkyBackdrop(canvas, engine, idxA, idxB, pA, pB, t, worldW)
        drawMonolithsAndRings(canvas, engine, idxA, idxB, t)
        drawCausewayGround(canvas, engine, idxA, idxB, t, worldW)
        drawParticles(canvas, engine)
        drawPopups(canvas, engine)
        drawBird(canvas, engine)

        when (engine.state) {
            GameState.TITLE_MENU -> drawTitleOverlay(canvas, engine, worldW)
            GameState.READY -> {
                drawInGameScore(canvas, engine, worldW)
                drawReadyHint(canvas, engine, worldW)
                drawHudControls(canvas, engine, worldW)
            }
            GameState.PLAYING -> {
                drawInGameScore(canvas, engine, worldW)
                drawHudControls(canvas, engine, worldW)
            }
            GameState.PAUSED -> {
                drawInGameScore(canvas, engine, worldW)
                drawPauseModal(canvas, worldW)
            }
            GameState.GAME_OVER -> drawGameOverModal(canvas, engine, worldW)
        }

        if (engine.flashAlpha > 0.005f) {
            fillPaint.shader = null
            fillPaint.color = Color.argb((engine.flashAlpha * 255).toInt().coerceIn(0, 255), 255, 250, 240)
            canvas.drawRect(-30f, -30f, worldW + 60f, GameEngine.WORLD_HEIGHT + 60f, fillPaint)
        }

        canvas.restore()
    }

    private fun drawTiledSkyBitmap(canvas: Canvas, bmp: Bitmap?, alpha: Float, bgScroll: Float, worldW: Float) {
        if (bmp == null || alpha <= 0.01f) return
        val targetH = GameEngine.PLAYABLE_HEIGHT + 12f
        val tileW = (bmp.width.toFloat() / bmp.height.toFloat()) * targetH
        val firstTile = floor(bgScroll / tileW).toInt() - 1
        val lastTile = kotlin.math.ceil((bgScroll + worldW) / tileW).toInt() + 1

        bitmapPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        srcRect.set(0, 0, bmp.width, bmp.height)
        for (idx in firstTile..lastTile) {
            val drawX = idx * tileW - bgScroll
            val mirrored = kotlin.math.abs(idx) % 2 == 1
            if (mirrored) {
                canvas.save()
                canvas.translate(drawX + tileW, -4f)
                canvas.scale(-1f, 1f)
                workRect.set(0f, 0f, tileW, targetH)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
                canvas.restore()
            } else {
                workRect.set(drawX, -4f, drawX + tileW, targetH - 4f)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
            }
        }
        bitmapPaint.alpha = 255
    }

    private fun drawSkyBackdrop(
        canvas: Canvas,
        engine: GameEngine,
        idxA: Int,
        idxB: Int,
        pA: BiomePalette,
        pB: BiomePalette,
        t: Float,
        worldW: Float
    ) {
        fillPaint.color = lerpColor(pA.skyMid, pB.skyMid, t)
        canvas.drawRect(-30f, -30f, worldW + 60f, GameEngine.PLAYABLE_HEIGHT + 40f, fillPaint)

        // The HD backdrops already carry their clouds, sun, stars and horizon scenery
        drawTiledSkyBitmap(canvas, skyBitmaps[idxA], 1f, engine.bgScroll, worldW)
        if (t > 0.01f) {
            drawTiledSkyBitmap(canvas, skyBitmaps[idxB], t, engine.bgScroll, worldW)
        }
    }

    private fun drawMonolithsAndRings(
        canvas: Canvas,
        engine: GameEngine,
        idxA: Int,
        idxB: Int,
        t: Float
    ) {
        for (pipe in engine.pipes) {
            val gapTop = pipe.gapY - pipe.gapHeight * 0.5f
            val gapBottom = pipe.gapY + pipe.gapHeight * 0.5f
            drawSingleMonolith(canvas, pipe.x, -20f, pipe.width, gapTop + 20f, true, idxA, idxB, t)
            drawSingleMonolith(canvas, pipe.x, gapBottom, pipe.width, GameEngine.PLAYABLE_HEIGHT - gapBottom + 4f, false, idxA, idxB, t)

            if (pipe.hasRing && !pipe.ringCollected) {
                drawBonusRing(canvas, engine, pipe.x + pipe.width * 0.5f, pipe.gapY + pipe.ringOffsetY)
            }
        }
    }

    private fun drawBonusRing(canvas: Canvas, engine: GameEngine, cx: Float, cy: Float) {
        val bob = sin(engine.elapsedTime * 4.5f + cx * 0.02f) * 4f
        val pulse = 1f + sin(engine.elapsedTime * 6f) * 0.07f

        canvas.save()
        canvas.translate(cx, cy + bob)
        canvas.scale(pulse, pulse)

        fillPaint.color = Color.argb(95, 253, 224, 71)
        canvas.drawCircle(0f, 0f, 22f, fillPaint)

        strokePaint.color = Color.rgb(120, 53, 15)
        strokePaint.strokeWidth = 7.5f
        canvas.drawCircle(0f, 0f, 14f, strokePaint)

        strokePaint.color = Color.rgb(250, 204, 21)
        strokePaint.strokeWidth = 4.5f
        canvas.drawCircle(0f, 0f, 14f, strokePaint)

        strokePaint.color = Color.rgb(254, 249, 195)
        strokePaint.strokeWidth = 1.8f
        workRect.set(-14f, -14f, 14f, 14f)
        canvas.drawArc(workRect, -125f, 80f, false, strokePaint)

        canvas.restore()
    }

    private fun drawSingleMonolith(
        canvas: Canvas,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        isTop: Boolean,
        idxA: Int,
        idxB: Int,
        t: Float
    ) {
        if (height <= 0f) return

        val shaftA = shaftBitmaps[idxA]
        srcRect.set(0, 0, shaftA.width, shaftA.height)
        workRect.set(x, y, x + width, y + height)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(shaftA, srcRect, workRect, bitmapPaint)

        if (t > 0.01f) {
            val shaftB = shaftBitmaps[idxB]
            bitmapPaint.alpha = (t * 255).toInt().coerceIn(0, 255)
            canvas.drawBitmap(shaftB, srcRect, workRect, bitmapPaint)
            bitmapPaint.alpha = 255
        }

        // Subtle horizontal masonry block seams anchored relative to the capital
        fillPaint.color = Color.argb(56, 15, 23, 42)
        if (isTop) {
            var sy = y + height - GameEngine.PIPE_COLLAR_HEIGHT - 64f
            while (sy > y + 8f) {
                canvas.drawRect(x + 2f, sy, x + width - 2f, sy + 2f, fillPaint)
                sy -= 68f
            }
        } else {
            var sy = y + GameEngine.PIPE_COLLAR_HEIGHT + 64f
            while (sy < y + height - 22f) {
                canvas.drawRect(x + 2f, sy, x + width - 2f, sy + 2f, fillPaint)
                sy += 68f
            }
        }

        // Ground-anchored pedestal plinth base on bottom pillar
        if (!isTop && height > 62f) {
            val plinthX = x - 8f
            val plinthW = width + 16f
            val plinthTop = y + height - 24f

            fillPaint.color = Color.argb(86, 15, 23, 42)
            canvas.drawRect(plinthX - 3f, y + height - 4f, plinthX + plinthW + 3f, y + height + 2f, fillPaint)

            val plinthA = plinthBitmaps[idxA]
            srcRect.set(0, 0, plinthA.width, plinthA.height)
            workRect.set(plinthX, plinthTop, plinthX + plinthW, plinthTop + 24f)
            bitmapPaint.alpha = 255
            canvas.drawBitmap(plinthA, srcRect, workRect, bitmapPaint)

            if (t > 0.01f) {
                val plinthB = plinthBitmaps[idxB]
                bitmapPaint.alpha = (t * 255).toInt().coerceIn(0, 255)
                canvas.drawBitmap(plinthB, srcRect, workRect, bitmapPaint)
                bitmapPaint.alpha = 255
            }
        }

        val capX = x - GameEngine.PIPE_COLLAR_OVERHANG
        val capW = width + GameEngine.PIPE_COLLAR_OVERHANG * 2f
        val capH = GameEngine.PIPE_COLLAR_HEIGHT
        val capY = if (isTop) y + height - capH else y

        fillPaint.color = Color.argb(92, 15, 23, 42)
        if (isTop) {
            canvas.drawRect(x + 2f, capY - 8f, x + width - 2f, capY, fillPaint)
        } else {
            canvas.drawRect(x + 2f, capY + capH, x + width - 2f, capY + capH + 9f, fillPaint)
        }

        val capList = if (isTop) capitalTopBitmaps else capitalBottomBitmaps
        val capA = capList[idxA]
        srcRect.set(0, 0, capA.width, capA.height)
        workRect.set(capX, capY, capX + capW, capY + capH)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(capA, srcRect, workRect, bitmapPaint)

        if (t > 0.01f) {
            val capB = capList[idxB]
            bitmapPaint.alpha = (t * 255).toInt().coerceIn(0, 255)
            canvas.drawBitmap(capB, srcRect, workRect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
    }

    private fun drawGroundLayer(
        canvas: Canvas,
        bmp: Bitmap?,
        alpha: Float,
        groundScroll: Float,
        worldW: Float
    ) {
        if (bmp == null || alpha <= 0.01f) return
        // The strip's top few percent is the sky / bright crest above the ground art's surface
        val srcTop = (bmp.height * GROUND_TRIM_TOP).toInt()
        // Keep the art's own proportions: a wide walkway tile instead of a squashed square
        val tileW = GameEngine.GROUND_HEIGHT * GROUND_TILE_ASPECT
        val srcH = (bmp.width * GameEngine.GROUND_HEIGHT / tileW).toInt()
            .coerceIn(1, bmp.height - srcTop)
        constOffsetDraw(canvas, bmp, srcTop, srcH, tileW, alpha, groundScroll, worldW)
    }

    private fun constOffsetDraw(
        canvas: Canvas,
        bmp: Bitmap,
        srcTop: Int,
        srcH: Int,
        tileW: Float,
        alpha: Float,
        groundScroll: Float,
        worldW: Float
    ) {
        val ph = GameEngine.PLAYABLE_HEIGHT
        val firstTile = floor(groundScroll / tileW).toInt() - 1
        val lastTile = kotlin.math.ceil((groundScroll + worldW) / tileW).toInt() + 1
        val tileH = GameEngine.WORLD_HEIGHT + 4f - ph

        bitmapPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        srcRect.set(0, srcTop, bmp.width, srcTop + srcH)
        for (idx in firstTile..lastTile) {
            val drawX = idx * tileW - groundScroll
            // Alternating mirrored copies double the repeat length and hide the tiling rhythm
            if (kotlin.math.abs(idx) % 2 == 1) {
                canvas.save()
                canvas.translate(drawX + tileW, ph)
                canvas.scale(-1f, 1f)
                workRect.set(0f, 0f, tileW, tileH)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
                canvas.restore()
            } else {
                workRect.set(drawX, ph, drawX + tileW, ph + tileH)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
            }
        }
        bitmapPaint.alpha = 255
    }

    private fun drawCausewayGround(
        canvas: Canvas,
        engine: GameEngine,
        idxA: Int,
        idxB: Int,
        t: Float,
        worldW: Float
    ) {
        // The HD ground art already carries its grass / rubble surface band, so the prebuilt
        // images are drawn whole and nothing (fills, grass tufts, edge strips) is re-drawn on them
        drawGroundLayer(canvas, groundBitmaps[idxA], 1f, engine.groundScroll, worldW)
        if (t > 0.01f) {
            drawGroundLayer(canvas, groundBitmaps[idxB], t, engine.groundScroll, worldW)
        }

        // Depth: shadow under the grass lip, a warm catch below it, then a falloff toward the bottom
        val ph = GameEngine.PLAYABLE_HEIGHT
        fillPaint.shader = groundShadeShader
        canvas.drawRect(-30f, ph, worldW + 60f, GameEngine.WORLD_HEIGHT + 4f, fillPaint)
        fillPaint.shader = null
    }

    private fun drawParticles(canvas: Canvas, engine: GameEngine) {
        for (p in engine.particles.items) {
            if (!p.active) continue
            val alpha = ((p.life / p.maxLife).coerceIn(0f, 1f) * 255).toInt()
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.rotation * 180f / PI.toFloat())
            fillPaint.color = Color.argb(alpha, Color.red(p.color), Color.green(p.color), Color.blue(p.color))

            when (p.kind) {
                ParticleKind.FEATHER -> {
                    workRect.set(-p.size * 1.4f, -p.size * 0.65f, p.size * 1.4f, p.size * 0.65f)
                    canvas.drawOval(workRect, fillPaint)
                }
                ParticleKind.SPARK -> {
                    workPath.reset()
                    workPath.moveTo(0f, -p.size)
                    workPath.lineTo(p.size * 0.4f, -p.size * 0.4f)
                    workPath.lineTo(p.size, 0f)
                    workPath.lineTo(p.size * 0.4f, p.size * 0.4f)
                    workPath.lineTo(0f, p.size)
                    workPath.lineTo(-p.size * 0.4f, p.size * 0.4f)
                    workPath.lineTo(-p.size, 0f)
                    workPath.lineTo(-p.size * 0.4f, -p.size * 0.4f)
                    workPath.close()
                    canvas.drawPath(workPath, fillPaint)
                }
                ParticleKind.DUST -> {
                    canvas.drawCircle(0f, 0f, p.size, fillPaint)
                }
            }
            canvas.restore()
        }
    }

    private fun drawPopups(canvas: Canvas, engine: GameEngine) {
        for (pop in engine.popups) {
            if (!pop.active) continue
            val alpha = ((pop.life / pop.maxLife) * 1.4f).coerceIn(0f, 1f)
            val a = (alpha * 255).toInt()
            textStrokePaint.textSize = 22f
            textStrokePaint.strokeWidth = 5f
            textStrokePaint.color = Color.argb((a * 0.85f).toInt(), 15, 23, 42)
            canvas.drawText(pop.text, pop.x, pop.y, textStrokePaint)

            textPaint.textSize = 22f
            textPaint.color = Color.argb(a, Color.red(pop.color), Color.green(pop.color), Color.blue(pop.color))
            canvas.drawText(pop.text, pop.x, pop.y, textPaint)
        }
    }

    private fun ensureSkinShaders(skin: BirdSkin) {
        if (cachedBirdSkin == skin) return
        cachedBirdSkin = skin

        cachedBirdBodyShader = RadialGradient(
            -7f, -10f, 32f,
            intArrayOf(skin.bodyHighlight, skin.bodyMid, skin.bodyShadow),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdWingShader = LinearGradient(
            2f, -11f, -4f, 13f,
            intArrayOf(skin.bodyHighlight, skin.wingBottom, skin.bodyShadow),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdFarWingShader = LinearGradient(
            2f, -11f, -4f, 13f,
            intArrayOf(skin.wingBottom, skin.bodyShadow, skin.tail),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdTailShader = LinearGradient(
            -14f, -8f, -30f, 10f,
            intArrayOf(skin.bodyMid, skin.tail, skin.bodyShadow),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdCrestShader = LinearGradient(
            2f, -31f, -12f, -15f,
            intArrayOf(skin.bodyHighlight, skin.crest, skin.tail),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdBellyShader = RadialGradient(
            8f, 6f, 22f,
            intArrayOf(skin.belly, skin.wingBottom),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        val irisOuter: Int
        val irisInner: Int
        when (skin) {
            BirdSkin.SUNBURST -> {
                irisOuter = Color.rgb(180, 83, 9)
                irisInner = Color.rgb(253, 224, 71)
            }
            BirdSkin.COBALT -> {
                irisOuter = Color.rgb(2, 132, 199)
                irisInner = Color.rgb(147, 197, 253)
            }
            BirdSkin.SCARLET -> {
                irisOuter = Color.rgb(153, 27, 27)
                irisInner = Color.rgb(252, 165, 165)
            }
        }
        cachedBirdIrisShader = RadialGradient(
            10.6f, -7.2f, 6f,
            intArrayOf(irisInner, irisOuter),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        cachedBeakUpperShader = LinearGradient(
            16f, -4f, 32f, 4f,
            intArrayOf(Color.rgb(254, 215, 170), Color.rgb(251, 146, 60), Color.rgb(194, 65, 12)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBeakLowerShader = LinearGradient(
            16f, 3f, 30f, 9f,
            intArrayOf(Color.rgb(234, 88, 12), Color.rgb(154, 52, 18)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun drawBird(canvas: Canvas, engine: GameEngine) {
        val skin = engine.skin
        ensureSkinShaders(skin)

        val isTitle = engine.state == GameState.TITLE_MENU
        val bx = if (isTitle) engine.worldWidth * 0.5f else engine.birdX
        val by = if (isTitle) GameEngine.PLAYABLE_HEIGHT * 0.36f + sin(engine.elapsedTime * 3.2f) * 14f else engine.birdY
        val scaleHero = if (isTitle) 1.38f else 1f
        val isDead = engine.state == GameState.GAME_OVER

        val flapSin = if (isDead) 0.35f else sin(engine.wingPhase)
        val flapCos = if (isDead) 0.85f else cos(engine.wingPhase)
        val flapOffset = if (isDead) 4f else flapSin * 8.5f
        val wingTilt = if (isDead) 19f else flapSin * 26f
        val wingDepth = if (isDead) 0.92f else 0.74f + flapCos * 0.26f

        canvas.save()
        canvas.translate(bx, by)
        canvas.rotate(engine.birdAngle * 180f / PI.toFloat())
        canvas.scale(engine.squashX * scaleHero, engine.squashY * scaleHero)

        // Slipstream: short streaks trailing the tail in live flight
        if (!isDead) {
            strokePaint.color = Color.argb(74, 255, 255, 255)
            strokePaint.strokeWidth = 1.6f
            canvas.drawLine(-30f, -4.5f + flapSin * 1.4f, -44f - (flapCos + 1f) * 4f, -5.5f + flapSin * 1.4f, strokePaint)
            canvas.drawLine(-28f, 3.5f - flapSin * 1.2f, -40f - (1f - flapCos) * 3f, 4.5f - flapSin * 1.2f, strokePaint)
        }

        // 1. Far wing: smaller, darker, thrown up and back out of phase with the near wing
        canvas.save()
        canvas.translate(-4.5f, -4.5f + flapOffset * 0.30f)
        canvas.rotate(-wingTilt * 0.55f)
        canvas.scale(0.86f, 0.86f * (0.68f + wingDepth * 0.32f))
        birdFarWingPath.reset()
        birdFarWingPath.moveTo(9f, -2f)
        birdFarWingPath.cubicTo(5f, -10f, -7f, -10f, -16f, -3.5f)
        birdFarWingPath.quadTo(-19f, 0.5f, -13f, 4f)
        birdFarWingPath.quadTo(-14.5f, 7.5f, -8f, 8f)
        birdFarWingPath.quadTo(-6.5f, 11.5f, 0.5f, 10f)
        birdFarWingPath.cubicTo(7f, 9f, 11f, 3f, 9f, -2f)
        birdFarWingPath.close()
        fillPaint.shader = cachedBirdFarWingShader
        canvas.drawPath(birdFarWingPath, fillPaint)
        fillPaint.shader = null
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 1.9f
        canvas.drawPath(birdFarWingPath, strokePaint)
        canvas.restore()

        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f

        // 2. Tail: three fanned feathers, each with its own quill highlight
        val tailSpread = if (isDead) 0f else flapSin * 2.2f
        for (i in 0 until 3) {
            canvas.save()
            canvas.translate(-14.5f, -1.5f + i * 2.4f)
            canvas.rotate((i - 1) * 6.5f + tailSpread * (i - 1) * 0.8f)
            workPath.reset()
            workPath.moveTo(1f, -3.4f)
            workPath.quadTo(-9f, -6.4f, -18f, -3.4f)
            workPath.quadTo(-12f, -0.2f, -1f, 2.8f)
            workPath.close()
            fillPaint.shader = cachedBirdTailShader
            canvas.drawPath(workPath, fillPaint)
            fillPaint.shader = null
            strokePaint.color = skin.outline
            strokePaint.strokeWidth = 1.8f
            canvas.drawPath(workPath, strokePaint)

            strokePaint.color = Color.argb(120, 255, 255, 255)
            strokePaint.strokeWidth = 1.1f
            workPath.reset()
            workPath.moveTo(-2f, -1.4f)
            workPath.quadTo(-9f, -3.8f, -15.5f, -3f)
            canvas.drawPath(workPath, strokePaint)
            canvas.restore()
        }
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f

        // 3. Crest: two swept lobes, lit along the top
        fillPaint.shader = cachedBirdCrestShader
        workPath.reset()
        workPath.moveTo(-7.5f, -16.5f)
        workPath.quadTo(-17f, -25.5f, -8f, -26f)
        workPath.quadTo(-13.5f, -31f, -1.5f, -26.5f)
        workPath.quadTo(2.5f, -31.5f, 7.5f, -18.5f)
        workPath.close()
        canvas.drawPath(workPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(workPath, strokePaint)

        strokePaint.color = Color.argb(140, 255, 255, 255)
        strokePaint.strokeWidth = 1.4f
        workPath.reset()
        workPath.moveTo(-6.5f, -19.5f)
        workPath.quadTo(-11f, -25f, -4f, -25.5f)
        canvas.drawPath(workPath, strokePaint)
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f

        // 4. Sculpted aerodynamic songbird torso
        birdTorsoPath.reset()
        birdTorsoPath.moveTo(-21f, 0f)
        birdTorsoPath.cubicTo(-21f, -13f, -8f, -19.5f, 4f, -18.5f)
        birdTorsoPath.cubicTo(16f, -17.5f, 22f, -7.5f, 22f, 1f)
        birdTorsoPath.cubicTo(22f, 11.5f, 13f, 18.5f, 0f, 18.5f)
        birdTorsoPath.cubicTo(-12f, 18.5f, -21f, 11.5f, -21f, 0f)
        birdTorsoPath.close()

        fillPaint.shader = cachedBirdBodyShader
        canvas.drawPath(birdTorsoPath, fillPaint)
        fillPaint.shader = null

        // Clip interior details to torso silhouette
        canvas.save()
        canvas.clipPath(birdTorsoPath)

        // Pale chest bib sweeping into throat, softly shaded
        fillPaint.shader = cachedBirdBellyShader
        workPath.reset()
        workPath.moveTo(-9f, 19f)
        workPath.quadTo(0f, 1f, 22f, 3f)
        workPath.quadTo(21f, 17f, 6f, 20f)
        workPath.close()
        canvas.drawPath(workPath, fillPaint)
        fillPaint.shader = null

        // Overlapping breast feather scallops
        strokePaint.color = Color.argb(40, 15, 23, 42)
        strokePaint.strokeWidth = 1.3f
        workRect.set(2.5f, 4.5f, 13.5f, 15.5f)
        canvas.drawArc(workRect, 12f, 118f, false, strokePaint)
        workRect.set(-4f, 7.5f, 6f, 17.5f)
        canvas.drawArc(workRect, 14f, 110f, false, strokePaint)
        workRect.set(-11f, 11.5f, -1f, 20.5f)
        canvas.drawArc(workRect, 16f, 104f, false, strokePaint)

        // Shadow gathering along the lower right of the body, away from the light
        strokePaint.color = Color.argb(46, 15, 23, 42)
        strokePaint.strokeWidth = 7f
        workRect.set(-2f, -3f, 30f, 26f)
        canvas.drawArc(workRect, 8f, 116f, false, strokePaint)

        // Dorsal crown-to-back rim specular sheen
        strokePaint.color = Color.argb(120, 255, 255, 255)
        strokePaint.strokeWidth = 2.4f
        workPath.reset()
        workPath.moveTo(-15f, -9.5f)
        workPath.quadTo(-2f, -18.5f, 11.5f, -14f)
        canvas.drawPath(workPath, strokePaint)

        // Warm cheek blush patch
        fillPaint.color = if (skin == BirdSkin.COBALT) {
            Color.argb(76, 244, 114, 182)
        } else {
            Color.argb(92, 251, 113, 133)
        }
        workRect.set(5.3f, 1.9f, 13.7f, 7.1f)
        canvas.drawOval(workRect, fillPaint)
        canvas.restore()

        // Crisp outer torso ink stroke
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f
        canvas.drawPath(birdTorsoPath, strokePaint)

        // 5. Eye: socket shadow, sclera, shaded iris, pupil, two catchlights and a heavy upper lid
        fillPaint.color = Color.argb(46, 15, 23, 42)
        canvas.drawCircle(10f, -5.2f, 9.4f, fillPaint)

        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.1f
        fillPaint.color = Color.WHITE
        canvas.drawCircle(9.5f, -5.8f, 8.4f, fillPaint)
        canvas.drawCircle(9.5f, -5.8f, 8.4f, strokePaint)

        if (isDead) {
            strokePaint.color = Color.rgb(30, 41, 59)
            strokePaint.strokeWidth = 2.4f
            canvas.drawLine(6.5f, -8.8f, 12.5f, -2.8f, strokePaint)
            canvas.drawLine(12.5f, -8.8f, 6.5f, -2.8f, strokePaint)
        } else if (engine.isBlinking) {
            strokePaint.color = Color.rgb(30, 41, 59)
            strokePaint.strokeWidth = 2.4f
            workRect.set(5f, -9.7f, 14f, -0.7f)
            canvas.drawArc(workRect, 202f, 136f, false, strokePaint)
        } else {
            fillPaint.shader = cachedBirdIrisShader
            canvas.drawCircle(11.4f, -5.8f, 4.8f, fillPaint)
            fillPaint.shader = null

            fillPaint.color = Color.rgb(12, 18, 32)
            canvas.drawCircle(11.9f, -5.8f, 3.1f, fillPaint)

            fillPaint.color = Color.WHITE
            canvas.drawCircle(13.2f, -7.5f, 1.75f, fillPaint)
            canvas.drawCircle(10.3f, -4f, 0.8f, fillPaint)

            strokePaint.color = skin.outline
            strokePaint.strokeWidth = 2f
            workRect.set(3.6f, -13f, 15.6f, 1f)
            canvas.drawArc(workRect, 196f, 148f, false, strokePaint)
        }

        // Dynamic expressive brow ridge
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.1f
        if (isDead) {
            canvas.drawLine(3f, -12.5f, 14.5f, -14.5f, strokePaint)
        } else {
            workPath.reset()
            workPath.moveTo(3f, -13.2f)
            workPath.quadTo(9.5f, -15.8f, 16f, -12.2f)
            canvas.drawPath(workPath, strokePaint)
        }

        // 6. Beak: two shaded mandibles, a gloss line, nostril and a closed mouth line
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.1f
        fillPaint.shader = cachedBeakUpperShader
        workPath.reset()
        workPath.moveTo(15.5f, -3f)
        workPath.quadTo(29f, -3.2f, 33.5f, 2.2f)
        workPath.quadTo(28.5f, 4.2f, 15.5f, 4f)
        workPath.close()
        canvas.drawPath(workPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(workPath, strokePaint)

        strokePaint.color = Color.argb(190, 255, 236, 210)
        strokePaint.strokeWidth = 1.3f
        workPath.reset()
        workPath.moveTo(18f, -1.2f)
        workPath.quadTo(25f, -1.4f, 29.5f, 0.9f)
        canvas.drawPath(workPath, strokePaint)

        fillPaint.color = skin.outline
        canvas.drawCircle(19.6f, 0.3f, 1.05f, fillPaint)

        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 1.4f
        canvas.drawLine(16f, 4f, 29.5f, 3.9f, strokePaint)

        strokePaint.strokeWidth = 2.1f
        fillPaint.shader = cachedBeakLowerShader
        workPath.reset()
        workPath.moveTo(15.5f, 4f)
        workPath.lineTo(29.8f, 3.9f)
        workPath.quadTo(26.5f, 9.4f, 15.5f, 8.4f)
        workPath.close()
        canvas.drawPath(workPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(workPath, strokePaint)

        // 7. Near wing: swept coverts with scalloped primaries and feather separation
        canvas.save()
        canvas.translate(-5f, 1.5f + flapOffset * 0.22f)
        canvas.rotate(wingTilt)
        canvas.scale(1f, wingDepth)

        birdWingPath.reset()
        birdWingPath.moveTo(10f, -2.5f)
        birdWingPath.cubicTo(6f, -10f, -6f, -10f, -15f, -3f)
        birdWingPath.quadTo(-18f, 0.5f, -13.5f, 3.5f)
        birdWingPath.quadTo(-15.5f, 7f, -9f, 7.5f)
        birdWingPath.quadTo(-8.5f, 11f, -1.5f, 9.5f)
        birdWingPath.cubicTo(6f, 9f, 12f, 3f, 10f, -2.5f)
        birdWingPath.close()

        fillPaint.shader = cachedBirdWingShader
        canvas.drawPath(birdWingPath, fillPaint)
        fillPaint.shader = null
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.1f
        canvas.drawPath(birdWingPath, strokePaint)

        // Three primary feathers breaking the trailing edge
        fillPaint.color = skin.wingBottom
        strokePaint.color = Color.argb(130, 15, 23, 42)
        strokePaint.strokeWidth = 1.1f
        for (i in 0 until 3) {
            val py = 2.4f + i * 2.5f
            workPath.reset()
            workPath.moveTo(-4.5f + i * 1.7f, py)
            workPath.quadTo(-10f + i * 1.3f, py + 4.6f, -7.5f + i * 1.5f, py + 7.2f)
            workPath.quadTo(-4f + i * 1.3f, py + 5f, -1.5f + i * 1.3f, py + 1.6f)
            workPath.close()
            canvas.drawPath(workPath, fillPaint)
            canvas.drawPath(workPath, strokePaint)
        }

        // Feather separation lines
        strokePaint.color = Color.argb(80, 15, 23, 42)
        strokePaint.strokeWidth = 1.2f
        workPath.reset()
        workPath.moveTo(2f, -4.5f)
        workPath.quadTo(-6f, -1.5f, -12f, 2.5f)
        canvas.drawPath(workPath, strokePaint)
        workPath.reset()
        workPath.moveTo(5f, -1f)
        workPath.quadTo(-2f, 2f, -8f, 5.5f)
        canvas.drawPath(workPath, strokePaint)

        // Leading-edge specular
        strokePaint.color = Color.argb(180, 255, 255, 255)
        strokePaint.strokeWidth = 1.7f
        workPath.reset()
        workPath.moveTo(7f, -3.2f)
        workPath.quadTo(-1f, -7.6f, -10.5f, -2.6f)
        canvas.drawPath(workPath, strokePaint)
        canvas.restore()

        canvas.restore()
    }

    private fun drawInGameScore(canvas: Canvas, engine: GameEngine, worldW: Float) {
        val popScale = 1f + (engine.scorePopTimer / 0.22f) * 0.22f
        canvas.save()
        canvas.translate(worldW * 0.5f, engine.safeTopWorld + 70f)
        canvas.scale(popScale, popScale)

        val label = scoreText(engine.score)
        textStrokePaint.textSize = 58f
        textStrokePaint.strokeWidth = 10f
        textStrokePaint.color = Color.argb(215, 15, 23, 42)
        canvas.drawText(label, 0f, 18f, textStrokePaint)

        textPaint.textSize = 58f
        textPaint.color = Color.WHITE
        canvas.drawText(label, 0f, 15f, textPaint)
        canvas.restore()
    }

    /** Formats the score once per change, so the VSync loop allocates no Strings per frame. */
    private fun scoreText(score: Int): String {
        if (score != cachedScore) {
            cachedScore = score
            cachedScoreText = score.toString()
        }
        return cachedScoreText
    }

    private fun bestScoreText(best: Int): String {
        if (best != cachedBest) {
            cachedBest = best
            cachedBestText = best.toString()
        }
        return cachedBestText
    }

    private fun drawHudControls(canvas: Canvas, engine: GameEngine, worldW: Float) {
        val btnSize = 44f
        val pad = 18f
        val gap = 8f
        val top = engine.safeTopWorld
        var right = worldW - pad

        // Only the running game can be paused, so the pause chip is an inert tap target otherwise
        if (engine.state == GameState.PLAYING) {
            pauseButtonRect.set(right - btnSize, top, right, top + btnSize)
            drawHudButton(canvas, pauseButtonRect, HudIcon.PAUSE, active = true)
            right -= btnSize + gap
        } else {
            pauseButtonRect.setEmpty()
        }

        muteButtonRect.set(right - btnSize, top, right, top + btnSize)
        drawHudButton(canvas, muteButtonRect, HudIcon.SOUND, active = !engine.sound.isMuted)
        right -= btnSize + gap

        hapticButtonRect.set(right - btnSize, top, right, top + btnSize)
        drawHudButton(canvas, hapticButtonRect, HudIcon.HAPTICS, active = engine.haptics.isEnabled)
    }

    private enum class HudIcon { HAPTICS, SOUND, PAUSE }

    private fun drawHudButton(canvas: Canvas, rect: RectF, icon: HudIcon, active: Boolean) {
        val w = rect.width()
        val h = rect.height()
        val accent = when (icon) {
            HudIcon.HAPTICS -> Color.rgb(250, 204, 21)
            HudIcon.SOUND -> Color.rgb(74, 222, 128)
            HudIcon.PAUSE -> Color.rgb(226, 232, 240)
        }
        val tint = if (active) accent else Color.rgb(148, 163, 184)

        // Soft drop shadow under a raised face
        fillPaint.shader = null
        fillPaint.color = Color.argb(80, 0, 0, 0)
        workRect.set(rect.left, rect.top + 3.5f, rect.right, rect.bottom + 4.5f)
        canvas.drawRoundRect(workRect, 15f, 15f, fillPaint)

        canvas.save()
        canvas.translate(rect.left, rect.top)

        fillPaint.shader = chipFaceShader
        canvas.drawRoundRect(0f, 0f, w, h, 15f, 15f, fillPaint)
        fillPaint.shader = null

        if (active) {
            fillPaint.color = Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(w * 0.5f, h * 0.5f, 15f, fillPaint)
        }

        strokePaint.color = Color.argb(96, 255, 255, 255)
        strokePaint.strokeWidth = 1.4f
        canvas.drawRoundRect(1f, 1f, w - 1f, h - 1f, 14f, 14f, strokePaint)

        strokePaint.color = if (active) accent else Color.argb(110, 148, 163, 184)
        strokePaint.strokeWidth = 1.8f
        canvas.drawRoundRect(0f, 0f, w, h, 15f, 15f, strokePaint)

        val cx = w * 0.5f
        val cy = h * 0.5f
        when (icon) {
            HudIcon.PAUSE -> {
                fillPaint.shader = null
                fillPaint.color = tint
                canvas.drawRoundRect(cx - 7.5f, cy - 8f, cx - 2.5f, cy + 8f, 2.4f, 2.4f, fillPaint)
                canvas.drawRoundRect(cx + 2.5f, cy - 8f, cx + 7.5f, cy + 8f, 2.4f, 2.4f, fillPaint)
            }
            HudIcon.SOUND -> {
                fillPaint.color = tint
                workPath.reset()
                workPath.moveTo(cx - 9.5f, cy - 4f)
                workPath.lineTo(cx - 5f, cy - 4f)
                workPath.lineTo(cx + 1.5f, cy - 9.5f)
                workPath.lineTo(cx + 1.5f, cy + 9.5f)
                workPath.lineTo(cx - 5f, cy + 4f)
                workPath.lineTo(cx - 9.5f, cy + 4f)
                workPath.close()
                canvas.drawPath(workPath, fillPaint)

                strokePaint.color = tint
                strokePaint.strokeWidth = 2.1f
                workRect.set(cx + 2.5f, cy - 5f, cx + 12.5f, cy + 5f)
                canvas.drawArc(workRect, -49f, 98f, false, strokePaint)
                workRect.set(cx + 1f, cy - 9.5f, cx + 20f, cy + 9.5f)
                canvas.drawArc(workRect, -42f, 84f, false, strokePaint)
            }
            HudIcon.HAPTICS -> {
                // A handset with vibration waves on both sides
                strokePaint.color = tint
                strokePaint.strokeWidth = 2.2f
                workRect.set(cx - 4.5f, cy - 9f, cx + 4.5f, cy + 9f)
                canvas.drawRoundRect(workRect, 3f, 3f, strokePaint)

                workRect.set(cx + 3f, cy - 6.5f, cx + 13f, cy + 6.5f)
                canvas.drawArc(workRect, -52f, 104f, false, strokePaint)
                workRect.set(cx + 1.5f, cy - 11.5f, cx + 20f, cy + 11.5f)
                canvas.drawArc(workRect, -44f, 88f, false, strokePaint)

                workRect.set(cx - 13f, cy - 6.5f, cx - 3f, cy + 6.5f)
                canvas.drawArc(workRect, 128f, 104f, false, strokePaint)
                workRect.set(cx - 20f, cy - 11.5f, cx - 1.5f, cy + 11.5f)
                canvas.drawArc(workRect, 136f, 88f, false, strokePaint)
            }
        }

        // A slash across the glyph means it is switched off
        if (!active && icon != HudIcon.PAUSE) {
            strokePaint.color = Color.rgb(248, 113, 113)
            strokePaint.strokeWidth = 2.6f
            canvas.drawLine(cx - 9f, cy + 9f, cx + 9f, cy - 9f, strokePaint)
        }

        canvas.restore()
    }

    private fun drawReadyHint(canvas: Canvas, engine: GameEngine, worldW: Float) {
        val pulse = 0.72f + 0.28f * sin(engine.elapsedTime * 4.5f)
        textStrokePaint.textSize = 26f
        textStrokePaint.strokeWidth = 6f
        textStrokePaint.color = Color.argb((pulse * 200).toInt(), 15, 23, 42)
        canvas.drawText("TAP ANYWHERE TO FLY", worldW * 0.5f, GameEngine.PLAYABLE_HEIGHT * 0.63f, textStrokePaint)

        textPaint.textSize = 26f
        textPaint.color = Color.argb((pulse * 255).toInt(), 255, 255, 255)
        canvas.drawText("TAP ANYWHERE TO FLY", worldW * 0.5f, GameEngine.PLAYABLE_HEIGHT * 0.63f, textPaint)
    }

    private fun drawTitleOverlay(canvas: Canvas, engine: GameEngine, worldW: Float) {
        val top = engine.safeTopWorld

        textStrokePaint.textSize = 48f
        textStrokePaint.strokeWidth = 9f
        textStrokePaint.color = Color.rgb(15, 23, 42)
        canvas.drawText("FLOPPY WING", worldW * 0.5f, top + 115f, textStrokePaint)

        textPaint.textSize = 48f
        textPaint.color = Color.rgb(254, 240, 138)
        canvas.drawText("FLOPPY WING", worldW * 0.5f, top + 115f, textPaint)

        if (engine.bestScore > 0) {
            textPaint.textSize = 18f
            textPaint.color = Color.WHITE
            canvas.drawText("BEST SCORE  ${engine.bestScore}", worldW * 0.5f, top + 152f, textPaint)
        }

        val skins = BirdSkin.entries
        val chipW = 92f
        val chipH = 38f
        val gap = 10f
        val totalW = skins.size * chipW + (skins.size - 1) * gap
        val startX = worldW * 0.5f - totalW * 0.5f
        val rowY = GameEngine.PLAYABLE_HEIGHT * 0.55f

        for (i in skins.indices) {
            val s = skins[i]
            val left = startX + i * (chipW + gap)
            skinRects[i].set(left, rowY, left + chipW, rowY + chipH)
            val selected = s == engine.skin

            fillPaint.color = if (selected) Color.rgb(15, 23, 42) else Color.argb(140, 15, 23, 42)
            canvas.drawRoundRect(skinRects[i], 11f, 11f, fillPaint)
            strokePaint.color = if (selected) s.bodyMid else Color.argb(70, 255, 255, 255)
            strokePaint.strokeWidth = if (selected) 2.5f else 1.4f
            canvas.drawRoundRect(skinRects[i], 11f, 11f, strokePaint)

            textPaint.textSize = 13f
            textPaint.color = if (selected) s.bodyHighlight else Color.rgb(203, 213, 225)
            canvas.drawText(s.displayName, skinRects[i].centerX(), skinRects[i].centerY() + 4.5f, textPaint)
        }

        val btnW = 220f
        val btnH = 58f
        startButtonRect.set(
            worldW * 0.5f - btnW * 0.5f,
            GameEngine.PLAYABLE_HEIGHT * 0.66f,
            worldW * 0.5f + btnW * 0.5f,
            GameEngine.PLAYABLE_HEIGHT * 0.66f + btnH
        )
        drawBeveledButton(canvas, startButtonRect, "START FLIGHT", Color.rgb(251, 191, 36), Color.rgb(180, 83, 9))

        val mSize = 44f
        hapticButtonRect.set(worldW - 18f - mSize * 2f - 8f, top, worldW - 18f - mSize - 8f, top + mSize)
        muteButtonRect.set(worldW - 18f - mSize, top, worldW - 18f, top + mSize)
        drawHudButton(canvas, hapticButtonRect, HudIcon.HAPTICS, active = engine.haptics.isEnabled)
        drawHudButton(canvas, muteButtonRect, HudIcon.SOUND, active = !engine.sound.isMuted)
    }

    private fun drawPauseModal(canvas: Canvas, worldW: Float) {
        fillPaint.color = Color.argb(145, 15, 23, 42)
        canvas.drawRect(-30f, -30f, worldW + 60f, GameEngine.WORLD_HEIGHT + 60f, fillPaint)

        val cardW = 280f
        val cardH = 266f
        val left = worldW * 0.5f - cardW * 0.5f
        val top = GameEngine.PLAYABLE_HEIGHT * 0.5f - cardH * 0.5f
        drawModalCard(canvas, left, top, cardW, cardH)

        textPaint.textSize = 28f
        textPaint.color = Color.WHITE
        canvas.drawText("PAUSED", worldW * 0.5f, top + 52f, textPaint)

        resumeButtonRect.set(left + 30f, top + 82f, left + cardW - 30f, top + 134f)
        drawBeveledButton(canvas, resumeButtonRect, "RESUME", Color.rgb(74, 222, 128), Color.rgb(21, 128, 61))

        restartButtonRect.set(left + 30f, top + 148f, left + cardW - 30f, top + 196f)
        drawBeveledButton(canvas, restartButtonRect, "RESTART", Color.rgb(226, 232, 240), Color.rgb(100, 116, 139))

        homeButtonRect.set(left + 30f, top + 210f, left + cardW - 30f, top + 248f)
        textPaint.textSize = 15f
        textPaint.color = Color.rgb(148, 163, 184)
        canvas.drawText("BACK TO TITLE", homeButtonRect.centerX(), homeButtonRect.centerY() + 5f, textPaint)
    }

    private fun drawGameOverModal(canvas: Canvas, engine: GameEngine, worldW: Float) {
        fillPaint.color = Color.argb(130, 15, 23, 42)
        canvas.drawRect(-30f, -30f, worldW + 60f, GameEngine.WORLD_HEIGHT + 60f, fillPaint)

        val cardW = 300f
        val cardH = 312f
        val left = worldW * 0.5f - cardW * 0.5f
        val top = GameEngine.PLAYABLE_HEIGHT * 0.5f - cardH * 0.5f
        drawModalCard(canvas, left, top, cardW, cardH)

        textPaint.textSize = 28f
        textPaint.color = Color.WHITE
        canvas.drawText("GAME OVER", worldW * 0.5f, top + 48f, textPaint)

        val medal = MedalTier.fromScore(engine.score)
        val medalColor = when (medal) {
            MedalTier.PLATINUM -> Color.rgb(224, 242, 254)
            MedalTier.GOLD -> Color.rgb(250, 204, 21)
            MedalTier.SILVER -> Color.rgb(203, 213, 225)
            MedalTier.BRONZE -> Color.rgb(217, 119, 6)
            MedalTier.NONE -> Color.rgb(51, 65, 85)
        }
        fillPaint.color = medalColor
        canvas.drawCircle(left + 72f, top + 124f, 32f, fillPaint)
        strokePaint.color = Color.argb(145, 255, 255, 255)
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(left + 72f, top + 124f, 32f, strokePaint)

        textPaint.textSize = 12f
        textPaint.color = Color.rgb(148, 163, 184)
        canvas.drawText(medal.label.uppercase(), left + 72f, top + 174f, textPaint)

        textPaint.textSize = 13f
        textPaint.color = Color.rgb(148, 163, 184)
        canvas.drawText("SCORE", left + 206f, top + 98f, textPaint)

        textPaint.textSize = 32f
        textPaint.color = Color.WHITE
        canvas.drawText(scoreText(engine.score), left + 206f, top + 132f, textPaint)

        textPaint.textSize = 13f
        textPaint.color = if (engine.isNewBest) Color.rgb(251, 191, 36) else Color.rgb(148, 163, 184)
        canvas.drawText(if (engine.isNewBest) "NEW BEST" else "BEST", left + 206f, top + 158f, textPaint)

        textPaint.textSize = 24f
        textPaint.color = Color.WHITE
        canvas.drawText(bestScoreText(engine.bestScore), left + 206f, top + 186f, textPaint)

        restartButtonRect.set(left + 28f, top + 216f, left + cardW - 28f, top + 270f)
        drawBeveledButton(canvas, restartButtonRect, "PLAY AGAIN", Color.rgb(251, 191, 36), Color.rgb(180, 83, 9))
    }

    private fun drawModalCard(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        workRect.set(left, top, left + w, top + h)
        fillPaint.color = Color.rgb(15, 23, 42)
        canvas.drawRoundRect(workRect, 20f, 20f, fillPaint)
        strokePaint.color = Color.argb(65, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(workRect, 20f, 20f, strokePaint)
    }

    private fun drawBeveledButton(canvas: Canvas, rect: RectF, label: String, faceColor: Int, lipColor: Int) {
        workRect.set(rect.left, rect.top + 4f, rect.right, rect.bottom + 4f)
        fillPaint.color = lipColor
        canvas.drawRoundRect(workRect, 14f, 14f, fillPaint)

        fillPaint.color = faceColor
        canvas.drawRoundRect(rect, 14f, 14f, fillPaint)

        textPaint.textSize = 18f
        textPaint.color = Color.rgb(15, 23, 42)
        canvas.drawText(label, rect.centerX(), rect.centerY() + 6f, textPaint)
    }

    private fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt()
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt()
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt()
        return Color.rgb(r, g, b)
    }
}
