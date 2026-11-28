package com.lunardescent.game

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Surface
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import kotlin.math.atan2
import kotlin.math.sqrt

class MainActivity : Activity(), SensorEventListener {

    private lateinit var settings: Settings
    private lateinit var sound: Sound
    private lateinit var game: Game
    private lateinit var view: GameView
    private var sensorManager: SensorManager? = null
    private var sensorRegistered = false
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }

        settings = Settings(getSharedPreferences("lunar_descent", Context.MODE_PRIVATE))
        sound = Sound()
        game = Game(settings, sound)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        game.onSettingsChanged = { runOnUiThread { updateSensors() } }
        game.onHaptic = { ms -> vibrate(ms) }
        game.onExit = { runOnUiThread { finish() } }

        view = GameView(this, game)
        setContentView(view)
        hideSystemBars()

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { view.requestBack() }
        }
    }

    @Deprecated("Used on Android 12L and below")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        view.requestBack()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        sound.start()
        updateSensors()
    }

    override fun onPause() {
        super.onPause()
        view.requestPause()
        sound.thrust = false
        sound.stop()
        unregisterSensor()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    private fun vibrate(ms: Long) {
        if (!settings.vibration) return
        try {
            vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------- tilt input

    private fun updateSensors() {
        if (settings.tilt) registerSensor() else unregisterSensor()
    }

    private fun registerSensor() {
        if (sensorRegistered) return
        val sm = sensorManager ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorRegistered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun unregisterSensor() {
        if (!sensorRegistered) return
        sensorManager?.unregisterListener(this)
        sensorRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.rotation
        }
        // Remap device axes into screen axes for the current rotation.
        val sx: Float
        val sy: Float
        when (rotation) {
            Surface.ROTATION_90 -> { sx = -y; sy = x }
            Surface.ROTATION_180 -> { sx = -x; sy = -y }
            Surface.ROTATION_270 -> { sx = y; sy = -x }
            else -> { sx = x; sy = y }
        }
        // Roll: tipping the right edge of the screen down steers right.
        var roll = Math.toDegrees(atan2(-sx.toDouble(), sqrt((sy * sy + z * z).toDouble()))).toFloat()
        roll = when {
            roll > 2.5f -> roll - 2.5f
            roll < -2.5f -> roll + 2.5f
            else -> 0f
        }
        game.tiltAngle = (roll * 1.6f).coerceIn(-90f, 90f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
