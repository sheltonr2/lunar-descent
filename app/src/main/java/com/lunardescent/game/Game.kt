package com.lunardescent.game

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class State { TITLE, HELP, SETTINGS, PLAYING, PAUSED, LANDED, CRASHED, GAME_OVER }

object Act {
    const val NONE = -1
    const val START = 1
    const val HELP = 2
    const val SETTINGS = 3
    const val BACK = 4
    const val STYLE = 5
    const val CONTROLS = 6
    const val SOUND = 7
    const val VIBRATION = 8
    const val SCANLINES = 9
    const val RESUME = 10
    const val RESTART = 11
    const val QUIT = 12
    const val PAUSE = 13
}

class Lander {
    var x = 160f
    var y = 100f
    var vx = 0f
    var vy = 0f
    /** Degrees, 0 = upright, positive = nose tilted right (clockwise). */
    var angle = 0f
    var thrusting = false
}

class Debris(
    var x: Float, var y: Float,
    var hx: Float, var hy: Float,
    var vx: Float, var vy: Float,
    val spin: Float,
) {
    var resting = false
}

class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val alt: Boolean)

/** Lander outline in local units (y up, origin at the lander's center). */
object LanderShape {
    val cabin = floatArrayOf(-3f, 1f, -3f, 4f, -1f, 6f, 1f, 6f, 3f, 4f, 3f, 1f)
    val stage = floatArrayOf(-4f, 1f, 4f, 1f, 4f, -2f, -4f, -2f)
    val nozzle = floatArrayOf(-1f, -2f, 1f, -2f, 2f, -4f, -2f, -4f)
    val window = floatArrayOf(-1f, 3f, 1f, 3f, 1f, 4f, -1f, 4f)
    /** Separate line segments: x1,y1,x2,y2 ... */
    val lines = floatArrayOf(
        -3f, -2f, -6f, -6f,   // left leg
        3f, -2f, 6f, -6f,     // right leg
        -7f, -6f, -5f, -6f,   // left foot
        5f, -6f, 7f, -6f,     // right foot
        0f, 6f, 0f, 8f,       // antenna
    )
    const val FOOT_Y = -6f

    val collision = floatArrayOf(
        -7f, -6f, 7f, -6f, -5f, -6f, 5f, -6f,
        -4.5f, -4f, 4.5f, -4f,
        -4f, 1f, 4f, 1f, -4f, -2f, 4f, -2f,
        -3f, 4f, 3f, 4f, -1f, 6f, 1f, 6f,
        -2f, -4f, 2f, -4f,
    )

    /** Every edge of the lander, for the explosion debris. */
    fun edges(): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (poly in listOf(cabin, stage, nozzle)) {
            val n = poly.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                out.add(floatArrayOf(poly[i * 2], poly[i * 2 + 1], poly[j * 2], poly[j * 2 + 1]))
            }
        }
        var i = 0
        while (i < lines.size) {
            out.add(floatArrayOf(lines[i], lines[i + 1], lines[i + 2], lines[i + 3]))
            i += 4
        }
        return out
    }
}

class Game(val settings: Settings, val sound: Sound) {
    companion object {
        const val W = Terrain.W
        const val GRAVITY = 1.62f       // m/s^2 (1 world unit = 1 m)
        const val THRUST = 4.6f
        const val ROT_SPEED = 150f      // deg/s
        const val FUEL_BURN = 25f       // units/s
        const val START_FUEL = 1000f
        const val LOW_FUEL = 150f
        const val CRASH_COST = 200f
        const val SAFE_VY = 3.0f
        const val HARD_VY = 4.5f
        const val SAFE_VX = 2.0f
        const val SAFE_ANGLE = 10f
        const val READY_TIME = 1.5f
        const val MSG_DELAY = 1.2f
    }

    private val rng = Random(System.nanoTime())

    var state = State.TITLE
    var pausedFrom = State.PLAYING
    private var settingsReturn = State.TITLE

    var terrain: Terrain = Terrain.generate(rng, 1)
    val lander = Lander()
    val debris = ArrayList<Debris>()
    val sparks = ArrayList<Spark>()
    var exploded = false

    var level = 1
    var score = 0
    var fuel = START_FUEL
    var time = 0f
    var readyTimer = 0f
    var stateTime = 0f
    var msgTimer = 0f
    var clock = 0f
    var newHigh = false

    var msgTitle = ""
    var msgLines: List<String> = emptyList()
    var msgGood = true

    // Layout info supplied by the renderer.
    var playH = 216f
    var hudH = 40f

    // Inputs.
    var rotL = false
    var rotR = false
    var thrustIn = false
    @Volatile var tiltAngle = 0f

    private var alarmT = 0f

    /** Star positions in world coordinates (x, y pairs). */
    val stars = FloatArray(240).also {
        val r = Random(1969)
        for (i in 0 until it.size / 2) {
            it[i * 2] = r.nextFloat() * W
            it[i * 2 + 1] = r.nextFloat() * 1400f
        }
    }

    var onSettingsChanged: (() -> Unit)? = null
    var onHaptic: ((Long) -> Unit)? = null
    var onExit: (() -> Unit)? = null

    init {
        titleScene()
    }

    private fun enterState(s: State) {
        state = s
        stateTime = 0f
    }

    private fun titleScene() {
        exploded = false
        debris.clear(); sparks.clear()
        val pad = terrain.pads.maxByOrNull { it.x1 - it.x0 }
        lander.angle = 0f; lander.vx = 0f; lander.vy = 0f; lander.thrusting = false
        if (pad != null) {
            lander.x = (pad.x0 + pad.x1) / 2f
            lander.y = pad.y - LanderShape.FOOT_Y
        } else {
            lander.x = 160f; lander.y = 150f
        }
    }

    private fun startAltitude(): Float = min(180f, playH - hudH - 14f)

    fun newGame() {
        level = 1
        score = 0
        fuel = START_FUEL
        time = 0f
        newHigh = false
        terrain = Terrain.generate(rng, level)
        newRound()
    }

    private fun newRound() {
        exploded = false
        debris.clear(); sparks.clear()
        lander.x = 30f + rng.nextFloat() * (W - 60f)
        lander.y = max(startAltitude(), terrain.maxHeight() + 30f)
        val drift = min(2f + (level - 1) * 1.2f, 12f)
        lander.vx = if (rng.nextBoolean()) drift else -drift
        lander.vy = 0f
        lander.angle = 0f
        lander.thrusting = false
        readyTimer = READY_TIME
        alarmT = 0f
        enterState(State.PLAYING)
        sound.play(660f, 0.06f, 0f, 0.04f, 880f, 0.08f)
    }

    // ---------------------------------------------------------------- update

    fun update(dt: Float) {
        clock += dt
        stateTime += dt
        sound.enabled = settings.sound
        when (state) {
            State.PLAYING -> {
                var t = dt
                while (t > 1e-6f && state == State.PLAYING) {
                    val h = min(t, 1f / 240f)
                    step(h)
                    t -= h
                }
            }
            State.LANDED, State.CRASHED -> {
                msgTimer += dt
                updateDebris(dt)
            }
            State.GAME_OVER -> updateDebris(dt)
            else -> {}
        }
        sound.thrust = state == State.PLAYING && lander.thrusting
    }

    private fun step(h: Float) {
        if (readyTimer > 0f) {
            readyTimer -= h
            lander.thrusting = false
            return
        }
        val l = lander
        if (settings.tilt) {
            val target = tiltAngle.coerceIn(-90f, 90f)
            val maxD = ROT_SPEED * 1.4f * h
            l.angle += (target - l.angle).coerceIn(-maxD, maxD)
        } else {
            if (rotL) l.angle -= ROT_SPEED * h
            if (rotR) l.angle += ROT_SPEED * h
        }
        l.angle = l.angle.coerceIn(-90f, 90f)

        l.thrusting = thrustIn && fuel > 0f
        var ax = 0f
        var ay = -GRAVITY
        if (l.thrusting) {
            fuel = max(0f, fuel - FUEL_BURN * h)
            val r = Math.toRadians(l.angle.toDouble())
            ax += (sin(r) * THRUST).toFloat()
            ay += (cos(r) * THRUST).toFloat()
        }
        l.vx += ax * h
        l.vy += ay * h
        l.x = Terrain.wrap(l.x + l.vx * h)
        l.y += l.vy * h
        val ceiling = playH + 150f
        if (l.y > ceiling) {
            l.y = ceiling
            if (l.vy > 0f) l.vy = 0f
        }
        time += h

        if (fuel in 0.01f..LOW_FUEL) {
            alarmT -= h
            if (alarmT <= 0f) {
                sound.play(988f, 0.07f)
                alarmT = 0.9f
            }
        }

        checkCollision()
    }

    private fun checkCollision() {
        val l = lander
        val r = Math.toRadians(l.angle.toDouble())
        val cs = cos(r).toFloat()
        val sn = sin(r).toFloat()
        val pts = LanderShape.collision
        var contact = false
        var i = 0
        while (i < pts.size) {
            val lx = pts[i]; val ly = pts[i + 1]
            val wx = l.x + lx * cs + ly * sn
            val wy = l.y - lx * sn + ly * cs
            if (wy <= terrain.heightAt(wx)) { contact = true; break }
            i += 2
        }
        if (!contact) {
            // Terrain peaks poking into the lander body.
            val xs = terrain.xs; val ys = terrain.ys
            for (k in xs.indices) {
                var dx = xs[k] - l.x
                if (dx > W / 2) dx -= W
                if (dx < -W / 2) dx += W
                if (abs(dx) > 8f) continue
                val dy = ys[k] - l.y
                val lx = dx * cs - dy * sn
                val ly = dx * sn + dy * cs
                if (lx in -4f..4f && ly in -2f..6f) { contact = true; break }
            }
        }
        if (contact) touchdown(cs, sn)
    }

    private fun touchdown(cs: Float, sn: Float) {
        val l = lander
        val fall = -l.vy
        val absVx = abs(l.vx)
        val absA = abs(l.angle)
        val fy = LanderShape.FOOT_Y
        val flx = Terrain.wrap(l.x + (-6f) * cs + fy * sn)
        val frx = Terrain.wrap(l.x + 6f * cs + fy * sn)
        val fly = l.y - (-6f) * sn + fy * cs
        val fry = l.y - 6f * sn + fy * cs
        val pad = terrain.pads.firstOrNull {
            flx >= it.x0 - 0.5f && frx <= it.x1 + 0.5f && flx < frx
        }
        val feetOnPad = pad != null && min(fly, fry) <= pad.y + 2f

        val ok = pad != null && feetOnPad && absA <= SAFE_ANGLE && absVx <= SAFE_VX && fall <= HARD_VY
        l.thrusting = false
        msgTimer = 0f
        if (ok && pad != null) {
            val perfect = fall <= 1.5f && absVx <= 1.0f && absA <= 4f
            val good = fall <= SAFE_VY
            val base: Int
            val bonus: Int
            if (perfect) {
                msgTitle = "PERFECT LANDING!"; base = 100; bonus = 150
                sound.play(523f, 0.08f, 659f, 0.08f, 784f, 0.08f, 1047f, 0.22f)
            } else if (good) {
                msgTitle = "GOOD LANDING"; base = 50; bonus = 75
                sound.play(523f, 0.08f, 659f, 0.08f, 784f, 0.16f)
            } else {
                msgTitle = "HARD LANDING"; base = 15; bonus = 0
                sound.play(392f, 0.1f, 330f, 0.16f)
            }
            val points = base * pad.mult
            score += points
            fuel += bonus
            val lines = ArrayList<String>()
            lines.add("$points POINTS  (X${pad.mult} PAD)")
            if (bonus > 0) lines.add("+$bonus FUEL BONUS")
            else lines.add("LANDER DAMAGED")
            msgLines = lines
            msgGood = true
            l.angle = 0f
            l.y = pad.y - fy
            l.vx = 0f; l.vy = 0f
            onHaptic?.invoke(if (perfect) 25L else 40L)
            enterState(State.LANDED)
        } else {
            msgTitle = "LANDER DESTROYED"
            val reason = when {
                pad == null || !feetOnPad -> "MISSED THE LANDING PAD"
                absA > SAFE_ANGLE -> "TILTED TOO FAR"
                absVx > SAFE_VX -> "TOO MUCH SIDEWAYS DRIFT"
                else -> "DESCENDING TOO FAST"
            }
            val cost = min(fuel, CRASH_COST).toInt()
            fuel = max(0f, fuel - CRASH_COST)
            msgLines = listOf(reason, "-$cost FUEL")
            msgGood = false
            explode()
            sound.crash()
            onHaptic?.invoke(220L)
            enterState(State.CRASHED)
        }
    }

    private fun explode() {
        exploded = true
        debris.clear(); sparks.clear()
        val l = lander
        val r = Math.toRadians(l.angle.toDouble())
        val cs = cos(r).toFloat()
        val sn = sin(r).toFloat()
        for (e in LanderShape.edges()) {
            val x1 = l.x + e[0] * cs + e[1] * sn
            val y1 = l.y - e[0] * sn + e[1] * cs
            val x2 = l.x + e[2] * cs + e[3] * sn
            val y2 = l.y - e[2] * sn + e[3] * cs
            debris.add(
                Debris(
                    (x1 + x2) / 2f, (y1 + y2) / 2f,
                    (x2 - x1) / 2f, (y2 - y1) / 2f,
                    l.vx * 0.4f + (rng.nextFloat() * 2f - 1f) * 18f,
                    6f + rng.nextFloat() * 26f,
                    (rng.nextFloat() * 2f - 1f) * 420f,
                )
            )
        }
        for (k in 0 until 60) {
            val a = Math.PI * rng.nextDouble()
            val sp = 6f + rng.nextFloat() * 40f
            sparks.add(
                Spark(
                    l.x, l.y,
                    (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(),
                    0.4f + rng.nextFloat() * 1.3f, rng.nextBoolean()
                )
            )
        }
    }

    private fun updateDebris(dt: Float) {
        val g = 9f
        for (d in debris) {
            if (d.resting) continue
            d.vy -= g * dt
            d.x = Terrain.wrap(d.x + d.vx * dt)
            d.y += d.vy * dt
            val a = Math.toRadians((d.spin * dt).toDouble())
            val cs = cos(a).toFloat(); val sn = sin(a).toFloat()
            val nhx = d.hx * cs + d.hy * sn
            val nhy = -d.hx * sn + d.hy * cs
            d.hx = nhx; d.hy = nhy
            val ground = terrain.heightAt(d.x)
            if (d.y <= ground + 0.5f) {
                d.y = ground + 0.5f
                if (d.vy < -8f) {
                    d.vy = -d.vy * 0.3f
                    d.vx *= 0.5f
                } else {
                    d.resting = true
                }
            }
        }
        val it = sparks.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.life -= dt
            s.vy -= g * dt
            s.x = Terrain.wrap(s.x + s.vx * dt)
            s.y += s.vy * dt
            if (s.life <= 0f || s.y < terrain.heightAt(s.x)) it.remove()
        }
    }

    // ----------------------------------------------------------------- input

    fun onTap(action: Int) {
        if (action != Act.NONE) {
            sound.play(1200f, 0.02f)
            onAction(action)
            return
        }
        when (state) {
            State.LANDED, State.CRASHED -> if (msgTimer >= MSG_DELAY) continueAfterMessage()
            State.GAME_OVER -> if (stateTime >= 1.5f) { titleScene(); enterState(State.TITLE) }
            else -> {}
        }
    }

    private fun continueAfterMessage() {
        if (fuel <= 0f) {
            gameOver()
            return
        }
        if (state == State.LANDED) {
            level++
            terrain = Terrain.generate(rng, level)
        }
        newRound()
    }

    private fun gameOver() {
        newHigh = score > settings.highScore
        if (newHigh) {
            settings.highScore = score
            settings.save()
            sound.play(523f, 0.1f, 659f, 0.1f, 784f, 0.1f, 1047f, 0.1f, 784f, 0.1f, 1047f, 0.3f)
        } else {
            sound.play(392f, 0.15f, 330f, 0.15f, 262f, 0.35f)
        }
        enterState(State.GAME_OVER)
    }

    private fun onAction(a: Int) {
        when (state) {
            State.TITLE -> when (a) {
                Act.START -> newGame()
                Act.HELP -> enterState(State.HELP)
                Act.SETTINGS -> { settingsReturn = State.TITLE; enterState(State.SETTINGS) }
            }
            State.HELP -> if (a == Act.BACK) enterState(State.TITLE)
            State.SETTINGS -> {
                when (a) {
                    Act.STYLE -> settings.style =
                        VisualStyle.entries[(settings.style.ordinal + 1) % VisualStyle.entries.size]
                    Act.CONTROLS -> settings.tilt = !settings.tilt
                    Act.SOUND -> settings.sound = !settings.sound
                    Act.VIBRATION -> {
                        settings.vibration = !settings.vibration
                        if (settings.vibration) onHaptic?.invoke(30L)
                    }
                    Act.SCANLINES -> settings.scanlines = !settings.scanlines
                    Act.BACK -> enterState(settingsReturn)
                }
                settings.save()
                onSettingsChanged?.invoke()
            }
            State.PAUSED -> when (a) {
                Act.RESUME -> state = pausedFrom
                Act.RESTART -> newGame()
                Act.SETTINGS -> { settingsReturn = State.PAUSED; enterState(State.SETTINGS) }
                Act.QUIT -> { titleScene(); enterState(State.TITLE) }
            }
            State.PLAYING, State.LANDED, State.CRASHED -> if (a == Act.PAUSE) pause()
            State.GAME_OVER -> {}
        }
    }

    fun pause() {
        if (state == State.PLAYING || state == State.LANDED || state == State.CRASHED) {
            pausedFrom = state
            state = State.PAUSED
            lander.thrusting = false
            sound.thrust = false
        }
    }

    fun back() {
        when (state) {
            State.PLAYING, State.LANDED, State.CRASHED -> pause()
            State.PAUSED -> state = pausedFrom
            State.SETTINGS -> enterState(settingsReturn)
            State.HELP -> enterState(State.TITLE)
            State.GAME_OVER -> { titleScene(); enterState(State.TITLE) }
            State.TITLE -> onExit?.invoke()
        }
    }

    // --------------------------------------------------------------- queries

    fun altitude(): Float = max(0f, lander.y + LanderShape.FOOT_Y - terrain.heightAt(lander.x))
}
