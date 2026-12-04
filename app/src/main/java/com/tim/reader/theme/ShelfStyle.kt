package com.tim.reader.theme

/** The four steps used by blur and opacity, as in Quartz Lore. */
enum class Level(val label: String) { Off("Off"), Some("Some"), More("More"), Most("Most") }

/**
 * A color, with a picture laid over it if there is one. [opacity] is how far the picture fades
 * into the color, and [blur] softens it, both in Lore's steps.
 */
data class Surface(
    val color: Long,
    val image: String? = null,
    val mode: ImageMode = ImageMode.Crop,
    val tileScale: Float = 1f,
    val blur: Level = Level.Off,
    val opacity: Level = Level.Off,
)

/** A pill: the section titles, the shelf buttons and the buttons inside widgets. */
data class PillLook(val fill: Long, val text: Long)

/**
 * The 2.0 shelf style. The header and bottom bars are always black; everything else on a page
 * takes its colors from here.
 */
data class ShelfStyle(
    /** The rounded card behind the whole page. */
    val background: Surface,
    /** The bar with the shelf's name and Sort. */
    val titleBar: Surface,
    val titleText: Long,
    /** The white cards everything sits on. */
    val widget: Long = 0xFFFFFFFF,
    val widgetText: Long = 0xFF000000,
    /** Series names, Currently Reading and the other section titles. */
    val section: PillLook = PillLook(0xFF000000, 0xFFFFFFFF),
    /** More Info, Continue, View All and the shelf buttons on Home. */
    val button: PillLook = PillLook(0xFF000000, 0xFFFFFFFF),
    /** A shelf's button on Home shows its background picture, when it has one. */
    val buttonImage: Boolean = true,
    val shadows: Boolean = true,
)

/** How much of a picture shows through at each opacity step. */
fun Level.imageAlpha(): Float = when (this) {
    Level.Off -> 1f
    Level.Some -> 0.7f
    Level.More -> 0.48f
    Level.Most -> 0.3f
}

/** The blur radius in dp at each step. */
fun Level.blurDp(): Float = when (this) {
    Level.Off -> 0f
    Level.Some -> 10f
    Level.More -> 24f
    Level.Most -> 44f
}

object Styles {
    /** Black and White: the default for Home and new shelves. */
    val blackAndWhite = ShelfStyle(
        background = Surface(0xFFE6E6E6),
        titleBar = Surface(0xFF000000),
        titleText = 0xFFFFFFFF,
    )
}

/** This shelf's 2.0 style: the one picked in the style editor, or one worked out from its older look. */
val ShelfTheme.look: ShelfStyle get() = style ?: converted()

private fun opaque(color: Long) = color or 0xFF000000L

private fun alphaOf(color: Long) = ((color ushr 24) and 0xFF) / 255f

/** The opacity step closest to how much of a picture shows under a tint of [tintAlpha]. */
private fun levelFor(tintAlpha: Float): Level {
    val showing = 1f - tintAlpha
    return Level.entries.minBy { kotlin.math.abs(it.imageAlpha() - showing) }
}

/** The color a fill mostly looks like. */
private fun Fill.mainColor(fallback: Long): Long = when (this) {
    is SolidFill -> opaque(color)
    is GradientFill -> colors.getOrNull(colors.size / 2)?.let(::opaque) ?: fallback
    is ImageFill -> tint?.let(::opaque) ?: fallback
}

/** A fill as a surface: pictures keep their tint as the color they fade into. */
private fun Fill.toSurface(fallback: Long): Surface = when (this) {
    is ImageFill -> Surface(
        color = tint?.let(::opaque) ?: fallback,
        image = name,
        mode = mode,
        tileScale = tileScale,
        opacity = tint?.let { levelFor(alphaOf(it)) } ?: Level.Off,
    )
    else -> Surface(mainColor(fallback))
}

/** A little darker for light colors, a little lighter for dark ones. */
private fun shade(color: Long): Long {
    val light = contrastText(color) == 0xFF000000
    fun channel(shift: Int): Long {
        val value = ((color shr shift) and 0xFF).toInt()
        val moved = if (light) (value * 0.9f).toInt() else value + ((255 - value) * 0.15f).toInt()
        return moved.coerceIn(0, 255).toLong() shl shift
    }
    return 0xFF000000L or channel(16) or channel(8) or channel(0)
}

/** Text that reads on [color]: black or white. */
fun contrastText(color: Long): Long {
    val r = ((color shr 16) and 0xFF) / 255f
    val g = ((color shr 8) and 0xFF) / 255f
    val b = (color and 0xFF) / 255f
    return if (0.299f * r + 0.587f * g + 0.114f * b > 0.55f) 0xFF000000 else 0xFFFFFFFF
}

/**
 * Carries a 1.x look into 2.0: the background and its picture stay, the old header becomes the
 * title bar, the stats card becomes the widgets, the small controls become the section titles
 * and the shelf button keeps its colors. Ledges, gradients, outlines and fonts have no place in
 * the new look, so they're left behind.
 */
private fun ShelfTheme.converted(): ShelfStyle {
    val card = cardLook
    val widget = card.fill.mainColor(0xFFFFFFFF)
    val sectionFill = controls.fill?.mainColor(opaque(controls.color)) ?: opaque(controls.color)
    val buttonFill = button.fill.mainColor(0xFF000000)
    val titleBar = header.fill.toSurface(0xFF000000)
    var page = background.toSurface(0xFF000000)
    // White cards on a plain white page would vanish, so the page steps back a shade.
    if (page.image == null && page.color == widget) page = page.copy(color = shade(widget))
    return ShelfStyle(
        background = page,
        titleBar = titleBar,
        titleText = opaque(header.textColor),
        widget = widget,
        widgetText = opaque(card.textColor).takeIf { it != widget } ?: contrastText(widget),
        section = PillLook(sectionFill, controls.textColor?.let(::opaque) ?: contrastText(sectionFill)),
        button = PillLook(buttonFill, opaque(button.textColor)),
        buttonImage = button.fill is ImageFill,
    )
}
