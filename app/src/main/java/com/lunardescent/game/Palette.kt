package com.lunardescent.game

enum class VisualStyle(val label: String) {
    CGA("CGA VECTOR"),
    EGA("EGA 16-COLOR"),
    MONO("GREEN MONO"),
}

/** All colors used by the renderer for one visual style. */
class Palette(
    val bg: Int,
    val panel: Int,
    val star: Int,
    val starDim: Int,
    val terrainLine: Int,
    val terrainFill: Int?,
    val terrainFill2: Int?,
    val pad: Int,
    val padLabel: Int,
    val landerLine: Int,
    val cabinFill: Int?,
    val stageFill: Int?,
    val stageLine: Int,
    val window: Int,
    val flameOuter: Int,
    val flameInner: Int,
    val hudLabel: Int,
    val hudValue: Int,
    val warn: Int,
    val good: Int,
    val title: Int,
    val text: Int,
    val textDim: Int,
    val accent: Int,
    val buttonLine: Int,
    val buttonFill: Int,
    val buttonPressed: Int,
    val earthA: Int,
    val earthB: Int?,
    val sparkA: Int,
    val sparkB: Int,
    val filled: Boolean,
)

object Palettes {
    private fun c(v: Long) = v.toInt()

    // Standard 16-color IBM PC (CGA/EGA) palette.
    private val BLACK = c(0xFF000000)
    private val BLUE = c(0xFF0000AA)
    private val GREEN = c(0xFF00AA00)
    private val CYAN = c(0xFF00AAAA)
    private val BROWN = c(0xFFAA5500)
    private val LGRAY = c(0xFFAAAAAA)
    private val DGRAY = c(0xFF555555)
    private val LBLUE = c(0xFF5555FF)
    private val LGREEN = c(0xFF55FF55)
    private val LCYAN = c(0xFF55FFFF)
    private val LRED = c(0xFFFF5555)
    private val LMAGENTA = c(0xFFFF55FF)
    private val YELLOW = c(0xFFFFFF55)
    private val WHITE = c(0xFFFFFFFF)

    /** CGA mode 4, palette 1 high intensity: black / cyan / magenta / white. */
    val CGA = Palette(
        bg = BLACK, panel = BLACK, star = WHITE, starDim = LCYAN,
        terrainLine = WHITE, terrainFill = null, terrainFill2 = null,
        pad = LCYAN, padLabel = LMAGENTA,
        landerLine = WHITE, cabinFill = null, stageFill = null, stageLine = LCYAN, window = LCYAN,
        flameOuter = LMAGENTA, flameInner = WHITE,
        hudLabel = LCYAN, hudValue = WHITE, warn = LMAGENTA, good = LCYAN,
        title = LMAGENTA, text = WHITE, textDim = LCYAN, accent = LCYAN,
        buttonLine = LCYAN, buttonFill = BLACK, buttonPressed = LMAGENTA,
        earthA = LCYAN, earthB = null, sparkA = LMAGENTA, sparkB = WHITE,
        filled = false,
    )

    /** EGA 16 colors, filled shapes with dithered terrain. */
    val EGA = Palette(
        bg = BLACK, panel = BLUE, star = WHITE, starDim = DGRAY,
        terrainLine = LGRAY, terrainFill = DGRAY, terrainFill2 = BLACK,
        pad = YELLOW, padLabel = WHITE,
        landerLine = WHITE, cabinFill = LGRAY, stageFill = BROWN, stageLine = YELLOW, window = CYAN,
        flameOuter = LRED, flameInner = YELLOW,
        hudLabel = LCYAN, hudValue = WHITE, warn = LRED, good = LGREEN,
        title = YELLOW, text = WHITE, textDim = LGRAY, accent = LCYAN,
        buttonLine = LGRAY, buttonFill = BLUE, buttonPressed = LBLUE,
        earthA = LBLUE, earthB = GREEN, sparkA = YELLOW, sparkB = LRED,
        filled = true,
    )

    /** Green-phosphor monochrome monitor. */
    private val G_BRIGHT = c(0xFF33FF33)
    private val G_MID = c(0xFF22B022)
    private val G_DIM = c(0xFF146614)
    private val G_BG = c(0xFF020A02)

    val MONO = Palette(
        bg = G_BG, panel = G_BG, star = G_MID, starDim = G_DIM,
        terrainLine = G_BRIGHT, terrainFill = null, terrainFill2 = null,
        pad = G_BRIGHT, padLabel = G_MID,
        landerLine = G_BRIGHT, cabinFill = null, stageFill = null, stageLine = G_BRIGHT, window = G_MID,
        flameOuter = G_MID, flameInner = G_BRIGHT,
        hudLabel = G_MID, hudValue = G_BRIGHT, warn = G_BRIGHT, good = G_BRIGHT,
        title = G_BRIGHT, text = G_BRIGHT, textDim = G_MID, accent = G_MID,
        buttonLine = G_MID, buttonFill = G_BG, buttonPressed = G_DIM,
        earthA = G_DIM, earthB = null, sparkA = G_BRIGHT, sparkB = G_MID,
        filled = false,
    )

    fun of(style: VisualStyle): Palette = when (style) {
        VisualStyle.CGA -> CGA
        VisualStyle.EGA -> EGA
        VisualStyle.MONO -> MONO
    }
}
