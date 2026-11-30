package app.droidnux.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
    // Unplugged or stopped: the keyboard (and the hidden navigation) goes with the desktop.
    LaunchedEffect(connected, active) {
        if (!connected || !active) {
            keyboard = false
            ExternalDesktop.keyboardShown = false
        }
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
    val monochrome = ScreenDimmer.monochrome
    val screenshot: () -> Unit = {
        ExternalDesktop.screenshot()
        Toast.makeText(context, R.string.menu_screenshot_saved, Toast.LENGTH_SHORT).show()
    }
    val stop: () -> Unit = {
        keyboard = false
        ExternalDesktop.stop()
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(padding),
            // Dimmed: the header makes room for the pad, so its border is the only thing left to read.
            verticalArrangement = if (monochrome) Arrangement.Top
            else Arrangement.spacedBy(if (compact || isShort()) 12.dp else 16.dp),
        ) {
            AnimatedVisibility(
                visible = !monochrome,
                enter = fadeIn(tween(200)) + expandVertically(tween(250)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(250)),
            ) {
                TouchpadHeader(wide = landscape, hint = connected && active)
            }
            when {
                !connected -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { NoMonitor(Modifier.widthIn(max = 480.dp)) }
                !active -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Waiting(onStart = { ExternalDesktop.open() })
                }
                // Sideways the actions are a column beside the pad, which keeps the full height.
                landscape -> Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pad(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(if (isShort()) 88.dp else 104.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Stop at the top, the keyboard at the bottom, nearest the thumb.
                        StopAction(Modifier.weight(1f).fillMaxWidth(), iconOnly = true, onClick = stop)
                        ScreenshotAction(Modifier.weight(1f).fillMaxWidth(), iconOnly = true, onClick = screenshot)
                        KeyboardAction(keyboard, Modifier.weight(1f).fillMaxWidth(), iconOnly = true) { keyboard = !keyboard }
                    }
                }
                else -> {
                    Pad(Modifier.weight(1f).fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val action = Modifier.weight(1f).height(64.dp)
                        KeyboardAction(keyboard, action) { keyboard = !keyboard }
                        ScreenshotAction(action, onClick = screenshot)
                        StopAction(action, onClick = stop)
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

/**
 * The title, the monitor's mode and the sync badge, with the [hint] on how to use the pad:
 * under them, or on [wide] screens on the same line, to leave the pad its height.
 */
@Composable
private fun TouchpadHeader(wide: Boolean, hint: Boolean) {
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionHeader(stringResource(R.string.tab_touchpad))
            MonitorLine()
            if (hint) TouchpadHint(Modifier.weight(1f), oneLine = true)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(stringResource(R.string.tab_touchpad))
            MonitorLine()
            if (hint) TouchpadHint()
        }
    }
}

/** The monitor's name and mode, with the sync badge. */
@Composable
private fun MonitorLine() {
    ExternalDesktop.monitor?.let { name ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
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
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun TouchpadHint(modifier: Modifier = Modifier, oneLine: Boolean = false) {
    Text(
        stringResource(R.string.touchpad_hint),
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = if (oneLine) 12.sp else 13.sp,
        textAlign = if (oneLine) TextAlign.End else TextAlign.Start,
        maxLines = if (oneLine) 1 else 3,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The pad: a plain surface, so touches reach [TouchpadView] under the watermark and the hint. */
@Composable
private fun Pad(modifier: Modifier = Modifier) {
    // Dimmed and monochrome: a bright, thicker edge keeps the pad visible without waking the screen.
    val lit = ScreenDimmer.monochrome
    val borderWidth by animateDpAsState(if (lit) 2.dp else 1.dp, tween(250), label = "padBorder")
    val borderColor by animateColorAsState(
        if (lit) Color.White else MaterialTheme.colorScheme.outlineVariant,
        tween(250),
        label = "padBorderColor",
    )
    Box(
        modifier.clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(borderWidth, borderColor, CardShape),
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
private fun KeyboardAction(shown: Boolean, modifier: Modifier = Modifier, iconOnly: Boolean = false, onClick: () -> Unit) =
    Action(if (shown) Icons.Close else Icons.Keyboard, R.string.touchpad_keyboard, modifier, iconOnly = iconOnly, onClick = onClick)

@Composable
private fun ScreenshotAction(modifier: Modifier = Modifier, iconOnly: Boolean = false, onClick: () -> Unit) =
    Action(Icons.Screenshot, R.string.touchpad_screenshot, modifier, iconOnly = iconOnly, onClick = onClick)

@Composable
private fun StopAction(modifier: Modifier = Modifier, iconOnly: Boolean = false, onClick: () -> Unit) =
    Action(Icons.Stop, R.string.touchpad_stop, modifier, tint = MaterialTheme.colorScheme.error, iconOnly = iconOnly, onClick = onClick)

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
            Modifier.clip(ControlShape).background(MaterialTheme.colorScheme.primary)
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
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(RowShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (iconOnly) Arrangement.Center else Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Icon(
            icon,
            if (iconOnly) stringResource(label) else null,
            tint = tint,
            modifier = Modifier.size(if (iconOnly) 26.dp else 22.dp),
        )
        if (!iconOnly) {
            Text(stringResource(label), color = tint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
