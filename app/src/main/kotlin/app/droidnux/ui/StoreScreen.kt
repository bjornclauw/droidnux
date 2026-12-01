package app.droidnux.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.droidnux.R
import app.droidnux.container.AppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A page of the store over its home: a category, the installed apps, or one app ([key] of its item). */
private sealed interface StorePage {
    data class Category(val category: StoreCategory) : StorePage
    data object Installed : StorePage
    data class App(val key: String) : StorePage
}

private fun StorePage.route(): String = when (this) {
    is StorePage.Category -> "cat:${category.name}"
    StorePage.Installed -> "installed"
    is StorePage.App -> "app:$key"
}

private fun storePage(route: String): StorePage? = when {
    route.startsWith("cat:") -> StoreCategory.entries.firstOrNull { it.name == route.substring(4) }?.let(StorePage::Category)
    route == "installed" -> StorePage.Installed
    route.startsWith("app:") -> StorePage.App(route.substring(4))
    else -> null
}

/** What a page needs to open another one and to ask before removing an app. */
private class StoreNav(val open: (StorePage) -> Unit, val back: () -> Unit, val remove: (StoreItem) -> Unit)

/**
 * The store: Debian's apps (and VS Code) installed into the desktop with apt. Its home has the
 * search, the featured apps and the categories; each opens its page, and an app its own.
 */
@Composable
fun StoreTab(state: AppState, viewModel: AppViewModel, padding: PaddingValues) {
    // The pages opened over the home, one route per line (saved across recreations).
    var routes by rememberSaveable { mutableStateOf("") }
    val stack = routes.lines().mapNotNull(::storePage)
    var removing by remember { mutableStateOf<StoreItem?>(null) }
    val nav = StoreNav(
        open = { page -> routes = (stack + page).joinToString("\n") { it.route() } },
        back = { routes = stack.dropLast(1).joinToString("\n") { it.route() } },
        remove = { removing = it },
    )
    BackHandler(enabled = stack.isNotEmpty()) { nav.back() }
    LaunchedEffect(Unit) {
        viewModel.loadStoreIcons()
        viewModel.loadStoreCatalog()
        viewModel.checkStoreUpdates()
    }
    // Each page keeps its scroll, search and filters while another page is over it.
    val pageStates = rememberSaveableStateHolder()

    AnimatedContent(
        stack,
        transitionSpec = {
            val forward = targetState.size >= initialState.size
            (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { if (forward) it / 10 else -it / 10 }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { if (forward) -it / 20 else it / 20 })
        },
        contentKey = { it.lastOrNull()?.route() },
        label = "store",
    ) { pages ->
        val page = pages.lastOrNull()
        pageStates.SaveableStateProvider(page?.route() ?: "home") {
            when (page) {
                null -> StoreHome(state, viewModel, padding, nav)
                is StorePage.Category -> {
                    val items = remember(state.storeItems, state.storeUpdates, page.category) {
                        if (page.category == StoreCategory.UPDATES) updatedItems(state)
                        else state.storeItems.filter { it.category == page.category }
                    }
                    ListPage(
                        stringResource(page.category.label), items, page.category.filters, state, viewModel, padding, nav,
                        empty = if (page.category == StoreCategory.UPDATES) R.string.store_no_updates else R.string.store_installed_empty,
                    )
                }
                StorePage.Installed -> ListPage(
                    stringResource(R.string.store_installed), installedItems(state), emptyList(), state, viewModel, padding, nav,
                    showInstalledButton = false,
                )
                is StorePage.App -> {
                    val item = findItem(state, page.key)
                    if (item != null) AppPage(item, state, viewModel, padding, nav) else LaunchedEffect(Unit) { nav.back() }
                }
            }
        }
    }

    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.store_remove_title, item.name)) },
            text = { Text(stringResource(R.string.store_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    viewModel.storeRemove(item)
                }) { Text(stringResource(R.string.store_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** An item by its key: in the store, among apt's search results, or a package installed from them. */
private fun findItem(state: AppState, key: String): StoreItem? =
    state.storeItems.firstOrNull { it.key == key }
        ?: state.storeSearch?.more?.firstOrNull { it.name == key }?.let(::packageItem)
        ?: key.takeIf { it in state.storePackages }?.let { packageItem(app.droidnux.container.AppStore.Found(it, "")) }

private fun packageItem(found: app.droidnux.container.AppStore.Found) =
    StoreItem(found.name, found.name, found.summary.ifEmpty { null }, listOf(found.name), StoreCategory.TOOLS)

/** The store's apps that are installed, and the packages installed from its search. */
private fun installedItems(state: AppState): List<StoreItem> {
    // The store lists its own apps and the release .debs itself; the rest of the catalog only once
    // installed from its search (the catalog also lists apps Debian does not have installed).
    fun installed(item: StoreItem) =
        item.packages.first() in state.packages && (item.app != null || item.release != null || item.key in state.storePackages)
    // An app installed from Flathub or backports is listed as its Debian entry, whose page has all sources.
    val items = state.storeItems.filter { item -> item.sources.any(::installed) }
    val shown = items.flatMapTo(HashSet()) { item -> item.sources.map { it.key } }
    return items + state.storePackages.filter { it in state.packages && it !in shown }.map { packageItem(app.droidnux.container.AppStore.Found(it, "")) }
}

/** The store's items whose currently installed source has an available update. */
private fun updatedItems(state: AppState): List<StoreItem> =
    state.storeItems.filter { item -> installedVariant(item, state)?.key in state.storeUpdates }

// -- Home --------------------------------------------------------------------------------------

@Composable
private fun StoreHome(state: AppState, viewModel: AppViewModel, padding: PaddingValues, nav: StoreNav) {
    var query by rememberSaveable { mutableStateOf(state.storeSearch?.query.orEmpty()) }
    val setQuery = { text: String ->
        query = text
        viewModel.storeSearch(text)
    }
    BackHandler(enabled = query.isNotEmpty()) { setQuery("") }
    val search = state.storeSearch?.takeIf { query.isNotBlank() }
    val compact = isCompact()
    val installedCount = remember(state.storeItems, state.packages, state.storePackages) { installedItems(state).size }
    val updated = remember(state.storeItems, state.storeUpdates, state.packages) { updatedItems(state) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(top = padding.calculateTopPadding()).horizontal(padding).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                SearchField(query, stringResource(R.string.store_search), setQuery)
            }
            InstalledButton(installedCount, updated.size, onClick = { nav.open(StorePage.Installed) })
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = when {
                maxWidth >= 960.dp -> 5
                maxWidth >= 520.dp -> 3
                else -> 2
            }
            if (search != null) {
                SearchResults(search, state, viewModel, padding, nav)
                return@BoxWithConstraints
            }
            val counts = remember(state.storeItems) { state.storeItems.groupingBy { it.category }.eachCount() }
            val categories = if (updated.isEmpty()) StoreCategory.entries.filter { it != StoreCategory.UPDATES } else StoreCategory.entries
            val featured = remember(state.storeItems) { StoreCatalog.FEATURED.mapNotNull { app -> state.storeItems.firstOrNull { it.key == app.id } } }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = padding.below(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "banner") { Banner(featured, state, viewModel, compact, nav) }
                if (state.storeCatalog == CatalogState.FAILED) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "failed") {
                        Text(stringResource(R.string.store_catalog_failed), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "categories") {
                    SectionHeader(stringResource(R.string.store_categories), Modifier.padding(top = 12.dp))
                }
                items(categories, key = { it.name }) { category ->
                    val count = if (category == StoreCategory.UPDATES) updated.size else counts[category] ?: 0
                    CategoryTile(
                        stringResource(category.label), category.icon,
                        if (category == StoreCategory.TOOLS) pluralStringResource(R.plurals.store_package_count, count, count)
                        else pluralStringResource(R.plurals.store_app_count, count, count),
                        compact,
                    ) { nav.open(StorePage.Category(category)) }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(search: StoreSearch, state: AppState, viewModel: AppViewModel, padding: PaddingValues, nav: StoreNav) {
    var filterName by rememberSaveable { mutableStateOf(SearchSource.ALL.name) }
    val filter = SearchSource.valueOf(filterName)
    val more = search.more?.takeIf { filter == SearchSource.ALL || filter == SearchSource.DEBIAN }
    val results = search.results.filter { item ->
        when (filter) {
            SearchSource.ALL -> true
            SearchSource.INSTALLED -> shownItem(item, state).packages.first() in state.packages
            else -> searchSource(shownItem(item, state)) == filter
        }
    }
    // Only the sources this search actually found, plus the one selected, so no empty filter chips.
    val sources = remember(search.results, search.more, state.packages, filterName) {
        val present = search.results.mapTo(mutableSetOf()) { searchSource(shownItem(it, state)) }
        if (!search.more.isNullOrEmpty()) present += SearchSource.DEBIAN
        SearchSource.entries.filter {
            it == SearchSource.ALL || it == SearchSource.INSTALLED || it in present || it.name == filterName
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(300.dp),
        contentPadding = padding.below(20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "source-filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.name }) { source ->
                    FilterChip(stringResource(source.label), filter == source) { filterName = source.name }
                }
            }
        }
        if (results.isEmpty() && more.isNullOrEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (search.more == null) stringResource(R.string.store_searching) else stringResource(R.string.store_no_results, search.query),
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        rows(results, state, viewModel, nav)
        if (!more.isNullOrEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader(stringResource(R.string.store_more_packages), Modifier.padding(top = 12.dp)) }
            rows(more.map(::packageItem), state, viewModel, nav)
        }
    }
}

/** The source filter of the search results. */
private enum class SearchSource(val label: Int) {
    ALL(R.string.store_all),
    INSTALLED(R.string.store_installed),
    DEBIAN(R.string.store_vendor_debian),
    BACKPORTS(R.string.store_source_backports),
    FLATHUB(R.string.store_source_flathub),
    ARTCRAFT(R.string.store_source_artcraft),
    GITHUB(R.string.store_source_github),
    MICROSOFT(R.string.store_source_microsoft),
    VENDOR(R.string.store_source_vendor),
}

/** The installed source of [item], if one of its alternatives is the installed one. */
private fun installedVariant(item: StoreItem, state: AppState): StoreItem? =
    item.sources.firstOrNull { it.packages.first() in state.packages }

/** The variant a row would show: the installed one, or the item itself. */
private fun shownItem(item: StoreItem, state: AppState): StoreItem = installedVariant(item, state) ?: item

/** The search source an item belongs to. */
private fun searchSource(item: StoreItem): SearchSource = when {
    item.release != null -> when (item.release.source) {
        R.string.store_source_artcraft -> SearchSource.ARTCRAFT
        R.string.store_source_github -> SearchSource.GITHUB
        R.string.store_source_microsoft -> SearchSource.MICROSOFT
        else -> SearchSource.DEBIAN
    }
    item.flatpakSource == AppStore.FLATHUB_REMOTE -> SearchSource.FLATHUB
    item.flatpakSource == AppStore.ARTCRAFT_REMOTE -> SearchSource.ARTCRAFT
    item.packages.first().startsWith(AppStore.BACKPORTS) || item.key.startsWith(AppStore.BACKPORTS) -> SearchSource.BACKPORTS
    item.app?.vendor == R.string.store_vendor_microsoft -> SearchSource.MICROSOFT
    item.app?.vendor == R.string.store_vendor_github -> SearchSource.GITHUB
    item.app?.vendor != null || AppStore.isFromVendor(item.packages.first()) -> SearchSource.VENDOR
    AppStore.isFromGitHub(item.packages.first()) -> SearchSource.GITHUB
    else -> SearchSource.DEBIAN
}

/** The provider a source comes from, as its small mark. */
private enum class ProviderMark(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: Int, val tint: Color? = null) {
    DEBIAN(Icons.Debian, R.string.store_vendor_debian, Color(0xFFD70A53)),
    FLATHUB(Icons.Flathub, R.string.store_source_flathub, Color(0xFF4A90E2)),
    GITHUB(Icons.GitHub, R.string.store_source_github),
    MICROSOFT(Icons.Microsoft, R.string.store_source_microsoft, Color(0xFF00A4EF)),
    ARTCRAFT(Icons.Palette, R.string.store_source_artcraft, Color(0xFFE85E00)),
    VENDOR(Icons.Package, R.string.store_source_vendor),
}

private fun providerMark(item: StoreItem): ProviderMark {
    val pkg = item.packages.first()
    return when {
        item.release != null -> when (item.release.source) {
            R.string.store_source_artcraft -> ProviderMark.ARTCRAFT
            R.string.store_source_microsoft -> ProviderMark.MICROSOFT
            else -> ProviderMark.GITHUB
        }
        item.flatpakSource == AppStore.FLATHUB_REMOTE -> ProviderMark.FLATHUB
        item.flatpakSource == AppStore.ARTCRAFT_REMOTE -> ProviderMark.ARTCRAFT
        // Backports are still Debian: one mark for the provider itself.
        pkg.startsWith(AppStore.BACKPORTS) || item.key.startsWith(AppStore.BACKPORTS) -> ProviderMark.DEBIAN
        item.app?.vendor == R.string.store_vendor_microsoft -> ProviderMark.MICROSOFT
        item.app?.vendor == R.string.store_vendor_github -> ProviderMark.GITHUB
        item.app?.vendor != null || AppStore.isFromVendor(pkg) -> ProviderMark.VENDOR
        AppStore.isFromGitHub(pkg) -> ProviderMark.GITHUB
        else -> ProviderMark.DEBIAN
    }
}

/** Small marks of the providers an app has, beside its name. */
@Composable
private fun SourceLogos(item: StoreItem) {
    val marks = item.sources.map(::providerMark).distinct()
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        for (mark in marks) {
            Icon(
                mark.icon, stringResource(mark.label),
                tint = mark.tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

private fun LazyGridScope.rows(items: List<StoreItem>, state: AppState, viewModel: AppViewModel, nav: StoreNav) {
    items(items, key = { it.key }) { item -> StoreRow(item, state, viewModel, nav) }
}

@Composable
private fun CategoryTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, count: String, compact: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(if (compact || isShort()) 60.dp else 72.dp).clip(RowShape).background(colors.surfaceContainerLow)
            .clickable(onClick = onClick).padding(horizontal = if (compact) 10.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(if (compact || isShort()) 34.dp else 42.dp).clip(ControlShape).background(colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = colors.primary, modifier = Modifier.size(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // One line, without the default tracking: "Development" fits half a phone.
            Text(label, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(count, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The featured apps, one card at a time: they turn by themselves until the finger takes over. */
@Composable
private fun Banner(items: List<StoreItem>, state: AppState, viewModel: AppViewModel, compact: Boolean, nav: StoreNav) {
    if (items.isEmpty()) return
    val pager = rememberPagerState { items.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    // Keep the card on screen while its install or update runs; once it is installed its action
    // becomes Open, then the carousel moves on again.
    val installing = run {
        val shown = items.getOrNull(pager.settledPage)?.let { shownItem(it, state) }
        val job = shown?.let { state.storeJobs[it.key] }
        job is StoreJob.Queued || job is StoreJob.Running
    }
    LaunchedEffect(pager.settledPage, dragged, installing) {
        if (dragged || installing) return@LaunchedEffect
        delay(BANNER_TURN_MS)
        pager.animateScrollToPage((pager.settledPage + 1) % items.size, animationSpec = tween(600))
    }
    // Low enough that the categories show under it.
    val height = when {
        isShort() -> 152.dp
        compact -> 188.dp
        else -> 264.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            pager,
            pageSpacing = 12.dp,
            key = { items[it].key },
            modifier = Modifier.fillMaxWidth().height(height),
        ) { index -> BannerCard(items[index], state, viewModel, compact, nav) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            repeat(items.size) { index ->
                val selected = pager.currentPage == index
                val width by animateDpAsState(if (selected) 20.dp else 6.dp, tween(250), label = "dot")
                val color by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, tween(250), label = "dot",
                )
                Box(Modifier.size(width, 6.dp).clip(CircleShape).background(color))
            }
        }
    }
}

@Composable
private fun BannerCard(item: StoreItem, state: AppState, viewModel: AppViewModel, compact: Boolean, nav: StoreNav) {
    // A Debian card may be showing while its Flathub or backports source is the installed one.
    val shown = shownItem(item, state)
    val installed = shown.packages.first() in state.packages
    val launcher = launcherOf(shown, installed, viewModel)
    val job = state.storeJobs[shown.key]
    val shot = item.catalog?.screenshots?.firstOrNull()
    val shape = CardShape
    val short = isShort()
    val open = { nav.open(StorePage.App(item.key)) }
    if (compact) {
        Column(Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = open)) {
            Shot(shot, item, state, viewModel, Modifier.fillMaxWidth().weight(1f))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StoreIcon(item, launcher, state, viewModel, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                item.name, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            SourceLogos(shown)
                        }
                        Text(
                            summaryOf(item), fontSize = 13.sp, lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Only the main action: Remove is on the app's page.
                    StoreActions(shown, job, installed, launcher, state, viewModel, nav, compact = true)
                }
                if (job != null) JobStatus(job)
            }
        }
        return
    }
    Row(Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = open)) {
        Column(
            Modifier.weight(0.5f).fillMaxHeight().padding(horizontal = if (short) 16.dp else 28.dp, vertical = if (short) 12.dp else 24.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp, Alignment.CenterVertically),
        ) {
            if (!short) SectionHeader(stringResource(R.string.store_featured))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                StoreIcon(item, launcher, state, viewModel, if (short) 40.dp else 56.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.name, fontSize = if (short) 18.sp else 24.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        SourceLogos(shown)
                    }
                    Text(
                        "${stringResource(item.app?.vendor ?: R.string.store_vendor_debian)} · ${stringResource(item.category.label)}",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (job != null) {
                JobStatus(job)
            } else {
                Text(
                    summaryOf(item), fontSize = if (short) 13.sp else 15.sp, lineHeight = if (short) 18.sp else 22.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { StoreActions(shown, job, installed, launcher, state, viewModel, nav) }
        }
        Shot(shot, item, state, viewModel, Modifier.weight(0.5f).fillMaxHeight().padding(top = 8.dp, end = 8.dp, bottom = 8.dp).clip(RowShape))
    }
}

// -- Lists -------------------------------------------------------------------------------------

/** A category (or the installed apps): its filters, a search inside it, its apps. */
@Composable
private fun ListPage(
    title: String,
    items: List<StoreItem>,
    filters: List<String>,
    state: AppState,
    viewModel: AppViewModel,
    padding: PaddingValues,
    nav: StoreNav,
    empty: Int = R.string.store_installed_empty,
    showInstalledButton: Boolean = true,
) {
    var query by rememberSaveable(title) { mutableStateOf("") }
    var filter by rememberSaveable(title) { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val counts = remember(items, filters) {
        filters.map { f -> f to items.count { f in it.catalog?.categories.orEmpty() } }.filter { it.second > 0 }
    }
    val shown = remember(items, filter, query, state.packages) {
        val filtered = filter?.let { f -> items.filter { f in it.catalog?.categories.orEmpty() } } ?: items
        if (query.isBlank()) filtered else StoreItem.search(
            filtered,
            query,
            installed = { item -> item.sources.any { it.packages.first() in state.packages } },
        ) { resources.getString(it) }
    }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    val installedCount = remember(state.storeItems, state.packages, state.storePackages) { installedItems(state).size }
    val updateCount = remember(state.storeItems, state.storeUpdates, state.packages) { updatedItems(state).size }
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, padding, nav) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { SearchField(query, stringResource(R.string.store_search_in, title)) { query = it } }
                if (showInstalledButton) InstalledButton(installedCount, updateCount) { nav.open(StorePage.Installed) }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            contentPadding = padding.below(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (counts.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip("${stringResource(R.string.store_all)} · ${items.size}", filter == null) { filter = null } }
                        items(counts, key = { it.first }) { (name, count) ->
                            val label = StoreCategory.FILTER_LABELS[name]?.let { stringResource(it) } ?: name
                            FilterChip("$label · $count", filter == name) { filter = if (filter == name) null else name }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        if (query.isNotBlank()) stringResource(R.string.store_no_results, query) else stringResource(empty),
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            rows(shown, state, viewModel, nav)
        }
    }
}

/** A page's top: back, its title, and [trailing] (its search) beside them, or under them on a phone. */
@Composable
private fun PageHeader(title: String, padding: PaddingValues, nav: StoreNav, trailing: @Composable () -> Unit) {
    val compact = isCompact()
    val back = @Composable {
        IconButton(onClick = nav.back, modifier = Modifier.size(48.dp).clip(ControlShape).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            Icon(Icons.Back, stringResource(R.string.store_back), modifier = Modifier.size(22.dp))
        }
    }
    val heading = @Composable { Text(title, fontSize = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    Column(
        Modifier.padding(top = padding.calculateTopPadding()).horizontal(padding).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                back()
                heading()
            }
            trailing()
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                back()
                Box(Modifier.widthIn(max = 360.dp)) { heading() }
                Box(Modifier.weight(1f)) { trailing() }
            }
        }
    }
}

@Composable
private fun StoreRow(item: StoreItem, state: AppState, viewModel: AppViewModel, nav: StoreNav) {
    // A Debian entry may be listed while its Flathub or backports source is the installed one.
    val shown = shownItem(item, state)
    val job = state.storeJobs[shown.key]
    val installed = shown.packages.first() in state.packages
    val launcher = launcherOf(shown, installed, viewModel)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RowShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable { nav.open(StorePage.App(item.key)) }
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            StoreIcon(item, launcher, state, viewModel, 40.dp)
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.name, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    SourceLogos(shown)
                }
                val summary = summaryOf(item)
                if (summary.isNotEmpty()) {
                    Text(
                        summary, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StoreActions(shown, job, installed, launcher, state, viewModel, nav, compact = true)
        }
        if (job != null) JobStatus(job)
    }
}

// -- An app ------------------------------------------------------------------------------------

/**
 * An app's page: what it is, its screenshots, its description, where it comes from. An app on
 * Debian, its backports and Flathub has a choice of the sources: the installed one first.
 */
@Composable
private fun AppPage(page: StoreItem, state: AppState, viewModel: AppViewModel, padding: PaddingValues, nav: StoreNav) {
    val sources = page.sources
    var chosenKey by rememberSaveable(page.key) {
        mutableStateOf((sources.firstOrNull { it.packages.first() in state.packages } ?: page).key)
    }
    val item = sources.firstOrNull { it.key == chosenKey } ?: page
    val installed = item.packages.first() in state.packages
    LaunchedEffect(page.key, sources.map { it.key }, installed) {
        if (sources.size > 1 || !installed) viewModel.loadSourceVersions(sources)
    }
    val job = state.storeJobs[item.key]
    val update = item.key in state.storeUpdates
    val details = state.updateDetails[item.key]
    LaunchedEffect(item.key, update) { if (update) viewModel.loadUpdateDetails(item) }
    val launcher = launcherOf(item, installed, viewModel)
    var versionLoaded by remember(item.key, installed) {
        mutableStateOf(!installed || state.updateDetails[item.key]?.installed != null)
    }
    val version by produceState<String?>(initialValue = state.updateDetails[item.key]?.installed, item.key, item.packages, installed) {
        if (installed) {
            value = viewModel.storeVersion(item) ?: value
            versionLoaded = true
        } else {
            value = null
            versionLoaded = false
        }
    }
    val availableVersion = state.sourceVersions[item.key]
        ?: item.version
        ?: item.catalog?.version
    val availableLoaded = state.sourceVersions.containsKey(item.key) ||
        item.version != null ||
        item.catalog?.version != null
    val compact = isCompact()
    // The actions beside the name need a tablet's width.
    val stacked = LocalConfiguration.current.screenWidthDp < 840
    val short = isShort()
    val catalog = item.catalog
    val fetchedDescription = state.storeDescriptions[item.key]
    LaunchedEffect(item.key, catalog?.description) { viewModel.loadDescription(item) }
    val colors = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val headerTop = padding.calculateTopPadding()
    val headerHeight = 56.dp
    val headerBottomPx = with(density) { (headerTop + headerHeight).toPx() }
    val iconSize = if (compact) 72.dp else 96.dp
    val iconSizePx = with(density) { iconSize.toPx() }
    // The head item's top is the big logo's top; when its bottom is behind the header, the small
    // logo takes over. Reading the list layout keeps this exact during a scroll.
    val logoVisible by remember(iconSizePx, headerBottomPx) {
        derivedStateOf {
            val head = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "head" }
            head == null || head.offset + iconSizePx <= headerBottomPx
        }
    }
    val contentPadding = PaddingValues(
        start = padding.calculateStartPadding(direction),
        top = headerTop + headerHeight,
        end = padding.calculateEndPadding(direction),
        bottom = padding.calculateBottomPadding(),
    )
    val actions = @Composable {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 360.dp).animateContentSize()) {
            if (sources.size > 1) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    for ((index, source) in sources.withIndex()) {
                        val version = state.sourceVersions[source.key]
                            ?: state.updateDetails[source.key]?.available
                            ?: source.version
                            ?: source.catalog?.version
                        val loaded = state.sourceVersions.containsKey(source.key) ||
                            state.updateDetails.containsKey(source.key) ||
                            source.version != null
                        SegmentedButton(
                            selected = item.key == source.key,
                            onClick = { chosenKey = source.key },
                            shape = SegmentedButtonDefaults.itemShape(index, sources.size, ControlShape),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Text(
                                    stringResource(sourceLabel(source)), fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                SourceVersion(version, loaded)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { StoreActions(item, job, installed, launcher, state, viewModel, nav) }
            if (job != null) JobStatus(job)
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    StoreIcon(item, launcher, state, viewModel, iconSize)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.name, fontSize = if (compact) 24.sp else 30.sp, fontWeight = FontWeight.Medium)
                        val by = catalog?.developer?.takeIf { it.isNotEmpty() } ?: stringResource(item.app?.vendor ?: R.string.store_vendor_debian)
                        Text(by, fontSize = 15.sp, color = colors.onSurfaceVariant)
                        Text(stringResource(item.category.label), fontSize = 14.sp, color = colors.primary)
                        when {
                            installed -> VersionLine(version, versionLoaded)
                            sources.size == 1 -> VersionLine(availableVersion, availableLoaded)
                        }
                    }
                    if (!stacked) actions()
                }
                if (stacked) actions()
                val summary = summaryOf(item)
                if (summary.isNotEmpty()) Text(summary, fontSize = 17.sp, lineHeight = 24.sp)
            }
        }
        if (update) {
            item(key = "update") {
                Column(Modifier.widthIn(max = 840.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(stringResource(R.string.store_update_details))
                    if (details == null) {
                        Text(stringResource(R.string.store_update_loading), fontSize = 15.sp, color = colors.onSurfaceVariant)
                    } else {
                        details.installed?.let { InfoLine(stringResource(R.string.store_installed_version), it) }
                        details.available?.let { InfoLine(stringResource(R.string.store_available_version), it) }
                        if (details.installed == null && details.available == null && details.notes.isNullOrBlank()) {
                            Text(stringResource(R.string.store_no_update_details), fontSize = 15.sp, color = colors.onSurfaceVariant)
                        }
                        if (!details.notes.isNullOrBlank()) {
                            SectionHeader(stringResource(R.string.store_whats_new))
                            Text(details.notes, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        val shots = catalog?.screenshots.orEmpty()
        if (shots.isNotEmpty()) {
            item(key = "shots") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shots, key = { it }) { url ->
                        Shot(url, item, state, viewModel, Modifier.height(if (short) 180.dp else if (compact) 200.dp else 280.dp).aspectRatio(16f / 9).clip(RowShape))
                    }
                }
            }
        }
        item(key = "description") {
            Column(Modifier.widthIn(max = 840.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(stringResource(R.string.store_description))
                val text = (
                    catalog?.description?.takeIf { it.isNotEmpty() }
                        ?: fetchedDescription?.takeIf { it.isNotEmpty() }
                        ?: listOfNotNull(
                            item.app?.let { stringResource(it.summary) } ?: item.summary,
                            if (item.category == StoreCategory.TOOLS) stringResource(R.string.store_tool_hint) else null,
                        ).joinToString("\n")
                ).ifBlank { stringResource(R.string.store_no_description) }
                for (line in text.lines()) {
                    if (line.startsWith("• ")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 4.dp)) {
                            Text("•", fontSize = 15.sp, color = colors.primary)
                            Text(line.removePrefix("• "), fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
                        }
                    } else {
                        Text(line, fontSize = 15.sp, lineHeight = 22.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        item(key = "info") {
            Column(Modifier.widthIn(max = 840.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.store_info))
                InfoLine(stringResource(R.string.store_source), stringResource(sourceLabel(item)))
                InfoLine(stringResource(R.string.store_package), item.packages.joinToString(", ") { it.removePrefix(app.droidnux.container.AppStore.FLATPAK) })
                catalog?.developer?.takeIf { it.isNotEmpty() }?.let { InfoLine(stringResource(R.string.store_developer), it) }
                catalog?.homepage?.let { url ->
                    InfoLine(stringResource(R.string.store_homepage), url.removePrefix("https://").removePrefix("http://").trimEnd('/')) { uri.openUri(url) }
                }
            }
        }
        }
        AppDetailHeader(item, launcher, state, viewModel, padding, scrolled, logoVisible, nav)
    }
}

@Composable
private fun AppDetailHeader(
    item: StoreItem,
    launcher: String?,
    state: AppState,
    viewModel: AppViewModel,
    padding: PaddingValues,
    scrolled: Boolean,
    logoVisible: Boolean,
    nav: StoreNav,
) {
    val top = padding.calculateTopPadding()
    val direction = LocalLayoutDirection.current
    val colors = MaterialTheme.colorScheme
    val solid by animateFloatAsState(if (scrolled) 1f else 0f, tween(180), label = "app header")
    Box(
        Modifier.fillMaxWidth().height(top + 56.dp)
            .background(colors.background.copy(alpha = solid)),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(
                    start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction),
                    top = top,
                )
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = nav.back,
                modifier = Modifier.size(48.dp).clip(ControlShape).background(colors.surfaceContainerLow),
            ) {
                Icon(Icons.Back, stringResource(R.string.store_back), modifier = Modifier.size(22.dp))
            }
            AnimatedVisibility(
                visible = logoVisible,
                modifier = Modifier.weight(1f),
                enter = fadeIn(tween(180)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.45f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(start = 8.dp)) {
                        StoreIcon(item, launcher, state, viewModel, 32.dp)
                    }
                    Text(
                        item.name, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 10.dp).weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RowShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, fontSize = 15.sp, modifier = Modifier.width(140.dp))
        Text(
            value,
            fontSize = 15.sp,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

// -- Pieces ------------------------------------------------------------------------------------

/** The text under an item's name: the catalog's summary, or the store's own. */
@Composable
private fun summaryOf(item: StoreItem): String = item.summary ?: item.app?.let { stringResource(it.summary) }.orEmpty()

/** Where an item comes from: its release, Flatpak remote, vendor repository, or Debian. */
private fun sourceLabel(item: StoreItem): Int = when {
    item.release != null -> item.release.source
    item.flatpakSource == AppStore.FLATHUB_REMOTE -> R.string.store_source_flathub
    item.flatpakSource == AppStore.ARTCRAFT_REMOTE -> R.string.store_source_artcraft
    item.packages.first().startsWith(AppStore.BACKPORTS) || item.key.startsWith(AppStore.BACKPORTS) -> R.string.store_source_backports
    item.app?.vendor == R.string.store_vendor_microsoft -> R.string.store_source_microsoft
    item.app?.vendor != null -> item.app.vendor
    AppStore.isFromGitHub(item.packages.first()) -> R.string.store_source_github
    AppStore.isFromVendor(item.packages.first()) -> R.string.store_source_vendor
    else -> R.string.store_vendor_debian
}

/** A screenshot, faded in once loaded; without one, the app's color with its icon. */
@Composable
private fun Shot(url: String?, item: StoreItem, state: AppState, viewModel: AppViewModel, modifier: Modifier) {
    val width = with(LocalDensity.current) { 640.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, url) {
        value = url?.let { withContext(Dispatchers.IO) { viewModel.storeShot(it, width) } }
    }
    val image = bitmap
    val colors = MaterialTheme.colorScheme
    if (image != null) {
        Image(image.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    } else {
        Box(
            modifier.background(if (url == null) item.app?.let { Color(it.color).copy(alpha = 0.35f) } ?: colors.surfaceContainerHigh else colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (url == null) StoreIcon(item, null, state, viewModel, 96.dp)
        }
    }
}

/** The update accent, as the Home's update note. */
private val StoreUpdateColor = Color(0xFFF2C46D)

/** A source's version, with a fixed line and a skeleton while it loads: the control never grows. */
@Composable
private fun SourceVersion(version: String?, loaded: Boolean) {
    Box(Modifier.height(14.dp), contentAlignment = Alignment.Center) {
        when {
            !version.isNullOrBlank() -> Text(
                version, fontSize = 10.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            !loaded -> Box(
                Modifier.width(30.dp).height(7.dp).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)),
            )
        }
    }
}

/** The installed or available version under an app's name, reserving its line while it loads. */
@Composable
private fun VersionLine(version: String?, loaded: Boolean) {
    Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
        when {
            !version.isNullOrBlank() -> Text(
                "${stringResource(R.string.store_version)} $version",
                fontSize = 14.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            !loaded -> Box(
                Modifier.width(72.dp).height(9.dp).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)),
            )
        }
    }
}

/** The installed apps beside the search bar: their count, and a badge when updates wait. */
@Composable
private fun InstalledButton(installed: Int, updates: Int, onClick: () -> Unit) {
    val compact = isCompact()
    val tint = if (updates > 0) StoreUpdateColor else MaterialTheme.colorScheme.onSurfaceVariant
    Box(contentAlignment = Alignment.TopEnd) {
        FilledTonalButton(
            onClick = onClick,
            shape = ControlShape,
            contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 16.dp),
            modifier = Modifier.height(48.dp),
        ) {
            Icon(Icons.Check, stringResource(R.string.store_installed), tint = tint, modifier = Modifier.size(20.dp))
            if (!compact) {
                Text(
                    stringResource(R.string.store_installed), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                installed.toString(), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        if (updates > 0) {
            Box(
                Modifier.padding(top = 2.dp, end = 2.dp).size(18.dp).clip(CircleShape).background(StoreUpdateColor),
                contentAlignment = Alignment.Center,
            ) { Text(updates.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black) }
        }
    }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RowShape).background(colors.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Search, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = colors.onSurfaceVariant, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onChange("") }) {
                        Icon(Icons.Close, stringResource(R.string.action_cancel), tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                }
            }
        },
    )
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) colors.secondaryContainer else Color.Transparent, label = "chip")
    Box(
        Modifier.height(36.dp).clip(ControlShape).background(background)
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.outlineVariant, ControlShape))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (selected) colors.onSurface else colors.onSurfaceVariant)
    }
}

/** The launcher of an installed item, looked up off the main thread (null while not installed). */
@Composable
private fun launcherOf(item: StoreItem, installed: Boolean, viewModel: AppViewModel): String? {
    val launcher by produceState<String?>(null, item.key, installed) {
        value = if (installed) withContext(Dispatchers.IO) { viewModel.storeLauncher(item.packages, item.app?.launcher) } else null
    }
    return launcher
}

/** The app's own icon once installed, else Debian's (or Flathub's), else a tile in its color: a terminal for tools, its initial for apps. */
@Composable
private fun StoreIcon(item: StoreItem, launcher: String?, state: AppState, viewModel: AppViewModel, size: Dp) {
    val name = item.icon
    val icon by produceState(launcher?.let(viewModel::cachedIcon) ?: viewModel.cachedIcon("store:$name"), launcher, name, state.storeIcons) {
        value = withContext(Dispatchers.IO) { launcher?.let(viewModel::icon) ?: viewModel.storeIcon(name) } ?: value
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.size(size))
        return
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
            .background(item.app?.let { Color(it.color) } ?: MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (item.category == StoreCategory.TOOLS) {
            Icon(Icons.Terminal, null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
        } else {
            Text(item.name.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** What a job is doing, with its progress. */
@Composable
private fun JobStatus(job: StoreJob) {
    val text = when (job) {
        StoreJob.Queued -> stringResource(R.string.store_queued)
        is StoreJob.Running -> when {
            job.downloading -> if (job.part > 0f) {
                stringResource(R.string.store_downloading_percent, (job.part * 100).toInt().coerceIn(0, 100))
            } else {
                stringResource(R.string.store_downloading)
            }
            job.updating -> stringResource(R.string.store_updating)
            job.removing -> stringResource(R.string.store_removing)
            job.total > 0 -> stringResource(R.string.store_installing, job.done, job.total)
            else -> stringResource(R.string.status_preparing)
        }
        is StoreJob.Failed -> job.message
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text,
            fontSize = 14.sp,
            color = if (job is StoreJob.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val bar = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
        when {
            job is StoreJob.Running && job.downloading -> LinearProgressIndicator(progress = { job.part.coerceIn(0f, 1f) }, modifier = bar)
            job is StoreJob.Running && job.total > 0 -> LinearProgressIndicator(progress = { (job.done + job.part).coerceAtMost(job.total.toFloat()) / job.total }, modifier = bar)
            job is StoreJob.Running -> LinearProgressIndicator(bar)
            else -> Unit
        }
    }
}

/** Install, open, remove, cancel or retry; [compact] in a row of a list, where only the main action fits. */
@Composable
private fun StoreActions(
    item: StoreItem,
    job: StoreJob?,
    installed: Boolean,
    launcher: String?,
    state: AppState,
    viewModel: AppViewModel,
    nav: StoreNav,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val padding = PaddingValues(horizontal = 18.dp)
    // The item passed here is the installed one: the row or page picks between the alternatives.
    val update = item.key in state.storeUpdates
    when {
        job == StoreJob.Queued || (job is StoreJob.Running && !job.removing) ->
            TextButton(onClick = { viewModel.storeCancel(item.key) }) { Text(stringResource(R.string.action_cancel)) }
        job is StoreJob.Running -> Unit
        installed -> {
            if (update) {
                FilledTonalButton(
                    onClick = { viewModel.storeUpdate(item) },
                    shape = ControlShape,
                    contentPadding = padding,
                ) { Text(stringResource(if (job is StoreJob.Failed) R.string.action_retry else R.string.store_update)) }
            }
            // The desktop's own packages stay (the search finds them too).
            val removable = item.packages.none { it.removePrefix(AppStore.BACKPORTS) in app.droidnux.container.DesktopEnvironment.desktopPackages }
            if (removable && (!compact || (launcher == null && !update))) {
                TextButton(onClick = { nav.remove(item) }) { Text(stringResource(R.string.store_remove)) }
            }
            if (launcher != null) {
                FilledTonalButton(onClick = { launchApp(context, launcher, state.apps?.firstOrNull { it.id == launcher }) }, shape = ControlShape, contentPadding = padding) {
                    Text(stringResource(R.string.store_open))
                }
            }
        }
        job is StoreJob.Failed -> Button(onClick = { viewModel.storeInstall(item) }, shape = ControlShape, contentPadding = padding) {
            Text(stringResource(R.string.action_retry))
        }
        else -> Button(onClick = { viewModel.storeInstall(item) }, shape = ControlShape, contentPadding = padding) {
            Text(stringResource(R.string.action_install))
        }
    }
}

/** The side padding of [padding] (the page's margins). */
@Composable
private fun Modifier.horizontal(padding: PaddingValues, extra: Dp = 0.dp): Modifier {
    val direction = LocalLayoutDirection.current
    return padding(start = padding.calculateStartPadding(direction) + extra, end = padding.calculateEndPadding(direction) + extra)
}

/** [padding] for content under a header: [top] instead of the page's top margin. */
@Composable
private fun PaddingValues.below(top: Dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(start = calculateStartPadding(direction), top = top, end = calculateEndPadding(direction), bottom = calculateBottomPadding())
}

private const val BANNER_TURN_MS = 6_000L
