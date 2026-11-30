package app.droidnux

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.droidnux.ui.WizardScreen
import app.droidnux.ui.theme.DroidNuxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ExternalDesktop.attach(this)
        // A Linux app's shortcut on Android's home screen: straight to the desktop.
        if (intent.action == ACTION_LAUNCH) {
            val app = intent.getStringExtra(EXTRA_APP)
            if (app != null && ExternalDesktop.connected) {
                // A monitor: the app opens there, and this screen stays for the phone.
                ExternalDesktop.open(app)
            } else {
                app?.let { startActivity(Intent(this, DesktopActivity::class.java).putExtra(DesktopActivity.EXTRA_LAUNCH, it)) }
                finish()
                return
            }
        }
        // Started from the launcher with the setting on: the desktop at once, the Home behind it.
        val settings = DesktopSettings.load(this)
        if (savedInstanceState == null && intent.action == Intent.ACTION_MAIN && settings.openAtStart &&
            settings.user.isNotEmpty() && Account.hasPassword(this) &&
            DesktopEnvironment.isInstalled(Container(this).installer.rootfsDir(Distro.DEBIAN_TRIXIE))
        ) {
            // With a monitor, the desktop goes there, as the presentation starts once the app is ready.
            if (!ExternalDesktop.connected) startActivity(Intent(this, DesktopActivity::class.java))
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
                    onPauseOrDispose { }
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
    }

    override fun onPause() {
        ExternalDesktop.onPause(this)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        ExternalDesktop.onWindowFocus(this, hasFocus)
    }

    /** The mouse belongs to the desktop on the monitor (or, before capture is granted, still
     * drives it): the phone UI does not see its clicks and hovers. Touch is not affected. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        ExternalDesktop.mouseEvent(event) || super.dispatchTouchEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        ExternalDesktop.mouseEvent(event) || super.dispatchGenericMotionEvent(event)

    override fun onDestroy() {
        ExternalDesktop.detach(this)
        super.onDestroy()
    }

    companion object {
        /** Intent action of the Linux apps' shortcuts, with [EXTRA_APP]. */
        const val ACTION_LAUNCH = "app.droidnux.action.LAUNCH_APP"
        /** String extra: the app's desktop id. */
        const val EXTRA_APP = "app.droidnux.extra.APP"
    }
}
