package app.droidnux.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.droidnux.R
import app.droidnux.desktop.CapturedTouchpad
import app.droidnux.desktop.DesktopSettings
import app.droidnux.desktop.ExternalDesktop
import app.droidnux.desktop.PcKeyboard
import kotlinx.coroutines.delay

/**
 * The fourth tab: the phone as the external desktop's touchpad, with its
 * keyboard and the session's few controls. A monitor starts the desktop by
 * itself (ExternalDesktop); this page is where the fingers reach it.
 */
@Composable
fun TouchpadTab(padding: PaddingValues) {
    val context = LocalContext.current
    val connected = ExternalDesktop.connected
    val active = ExternalDesktop.active
    // The desktop's last external frame: acquire fence or the no-fence hold.
    LaunchedEffect(active) {
        while (active) {
            ExternalDesktop.refreshSyncMode()
            delay(1000)
        }
    }
    val compact = isCompact()

    var keyboard by remember { mutableStateOf(false) }
    val pcKeyboard = remember {
        PcKeyboard(
            context,
            object : PcKeyboard.Listener {
                override fun onKey(evdevKeycode: Int, down: Boolean) = ExternalDesktop.key(evdevKeycode, down)

                override fun onPaste() {
                    val text = context.getSystemService(ClipboardManager::class.java)
                        ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!text.isNullOrEmpty()) ExternalDesktop.commitText(text)
                }

                override fun onAndroidKeyboard() {
                    Toast.makeText(context, R.string.touchpad_use_pc_keyboard, Toast.LENGTH_SHORT).show()
                }

                override fun onHeight(height: Int) {
                    // The keyboard's own hide and minimize buttons: this tab follows.
                    if (height == 0) keyboard = false
                    ExternalDesktop.keyboardShown = height > 0
                }
            },
        )
    }
    val layout = remember(context) { DesktopSettings.load(context).xkbLayout() }

    LaunchedEffect(keyboard) {
        if (keyboard) pcKeyboard.show(layout) else pcKeyboard.hide()
    }
    DisposableEffect(Unit) {
        onDispose {
            pcKeyboard.releaseAll()
            pcKeyboard.hide()
            ExternalDesktop.keyboardShown = false
        }
    }
    BackHandler(enabled = keyboard) { keyboard = false }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // The page's bottom padding makes room for the tab bar; in landscape it would eat the touchpad.
    val pagePadding = if (landscape) PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 132.dp) else padding

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(pagePadding),
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
        ) {
            SectionHeader(stringResource(R.string.tab_touchpad))
            ExternalDesktop.monitor?.let { monitor ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(monitor, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    val mode = ExternalDesktop.syncMode
                    if (mode != 0) {
                        val fence = mode == 1
                        Text(
                            stringResource(if (fence) R.string.touchpad_sync_fence else R.string.touchpad_sync_hold),
                            color = if (fence) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .background(
                                    if (fence) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                                    RoundedCornerShape(50),
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            when {
                !connected -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { NoMonitor() }
                !active -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Waiting(onStart = { ExternalDesktop.open() })
                }
                landscape -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyboardAction(keyboard, Modifier.weight(1f)) { keyboard = !keyboard }
                        ScreenshotAction(Modifier.weight(1f))
                        StopAction(Modifier.weight(1f)) { keyboard = false; ExternalDesktop.stop() }
                    }
                    Pad(Modifier.weight(1f).fillMaxWidth())
                }
                else -> {
                    Text(
                        stringResource(R.string.touchpad_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                    Pad(Modifier.weight(1f).fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyboardAction(keyboard, Modifier.weight(1f)) { keyboard = !keyboard }
                        ScreenshotAction(Modifier.weight(1f))
                        StopAction(Modifier.weight(1f)) { keyboard = false; ExternalDesktop.stop() }
                    }
                }
            }
        }
        // Full-screen layer above the page: its own show/hide animate the panel.
        // The FrameLayout is what gives the hidden keyboard a real parent size.
        AndroidView(
            factory = { context ->
                FrameLayout(context).apply {
                    addView(pcKeyboard.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The pad: a plain surface, so touches reach [TouchpadView] under the watermark and the hint. */
@Composable
private fun Pad(modifier: Modifier = Modifier) {
    Box(
        modifier.clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CardShape),
    ) {
        Icon(
            Icons.Trackpad, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.13f),
            modifier = Modifier.align(Alignment.Center).size(110.dp),
        )
        AndroidView(factory = { TouchpadView(it) }, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun KeyboardAction(shown: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Action(if (shown) Icons.Close else Icons.Keyboard, R.string.touchpad_keyboard, modifier, onClick = onClick)

@Composable
private fun ScreenshotAction(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Action(Icons.Screenshot, R.string.touchpad_screenshot, modifier) {
        ExternalDesktop.screenshot()
        Toast.makeText(context, R.string.menu_screenshot_saved, Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun StopAction(modifier: Modifier = Modifier, onClick: () -> Unit) =
    Action(Icons.Stop, R.string.touchpad_stop, modifier, tint = MaterialTheme.colorScheme.error, onClick = onClick)

/** No monitor: what to plug in, and what happens. */
@Composable
private fun NoMonitor(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Desktop, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
        Text(
            stringResource(R.string.touchpad_no_monitor_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            stringResource(R.string.touchpad_no_monitor_text),
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** A monitor, but no desktop (it was stopped, or it is still coming): the way to start it. */
@Composable
private fun Waiting(modifier: Modifier = Modifier, onStart: () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(RoundedCornerShape(40.dp)).background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onStart).padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Play, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
            Text(
                stringResource(R.string.touchpad_start),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun Action(
    icon: ImageVector,
    label: Int,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(RowShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label.let { stringResource(it) }, color = tint, fontSize = 12.sp, maxLines = 1)
    }
}

/**
 * The touchpad itself. A relative pointer (like CapturedTouchpad anywhere else),
 * a little faster than 1:1 so a phone's width crosses a monitor's.
 */
private class TouchpadView(context: Context) : View(context) {

    private val pad = CapturedTouchpad(ExternalDesktop, tapSlop = 16.dp.value * resources.displayMetrics.density)

    init {
        isClickable = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pad.onEvent(event, UNIT)
        return true
    }

    private companion object {
        /** Touchpad pixels per desktop pixel: a finger's 1 px moves the pointer 2. */
        const val UNIT = 0.5f
    }
}
