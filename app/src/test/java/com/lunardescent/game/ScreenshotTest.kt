package com.lunardescent.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders frames at Pixel 10 Pro Fold resolutions (front + inner screen,
 * both orientations) so layouts can be checked without a device.
 * Output: PNG files in app/build/screens
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenshotTest {

    private val screens = listOf(
        Triple("front_portrait", 1080, 2364),
        Triple("front_landscape", 2364, 1080),
        Triple("inner_portrait", 2076, 2152),
        Triple("inner_landscape", 2152, 2076),
    )

    private fun shot(name: String, game: Game, w: Int, h: Int, inT: Int) {
        val r = Renderer(game)
        r.layout(w, h, 0, inT, 0, 0)
        game.update(0f)
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        r.render(Canvas(bm))
        val dir = File("build/screens").apply { mkdirs() }
        // Downscale for easier viewing.
        val small = Bitmap.createScaledBitmap(bm, w / 2, h / 2, false)
        FileOutputStream(File(dir, "$name.png")).use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun renderScreens() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for ((sname, w, h) in screens) {
            for (style in VisualStyle.entries) {
                val settings = Settings(ctx.getSharedPreferences("t_${sname}_$style", Context.MODE_PRIVATE))
                settings.style = style
                val game = Game(settings, Sound())
                val inT = if (h > w) 110 else 0
                shot("${sname}_${style}_title", game, w, h, inT)
                // Lay out once so start altitude is right, then start a game.
                Renderer(game).layout(w, h, 0, inT, 0, 0)
                game.newGame()
                game.update(2.0f)     // past GET READY
                game.thrustIn = true
                game.rotR = true
                game.update(0.25f)
                game.rotR = false
                game.update(1.5f)
                shot("${sname}_${style}_play", game, w, h, inT)
                if (sname == "inner_portrait" || sname == "front_landscape") {
                    game.thrustIn = false
                    var guard = 0
                    while (game.state == State.PLAYING && guard++ < 4000) game.update(1f / 60f)
                    game.update(0.6f)
                    shot("${sname}_${style}_end", game, w, h, inT)
                }
            }
        }
    }

    @Test
    fun renderMenus() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val settings = Settings(ctx.getSharedPreferences("menus", Context.MODE_PRIVATE))
        settings.style = VisualStyle.EGA
        val game = Game(settings, Sound())
        val (w, h) = Pair(2364, 1080)
        Renderer(game).layout(w, h, 0, 0, 0, 0)
        game.state = State.HELP; shot("menu_help", game, w, h, 0)
        game.state = State.SETTINGS; shot("menu_settings", game, w, h, 0)
        game.newGame(); game.update(2f); game.pause(); shot("menu_pause", game, w, h, 0)
        settings.tilt = true; game.state = State.PLAYING; shot("play_tilt", game, w, h, 0)
        game.state = State.GAME_OVER; game.newHigh = true; shot("menu_gameover", game, 1080, 2364, 110)
    }

    @Test
    fun terrainAlwaysHasPadsAndWraps() {
        val rng = kotlin.random.Random(42)
        for (level in 1..20) {
            repeat(50) {
                val t = Terrain.generate(rng, level)
                check(t.pads.isNotEmpty()) { "no pads at level $level" }
                check(t.xs.first() == 0f && t.xs.last() == Terrain.W)
                check(t.ys.first() == t.ys.last())
                for (p in t.pads) check(kotlin.math.abs(t.heightAt((p.x0 + p.x1) / 2) - p.y) < 0.01f)
            }
        }
    }
}
