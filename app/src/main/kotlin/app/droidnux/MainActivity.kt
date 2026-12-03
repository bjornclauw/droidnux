package app.droidnux

import android.app.ActivityManager
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.droidnux.container.Container
import app.droidnux.container.DesktopEnvironment
import app.droidnux.container.Distro
import app.droidnux.desktop.Account
import app.droidnux.desktop.DesktopActivity
import app.droidnux.desktop.DesktopSettings
import app.droidnux.desktop.ExternalDesktop
import app.droidnux.ui.AccountPage
import app.droidnux.ui.AppViewModel
import app.droidnux.ui.HomeScreen
import app.droidnux.ui.InstallState
import app.droidnux.ui.ScreenDimmer
import app.droidnux.ui.WizardScreen
import app.droidnux.ui.theme.DroidNuxTheme
import app.droidnux.ui.theme.ThemeColor
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ExternalDesktop.attach(this)
        // A Linux app's shortcut on Android's home screen: straight to the desktop.
        if (intent.action == ACTION_LAUNCH) {
            val app = intent.getStringExtra(EXTRA_APP)
            if (app != null && ExternalDesktop.connected && !ExternalDesktop.phonePreferred) {
                // A monitor: the app opens there, and this screen stays for the phone.
                ExternalDesktop.open(app)
            } else {
                app?.let { startActivity(Intent(this, DesktopActivity::class.java).putExtra(DesktopActivity.EXTRA_LAUNCH, it)) }
                finish()
                return
            }
        }
        // Plasma's Restart: the desktop again once its process is gone (a new one starts the display server).
        if (intent.action == ACTION_RESTART_DESKTOP) {
            reopenDesktop(SystemClock.uptimeMillis() + RESTART_TIMEOUT_MS)
            return
        }
        // Started from the launcher with the setting on: the desktop at once, the Home behind it.
        val settings = DesktopSettings.load(this)
        if (savedInstanceState == null && intent.action == Intent.ACTION_MAIN && settings.openAtStart &&
            settings.user.isNotEmpty() && Account.hasPassword(this) &&
            DesktopEnvironment.isInstalled(Container(this).installer.rootfsDir(Distro.DEBIAN_TRIXIE))
        ) {
            // With a monitor, the desktop goes there, as the presentation starts once the app is ready.
            if (!ExternalDesktop.connected || ExternalDesktop.phonePreferred) startActivity(Intent(this, DesktopActivity::class.java))
        }
        setContent {
            DroidNuxTheme {
                val viewModel: AppViewModel = viewModel()
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Checked again when the wizard ends: its account page made one.
                var needsAccount by remember(state.ready) {
                    mutableStateOf(
                        DesktopSettings.load(this).user.isEmpty() || !Account.hasPassword(this),
                    )
                }
                LifecycleResumeEffect(Unit) {
                    viewModel.refresh()
                    // The desktop may have changed its accent while it was open.
                    ThemeColor.desktopChanged()
                    onPauseOrDispose { }
                }
                // The external desktop starts and stops while the Home stays open.
                LaunchedEffect(
                    ExternalDesktop.connected,
                    ExternalDesktop.active,
                    ExternalDesktop.running,
                    ExternalDesktop.phonePreferred,
                ) {
                    viewModel.refreshSession()
                    // The presentation's surface attaches after it is shown: a paused session
                    // resumes there, and the Home reads the new state once that has happened.
                    if (ExternalDesktop.connected && !ExternalDesktop.phonePreferred && ExternalDesktop.active) {
                        delay(1200)
                        viewModel.refreshSession()
                    }
                }
                // Dim the phone while the monitor has the desktop; the monitor's own window stays bright.
                val externalActive = ExternalDesktop.connected && !ExternalDesktop.phonePreferred && ExternalDesktop.active
                // A paused desktop keeps its picture on the monitor, with a small tag over it.
                LaunchedEffect(state.sessionPaused) {
                    ExternalDesktop.setPaused(state.sessionPaused)
                }
                LaunchedEffect(externalActive) {
                    ScreenDimmer.configure(DesktopSettings.load(this@MainActivity).screenDimSeconds, externalActive)
                }
                val view = LocalView.current
                LaunchedEffect(ScreenDimmer.dimmed) {
                    window.attributes = window.attributes.apply {
                        screenBrightness = if (ScreenDimmer.dimmed) ScreenDimmer.DIM_BRIGHTNESS
                        else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
                DisposableEffect(ScreenDimmer.monochrome) {
                    val paint = if (ScreenDimmer.monochrome) Paint().apply {
                        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                    } else {
                        null
                    }
                    view.setLayerType(if (paint == null) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE, paint)
                    onDispose { view.setLayerType(View.LAYER_TYPE_NONE, null) }
                }
                DisposableEffect(Unit) {
                    onDispose {
                        window.attributes = window.attributes.apply {
                            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        }
                        ScreenDimmer.pause()
                    }
                }
                // A monitor, once the app is ready for a session: the desktop goes there by itself.
                LaunchedEffect(state.ready, needsAccount) {
                    ExternalDesktop.setReady(state.ready && !needsAccount)
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Nothing until the first checks tell which screen it is.
                    if (state.rootfs != InstallState.Checking) {
                        AnimatedContent(state.ready, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { ready ->
                            when {
                                !ready -> WizardScreen(state, viewModel)
                                // Installed before accounts existed: the account first, then the home screen.
                                needsAccount -> Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    AccountPage(back = null, dot = 0, pages = 0) { needsAccount = false }
                                }
                                else -> HomeScreen(state, viewModel)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ExternalDesktop.onResume(this)
        ScreenDimmer.resume()
    }

    override fun onPause() {
        ScreenDimmer.pause()
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        ExternalDesktop.onPause(this)
        super.onPause()
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) ScreenDimmer.interaction()
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        ExternalDesktop.onWindowFocus(this, hasFocus)
    }

    /** The mouse belongs to the desktop on the monitor (or, before capture is granted, still
     * drives it): the phone UI does not see its clicks and hovers. Touch is not affected. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_SCROLL) {
            ScreenDimmer.interaction()
        }
        return ExternalDesktop.mouseEvent(event) || super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) ScreenDimmer.interaction()
        return ExternalDesktop.mouseEvent(event) || super.dispatchGenericMotionEvent(event)
    }

    override fun onDestroy() {
        ExternalDesktop.detach(this)
        ScreenDimmer.pause()
        super.onDestroy()
    }

    private fun reopenDesktop(until: Long) {
        val desktop = "$packageName:desktop"
        val running = getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().any { it.processName == desktop }
        if (running && SystemClock.uptimeMillis() < until) {
            window.decorView.postDelayed({ reopenDesktop(until) }, RESTART_POLL_MS)
            return
        }
        startActivity(Intent(this, DesktopActivity::class.java))
        finish()
    }

    companion object {
        /** Intent action of the desktop's restart (DesktopSessionService). */
        const val ACTION_RESTART_DESKTOP = "app.droidnux.action.RESTART_DESKTOP"
        private const val RESTART_POLL_MS = 100L
        private const val RESTART_TIMEOUT_MS = 5000L
        /** Intent action of the Linux apps' shortcuts, with [EXTRA_APP]. */
        const val ACTION_LAUNCH = "app.droidnux.action.LAUNCH_APP"
        /** String extra: the app's desktop id. */
        const val EXTRA_APP = "app.droidnux.extra.APP"
    }
}
