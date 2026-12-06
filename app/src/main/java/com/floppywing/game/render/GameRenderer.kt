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
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hardware-accelerated HD Canvas renderer with synchronized biome transitions across
 * sky backdrops, carved monolith pillars, and ground materials, using pre-baked Bitmap caches.
 */
class GameRenderer(context: Context) {

    private companion object {
        const val MAX_TEXTURE_WIDTH = 1920
    }

    private class BiomePalette(
        val skyTop: Int,
        val skyMid: Int,
        val skyBottom: Int,
        val pillarEdgeDark: Int,
        val pillarMid: Int,
        val pillarHighlight: Int,
        val pillarShadow: Int,
        val pillarTrim: Int,
        val capDark: Int,
        val capMid: Int,
        val capHighlight: Int,
        val runeColor: Int,
        val outlineColor: Int,
        val groundLedge: Int,
        val groundRockTop: Int,
        val groundRockBottom: Int
    )

    private val palettes = arrayOf(
        BiomePalette(
            skyTop = Color.rgb(45, 168, 224),
            skyMid = Color.rgb(118, 214, 240),
            skyBottom = Color.rgb(217, 245, 178),
            pillarEdgeDark = Color.rgb(88, 70, 50),
            pillarMid = Color.rgb(222, 198, 160),
            pillarHighlight = Color.rgb(249, 240, 218),
            pillarShadow = Color.rgb(162, 136, 100),
            pillarTrim = Color.rgb(22, 163, 74),
            capDark = Color.rgb(72, 46, 22),
            capMid = Color.rgb(217, 119, 6),
            capHighlight = Color.rgb(251, 191, 36),
            runeColor = Color.rgb(52, 211, 153),
            outlineColor = Color.rgb(42, 30, 18),
            groundLedge = Color.rgb(74, 212, 62),
            groundRockTop = Color.rgb(194, 150, 92),
            groundRockBottom = Color.rgb(126, 86, 48)
        ),
        BiomePalette(
            skyTop = Color.rgb(109, 84, 146),
            skyMid = Color.rgb(228, 128, 114),
            skyBottom = Color.rgb(252, 202, 152),
            pillarEdgeDark = Color.rgb(88, 36, 24),
            pillarMid = Color.rgb(206, 106, 74),
            pillarHighlight = Color.rgb(242, 162, 124),
            pillarShadow = Color.rgb(152, 68, 44),
            pillarTrim = Color.rgb(194, 65, 12),
            capDark = Color.rgb(68, 24, 14),
            capMid = Color.rgb(194, 65, 12),
            capHighlight = Color.rgb(251, 146, 60),
            runeColor = Color.rgb(253, 224, 71),
            outlineColor = Color.rgb(52, 20, 12),
            groundLedge = Color.rgb(196, 158, 128),
            groundRockTop = Color.rgb(194, 104, 62),
            groundRockBottom = Color.rgb(118, 52, 28)
        ),
        BiomePalette(
            skyTop = Color.rgb(9, 32, 56),
            skyMid = Color.rgb(19, 78, 94),
            skyBottom = Color.rgb(42, 122, 118),
            pillarEdgeDark = Color.rgb(15, 23, 42),
            pillarMid = Color.rgb(71, 85, 105),
            pillarHighlight = Color.rgb(148, 163, 184),
            pillarShadow = Color.rgb(40, 52, 72),
            pillarTrim = Color.rgb(56, 189, 248),
            capDark = Color.rgb(15, 23, 42),
            capMid = Color.rgb(100, 116, 139),
            capHighlight = Color.rgb(226, 232, 240),
            runeColor = Color.rgb(52, 211, 153),
            outlineColor = Color.rgb(10, 16, 30),
            groundLedge = Color.rgb(100, 116, 139),
            groundRockTop = Color.rgb(30, 41, 59),
            groundRockBottom = Color.rgb(15, 23, 42)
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

    private val workPath = Path()
    private val workRect = RectF()
    private val srcRect = Rect()

    // Original HD raster assets
    private val skyValleyDayBmp: Bitmap? = decodeSafe(context, R.drawable.valley_sky_day)
    private val skyCanyonDuskBmp: Bitmap? = decodeSafe(context, R.drawable.canyon_sky_dusk)
    private val skyAuroraNightBmp: Bitmap? = decodeSafe(context, R.drawable.aurora_sky_night)
    private val pillarStoneBmp: Bitmap? = decodeSafe(context, R.drawable.pillar_stone_copper)
    private val groundValleyGrassBmp: Bitmap? = decodeSafe(context, R.drawable.valley_ground_grass)
    private val groundCanyonBmp: Bitmap? = decodeSafe(context, R.drawable.canyon_ground_terracotta)
    private val groundAuroraBmp: Bitmap? = decodeSafe(context, R.drawable.aurora_ground_frost)

    // Hoisted per-frame lookups and source crops, so drawing allocates nothing
    private val skyBitmaps = arrayOf(skyValleyDayBmp, skyCanyonDuskBmp, skyAuroraNightBmp)
    private val groundBitmaps = arrayOf(groundValleyGrassBmp, groundCanyonBmp, groundAuroraBmp)
    private val groundSrcXRatios = floatArrayOf(0f, 0f, 0f)
    private val groundSrcYRatios = floatArrayOf(0.065f, 0.085f, 0.095f)
    private val groundSrcWRatios = floatArrayOf(1f, 1f, 1f)
    private val groundSrcHRatios = floatArrayOf(0.935f, 0.915f, 0.905f)
    private var cachedScore = -1
    private var cachedScoreText = "0"
    private var cachedBest = -1
    private var cachedBestText = "0"

    // Pre-baked per-biome pillar shaft, top/bottom sculpted capitals & plinth Bitmaps (zero per-frame Shader allocations)
    private val shaftBitmaps = Array(palettes.size) { i -> bakeMonolithShaftBitmap(palettes[i]) }
    private val capitalTopBitmaps = Array(palettes.size) { i -> bakeMonolithCapitalBitmap(palettes[i], isTop = true) }
    private val capitalBottomBitmaps = Array(palettes.size) { i -> bakeMonolithCapitalBitmap(palettes[i], isTop = false) }
    private val plinthBitmaps = Array(palettes.size) { i -> bakeMonolithPlinthBitmap(palettes[i]) }

    private var cachedBirdSkin: BirdSkin? = null
    private var cachedBirdBodyShader: RadialGradient? = null
    private var cachedBirdWingShader: LinearGradient? = null
    private var cachedBirdBlushShader: RadialGradient? = null

    // Bird artwork, built once and only recoloured per skin
    private val birdTailPath = Path()
    private val birdTailAngles = floatArrayOf(-22f, -2f, 18f)
    private val birdTailColors = IntArray(3)
    private val birdCrestPaths = arrayOf(Path(), Path(), Path())
    private val birdBackScallopPaths = arrayOf(Path(), Path(), Path())
    private val birdBellyLinePaths = arrayOf(Path(), Path())
    private val birdBeakUpperPath = Path()
    private val birdBeakLowerPath = Path()
    private val birdBeakHighlightPath = Path()
    private val birdWingFeatherPaths = arrayOf(Path(), Path())
    private val birdWingHighlightPath = Path()
    private val beakUpperShader = LinearGradient(
        13f, -3f, 31f, 4f,
        intArrayOf(Color.rgb(253, 186, 116), Color.rgb(249, 115, 22)),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP
    )
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val birdShadowShader = RadialGradient(
        0f, 0f, 1f,
        Color.argb(115, 12, 22, 34), Color.TRANSPARENT,
        Shader.TileMode.CLAMP
    )

    init {
        buildBirdArt()
    }

    val startButtonRect = RectF()
    val pauseButtonRect = RectF()
    val muteButtonRect = RectF()
    val hapticButtonRect = RectF()
    val resumeButtonRect = RectF()
    val restartButtonRect = RectF()
    val homeButtonRect = RectF()
    val skinRects = Array(BirdSkin.entries.size) { RectF() }

    /**
     * Decodes a backdrop at no more than [MAX_TEXTURE_WIDTH] pixels wide, so the HD source images
     * cannot exhaust the heap of a low-RAM device.
     */
    private fun decodeSafe(context: Context, resId: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, bounds)

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_TEXTURE_WIDTH && sampleSize < 8) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeResource(context.resources, resId, options)
    }.getOrNull()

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

        pillarStoneBmp?.let { tex ->
            p.alpha = 88
            p.shader = BitmapShader(tex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            p.alpha = 255
        }

        // Carved fluted column grooves
        p.color = Color.argb(42, 15, 23, 42)
        c.drawRect(17f, 0f, 21f, h.toFloat(), p)
        c.drawRect(38f, 0f, 42f, h.toFloat(), p)
        c.drawRect(58f, 0f, 62f, h.toFloat(), p)
        p.color = Color.argb(56, 255, 255, 255)
        c.drawRect(21f, 0f, 23.5f, h.toFloat(), p)
        c.drawRect(42f, 0f, 44f, h.toFloat(), p)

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
        skyValleyDayBmp?.recycle()
        skyCanyonDuskBmp?.recycle()
        skyAuroraNightBmp?.recycle()
        pillarStoneBmp?.recycle()
        groundValleyGrassBmp?.recycle()
        groundCanyonBmp?.recycle()
        groundAuroraBmp?.recycle()
        for (bmp in shaftBitmaps) bmp.recycle()
        for (bmp in capitalTopBitmaps) bmp.recycle()
        for (bmp in capitalBottomBitmaps) bmp.recycle()
        for (bmp in plinthBitmaps) bmp.recycle()
    }

    fun render(canvas: Canvas, engine: GameEngine, viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0) return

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

        val idxA = floor(engine.skyBlend).toInt() % palettes.size
        val idxB = (idxA + 1) % palettes.size
        val t = engine.skyBlend - floor(engine.skyBlend)
        val pA = palettes[idxA]
        val pB = palettes[idxB]

        drawSkyBackdrop(canvas, engine, idxA, idxB, pA, pB, t, worldW)
        drawMonolithsAndRings(canvas, engine, idxA, idxB, t)
        drawCausewayGround(canvas, engine, idxA, idxB, pA, pB, t, worldW)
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
                workRect.set(0f, 0f, tileW + 1.5f, targetH)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
                canvas.restore()
            } else {
                workRect.set(drawX, -4f, drawX + tileW + 1.5f, targetH - 4f)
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
        sxRatio: Float,
        syRatio: Float,
        swRatio: Float,
        shRatio: Float,
        alpha: Float,
        groundScroll: Float,
        worldW: Float
    ) {
        if (bmp == null || alpha <= 0.01f) return
        val sx = (bmp.width * sxRatio).toInt()
        val sy = (bmp.height * syRatio).toInt()
        val sw = (bmp.width * swRatio).toInt()
        val sh = (bmp.height * shRatio).toInt()

        val tileW = GameEngine.GROUND_HEIGHT * (sw.toFloat() / sh.toFloat()) * 1.15f
        constOffsetDraw(canvas, bmp, sx, sy, sw, sh, tileW, alpha, groundScroll, worldW)
    }

    private fun constOffsetDraw(
        canvas: Canvas,
        bmp: Bitmap,
        sx: Int,
        sy: Int,
        sw: Int,
        sh: Int,
        tileW: Float,
        alpha: Float,
        groundScroll: Float,
        worldW: Float
    ) {
        val ph = GameEngine.PLAYABLE_HEIGHT
        val firstTile = floor(groundScroll / tileW).toInt() - 1
        val lastTile = kotlin.math.ceil((groundScroll + worldW) / tileW).toInt() + 1

        bitmapPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        srcRect.set(sx, sy, sx + sw, sy + sh)
        for (idx in firstTile..lastTile) {
            val drawX = idx * tileW - groundScroll
            val mirrored = kotlin.math.abs(idx) % 2 == 1
            if (mirrored) {
                canvas.save()
                canvas.translate(drawX + tileW, ph)
                canvas.scale(-1f, 1f)
                workRect.set(0f, 0f, tileW + 1.5f, GameEngine.GROUND_HEIGHT + 4f)
                canvas.drawBitmap(bmp, srcRect, workRect, bitmapPaint)
                canvas.restore()
            } else {
                workRect.set(drawX, ph, drawX + tileW + 1.5f, GameEngine.WORLD_HEIGHT + 4f)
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
        pA: BiomePalette,
        pB: BiomePalette,
        t: Float,
        worldW: Float
    ) {
        val ph = GameEngine.PLAYABLE_HEIGHT
        fillPaint.color = lerpColor(pA.groundRockTop, pB.groundRockTop, t)
        canvas.drawRect(-30f, ph, worldW + 60f, GameEngine.WORLD_HEIGHT + 30f, fillPaint)
        fillPaint.color = lerpColor(pA.groundLedge, pB.groundLedge, t)
        canvas.drawRect(-30f, ph, worldW + 60f, ph + 26f, fillPaint)

        drawGroundLayer(
            canvas, groundBitmaps[idxA],
            groundSrcXRatios[idxA], groundSrcYRatios[idxA], groundSrcWRatios[idxA], groundSrcHRatios[idxA],
            1f, engine.groundScroll, worldW
        )
        if (t > 0.01f) {
            drawGroundLayer(
                canvas, groundBitmaps[idxB],
                groundSrcXRatios[idxB], groundSrcYRatios[idxB], groundSrcWRatios[idxB], groundSrcHRatios[idxB],
                t, engine.groundScroll, worldW
            )
        }

        // Sunlit edge where the baked ground meets the sky above it
        fillPaint.color = Color.argb(56, 255, 255, 255)
        canvas.drawRect(-30f, ph + 2f, worldW + 60f, ph + 4f, fillPaint)

        fillPaint.color = lerpColor(pA.outlineColor, pB.outlineColor, t)
        canvas.drawRect(-30f, ph, worldW + 60f, ph + 2.5f, fillPaint)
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

    private fun buildBirdArt() {
        birdTailPath.reset()
        birdTailPath.moveTo(-3f, -3.2f)
        birdTailPath.quadTo(-12f, -5.8f, -21f, -1f)
        birdTailPath.quadTo(-12f, 4.6f, -3f, 3.2f)
        birdTailPath.close()

        birdCrestPaths[0].reset()
        birdCrestPaths[0].moveTo(-9f, -14f)
        birdCrestPaths[0].cubicTo(-14f, -21f, -13f, -28f, -8f, -26f)
        birdCrestPaths[0].cubicTo(-4f, -25f, -3f, -20f, -1f, -14f)
        birdCrestPaths[0].close()

        birdCrestPaths[1].reset()
        birdCrestPaths[1].moveTo(-4f, -16f)
        birdCrestPaths[1].cubicTo(-5f, -25f, -1f, -31f, 3f, -28f)
        birdCrestPaths[1].cubicTo(5f, -26f, 3f, -20f, 4f, -15f)
        birdCrestPaths[1].close()

        birdCrestPaths[2].reset()
        birdCrestPaths[2].moveTo(1f, -15f)
        birdCrestPaths[2].cubicTo(4f, -22f, 9f, -27f, 12f, -23f)
        birdCrestPaths[2].cubicTo(13f, -20f, 8f, -17f, 6f, -14f)
        birdCrestPaths[2].close()

        birdBackScallopPaths[0].reset()
        birdBackScallopPaths[0].addArc(-19f, -18f, -7f, -5f, 200f, 74f)
        birdBackScallopPaths[1].reset()
        birdBackScallopPaths[1].addArc(-14f, -13f, -2f, -1f, 200f, 70f)
        birdBackScallopPaths[2].reset()
        birdBackScallopPaths[2].addArc(-9f, -9f, 3f, 4f, 205f, 64f)

        birdBellyLinePaths[0].reset()
        birdBellyLinePaths[0].addArc(-9f, 4f, 2f, 16f, 198f, 78f)
        birdBellyLinePaths[1].reset()
        birdBellyLinePaths[1].addArc(-3f, 9f, 9f, 19f, 200f, 70f)

        birdBeakUpperPath.reset()
        birdBeakUpperPath.moveTo(13f, -2.2f)
        birdBeakUpperPath.cubicTo(20f, -4.6f, 28f, -2.8f, 32.4f, 1.6f)
        birdBeakUpperPath.cubicTo(28f, 3.4f, 20f, 3.8f, 13f, 3.2f)
        birdBeakUpperPath.close()

        birdBeakLowerPath.reset()
        birdBeakLowerPath.moveTo(13f, 3.2f)
        birdBeakLowerPath.cubicTo(20f, 3.8f, 27f, 4.6f, 30.8f, 3.6f)
        birdBeakLowerPath.cubicTo(26f, 8.4f, 18f, 9.6f, 13f, 8.4f)
        birdBeakLowerPath.close()

        birdBeakHighlightPath.reset()
        birdBeakHighlightPath.moveTo(16f, -1.4f)
        birdBeakHighlightPath.quadTo(22f, -2.8f, 27f, -1f)

        birdWingFeatherPaths[0].reset()
        birdWingFeatherPaths[0].moveTo(-1f, -1.5f)
        birdWingFeatherPaths[0].quadTo(-8f, -2.6f, -13f, -6f)
        birdWingFeatherPaths[1].reset()
        birdWingFeatherPaths[1].moveTo(1.5f, 2f)
        birdWingFeatherPaths[1].quadTo(-7f, 2.6f, -12.5f, -0.5f)

        birdWingHighlightPath.reset()
        birdWingHighlightPath.moveTo(9f, -8.2f)
        birdWingHighlightPath.quadTo(13f, -3.5f, 11.5f, 1.5f)
    }

    private fun ensureSkinShaders(skin: BirdSkin) {
        if (cachedBirdSkin == skin) return
        cachedBirdSkin = skin
        cachedBirdBodyShader = RadialGradient(
            -6f, -9f, 30f,
            intArrayOf(skin.bodyHighlight, skin.bodyMid, skin.bodyShadow),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        cachedBirdWingShader = LinearGradient(
            0f, -10f, 5f, 10f,
            Color.WHITE, skin.wingBottom,
            Shader.TileMode.CLAMP
        )
        cachedBirdBlushShader = RadialGradient(
            0f, 0f, 11f,
            Color.argb(95, Color.red(skin.crest), Color.green(skin.crest), Color.blue(skin.crest)),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        for (i in birdTailColors.indices) {
            birdTailColors[i] = lerpColor(skin.tail, skin.wingBottom, i * 0.35f)
        }
    }

    private fun drawBird(canvas: Canvas, engine: GameEngine) {
        val skin = engine.skin
        ensureSkinShaders(skin)

        val isTitle = engine.state == GameState.TITLE_MENU
        val bx = if (isTitle) engine.worldWidth * 0.5f else engine.birdX
        val by = if (isTitle) GameEngine.PLAYABLE_HEIGHT * 0.36f + sin(engine.elapsedTime * 3.2f) * 14f else engine.birdY
        val scaleHero = if (isTitle) 1.38f else 1f
        val isDead = engine.state == GameState.GAME_OVER

        if (!isTitle) drawBirdShadow(canvas, engine)

        canvas.save()
        canvas.translate(bx, by)
        canvas.rotate(engine.birdAngle * 180f / PI.toFloat())
        canvas.scale(engine.squashX * scaleHero, engine.squashY * scaleHero)

        drawBirdTail(canvas, skin)
        drawBirdBackWing(canvas, engine, skin, isDead)
        drawBirdCrest(canvas, skin)

        // Body
        fillPaint.shader = cachedBirdBodyShader
        workRect.set(-22f, -19f, 22f, 19f)
        canvas.drawOval(workRect, fillPaint)
        fillPaint.shader = null
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f
        canvas.drawOval(workRect, strokePaint)

        // Feather scallops along the back
        strokePaint.color = Color.argb(52, 15, 23, 42)
        strokePaint.strokeWidth = 1.5f
        for (path in birdBackScallopPaths) canvas.drawPath(path, strokePaint)

        // Cream breast with feather lines
        fillPaint.color = skin.belly
        workRect.set(-12f, 0f, 17f, 18f)
        canvas.drawOval(workRect, fillPaint)
        strokePaint.color = Color.argb(46, 15, 23, 42)
        strokePaint.strokeWidth = 1.4f
        for (path in birdBellyLinePaths) canvas.drawPath(path, strokePaint)

        // Cheek blush
        canvas.save()
        canvas.translate(2f, 3f)
        fillPaint.shader = cachedBirdBlushShader
        canvas.drawCircle(0f, 0f, 11f, fillPaint)
        fillPaint.shader = null
        canvas.restore()

        // Rim light along the lower body edge
        strokePaint.color = Color.argb(125, 255, 255, 255)
        strokePaint.strokeWidth = 2.4f
        workRect.set(-22f, -19f, 22f, 19f)
        canvas.drawArc(workRect, 24f, 92f, false, strokePaint)

        drawBirdBeak(canvas, skin)
        drawBirdEye(canvas, engine, skin, isDead)
        drawBirdWing(canvas, engine, skin, isDead)

        canvas.restore()
    }

    /** Soft contact shadow on the causeway, growing as the bird drops towards it. */
    private fun drawBirdShadow(canvas: Canvas, engine: GameEngine) {
        val height = ((GameEngine.PLAYABLE_HEIGHT - engine.birdY) / GameEngine.PLAYABLE_HEIGHT).coerceIn(0f, 1f)
        val spread = 0.5f + 0.5f * (1f - height)
        canvas.save()
        canvas.translate(engine.birdX + 8f, GameEngine.PLAYABLE_HEIGHT + 8f)
        canvas.scale(36f * spread, 9f * spread)
        shadowPaint.shader = birdShadowShader
        canvas.drawCircle(0f, 0f, 1f, shadowPaint)
        shadowPaint.shader = null
        canvas.restore()
    }

    private fun drawBirdTail(canvas: Canvas, skin: BirdSkin) {
        for (i in birdTailAngles.indices) {
            canvas.save()
            canvas.translate(-12f, 1f)
            canvas.rotate(birdTailAngles[i])
            fillPaint.color = birdTailColors[i]
            canvas.drawPath(birdTailPath, fillPaint)
            strokePaint.color = skin.outline
            strokePaint.strokeWidth = 2f
            canvas.drawPath(birdTailPath, strokePaint)
            canvas.restore()
        }
    }

    private fun drawBirdCrest(canvas: Canvas, skin: BirdSkin) {
        fillPaint.color = skin.crest
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2f
        for (path in birdCrestPaths) {
            canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, strokePaint)
        }
        strokePaint.color = Color.argb(110, 255, 255, 255)
        strokePaint.strokeWidth = 1.6f
        canvas.drawPath(birdCrestPaths[1], strokePaint)
    }

    private fun drawBirdBackWing(canvas: Canvas, engine: GameEngine, skin: BirdSkin, isDead: Boolean) {
        val flap = if (isDead) 3f else sin(engine.wingPhase) * 8f
        val tilt = if (isDead) 14f else sin(engine.wingPhase) * 20f
        canvas.save()
        canvas.translate(-9f, -1f + flap * 0.2f)
        canvas.rotate(-tilt * 0.5f)
        fillPaint.color = skin.wingBottom
        workRect.set(-13f, -8f, 13f, 8f)
        canvas.drawOval(workRect, fillPaint)
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2f
        canvas.drawOval(workRect, strokePaint)
        canvas.restore()
    }

    private fun drawBirdWing(canvas: Canvas, engine: GameEngine, skin: BirdSkin, isDead: Boolean) {
        val flap = if (isDead) 4f else sin(engine.wingPhase) * 9f
        val tilt = if (isDead) 18f else sin(engine.wingPhase) * 24f

        canvas.save()
        canvas.translate(-4f, 2f + flap * 0.28f)
        canvas.rotate(tilt)

        fillPaint.shader = cachedBirdWingShader
        workRect.set(-15f, -10f, 15f, 10f)
        canvas.drawOval(workRect, fillPaint)
        fillPaint.shader = null

        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.2f
        canvas.drawOval(workRect, strokePaint)

        strokePaint.color = Color.argb(70, 15, 23, 42)
        strokePaint.strokeWidth = 1.4f
        for (path in birdWingFeatherPaths) canvas.drawPath(path, strokePaint)

        strokePaint.color = Color.argb(145, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawPath(birdWingHighlightPath, strokePaint)
        canvas.restore()
    }

    private fun drawBirdBeak(canvas: Canvas, skin: BirdSkin) {
        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.1f

        fillPaint.shader = beakUpperShader
        canvas.drawPath(birdBeakUpperPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(birdBeakUpperPath, strokePaint)

        fillPaint.color = Color.rgb(234, 88, 12)
        canvas.drawPath(birdBeakLowerPath, fillPaint)
        canvas.drawPath(birdBeakLowerPath, strokePaint)

        strokePaint.color = Color.argb(140, 120, 53, 15)
        strokePaint.strokeWidth = 1.6f
        canvas.drawPath(birdBeakHighlightPath, strokePaint)

        fillPaint.color = Color.argb(120, 120, 53, 15)
        canvas.drawCircle(18.5f, 0.6f, 1f, fillPaint)
    }

    private fun drawBirdEye(canvas: Canvas, engine: GameEngine, skin: BirdSkin, isDead: Boolean) {
        val eyeCx = 9.5f
        val eyeCy = -5.6f
        val eyeR = 8.4f

        strokePaint.color = skin.outline
        workRect.set(eyeCx - eyeR, eyeCy - eyeR, eyeCx + eyeR, eyeCy + eyeR)

        if (!isDead && engine.isBlinking) {
            strokePaint.strokeWidth = 3f
            canvas.drawArc(workRect, 205f, 130f, false, strokePaint)
            strokePaint.strokeWidth = 2f
            canvas.drawLine(eyeCx + 1.5f, eyeCy - 8.2f, eyeCx + 3.6f, eyeCy - 11f, strokePaint)
            canvas.drawLine(eyeCx + 6.2f, eyeCy - 8.6f, eyeCx + 9.4f, eyeCy - 10.6f, strokePaint)
            return
        }

        fillPaint.color = Color.WHITE
        canvas.drawCircle(eyeCx, eyeCy, eyeR, fillPaint)
        strokePaint.strokeWidth = 2.2f
        canvas.drawCircle(eyeCx, eyeCy, eyeR, strokePaint)

        if (isDead) {
            strokePaint.color = Color.rgb(15, 23, 42)
            strokePaint.strokeWidth = 2.6f
            canvas.drawLine(eyeCx - 3.2f, eyeCy - 3.2f, eyeCx + 3.2f, eyeCy + 3.2f, strokePaint)
            canvas.drawLine(eyeCx + 3.2f, eyeCy - 3.2f, eyeCx - 3.2f, eyeCy + 3.2f, strokePaint)
            return
        }

        fillPaint.color = skin.bodyShadow
        canvas.drawCircle(eyeCx + 0.9f, eyeCy + 0.2f, 5f, fillPaint)
        fillPaint.color = Color.rgb(11, 18, 32)
        canvas.drawCircle(eyeCx + 1.1f, eyeCy + 0.2f, 3f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(eyeCx - 0.6f, eyeCy - 2f, 1.9f, fillPaint)
        canvas.drawCircle(eyeCx + 2.4f, eyeCy + 1.6f, 0.9f, fillPaint)

        strokePaint.color = skin.outline
        strokePaint.strokeWidth = 2.6f
        canvas.drawArc(workRect, 200f, 140f, false, strokePaint)

        strokePaint.strokeWidth = 2f
        canvas.drawLine(eyeCx + 1.5f, eyeCy - 8.2f, eyeCx + 3.6f, eyeCy - 11f, strokePaint)
        canvas.drawLine(eyeCx + 6.2f, eyeCy - 8.6f, eyeCx + 9.4f, eyeCy - 10.6f, strokePaint)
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
            drawHudChip(canvas, pauseButtonRect, "||")
            right -= btnSize + gap
        } else {
            pauseButtonRect.setEmpty()
        }

        muteButtonRect.set(right - btnSize, top, right, top + btnSize)
        drawHudChip(canvas, muteButtonRect, if (engine.sound.isMuted) "MUTE" else "SFX")
        right -= btnSize + gap

        hapticButtonRect.set(right - btnSize, top, right, top + btnSize)
        drawHudChip(canvas, hapticButtonRect, if (engine.haptics.isEnabled) "VIB" else "NO VIB")
    }

    private fun drawHudChip(canvas: Canvas, rect: RectF, symbol: String) {
        fillPaint.color = Color.argb(175, 15, 23, 42)
        canvas.drawRoundRect(rect, 12f, 12f, fillPaint)
        strokePaint.color = Color.argb(95, 255, 255, 255)
        strokePaint.strokeWidth = 1.6f
        canvas.drawRoundRect(rect, 12f, 12f, strokePaint)

        textPaint.textSize = if (symbol.length > 4) 10f else 13f
        textPaint.color = Color.WHITE
        canvas.drawText(symbol, rect.centerX(), rect.centerY() + 4.5f, textPaint)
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
        drawHudChip(canvas, hapticButtonRect, if (engine.haptics.isEnabled) "VIB" else "NO VIB")
        drawHudChip(canvas, muteButtonRect, if (engine.sound.isMuted) "MUTE" else "SFX")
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
