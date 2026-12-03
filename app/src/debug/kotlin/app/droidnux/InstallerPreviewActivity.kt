package app.droidnux

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.droidnux.container.Component
import app.droidnux.container.InstallProgress
import app.droidnux.ui.AppState
import app.droidnux.ui.AppViewModel
import app.droidnux.ui.AptProgress
import app.droidnux.ui.InfoRow
import app.droidnux.ui.InstallState
import app.droidnux.ui.SectionHeader
import app.droidnux.ui.SetupState
import app.droidnux.ui.SetupStep
import app.droidnux.ui.StoreCatalog
import app.droidnux.ui.StoreJob
import app.droidnux.ui.WIZARD_INSTALL_STEP
import app.droidnux.ui.WizardActions
import app.droidnux.ui.WizardScreen
import app.droidnux.ui.theme.DroidNuxTheme
import kotlinx.coroutines.delay

/**
 * Debug builds only: the first-run wizard with a made-up installation, so its
 * screens can be looked at without downloading or installing anything.
 */
class InstallerPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DroidNuxTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    InstallerPreview()
                }
            }
        }
    }
}

private data class PreviewStart(val step: Int, val mode: PreviewMode)

private enum class PreviewMode { IDLE, RUNNING, READY, FAILED }

@Composable
private fun InstallerPreview() {
    // -1: the menu; otherwise a step and what its fake installation is doing.
    // A relaunch starts at the menu rather than restoring the last screen.
    var step by remember { mutableIntStateOf(-1) }
    var mode by remember { mutableStateOf(PreviewMode.IDLE.name) }
    if (step < 0) {
        PreviewMenu { chosen, chosenMode ->
            step = chosen
            mode = chosenMode.name
        }
    } else {
        PreviewWizard(PreviewStart(step, PreviewMode.valueOf(mode))) { step = -1 }
    }
}

/** The screens to start at, with the installation's state for the installation page. */
@Composable
private fun PreviewMenu(onStart: (Int, PreviewMode) -> Unit) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Installer preview", fontSize = 28.sp, fontWeight = FontWeight.Medium)
            Text(
                "The first-run wizard with a simulated installation: nothing is downloaded or installed. " +
                    "Back returns here.",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            // The wizard's walk-through steps, in order; the installation is its own last step.
            SectionHeader("Walk through")
            PreviewChoice("Welcome", "The icon and title over the wallpaper") { onStart(0, PreviewMode.IDLE) }
            PreviewChoice("Linux credentials", "The Linux user name and password") { onStart(1, PreviewMode.IDLE) }
            PreviewChoice("Wallpapers", "The Omarchy picker before the first desktop") { onStart(2, PreviewMode.IDLE) }
            PreviewChoice("Apps", "The apps installed with the desktop") { onStart(3, PreviewMode.IDLE) }
            PreviewChoice("Android", "The checks the desktop needs") { onStart(4, PreviewMode.IDLE) }
            SectionHeader("Installation", Modifier.padding(top = 8.dp))
            PreviewChoice("Installing", "The desktop assembling itself while the binaries install") {
                onStart(WIZARD_INSTALL_STEP, PreviewMode.RUNNING)
            }
            PreviewChoice("Ready", "The finished installation and its way out") {
                onStart(WIZARD_INSTALL_STEP, PreviewMode.READY)
            }
            PreviewChoice("Failed", "A failed first step, its log and Retry") {
                onStart(WIZARD_INSTALL_STEP, PreviewMode.FAILED)
            }
        }
    }
}

@Composable
private fun PreviewChoice(title: String, text: String, onClick: () -> Unit) {
    InfoRow(
        title,
        text = text,
        action = { FilledTonalButton(onClick = onClick) { Text("Open") } },
    )
}

/** The wizard over the fake [State], starting at one of its steps. */
@Composable
private fun PreviewWizard(start: PreviewStart, onExit: () -> Unit) {
    val viewModel: AppViewModel = viewModel()
    val apps = remember { StoreCatalog.WIZARD_DEFAULT }
    val store by viewModel.state.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(start.mode) }
    var run by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(previewState(mode, apps)) }
    BackHandler(onBack = onExit)

    LaunchedEffect(mode, run) {
        when (mode) {
            PreviewMode.RUNNING -> {
                val began = SystemClock.uptimeMillis()
                while (true) {
                    val seconds = (SystemClock.uptimeMillis() - began) / 1000f
                    state = previewInstall(seconds, apps)
                    if (seconds >= PREVIEW_INSTALL_SECONDS) {
                        mode = PreviewMode.READY
                        break
                    }
                    delay(100)
                }
            }
            else -> state = previewState(mode, apps)
        }
    }

    val actions = remember(viewModel, onExit) {
        WizardActions(
            install = { _, _, _ ->
                mode = PreviewMode.RUNNING
                run++
            },
            retry = {
                mode = PreviewMode.RUNNING
                run++
            },
            leave = { _ -> onExit() },
        )
    }

    WizardScreen(
        state = state.copy(storeItems = store.storeItems, storeCatalog = store.storeCatalog),
        viewModel = viewModel,
        startStep = start.step,
        actions = actions,
    )
}

/** The installation's whole animation, in seconds. */
private const val PREVIEW_INSTALL_SECONDS = 32f

/** What apt installs for Plasma, and the bytes it fetches, roughly the real ones. */
private const val PREVIEW_PACKAGES = 1_420
private const val PREVIEW_APT_BYTES = 1_900_000_000L
private const val PREVIEW_ROOTFS_BYTES = 2_100_000_000L

private val PREVIEW_LOG = """
    Hit:1 http://deb.debian.org/debian trixie InRelease
    Get:42 http://deb.debian.org/debian trixie/main arm64 plasma-desktop arm64 4:6.3.5-1
    Unpacking plasma-desktop (4:6.3.5-1) ...
    Setting up plasma-desktop (4:6.3.5-1) ...
    Setting up kwin-wayland (4:6.3.5-1) ...
""".trimIndent()

private fun previewState(mode: PreviewMode, apps: List<String>): AppState = when (mode) {
    PreviewMode.IDLE -> previewIdle()
    PreviewMode.RUNNING -> previewInstall(0f, apps)
    PreviewMode.READY -> previewReady(apps)
    PreviewMode.FAILED -> previewFailed(apps)
}

private fun previewIdle() = AppState(
    rootfs = InstallState.NotInstalled,
    gpu = "Adreno 740",
    components = mapOf(
        Component.MESA.id to InstallState.NotInstalled,
        Component.PLASMA.id to InstallState.NotInstalled,
    ),
)

private fun previewReady(apps: List<String>) = AppState(
    rootfs = InstallState.Installed,
    gpu = "Adreno 740",
    desktopInstalled = true,
    desktopUpToDate = true,
    components = mapOf(
        Component.MESA.id to InstallState.Installed,
        Component.PLASMA.id to InstallState.Installed,
    ),
    setup = SetupState(step = SetupStep.APPS, done = true, apps = apps),
    packages = apps.mapNotNull { StoreCatalog.get(it)?.packages?.firstOrNull() }.toSet(),
    desktopLog = PREVIEW_LOG,
)

private fun previewFailed(apps: List<String>) = AppState(
    rootfs = InstallState.Failed("Connection lost"),
    gpu = "Adreno 740",
    components = mapOf(
        Component.MESA.id to InstallState.NotInstalled,
        Component.PLASMA.id to InstallState.NotInstalled,
    ),
    setup = SetupState(
        step = SetupStep.ROOTFS,
        apps = apps,
        error = "The download stopped: check the connection and try again.",
    ),
    desktopLog = "Get:1 http://deb.debian.org/debian trixie InRelease\nErr:1 http://deb.debian.org/debian trixie InRelease\n  Connection failed",
)

/** The installation at [elapsed] seconds: rootfs, desktop packages, components, apps, then done. */
private fun previewInstall(elapsed: Float, apps: List<String>): AppState {
    val done = elapsed >= PREVIEW_INSTALL_SECONDS
    val step = when {
        elapsed < 4.5f -> SetupStep.ROOTFS
        elapsed < 18f -> SetupStep.DESKTOP
        elapsed < 23f -> SetupStep.COMPONENTS
        else -> SetupStep.APPS
    }
    val rootfs = when {
        elapsed < 3f -> InstallState.Installing(
            InstallProgress.Downloading(bytesAt(elapsed / 3f, PREVIEW_ROOTFS_BYTES), PREVIEW_ROOTFS_BYTES),
        )
        elapsed < 4.5f -> InstallState.Installing(
            InstallProgress.Extracting(bytesAt((elapsed - 3f) / 1.5f, PREVIEW_ROOTFS_BYTES), PREVIEW_ROOTFS_BYTES),
        )
        else -> InstallState.Installed
    }
    val desktopProgress = when {
        elapsed < 4.5f -> AptProgress()
        elapsed < 9f -> AptProgress(
            fetchedBytes = bytesAt((elapsed - 4.5f) / 4.5f, PREVIEW_APT_BYTES),
            totalBytes = PREVIEW_APT_BYTES,
            packages = PREVIEW_PACKAGES,
        )
        elapsed < 15f -> AptProgress(
            fetchedBytes = PREVIEW_APT_BYTES,
            totalBytes = PREVIEW_APT_BYTES,
            unpacked = ((elapsed - 9f) / 6f * PREVIEW_PACKAGES).toInt(),
            packages = PREVIEW_PACKAGES,
        )
        elapsed < 18f -> AptProgress(
            fetchedBytes = PREVIEW_APT_BYTES,
            totalBytes = PREVIEW_APT_BYTES,
            unpacked = PREVIEW_PACKAGES,
            setUp = ((elapsed - 15f) / 3f * PREVIEW_PACKAGES).toInt(),
            packages = PREVIEW_PACKAGES,
        )
        else -> AptProgress()
    }
    val components = mapOf(
        Component.MESA.id to componentAt(elapsed, 18f, 21f),
        Component.PLASMA.id to componentAt(elapsed, 21f, 23f),
    )
    val jobs = mutableMapOf<String, StoreJob>()
    val installed = mutableSetOf<String>()
    if (elapsed >= 23f) {
        val each = (PREVIEW_INSTALL_SECONDS - 23f) / apps.size
        apps.forEachIndexed { index, id ->
            val from = 23f + index * each
            val until = from + each
            when {
                elapsed >= until -> StoreCatalog.get(id)?.packages?.firstOrNull()?.let { installed += it }
                elapsed >= from -> jobs[id] = StoreJob.Running(
                    removing = false,
                    done = ((elapsed - from) / each * 5).toInt().coerceIn(0, 5),
                    total = 5,
                )
            }
        }
    }
    return AppState(
        rootfs = if (done) InstallState.Installed else rootfs,
        gpu = "Adreno 740",
        desktopInstalled = elapsed >= 18f,
        desktopUpToDate = elapsed >= 18f,
        desktopInstalling = elapsed >= 4.5f && elapsed < 18f,
        desktopProgress = desktopProgress,
        desktopLog = if (elapsed >= 4.5f) PREVIEW_LOG else "",
        components = components,
        setup = SetupState(step = step, done = done, apps = apps),
        packages = installed,
        storeJobs = if (done) emptyMap() else jobs,
    )
}

private fun componentAt(elapsed: Float, from: Float, until: Float): InstallState = when {
    elapsed < from -> InstallState.NotInstalled
    elapsed < until -> InstallState.Installing(
        InstallProgress.Downloading(bytesAt((elapsed - from) / (until - from), 180_000_000L), 180_000_000L),
    )
    else -> InstallState.Installed
}

private fun bytesAt(fraction: Float, total: Long): Long = (total * fraction.coerceIn(0f, 1f)).toLong()
