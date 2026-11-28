package com.lunardescent.game

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class Hit(val r: RectF, val action: Int)

/**
 * Draws the game into a small "video memory" bitmap (roughly 320 px wide, like
 * a DOS graphics mode) and scales it up by an integer factor with no filtering.
 *
 * The layout adapts to whatever screen it's given: the 320-unit-wide playfield
 * is always fully visible; extra height becomes sky. Controls go beside the
 * playfield when there's room (wide screens) or underneath it otherwise.
 */
class Renderer(private val game: Game) {
    private val paint = Paint().apply { isAntiAlias = false; isDither = false; strokeWidth = 0f }
    private val blit = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    private val scanPaint = Paint().apply { color = 0x48000000 }
    private val path = Path()
    private val fillPath = Path()
    private val rnd = java.util.Random()

    var scale = 1; private set
    var bufW = 1; private set
    var bufH = 1; private set
    var offX = 0; private set
    var offY = 0; private set
    private var bitmap: Bitmap? = null
    private var bc: Canvas? = null
    private val srcR = Rect()
    private val dstR = Rect()

    val safe = RectF()
    val play = RectF()
    val panel = RectF()
    var sideMode = false; private set
    var ts = 1; private set
    private var hudH = 40f

    val btnL = RectF()
    val btnR = RectF()
    val btnT = RectF()
    val btnP = RectF()

    private val hits = ArrayList<Hit>()
    private val dither = HashMap<VisualStyle, BitmapShader>()

    // ---------------------------------------------------------------- layout

    fun layout(w: Int, h: Int, inL: Int, inT: Int, inR: Int, inB: Int) {
        if (w <= 0 || h <= 0) return
        val corner = (min(w, h) * 0.012f).toInt()
        val l = max(inL, corner)
        val t = max(inT, corner)
        val r = max(inR, corner)
        val b = max(inB, corner)
        var s = max(1, min((w - l - r) / 320, (h - t - b) / 200))
        while (true) {
            bufW = w / s
            bufH = h / s
            offX = (w - bufW * s) / 2
            offY = (h - bufH * s) / 2
            safe.set((l / s).toFloat(), (t / s).toFloat(), (bufW - r / s).toFloat(), (bufH - b / s).toFloat())
            ts = if (7 * s < 28) 2 else 1
            hudH = (4 * 9 * ts + 6).toFloat()
            val sw = safe.width()
            val sh = safe.height()
            val px = floor(safe.centerX() - 160f)
            val side = (sw - 320f) / 2f
            if (side * s >= 260f && sh >= 200f) {
                sideMode = true
                play.set(px, safe.top, px + 320f, safe.bottom)
                panel.setEmpty()
                break
            }
            sideMode = false
            var ctrl = ((sh - 200f) / 2f).coerceIn(52f, 140f)
            ctrl = max(ctrl, ceil(300f / s))
            if (sh - ctrl >= 200f || s == 1) {
                play.set(px, safe.top, px + 320f, safe.bottom - ctrl)
                panel.set(safe.left, play.bottom, safe.right, safe.bottom)
                break
            }
            s--
        }
        scale = s
        layoutButtons()
        val bm = bitmap
        if (bm == null || bm.width != bufW || bm.height != bufH) {
            bm?.recycle()
            val nb = Bitmap.createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888)
            bitmap = nb
            bc = Canvas(nb)
        }
        game.playH = play.height()
        game.hudH = hudH
    }

    private fun layoutButtons() {
        val pad = 4f
        val pw = max(16f, ceil(110f / scale))
        val ph = ceil(pw * 0.8f)
        if (sideMode) {
            val leftM = RectF(safe.left, safe.top, play.left, safe.bottom)
            val rightM = RectF(play.right, safe.top, safe.right, safe.bottom)
            val bh = min(leftM.height() * 0.42f, 80f)
            btnL.set(leftM.left + pad, leftM.bottom - pad - bh, leftM.centerX() - pad / 2f, leftM.bottom - pad)
            btnR.set(leftM.centerX() + pad / 2f, leftM.bottom - pad - bh, leftM.right - pad, leftM.bottom - pad)
            btnT.set(rightM.left + pad, rightM.bottom - pad - bh * 1.25f, rightM.right - pad, rightM.bottom - pad)
            btnP.set(rightM.right - pad - pw, rightM.top + pad, rightM.right - pad, rightM.top + pad + ph)
        } else {
            val bh = panel.height() - pad * 2f
            val bw = min(bh * 1.1f, (panel.width() - pad * 4f) * 0.25f)
            btnL.set(panel.left + pad, panel.top + pad, panel.left + pad + bw, panel.bottom - pad)
            btnR.set(btnL.right + pad, panel.top + pad, btnL.right + pad + bw, panel.bottom - pad)
            val tw = min(bh * 1.8f, panel.width() * 0.36f)
            btnT.set(panel.right - pad - tw, panel.top + pad, panel.right - pad, panel.bottom - pad)
            val cx = floor((btnR.right + btnT.left) / 2f)
            btnP.set(cx - pw / 2f, panel.top + pad, cx + pw / 2f, panel.top + pad + ph)
        }
        for (r in listOf(btnL, btnR, btnT, btnP)) {
            r.set(floor(r.left), floor(r.top), floor(r.right), floor(r.bottom))
        }
    }

    // ----------------------------------------------------------------- input

    fun toBufX(px: Float) = (px - offX) / scale
    fun toBufY(py: Float) = (py - offY) / scale

    fun hitTest(bx: Float, by: Float): Int {
        for (i in hits.indices.reversed()) {
            val r = hits[i].r
            if (bx >= r.left - 2f && bx <= r.right + 2f && by >= r.top - 2f && by <= r.bottom + 2f) {
                return hits[i].action
            }
        }
        return Act.NONE
    }

    fun inRect(r: RectF, bx: Float, by: Float, slack: Float = 3f) =
        !r.isEmpty && bx >= r.left - slack && bx <= r.right + slack && by >= r.top - slack && by <= r.bottom + slack

    // ---------------------------------------------------------------- render

    fun render(target: Canvas) {
        val bm = bitmap ?: return
        val c = bc ?: return
        val p = Palettes.of(game.settings.style)
        hits.clear()
        c.drawColor(p.bg)

        drawScene(c, p)

        val st = game.state
        val inGame = st == State.PLAYING || st == State.LANDED || st == State.CRASHED || st == State.PAUSED
        if (inGame) {
            drawHud(c, p)
            drawControls(c, p)
        }

        when (st) {
            State.PLAYING -> drawPlayingOverlay(c, p)
            State.LANDED, State.CRASHED -> drawMessage(c, p)
            State.PAUSED -> drawPause(c, p)
            State.TITLE -> drawTitle(c, p)
            State.HELP -> drawHelp(c, p)
            State.SETTINGS -> drawSettings(c, p)
            State.GAME_OVER -> drawGameOver(c, p)
        }

        target.drawColor(p.bg)
        srcR.set(0, 0, bufW, bufH)
        dstR.set(offX, offY, offX + bufW * scale, offY + bufH * scale)
        target.drawBitmap(bm, srcR, dstR, blit)

        if (game.settings.scanlines && scale >= 3) {
            val lh = max(1, scale / 3).toFloat()
            val right = (offX + bufW * scale).toFloat()
            for (row in 0 until bufH) {
                val y = (offY + row * scale + scale).toFloat() - lh
                target.drawRect(offX.toFloat(), y, right, y + lh, scanPaint)
            }
        }
    }

    // --------------------------------------------------------- world drawing

    private fun bx(wx: Float) = play.left + wx
    private fun by(wy: Float) = play.bottom - wy

    private fun drawScene(c: Canvas, p: Palette) {
        c.save()
        c.clipRect(play)
        drawStars(c, p)
        drawEarth(c, p)
        drawTerrain(c, p)
        if (game.exploded) drawDebris(c, p) else drawLanderWrapped(c, p)
        c.restore()
    }

    private fun pixel(c: Canvas, x: Float, y: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        val fx = floor(x); val fy = floor(y)
        c.drawRect(fx, fy, fx + 1f, fy + 1f, paint)
    }

    private fun drawStars(c: Canvas, p: Palette) {
        val s = game.stars
        val maxY = game.playH - 2f
        for (i in 0 until s.size / 2) {
            val x = s[i * 2]; val y = s[i * 2 + 1]
            if (y > maxY) continue
            if (y < game.terrain.heightAt(x) + 4f) continue
            val twinkle = i % 7 == 0 && ((game.clock * 1.7f + i) % 3f) < 0.25f
            if (twinkle) continue
            pixel(c, bx(x), by(y), if (i % 3 == 0) p.star else p.starDim)
        }
    }

    private fun drawEarth(c: Canvas, p: Palette) {
        val cx = play.left + 262f
        val cy = play.top + hudH + 20f
        val r = 9f
        if (p.filled) {
            c.save()
            path.reset()
            path.addCircle(cx, cy, r, Path.Direction.CW)
            c.clipPath(path)
            paint.style = Paint.Style.FILL
            paint.color = p.earthA
            c.drawCircle(cx, cy, r, paint)
            p.earthB?.let {
                paint.color = it
                c.drawCircle(cx - 3f, cy - 3f, 3.5f, paint)
                c.drawCircle(cx + 2f, cy + 3f, 2.5f, paint)
                c.drawCircle(cx - 5f, cy + 4f, 1.5f, paint)
            }
            paint.color = p.bg
            c.drawCircle(cx + 7f, cy - 2f, r, paint)
            c.restore()
        } else {
            paint.style = Paint.Style.STROKE
            paint.color = p.earthA
            c.drawCircle(cx, cy, r, paint)
            c.drawCircle(cx - 2f, cy, r * 0.75f, paint)
        }
    }

    private fun ditherShader(p: Palette): BitmapShader? {
        val a = p.terrainFill ?: return null
        val b = p.terrainFill2 ?: a
        val style = game.settings.style
        return dither.getOrPut(style) {
            val bm = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            bm.setPixel(0, 0, a); bm.setPixel(1, 1, a)
            bm.setPixel(1, 0, b); bm.setPixel(0, 1, b)
            BitmapShader(bm, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    private fun drawTerrain(c: Canvas, p: Palette) {
        val t = game.terrain
        path.reset()
        path.moveTo(bx(t.xs[0]), by(t.ys[0]))
        for (i in 1 until t.xs.size) path.lineTo(bx(t.xs[i]), by(t.ys[i]))

        val shader = ditherShader(p)
        if (shader != null) {
            fillPath.set(path)
            fillPath.lineTo(bx(Game.W), play.bottom + 1f)
            fillPath.lineTo(bx(0f), play.bottom + 1f)
            fillPath.close()
            paint.style = Paint.Style.FILL
            paint.shader = shader
            c.drawPath(fillPath, paint)
            paint.shader = null
        }
        paint.style = Paint.Style.STROKE
        paint.color = p.terrainLine
        c.drawPath(path, paint)

        for (pad in t.pads) {
            paint.color = p.pad
            val y = floor(by(pad.y))
            c.drawLine(bx(pad.x0), y, bx(pad.x1) + 1f, y, paint)
            c.drawLine(bx(pad.x0), y + 1f, bx(pad.x1) + 1f, y + 1f, paint)
            textC(c, "X${pad.mult}", bx((pad.x0 + pad.x1) / 2f), y + 4f, p.padLabel, ts)
        }
    }

    private var tX = 0f
    private var tY = 0f
    private var tCs = 1f
    private var tSn = 0f
    private fun lpx(lx: Float, ly: Float) = play.left + tX + lx * tCs + ly * tSn
    private fun lpy(lx: Float, ly: Float) = play.bottom - (tY - lx * tSn + ly * tCs)

    private fun poly(c: Canvas, pts: FloatArray, fill: Int?, line: Int?) {
        path.reset()
        path.moveTo(lpx(pts[0], pts[1]), lpy(pts[0], pts[1]))
        var i = 2
        while (i < pts.size) {
            path.lineTo(lpx(pts[i], pts[i + 1]), lpy(pts[i], pts[i + 1]))
            i += 2
        }
        path.close()
        if (fill != null) {
            paint.style = Paint.Style.FILL
            paint.color = fill
            c.drawPath(path, paint)
        }
        if (line != null) {
            paint.style = Paint.Style.STROKE
            paint.color = line
            c.drawPath(path, paint)
        }
    }

    private fun drawLanderWrapped(c: Canvas, p: Palette) {
        val l = game.lander
        val flame = game.state == State.PLAYING && l.thrusting
        drawLander(c, p, l.x, l.y, l.angle, flame)
        if (l.x < 10f) drawLander(c, p, l.x + Game.W, l.y, l.angle, flame)
        if (l.x > Game.W - 10f) drawLander(c, p, l.x - Game.W, l.y, l.angle, flame)
        // Off the top of the screen: show a marker.
        if (l.y - 8f > game.playH) {
            val x = floor(bx(l.x)) - 2f
            text(c, "↑", x, play.top + hudH + 2f, p.warn, 1)
        }
    }

    private fun drawLander(c: Canvas, p: Palette, x: Float, y: Float, angle: Float, flame: Boolean) {
        val r = Math.toRadians(angle.toDouble())
        tX = x; tY = y
        tCs = cos(r).toFloat(); tSn = sin(r).toFloat()

        if (flame) {
            val len = 3f + rnd.nextFloat() * 4.5f
            val outer = floatArrayOf(-1.6f, -4.4f, 1.6f, -4.4f, 0f, -4.4f - len)
            val inner = floatArrayOf(-0.6f, -4.4f, 0.6f, -4.4f, 0f, -4.4f - len * 0.55f)
            if (p.filled) {
                poly(c, outer, p.flameOuter, null)
                poly(c, inner, p.flameInner, null)
            } else {
                poly(c, outer, null, p.flameOuter)
                poly(c, inner, null, p.flameInner)
            }
        }
        poly(c, LanderShape.stage, p.stageFill, p.stageLine)
        poly(c, LanderShape.nozzle, p.cabinFill, p.landerLine)
        poly(c, LanderShape.cabin, p.cabinFill, p.landerLine)
        poly(c, LanderShape.window, p.window, null)
        paint.style = Paint.Style.STROKE
        paint.color = p.landerLine
        val ln = LanderShape.lines
        var i = 0
        while (i < ln.size) {
            c.drawLine(lpx(ln[i], ln[i + 1]), lpy(ln[i], ln[i + 1]), lpx(ln[i + 2], ln[i + 3]), lpy(ln[i + 2], ln[i + 3]), paint)
            i += 4
        }
    }

    private fun drawDebris(c: Canvas, p: Palette) {
        paint.style = Paint.Style.STROKE
        paint.color = p.landerLine
        for (d in game.debris) {
            c.drawLine(bx(d.x - d.hx), by(d.y - d.hy), bx(d.x + d.hx), by(d.y + d.hy), paint)
        }
        for (s in game.sparks) pixel(c, bx(s.x), by(s.y), if (s.alt) p.sparkA else p.sparkB)
    }

    // ------------------------------------------------------------------ text

    private fun text(c: Canvas, s: String, x: Float, y: Float, color: Int, sc: Int = ts) {
        paint.style = Paint.Style.FILL
        paint.color = color
        var cx = floor(x)
        val cy = floor(y)
        val k = sc.toFloat()
        for (ch in s) {
            val g = PixelFont.glyph(ch)
            if (g != null) {
                for (row in 0 until PixelFont.GLYPH_H) {
                    val bits = g[row]
                    if (bits == 0) continue
                    for (col in 0 until PixelFont.GLYPH_W) {
                        if (((bits shr (4 - col)) and 1) == 1) {
                            c.drawRect(cx + col * k, cy + row * k, cx + (col + 1) * k, cy + (row + 1) * k, paint)
                        }
                    }
                }
            }
            cx += PixelFont.ADVANCE * k
        }
    }

    private fun textW(s: String, sc: Int = ts) = PixelFont.width(s, sc).toFloat()

    private fun textC(c: Canvas, s: String, cx: Float, y: Float, color: Int, sc: Int = ts) =
        text(c, s, cx - textW(s, sc) / 2f, y, color, sc)

    private fun blinkOn(rate: Float = 2f) = (game.clock * rate) % 1f < 0.6f

    // ------------------------------------------------------------------- HUD

    private fun drawHud(c: Canvas, p: Palette) {
        val g = game
        val l = g.lander
        val lh = 9f * ts
        val x0 = play.left + 4f
        var y = play.top + 4f
        val secs = g.time.toInt()
        val lowFuel = g.fuel < Game.LOW_FUEL

        fun row(x: Float, yy: Float, label: String, value: String, warn: Boolean) {
            text(c, label, x, yy, p.hudLabel)
            val vc = if (warn) (if (blinkOn(3f)) p.warn else p.hudValue) else p.hudValue
            text(c, value, x + textW(label) + PixelFont.ADVANCE * ts, yy, vc)
        }

        row(x0, y, "SCORE", String.format(Locale.US, "%06d", g.score), false); y += lh
        row(x0, y, "TIME ", String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60), false); y += lh
        row(x0, y, "FUEL ", String.format(Locale.US, "%04d", g.fuel.toInt()), lowFuel); y += lh
        row(x0, y, "LEVEL", String.format(Locale.US, "%d", g.level), false)

        val rx = play.right - 4f - textW("H-SPD 99.9→")
        y = play.top + 4f
        val alt = g.altitude().toInt().coerceAtMost(9999)
        row(rx, y, "ALT  ", String.format(Locale.US, "%4d", alt), false); y += lh
        val hArrow = when { l.vx > 0.05f -> "→"; l.vx < -0.05f -> "←"; else -> " " }
        row(rx, y, "H-SPD", String.format(Locale.US, "%4.1f", min(99.9f, kotlin.math.abs(l.vx))) + hArrow,
            kotlin.math.abs(l.vx) > Game.SAFE_VX); y += lh
        val vArrow = when { l.vy < -0.05f -> "↓"; l.vy > 0.05f -> "↑"; else -> " " }
        row(rx, y, "V-SPD", String.format(Locale.US, "%4.1f", min(99.9f, kotlin.math.abs(l.vy))) + vArrow,
            l.vy < -Game.SAFE_VY); y += lh
        row(rx, y, "ANGLE", String.format(Locale.US, "%3d°", l.angle.toInt()),
            kotlin.math.abs(l.angle) > Game.SAFE_ANGLE)
    }

    private fun drawPlayingOverlay(c: Canvas, p: Palette) {
        val g = game
        if (g.readyTimer > 0f) {
            messageBox(c, p, listOf(
                Line("LEVEL ${g.level}", p.title, sc = 2 * ts),
                Line("GET READY", if (blinkOn(3f)) p.text else p.textDim),
            ), play.centerX(), play.top + hudH + (play.height() - hudH) * 0.3f)
            return
        }
        val msg = when {
            g.fuel <= 0f -> "OUT OF FUEL"
            g.fuel < Game.LOW_FUEL -> "LOW FUEL"
            else -> null
        }
        if (msg != null && blinkOn(2.5f)) textC(c, msg, play.centerX(), play.top + hudH + 2f, p.warn)
    }

    // -------------------------------------------------------------- controls

    private fun drawControls(c: Canvas, p: Palette) {
        val g = game
        if (!sideMode) {
            paint.style = Paint.Style.STROKE
            paint.color = p.buttonLine
            c.drawLine(panel.left, panel.top, panel.right, panel.top, paint)
        }
        val active = g.state == State.PLAYING
        if (g.settings.tilt) {
            val cx = (btnL.left + btnR.right) / 2f
            val cy = btnL.centerY()
            textC(c, "TILT", cx, cy - 13f * ts, p.textDim)
            textC(c, "PHONE", cx, cy - 4f * ts, p.textDim)
            textC(c, "TO STEER", cx, cy + 5f * ts, p.textDim)
        } else {
            button(c, p, btnL, active && g.rotL, 0)
            button(c, p, btnR, active && g.rotR, 1)
        }
        button(c, p, btnT, active && g.thrustIn && g.fuel > 0f, 2)
        if (g.state != State.PAUSED) {
            paint.style = Paint.Style.STROKE
            paint.color = p.buttonLine
            c.drawRect(btnP.left, btnP.top, btnP.right - 1f, btnP.bottom - 1f, paint)
            paint.style = Paint.Style.FILL
            paint.color = p.text
            val bw = max(2f, floor(btnP.width() / 7f))
            val bh = floor(btnP.height() * 0.5f)
            val top = floor(btnP.centerY() - bh / 2f)
            val cx = floor(btnP.centerX())
            c.drawRect(cx - bw * 1.5f, top, cx - bw * 0.5f, top + bh, paint)
            c.drawRect(cx + bw * 0.5f, top, cx + bw * 1.5f, top + bh, paint)
            hits.add(Hit(RectF(btnP), Act.PAUSE))
        }
    }

    private fun button(c: Canvas, p: Palette, r: RectF, pressed: Boolean, kind: Int) {
        paint.style = Paint.Style.FILL
        paint.color = if (pressed) p.buttonPressed else p.buttonFill
        c.drawRect(r, paint)
        paint.style = Paint.Style.STROKE
        paint.color = p.buttonLine
        c.drawRect(r.left, r.top, r.right - 1f, r.bottom - 1f, paint)
        c.drawRect(r.left + 2f, r.top + 2f, r.right - 3f, r.bottom - 3f, paint)

        val cx = floor(r.centerX())
        val cy = floor(r.centerY())
        val sz = floor(min(r.width() * 0.3f, r.height() * 0.22f))
        val iconColor = if (pressed && !p.filled) p.bg else p.text
        path.reset()
        when (kind) {
            0 -> { path.moveTo(cx - sz, cy); path.lineTo(cx + sz * 0.7f, cy - sz); path.lineTo(cx + sz * 0.7f, cy + sz) }
            1 -> { path.moveTo(cx + sz, cy); path.lineTo(cx - sz * 0.7f, cy - sz); path.lineTo(cx - sz * 0.7f, cy + sz) }
            else -> {
                val labelRoom = r.height() > sz * 2f + 7f * ts + 14f
                val icy = if (labelRoom) cy - 5f * ts else cy
                path.moveTo(cx, icy - sz); path.lineTo(cx + sz, icy + sz * 0.7f); path.lineTo(cx - sz, icy + sz * 0.7f)
                if (labelRoom) textC(c, "THRUST", cx, icy + sz + 4f, iconColor)
            }
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = iconColor
        c.drawPath(path, paint)
    }

    // ----------------------------------------------------------------- menus

    private class Line(val text: String, val color: Int, val action: Int = Act.NONE, val sc: Int = 0)

    private fun itemH() = max(7f * ts + 8f, ceil(110f / scale))

    private fun measure(lines: List<Line>): Pair<Float, Float> {
        var w = 0f
        var h = 0f
        for (ln in lines) {
            val sc = if (ln.sc > 0) ln.sc else ts
            if (ln.action != Act.NONE) {
                w = max(w, textW(ln.text, sc) + 16f)
                h += itemH() + 3f
            } else if (ln.text.isEmpty()) {
                h += 4f * ts
            } else {
                w = max(w, textW(ln.text, sc))
                h += 10f * sc
            }
        }
        return Pair(w, h)
    }

    private fun box(c: Canvas, p: Palette, left: Float, top: Float, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.color = p.panel
        c.drawRect(left, top, left + w, top + h, paint)
        paint.style = Paint.Style.STROKE
        paint.color = p.accent
        c.drawRect(left, top, left + w - 1f, top + h - 1f, paint)
        c.drawRect(left + 2f, top + 2f, left + w - 3f, top + h - 3f, paint)
    }

    private fun menu(c: Canvas, p: Palette, lines: List<Line>, cx: Float, cy: Float, minW: Float = 0f) {
        val (mw, mh) = measure(lines)
        val w = min(safe.width() - 2f, max(mw + 20f, minW))
        val h = mh + 14f
        val left = floor(cx - w / 2f)
        val top = floor((cy - h / 2f).coerceIn(safe.top, max(safe.top, safe.bottom - h)))
        box(c, p, left, top, w, h)
        var y = top + 8f
        val ih = itemH()
        for (ln in lines) {
            val sc = if (ln.sc > 0) ln.sc else ts
            if (ln.action != Act.NONE) {
                val r = RectF(left + 6f, y, left + w - 6f, y + ih)
                paint.style = Paint.Style.STROKE
                paint.color = p.buttonLine
                c.drawRect(r.left, r.top, r.right - 1f, r.bottom - 1f, paint)
                textC(c, ln.text, r.centerX(), floor(r.centerY() - 3.5f * sc), ln.color, sc)
                hits.add(Hit(r, ln.action))
                y += ih + 3f
            } else if (ln.text.isEmpty()) {
                y += 4f * ts
            } else {
                textC(c, ln.text, left + w / 2f, y, ln.color, sc)
                y += 10f * sc
            }
        }
    }

    private fun messageBox(c: Canvas, p: Palette, lines: List<Line>, cx: Float, cy: Float) =
        menu(c, p, lines, cx, cy)

    private fun drawMessage(c: Canvas, p: Palette) {
        val g = game
        val lines = ArrayList<Line>()
        lines.add(Line(g.msgTitle, if (g.msgGood) p.good else p.warn))
        lines.add(Line("", p.text))
        for (m in g.msgLines) lines.add(Line(m, p.text))
        lines.add(Line("", p.text))
        lines.add(Line(if (g.msgTimer >= Game.MSG_DELAY && blinkOn()) "TAP TO CONTINUE" else " ", p.textDim))
        messageBox(c, p, lines, play.centerX(), play.top + hudH + (play.height() - hudH) * 0.3f)
    }

    private fun drawTitle(c: Canvas, p: Palette) {
        val tsc = if (ts == 1) 3 else 4
        menu(c, p, listOf(
            Line("LUNAR", p.title, sc = tsc),
            Line("DESCENT", p.title, sc = tsc),
            Line("", p.text),
            Line("HIGH SCORE " + String.format(Locale.US, "%06d", game.settings.highScore), p.textDim),
            Line("", p.text),
            Line("START GAME", p.text, Act.START),
            Line("HOW TO PLAY", p.text, Act.HELP),
            Line("SETTINGS", p.text, Act.SETTINGS),
        ), safe.centerX(), safe.centerY(), minW = 200f)
    }

    private fun drawHelp(c: Canvas, p: Palette) {
        val t = p.text
        val d = p.textDim
        menu(c, p, listOf(
            Line("HOW TO PLAY", p.title, sc = 2),
            Line("", t),
            Line("LAND ON A FLAT PAD.", t),
            Line("NARROW PADS SCORE MORE.", t),
            Line("", t),
            Line("TOUCH DOWN GENTLY:", t),
            Line("V-SPD UNDER 3", d),
            Line("H-SPD UNDER 2", d),
            Line("ANGLE UNDER 10°", d),
            Line("", t),
            Line("FUEL IS LIMITED.", t),
            Line("A CRASH COSTS 200 FUEL.", t),
            Line("GOOD LANDINGS ADD FUEL.", t),
            Line("NO FUEL = GAME OVER.", t),
            Line("", t),
            Line("BACK", t, Act.BACK),
        ), safe.centerX(), safe.centerY(), minW = 200f)
    }

    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"

    private fun drawSettings(c: Canvas, p: Palette) {
        val s = game.settings
        val t = p.text
        menu(c, p, listOf(
            Line("SETTINGS", p.title, sc = 2),
            Line("", t),
            Line("STYLE: " + s.style.label, t, Act.STYLE),
            Line("CONTROLS: " + if (s.tilt) "TILT" else "BUTTONS", t, Act.CONTROLS),
            Line("SOUND: " + onOff(s.sound), t, Act.SOUND),
            Line("VIBRATION: " + onOff(s.vibration), t, Act.VIBRATION),
            Line("SCANLINES: " + onOff(s.scanlines), t, Act.SCANLINES),
            Line("BACK", t, Act.BACK),
        ), safe.centerX(), safe.centerY(), minW = 220f)
    }

    private fun drawPause(c: Canvas, p: Palette) {
        val t = p.text
        menu(c, p, listOf(
            Line("PAUSED", p.title, sc = 2),
            Line("", t),
            Line("RESUME", t, Act.RESUME),
            Line("RESTART", t, Act.RESTART),
            Line("SETTINGS", t, Act.SETTINGS),
            Line("QUIT TO TITLE", t, Act.QUIT),
        ), play.centerX(), play.centerY(), minW = 180f)
    }

    private fun drawGameOver(c: Canvas, p: Palette) {
        val g = game
        val lines = ArrayList<Line>()
        lines.add(Line("GAME OVER", p.warn, sc = 2 * ts))
        lines.add(Line("", p.text))
        lines.add(Line("FINAL SCORE " + String.format(Locale.US, "%06d", g.score), p.text))
        lines.add(Line("LEVEL REACHED ${g.level}", p.textDim))
        if (g.newHigh) lines.add(Line(if (blinkOn(3f)) "NEW HIGH SCORE!" else " ", p.title))
        lines.add(Line("", p.text))
        lines.add(Line(if (g.stateTime >= 1.5f && blinkOn()) "TAP TO CONTINUE" else " ", p.textDim))
        menu(c, p, lines, play.centerX(), play.top + play.height() * 0.4f, minW = 200f)
    }
}
