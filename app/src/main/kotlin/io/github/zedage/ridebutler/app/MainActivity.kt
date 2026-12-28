package io.github.zedage.ridebutler.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private val locations by lazy { getSystemService(LocationManager::class.java) }

    /** All methods, because Android 10 calls them too and has no default for them. */
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = model.locate(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        @Deprecated("Only called by Android 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    /** Android gives nothing to a listener that was registered while the location was switched off. */
    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = startLocation()
    }
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startLocation() }
    private var unlockedByThisPress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        styleBars()
        // Read at a glance while riding
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) openFrom(intent)
        setContent {
            val dark = model.colorMode.isDark()
            LaunchedEffect(dark) { styleBars() }
            AppTheme(dark) { AppScreen(model, dark, onLock = ::lock) }
        }
        if (!mayLocate()) {
            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    /** Clock and battery stay readable when the app is not as light or dark as the phone. */
    private fun styleBars() {
        val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { resources ->
            when (model.colorMode) {
                ColorMode.LIGHT -> false
                ColorMode.DARK -> true
                ColorMode.PHONE -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
        }
        enableEdgeToEdge(bars, bars)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    private fun openFrom(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW && model.regions.isNotEmpty()) intent.data?.let(model::openGpx)
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(switched, IntentFilter(LocationManager.MODE_CHANGED_ACTION))
        startLocation()
        model.setVisible(true)
    }

    override fun onPause() {
        model.setVisible(false)
        unregisterReceiver(switched)
        locations.removeUpdates(listener)
        model.saveView()
        super.onPause()
    }

    private fun mayLocate() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** GPS of the phone itself, without Google services. Only while the app is visible. */
    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (!mayLocate() || LocationManager.GPS_PROVIDER !in locations.allProviders) return
        locations.removeUpdates(listener)
        locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
    }

    /** Drops on the glass must not do anything: no touch, no gestures from the edges, no leaving the app. */
    private fun lock() {
        model.locked = true
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        startLockTask()
    }

    private fun unlock() {
        model.locked = false
        stopLockTask()
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * Unlocked while Android still asked whether to pin the app: the answer pins it although nothing is locked. Android
     * reports that only a moment after the question is gone, so look again later and with every touch.
     */
    private fun releaseStrayPin() {
        val pinned = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        if (pinned && !model.locked) stopLockTask()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.postDelayed(::releaseStrayPin, 1000)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model.touched()
        releaseStrayPin()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP || !(model.locked || unlockedByThisPress)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) unlockedByThisPress = false
        if (model.locked && event.eventTime - event.downTime >= UNLOCK_MS) {
            unlockedByThisPress = true
            unlock()
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (unlockedByThisPress) {
                unlockedByThisPress = false
                return true
            }
            if (model.locked) {
                // A short press still changes the volume, for example of the intercom
                getSystemService(AudioManager::class.java)
                    .adjustSuggestedStreamVolume(AudioManager.ADJUST_RAISE, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    private companion object {
        const val UNLOCK_MS = 1000L
    }
}
