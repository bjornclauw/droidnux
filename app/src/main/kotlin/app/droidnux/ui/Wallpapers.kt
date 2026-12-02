package app.droidnux.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidnux.R
import app.droidnux.desktop.DesktopSettings
import app.droidnux.desktop.WallpaperTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Settings page: applying writes the theme to the desktop, resetting goes
 * back to Breeze Dark. [save] only records the choice for the summary.
 */
@Composable
internal fun WallpaperSettingsPage(
    settings: DesktopSettings,
    save: ((DesktopSettings) -> DesktopSettings) -> Unit,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    WallpaperBrowser(
        viewModel = viewModel,
        applied = settings.wallpaper,
        initial = settings.wallpaper,
        initialLight = remember { WallpaperTheme.isLight(context) },
        onApply = { background, light -> viewModel.applyWallpaper(background, light) },
        onApplied = { background, _ -> save { it.copy(wallpaper = background.key) } },
        onReset = { light -> viewModel.resetWallpaper(light) },
        onResetDone = { save { it.copy(wallpaper = "") } },
        onLightChange = { light -> viewModel.rethemeWallpaper(light) },
        modifier = modifier,
    )
}

/**
 * The Omarchy backgrounds: a compact sticky header with the selected preview
 * and the Apply/Reset stack, the theme filters, and the scrolling grid.
 */
@Composable
internal fun WallpaperBrowser(
    viewModel: AppViewModel,
    applied: String,
    initial: String,
    initialLight: Boolean,
    onApply: suspend (OmarchyBackground, Boolean) -> Result<Unit>,
    onApplied: (OmarchyBackground, Boolean) -> Unit,
    onReset: (suspend (Boolean) -> Result<Unit>)?,
    onResetDone: ((Boolean) -> Unit)?,
    onLightChange: suspend (Boolean) -> Result<Unit>,
    resetLabel: Int = R.string.wallpaper_reset,
    applyLabel: Int = R.string.wallpaper_apply,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var backgrounds by remember { mutableStateOf<List<OmarchyBackground>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf(initial) }
    var chosen by rememberSaveable { mutableStateOf(applied) }
    var light by remember { mutableStateOf(initialLight) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(attempt) {
        failed = false
        backgrounds = null
        OmarchyCatalog.load(context)
            .onSuccess { list ->
                backgrounds = list
                // Keys used to include the file name; accept those saved by earlier versions.
                fun same(background: OmarchyBackground, key: String) =
                    background.key == key ||
                        "${background.theme}/${background.file}" == key ||
                        "${background.theme}/${background.name}" == key
                val appliedBackground = list.firstOrNull { same(it, chosen) }
                val selectedBackground = list.firstOrNull { same(it, selected) }
                if (appliedBackground != null) chosen = appliedBackground.key
                if (selectedBackground != null) selected = selectedBackground.key
                if (selected.isEmpty() || list.none { it.key == selected }) {
                    // No Omarchy background selected: show the DroidNux default, not the first tile.
                    selected = appliedBackground?.key.orEmpty()
                }
            }
            .onFailure { failed = true }
    }

    val all = backgrounds
    if (all == null) {
        WallpaperStatus(
            title = stringResource(if (failed) R.string.wallpapers_error else R.string.wallpapers_loading),
            text = if (failed) stringResource(R.string.wallpapers_error_text) else null,
            retry = if (failed) ({ attempt++ }) else null,
        )
        return
    }
    if (all.isEmpty()) {
        WallpaperStatus(
            title = stringResource(R.string.wallpapers_empty),
            text = stringResource(R.string.wallpapers_empty_text),
            retry = { attempt++ },
        )
        return
    }

    val themes = all.groupingBy { it.theme }.eachCount().toList().sortedBy { it.first }
    val shown = if (filter == null) all else all.filter { it.theme == filter }
    val preview = all.firstOrNull { it.key == selected }

    fun apply(background: OmarchyBackground) {
        if (busy) return
        scope.launch {
            busy = true
            message = null
            val result = onApply(background, light)
            busy = false
            if (result.isSuccess) {
                selected = background.key
                chosen = background.key
                onApplied(background, light)
            } else {
                message = context.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: context.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    fun reset() {
        if (busy || onReset == null) return
        scope.launch {
            busy = true
            message = null
            val result = onReset(light)
            busy = false
            if (result.isSuccess) {
                chosen = ""
                selected = ""
                onResetDone?.invoke(light)
            } else {
                message = context.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: context.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    fun setLight(value: Boolean) {
        if (busy) return
        scope.launch {
            busy = true
            message = null
            val result = onLightChange(value)
            busy = false
            if (result.isSuccess) {
                light = value
            } else {
                message = context.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: context.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The sticky part: preview, actions and filters do not scroll away.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.wallpapers_count, all.size, themes.size),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier.weight(1f).height(if (isShort()) 130.dp else 170.dp)
                        .clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    if (preview != null) {
                        WallpaperImage(viewModel, preview, 900, Modifier.fillMaxSize())
                        Text(
                            "${preview.theme} · ${preview.name}",
                            Modifier.align(Alignment.BottomStart).padding(10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        DefaultWallpaperImage(viewModel, Modifier.fillMaxSize())
                        Text(
                            stringResource(R.string.wallpaper_default),
                            Modifier.align(Alignment.BottomStart).padding(10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Column(
                    Modifier.width(if (isCompact()) 140.dp else 170.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { preview?.let(::apply) },
                        enabled = preview != null && !busy,
                        shape = ControlShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(applyLabel), maxLines = 1)
                        }
                    }
                    if (onReset != null) {
                        FilledTonalButton(
                            onClick = ::reset,
                            enabled = !busy,
                            shape = ControlShape,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text(stringResource(resetLabel), maxLines = 1)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.wallpaper_dark),
                            fontSize = 11.sp,
                            color = if (light) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                        Switch(
                            checked = light,
                            onCheckedChange = ::setLight,
                            enabled = !busy,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                        Text(
                            stringResource(R.string.wallpaper_light),
                            fontSize = 11.sp,
                            color = if (light) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filter == null,
                    onClick = { filter = null },
                    label = { Text("${stringResource(R.string.wallpaper_all)} ${all.size}") },
                )
                for ((theme, count) in themes) {
                    FilterChip(
                        selected = filter == theme,
                        onClick = { filter = theme },
                        label = { Text("$theme $count") },
                    )
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.key }) { background ->
                WallpaperTile(
                    viewModel, background,
                    selected = background.key == selected,
                    applied = background.key == chosen,
                    enabled = !busy,
                    onClick = { selected = background.key },
                )
            }
        }
    }
}

@Composable
private fun WallpaperTile(
    viewModel: AppViewModel,
    background: OmarchyBackground,
    selected: Boolean,
    applied: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.clip(RowShape).clickable(enabled = enabled, onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .border(2.dp, if (selected) colors.primary else Color.Transparent, RoundedCornerShape(10.dp)),
        ) {
            WallpaperImage(viewModel, background, 540, Modifier.fillMaxSize())
            if (applied) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Selected, stringResource(R.string.wallpaper_applied), tint = colors.onPrimary, modifier = Modifier.size(15.dp))
                }
            }
        }
        Text(
            "${background.theme} · ${background.name}",
            Modifier.padding(start = 2.dp, top = 4.dp),
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WallpaperImage(viewModel: AppViewModel, background: OmarchyBackground, pixels: Int, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, background.key, pixels) {
        value = withContext(Dispatchers.IO) { viewModel.omarchyImage(background, pixels) }
    }
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest))
    }
}

@Composable
private fun DefaultWallpaperImage(viewModel: AppViewModel, modifier: Modifier) {
    val file = viewModel.defaultWallpaperFile
    val bitmap by produceState<Bitmap?>(null, file.path, file.lastModified()) {
        value = withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 900) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest))
    }
}

@Composable
private fun WallpaperStatus(title: String, text: String?, retry: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (retry == null) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        text?.let {
            Text(
                it,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        retry?.let { TextButton(onClick = it) { Text(stringResource(R.string.action_retry)) } }
    }
}
