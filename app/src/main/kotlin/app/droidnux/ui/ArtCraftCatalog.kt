package app.droidnux.ui

import app.droidnux.container.AppCatalog

/**
 * The ArtCraft suite: seventeen open-source apps, each installed from its own GitHub release
 * .deb (the arm64 build the vendor ships; the Flatpak remote has the same apps but its sandbox
 * cannot use Android's GPU devices yet). Kept as a small list rather than a downloaded catalog:
 * the package names and repositories are stable, and the release version is checked on GitHub.
 */
object ArtCraftCatalog {

    private data class App(
        val slug: String,
        val name: String,
        val summary: String,
        val categories: List<String>,
    )

    private val APPS = listOf(
        App(
            "photocraft", "PhotoCraft",
            "Open-source image editor with layers, masks, adjustment layers, type and vectors.",
            listOf("Graphics", "RasterGraphics"),
        ),
        App(
            "vectorcraft", "VectorCraft",
            "Fast, open-source vector illustration.",
            listOf("Graphics", "VectorGraphics"),
        ),
        App(
            "filmcraft", "FilmCraft",
            "Professional open-source video editing, rebuilt in Rust.",
            listOf("AudioVideo", "Video"),
        ),
        App(
            "lightcraft", "LightCraft",
            "Open-source photo library and raw developer.",
            listOf("Graphics", "Photography"),
        ),
        App(
            "pdfcraft", "PdfCraft",
            "Open-source PDF workbench: read, organize, combine, split and secure.",
            listOf("Office", "Viewer"),
        ),
        App(
            "effectcraft", "EffectCraft",
            "Open-source motion graphics and visual effects.",
            listOf("AudioVideo", "Video", "Graphics"),
        ),
        App(
            "anicraft", "AniCraft",
            "Open-source 2D vector animation.",
            listOf("Graphics", "VectorGraphics"),
        ),
        App(
            "designcraft", "DesignCraft",
            "Open-source page layout and publishing.",
            listOf("Graphics", "Office"),
        ),
        App(
            "figcraft", "FigCraft",
            "Open-source interface design and prototyping.",
            listOf("Graphics", "Development"),
        ),
        App(
            "texturecraft", "TextureCraft",
            "Open-source 3D texture painting.",
            listOf("Graphics", "3DGraphics"),
        ),
        App(
            "materialcraft", "MaterialCraft",
            "Open-source, node-based procedural materials.",
            listOf("Graphics", "3DGraphics"),
        ),
        App(
            "soundcraft", "SoundCraft",
            "Open-source audio recording, editing and mixing.",
            listOf("AudioVideo", "Audio"),
        ),
        App(
            "wordcraft", "WordCraft",
            "Fast, open-source word processing.",
            listOf("Office", "WordProcessor"),
        ),
        App(
            "deckcraft", "DeckCraft",
            "Open-source presentations and slide shows.",
            listOf("Office", "Presentation"),
        ),
        App(
            "cadcraft", "CADCraft",
            "Open-source computer-aided design and drafting.",
            listOf("Graphics", "Engineering"),
        ),
        App(
            "gridcraft", "GridCraft",
            "Open-source spreadsheets and data analysis.",
            listOf("Office", "Spreadsheet"),
        ),
        App(
            "craft-anything", "Craft Anything",
            "Explore how software works and build your own version.",
            listOf("Development"),
        ),
    )

    /** The seventeen apps as store entries, installed from their GitHub release .deb. */
    fun items(): List<StoreItem> = APPS.map { app ->
        val catalog = AppCatalog.App(
            id = app.slug,
            pkg = app.slug,
            name = app.name,
            summary = app.summary,
            categories = app.categories,
            screenshots = emptyList(),
            keywords = "artcraft craft ${app.slug} ${app.name.lowercase()}",
            developer = "ArtCraft",
            homepage = "https://getartcraft.com/apps/${app.slug}",
            description = app.summary,
        )
        StoreItem(
            key = app.slug,
            name = app.name,
            summary = app.summary,
            packages = listOf(app.slug),
            category = StoreCategory.ARTCRAFT,
            catalog = catalog,
            iconName = "artcraft:${app.slug}",
            release = ReleaseSource("storytold/${app.slug}", app.slug),
        )
    }
}
