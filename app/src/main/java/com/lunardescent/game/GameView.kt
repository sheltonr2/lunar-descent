package com.lunardescent.game

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowInsets
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Hosts the game loop on its own thread. All game state is touched only on
 * that thread; the UI thread just records touches and requests.
 */
class GameView(context: Context, private val game: Game) :
    SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private val renderer = Renderer(game)
    private var thread: Thread? = null
    @Volatile private var running = false

    // Surface + insets, written on the UI thread, consumed on the game thread.
    @Volatile private var surfW = 0
    @Volatile private var surfH = 0
    @Volatile private var insL = 0
    @Volatile private var insT = 0
    @Volatile private var insR = 0
    @Volatile private var insB = 0
    @Volatile private var layoutDirty = true

    private val pointerLock = Any()
    private var pointers: List<FloatArray> = emptyList()
    private val taps = ConcurrentLinkedQueue<FloatArray>()
    @Volatile private var backRequested = false
    @Volatile private var pauseRequested = false

    init {
        holder.addCallback(this)
        isFocusable = true
        keepScreenOn = true
        setOnApplyWindowInsetsListener { _, insets ->
            readInsets(insets)
            insets
        }
    }

    private fun readInsets(insets: WindowInsets) {
        var l = 0; var t = 0; var r = 0; var b = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cut = insets.getInsets(WindowInsets.Type.displayCutout())
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            l = maxOf(cut.left, bars.left); t = maxOf(cut.top, bars.top)
            r = maxOf(cut.right, bars.right); b = maxOf(cut.bottom, bars.bottom)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            insets.displayCutout?.let {
                l = it.safeInsetLeft; t = it.safeInsetTop; r = it.safeInsetRight; b = it.safeInsetBottom
            }
        }
        if (l != insL || t != insT || r != insR || b != insB) {
            insL = l; insT = t; insR = r; insB = b
            layoutDirty = true
        }
    }

    fun requestBack() { backRequested = true }
    fun requestPause() { pauseRequested = true }

    // ---------------------------------------------------------------- surface

    override fun surfaceCreated(holder: SurfaceHolder) {
        start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfW = width
        surfH = height
        layoutDirty = true
        requestApplyInsets()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stop()
    }

    private fun start() {
        if (running) return
        running = true
        thread = Thread(this, "game").also { it.start() }
    }

    private fun stop() {
        running = false
        try {
            thread?.join(1000)
        } catch (_: InterruptedException) {
        }
        thread = null
    }

    // -------------------------------------------------------------- the loop

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now

            if (layoutDirty && surfW > 0 && surfH > 0) {
                layoutDirty = false
                renderer.layout(surfW, surfH, insL, insT, insR, insB)
            }
            processInput()
            game.update(dt)

            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (e: Exception) {
                null
            }
            if (canvas == null) {
                try { Thread.sleep(8) } catch (_: InterruptedException) {}
                continue
            }
            try {
                renderer.render(canvas)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun processInput() {
        if (pauseRequested) {
            pauseRequested = false
            game.pause()
        }
        if (backRequested) {
            backRequested = false
            game.back()
        }

        val pts = synchronized(pointerLock) { pointers }
        var l = false
        var r = false
        var t = false
        val tilt = game.settings.tilt
        for (p in pts) {
            val bx = renderer.toBufX(p[0])
            val by = renderer.toBufY(p[1])
            if (!tilt) {
                if (renderer.inRect(renderer.btnL, bx, by)) l = true
                if (renderer.inRect(renderer.btnR, bx, by)) r = true
            }
            if (renderer.inRect(renderer.btnT, bx, by)) t = true
            if (tilt && renderer.inRect(renderer.play, bx, by, 0f) && !renderer.inRect(renderer.btnP, bx, by)) t = true
        }
        game.rotL = l
        game.rotR = r
        game.thrustIn = t

        while (true) {
            val tap = taps.poll() ?: break
            val bx = renderer.toBufX(tap[0])
            val by = renderer.toBufY(tap[1])
            game.onTap(renderer.hitTest(bx, by))
        }
    }

    // ----------------------------------------------------------------- touch

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val action = e.actionMasked
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            val i = e.actionIndex
            taps.add(floatArrayOf(e.getX(i), e.getY(i)))
        }
        val list = ArrayList<FloatArray>(e.pointerCount)
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until e.pointerCount) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                list.add(floatArrayOf(e.getX(i), e.getY(i)))
            }
        }
        synchronized(pointerLock) { pointers = list }
        return true
    }
}
