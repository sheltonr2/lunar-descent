package com.lunardescent.game

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** A flat landing pad with a score multiplier. Coordinates are world units, y up. */
class Pad(val x0: Float, val x1: Float, val y: Float, val mult: Int)

/**
 * Jagged lunar surface described as a polyline spanning the world width.
 * The world wraps horizontally, so the first and last heights match.
 */
class Terrain(val xs: FloatArray, val ys: FloatArray, val pads: List<Pad>) {

    fun heightAt(x: Float): Float {
        val xx = wrap(x)
        var lo = 0
        var hi = xs.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (xs[mid] <= xx) lo = mid else hi = mid
        }
        val x0 = xs[lo]
        val x1 = xs[hi]
        if (x1 - x0 < 1e-4f) return max(ys[lo], ys[hi])
        val t = (xx - x0) / (x1 - x0)
        return ys[lo] + (ys[hi] - ys[lo]) * t
    }

    fun maxHeight(): Float = ys.max()

    companion object {
        const val W = 320f
        private const val SEGMENTS = 64

        fun wrap(x: Float): Float {
            val r = x % W
            return if (r < 0) r + W else r
        }

        private val PAD_WIDTH = mapOf(2 to 36f, 3 to 28f, 4 to 22f, 5 to 18f)

        fun generate(rng: Random, level: Int): Terrain {
            val n = SEGMENTS
            val step = W / n
            val h = FloatArray(n + 1)
            val rough = 40f + min(level, 10) * 6f

            // Midpoint displacement for a craggy outline.
            h[0] = 25f + rng.nextFloat() * 50f
            h[n] = h[0]
            var size = n
            var amp = rough
            while (size > 1) {
                val half = size / 2
                var i = 0
                while (i < n) {
                    h[i + half] = (h[i] + h[i + size]) / 2f + (rng.nextFloat() * 2f - 1f) * amp
                    i += size
                }
                amp *= 0.55f
                size = half
            }
            for (i in 0..n) h[i] = h[i].coerceIn(12f, 120f)

            // Choose pads: fewer and narrower as the levels go up.
            val mults: List<Int> = when {
                level <= 2 -> listOf(2, 3, 4, 5)
                level <= 5 -> listOf(2, 3, 4, 5).shuffled(rng).take(3)
                else -> listOf(3, 4, 5, 5).shuffled(rng).take(2)
            }

            fun baseHeight(x: Float): Float {
                val f = (x / step).coerceIn(0f, n.toFloat())
                val i = min(f.toInt(), n - 1)
                val t = f - i
                return h[i] + (h[i + 1] - h[i]) * t
            }

            val pads = ArrayList<Pad>()
            for (m in mults) {
                val w = PAD_WIDTH.getValue(m)
                for (attempt in 0 until 300) {
                    val x0 = 8f + rng.nextFloat() * (W - 16f - w)
                    val x1 = x0 + w
                    if (pads.any { x0 < it.x1 + 12f && x1 > it.x0 - 12f }) continue
                    var sum = 0f
                    val samples = 8
                    for (k in 0..samples) sum += baseHeight(x0 + w * k / samples)
                    val y = (sum / (samples + 1)).coerceIn(20f, 115f)
                    pads.add(Pad(x0, x1, y, m))
                    break
                }
            }
            pads.sortBy { it.x0 }

            // Build the final polyline: grid points outside pads + pad endpoints.
            val px = ArrayList<Float>()
            val py = ArrayList<Float>()
            for (i in 0..n) {
                val x = i * step
                if (pads.any { x > it.x0 - 0.01f && x < it.x1 + 0.01f }) continue
                px.add(x); py.add(h[i])
            }
            for (p in pads) {
                px.add(p.x0); py.add(p.y)
                px.add(p.x1); py.add(p.y)
            }
            val order = px.indices.sortedBy { px[it] }
            val xs = FloatArray(order.size) { px[order[it]] }
            val ys = FloatArray(order.size) { py[order[it]] }
            return Terrain(xs, ys, pads)
        }
    }
}
