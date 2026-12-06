package com.floppywing.game.engine

import android.graphics.Color

enum class GameState {
    TITLE_MENU,
    READY,
    PLAYING,
    PAUSED,
    GAME_OVER
}

enum class MedalTier(val label: String) {
    NONE("No Medal"),
    BRONZE("Bronze"),
    SILVER("Silver"),
    GOLD("Gold"),
    PLATINUM("Platinum");

    companion object {
        fun fromScore(score: Int): MedalTier = when {
            score >= 40 -> PLATINUM
            score >= 30 -> GOLD
            score >= 20 -> SILVER
            score >= 10 -> BRONZE
            else -> NONE
        }
    }
}

enum class BirdSkin(
    val displayName: String,
    val bodyHighlight: Int,
    val bodyMid: Int,
    val bodyShadow: Int,
    val belly: Int,
    val wingBottom: Int,
    val tail: Int,
    val crest: Int,
    val outline: Int
) {
    SUNBURST(
        displayName = "Sunburst",
        bodyHighlight = Color.rgb(254, 240, 138),
        bodyMid = Color.rgb(251, 191, 36),
        bodyShadow = Color.rgb(217, 119, 6),
        belly = Color.argb(225, 255, 251, 235),
        wingBottom = Color.rgb(253, 230, 138),
        tail = Color.rgb(217, 119, 6),
        crest = Color.rgb(245, 158, 11),
        outline = Color.rgb(69, 26, 3)
    ),
    COBALT(
        displayName = "Cobalt",
        bodyHighlight = Color.rgb(186, 230, 253),
        bodyMid = Color.rgb(56, 189, 248),
        bodyShadow = Color.rgb(2, 132, 199),
        belly = Color.argb(235, 240, 249, 255),
        wingBottom = Color.rgb(186, 230, 253),
        tail = Color.rgb(3, 105, 161),
        crest = Color.rgb(14, 165, 233),
        outline = Color.rgb(8, 47, 73)
    ),
    SCARLET(
        displayName = "Scarlet",
        bodyHighlight = Color.rgb(254, 202, 202),
        bodyMid = Color.rgb(248, 113, 113),
        bodyShadow = Color.rgb(220, 38, 38),
        belly = Color.argb(230, 254, 242, 242),
        wingBottom = Color.rgb(252, 165, 165),
        tail = Color.rgb(185, 28, 28),
        crest = Color.rgb(239, 68, 68),
        outline = Color.rgb(69, 10, 10)
    )
}

class PipePair(
    var x: Float = 0f,
    var gapY: Float = 0f,
    var baseGapY: Float = 0f,
    var gapHeight: Float = 188f,
    var oscillationAmp: Float = 0f,
    var oscillationSpeed: Float = 0f,
    var oscillationPhase: Float = 0f,
    var passed: Boolean = false,
    val width: Float = 80f,
    var hasRing: Boolean = false,
    var ringCollected: Boolean = false,
    var ringOffsetY: Float = 0f
)

class FloatingPopup(
    var active: Boolean = false,
    var x: Float = 0f,
    var y: Float = 0f,
    var vy: Float = 0f,
    var text: String = "",
    var color: Int = Color.WHITE,
    var life: Float = 0f,
    var maxLife: Float = 0.72f
)

class CloudItem(
    var x: Float,
    var y: Float,
    var scale: Float,
    var speed: Float,
    var alpha: Float
)

class StarItem(
    val nx: Float,
    val ny: Float,
    val radius: Float,
    val phase: Float
)
