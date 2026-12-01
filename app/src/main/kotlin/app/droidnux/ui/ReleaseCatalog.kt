package app.droidnux.ui

import app.droidnux.R
import app.droidnux.container.AppCatalog

/**
 * Apps installed from their own GitHub release .deb: the ArtCraft suite and SolidCraft. Each
 * release has an arm64 .deb and a stable tag, so the store downloads the package and checks the
 * latest tag for updates. (ArtCraft's own Flatpak remote has the same apps, but its sandbox cannot
 * use Android's GPU devices yet.)
 */
object ReleaseCatalog {

    private data class App(
        val repo: String,
        val slug: String,
        val name: String,
        val summary: String,
        val category: StoreCategory,
        val categories: List<String>,
        val developer: String,
        val homepage: String,
        val keywords: String,
        val icon: String,
        val source: Int,
    )

    private fun artcraft(
        slug: String,
        name: String,
        summary: String,
        category: StoreCategory,
        categories: List<String>,
    ) = App(
        repo = "storytold/$slug",
        slug = slug,
        name = name,
        summary = summary,
        category = category,
        categories = categories,
        developer = "ArtCraft",
        homepage = "https://getartcraft.com/apps/$slug",
        keywords = "artcraft craft $slug ${name.lowercase()}",
        icon = "artcraft:$slug",
        source = R.string.store_source_github,
    )

    private val APPS = listOf(
        artcraft(
            "photocraft", "PhotoCraft",
            "Open-source image editor with layers, masks, adjustment layers, type and vectors.",
            StoreCategory.GRAPHICS, listOf("Graphics", "RasterGraphics"),
        ),
        artcraft(
            "vectorcraft", "VectorCraft",
            "Fast, open-source vector illustration.",
            StoreCategory.GRAPHICS, listOf("Graphics", "VectorGraphics"),
        ),
        artcraft(
            "filmcraft", "FilmCraft",
            "Professional open-source video editing, rebuilt in Rust.",
            StoreCategory.MEDIA, listOf("AudioVideo", "Video"),
        ),
        artcraft(
            "lightcraft", "LightCraft",
            "Open-source photo library and raw developer.",
            StoreCategory.GRAPHICS, listOf("Graphics", "Photography"),
        ),
        artcraft(
            "pdfcraft", "PdfCraft",
            "Open-source PDF workbench: read, organize, combine, split and secure.",
            StoreCategory.OFFICE, listOf("Office", "Viewer"),
        ),
        artcraft(
            "effectcraft", "EffectCraft",
            "Open-source motion graphics and visual effects.",
            StoreCategory.MEDIA, listOf("AudioVideo", "Video", "Graphics"),
        ),
        artcraft(
            "anicraft", "AniCraft",
            "Open-source 2D vector animation.",
            StoreCategory.GRAPHICS, listOf("Graphics", "VectorGraphics"),
        ),
        artcraft(
            "designcraft", "DesignCraft",
            "Open-source page layout and publishing.",
            StoreCategory.GRAPHICS, listOf("Graphics", "Office"),
        ),
        artcraft(
            "figcraft", "FigCraft",
            "Open-source interface design and prototyping.",
            StoreCategory.GRAPHICS, listOf("Graphics", "Development"),
        ),
        artcraft(
            "texturecraft", "TextureCraft",
            "Open-source 3D texture painting.",
            StoreCategory.GRAPHICS, listOf("Graphics", "3DGraphics"),
        ),
        artcraft(
            "materialcraft", "MaterialCraft",
            "Open-source, node-based procedural materials.",
            StoreCategory.GRAPHICS, listOf("Graphics", "3DGraphics"),
        ),
        artcraft(
            "soundcraft", "SoundCraft",
            "Open-source audio recording, editing and mixing.",
            StoreCategory.MEDIA, listOf("AudioVideo", "Audio"),
        ),
        artcraft(
            "wordcraft", "WordCraft",
            "Fast, open-source word processing.",
            StoreCategory.OFFICE, listOf("Office", "WordProcessor"),
        ),
        artcraft(
            "deckcraft", "DeckCraft",
            "Open-source presentations and slide shows.",
            StoreCategory.OFFICE, listOf("Office", "Presentation"),
        ),
        artcraft(
            "cadcraft", "CADCraft",
            "Open-source computer-aided design and drafting.",
            StoreCategory.GRAPHICS, listOf("Graphics", "Engineering"),
        ),
        artcraft(
            "gridcraft", "GridCraft",
            "Open-source spreadsheets and data analysis.",
            StoreCategory.OFFICE, listOf("Office", "Spreadsheet"),
        ),
        artcraft(
            "craft-anything", "Craft Anything",
            "Explore how software works and build your own version.",
            StoreCategory.DEVELOPMENT, listOf("Development"),
        ),
        App(
            repo = "bherbruck/solidcraft",
            slug = "solidcraft",
            name = "SolidCraft",
            summary = "Open-source, independent parametric 3D CAD.",
            category = StoreCategory.GRAPHICS,
            categories = listOf("Graphics", "Engineering"),
            developer = "SolidCraft contributors",
            homepage = "https://docs.solidcraft.io/",
            keywords = "solidcraft craft cad 3d parametric",
            icon = "url:https://raw.githubusercontent.com/bherbruck/solidcraft/main/assets/icons/app/linux/exports/hicolor/256x256/apps/io.tangencylabs.solidcraft.png",
            source = R.string.store_source_github,
        ),
    )

    /** The release apps as store entries, in their own categories. */
    fun items(): List<StoreItem> = APPS.map { app ->
        val catalog = AppCatalog.App(
            id = app.slug,
            pkg = app.slug,
            name = app.name,
            summary = app.summary,
            categories = app.categories,
            screenshots = emptyList(),
            keywords = app.keywords,
            developer = app.developer,
            homepage = app.homepage,
            description = app.summary,
        )
        StoreItem(
            key = app.slug,
            name = app.name,
            summary = app.summary,
            packages = listOf(app.slug),
            category = app.category,
            catalog = catalog,
            iconName = app.icon,
            release = ReleaseSource(app.repo, app.slug, app.source),
        )
    }
}
