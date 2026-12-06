package app.droidnux.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
        onUpload = { uri -> viewModel.uploadWallpaper(uri) },
        onRemove = { background, applied ->
            viewModel.removeWallpaper(background).onSuccess {
                if (applied) save { it.copy(wallpaper = "") }
            }
        },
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
    onUpload: suspend (Uri) -> Result<OmarchyBackground>,
    onRemove: suspend (OmarchyBackground, Boolean) -> Result<Unit>,
    resetLabel: Int = R.string.wallpaper_reset,
    applyLabel: Int = R.string.wallpaper_apply,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var backgrounds by remember { mutableStateOf<List<OmarchyBackground>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf(initial) }
    var chosen by rememberSaveable { mutableStateOf(applied) }
    var light by rememberSaveable { mutableStateOf(initialLight) }
    var busy by remember { mutableStateOf(false) }
    var busyAction by remember { mutableStateOf<WallpaperBusy?>(null) }
    var modeTarget by remember { mutableStateOf<Boolean?>(null) }
    var removingKey by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun <T> runAction(
        action: WallpaperBusy,
        mode: Boolean? = null,
        key: String? = null,
        block: suspend () -> Result<T>,
    ): Result<T> {
        busy = true
        busyAction = action
        modeTarget = mode
        removingKey = key
        return try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            busy = false
            busyAction = null
            modeTarget = null
            removingKey = null
        }
    }

    fun upload(uri: Uri) {
        if (busy) return
        scope.launch {
            message = null
            val result = runAction(WallpaperBusy.UPLOAD) { onUpload(uri) }
            if (result.isSuccess) {
                val added = result.getOrThrow()
                backgrounds = listOf(added) + (backgrounds ?: emptyList()).filterNot { it.key == added.key }
                filter = null
                selected = added.key
            } else {
                message = resources.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: resources.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    fun remove(background: OmarchyBackground) {
        if (busy || !background.custom) return
        scope.launch {
            message = null
            val wasApplied = chosen == background.key
            val result = runAction(WallpaperBusy.REMOVE, key = background.key) {
                onRemove(background, wasApplied)
            }
            if (result.isSuccess) {
                val remaining = (backgrounds ?: emptyList()).filterNot { it.key == background.key }
                backgrounds = remaining
                if (filter != null && remaining.none { it.theme == filter }) filter = null
                if (wasApplied) {
                    chosen = ""
                    selected = ""
                } else if (selected == background.key) {
                    selected = chosen
                }
            } else {
                message = resources.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: resources.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(::upload)
    }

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
            message = null
            val result = runAction(WallpaperBusy.APPLY) { onApply(background, light) }
            if (result.isSuccess) {
                selected = background.key
                chosen = background.key
                onApplied(background, light)
            } else {
                message = resources.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: resources.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    fun reset() {
        if (busy || onReset == null) return
        scope.launch {
            message = null
            val result = runAction(WallpaperBusy.RESET) { onReset(light) }
            if (result.isSuccess) {
                chosen = ""
                selected = ""
                onResetDone?.invoke(light)
            } else {
                message = resources.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: resources.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    fun setLight(value: Boolean) {
        if (busy || value == light) return
        scope.launch {
            message = null
            val result = runAction(WallpaperBusy.MODE, mode = value) { onLightChange(value) }
            if (result.isSuccess) {
                light = value
            } else {
                message = resources.getString(
                    R.string.wallpaper_failed,
                    result.exceptionOrNull()?.message ?: resources.getString(R.string.wallpapers_error),
                )
            }
        }
    }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The sticky part: preview, actions and filters do not scroll away.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.wallpapers_count, all.size, themes.size),
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onReset != null) {
                    TextButton(
                        onClick = ::reset,
                        enabled = !busy && chosen.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                        ),
                    ) {
                        if (busyAction == WallpaperBusy.RESET) {
                            CircularProgressIndicator(
                                Modifier.size(14.dp), strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Icon(Icons.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(resetLabel), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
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
                    } else {
                        DefaultWallpaperImage(viewModel, Modifier.fillMaxSize())
                    }
                    Row(
                        Modifier.align(Alignment.TopStart).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WallpaperActionButton(
                            icon = Icons.Moon,
                            description = R.string.wallpaper_dark,
                            selected = !light,
                            enabled = !busy,
                            busy = busyAction == WallpaperBusy.MODE && modeTarget == false,
                            compact = true,
                            onClick = { setLight(false) },
                        )
                        WallpaperActionButton(
                            icon = Icons.Sun,
                            description = R.string.wallpaper_light,
                            selected = light,
                            enabled = !busy,
                            busy = busyAction == WallpaperBusy.MODE && modeTarget == true,
                            compact = true,
                            onClick = { setLight(true) },
                        )
                    }
                    Text(
                        if (preview != null) "${preview.theme} · ${preview.name}" else stringResource(R.string.wallpaper_default),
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
                }
                Column(
                    Modifier.width(if (isCompact()) 140.dp else 170.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val applyScale by animateFloatAsState(
                        if (busyAction == WallpaperBusy.MODE) 0.96f else 1f,
                        tween(180),
                        label = "apply",
                    )
                    Button(
                        onClick = { preview?.let(::apply) },
                        enabled = preview != null && !busy && selected != chosen,
                        shape = ControlShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).scale(applyScale),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                        ),
                    ) {
                        if (busyAction == WallpaperBusy.APPLY) {
                            CircularProgressIndicator(
                                Modifier.size(18.dp), strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        } else {
                            val isApplied = selected == chosen && selected.isNotEmpty()
                            Icon(Icons.Selected, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (isApplied) R.string.wallpaper_applied else applyLabel), maxLines = 1)
                        }
                    }
                    FilledTonalButton(
                        onClick = { picker.launch("image/*") },
                        enabled = !busy,
                        shape = ControlShape,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        if (busyAction == WallpaperBusy.UPLOAD) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Upload, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.wallpaper_upload), maxLines = 1)
                        }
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
                    removing = removingKey == background.key,
                    onClick = { selected = background.key },
                    onRemove = { remove(background) },
                )
            }
        }
    }
}

private enum class WallpaperBusy { APPLY, RESET, MODE, UPLOAD, REMOVE }

@Composable
private fun WallpaperActionButton(
    icon: ImageVector,
    description: Int,
    enabled: Boolean = true,
    selected: Boolean = false,
    busy: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(if (compact) 36.dp else 48.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = when {
                selected -> colors.primaryContainer
                compact -> colors.surface.copy(alpha = 0.86f)
                else -> colors.surfaceContainerHigh
            },
            contentColor = when {
                selected -> colors.onPrimaryContainer
                compact -> colors.onSurface
                else -> colors.onSurfaceVariant
            },
            disabledContainerColor = colors.surfaceContainerLow,
            disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.38f),
        ),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(if (compact) 14.dp else 18.dp), strokeWidth = 2.dp)
        } else {
            Icon(icon, stringResource(description), modifier = Modifier.size(if (compact) 18.dp else 22.dp))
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
    removing: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.clip(RowShape).clickable(enabled = enabled, onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .border(2.dp, if (selected) colors.primary else Color.Transparent, RoundedCornerShape(10.dp)),
        ) {
            WallpaperImage(viewModel, background, 540, Modifier.fillMaxSize())
            if (background.custom) {
                IconButton(
                    onClick = onRemove,
                    enabled = enabled && !removing,
                    modifier = Modifier.align(Alignment.TopStart).size(48.dp),
                ) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(colors.surface.copy(alpha = 0.9f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (removing) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Close, stringResource(R.string.wallpaper_remove),
                                tint = colors.onSurface, modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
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
