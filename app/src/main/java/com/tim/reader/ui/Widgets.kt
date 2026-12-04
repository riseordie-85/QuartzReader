package com.tim.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tim.reader.data.Book
import com.tim.reader.data.LibraryRepository
import com.tim.reader.data.ShelfItem
import com.tim.reader.library.rememberCover
import com.tim.reader.stats.ReadingSpeeds
import com.tim.reader.stats.formatTimeLeft
import com.tim.reader.stats.imageTimeLeft
import com.tim.reader.theme.ImageMode
import com.tim.reader.theme.PillLook
import com.tim.reader.theme.ShelfStyle
import com.tim.reader.theme.Surface
import com.tim.reader.theme.blurDp
import com.tim.reader.theme.imageAlpha
import com.tim.reader.theme.rememberThemeImage
import com.tim.reader.theme.tileBrush

/** Cover proportions: two wide by three tall. */
private const val COVER_RATIO = 2f / 3f

// ---- Surfaces and the frame ------------------------------------------------------------------

/** A style surface: its color, with its picture faded and softened over it. Color changes glide. */
@Composable
fun SurfaceBox(
    surface: Surface,
    shape: Shape,
    modifier: Modifier = Modifier,
    /** Small pictures for style thumbnails, without the blur, which wouldn't show at that size. */
    thumbnail: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val color by animateColorAsState(Color(surface.color), tween(500), label = "surface")
    Box(modifier.clip(shape).background(color)) {
        val image by rememberThemeImage(surface.image, thumbnail = thumbnail)
        val picture = image
        if (picture != null) {
            val alpha = surface.opacity.imageAlpha()
            val blur = if (thumbnail) 0.dp else surface.blur.blurDp().dp
            val layer = Modifier
                .matchParentSize()
                .graphicsLayer { this.alpha = alpha }
                .then(if (blur > 0.dp) Modifier.blur(blur, BlurredEdgeTreatment.Rectangle) else Modifier)
            if (surface.mode == ImageMode.Tile) {
                Box(layer.background(remember(picture, surface.tileScale) { tileBrush(picture, surface.tileScale) }))
            } else {
                Image(picture, null, layer, contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
            }
        }
        content()
    }
}

/** The black bar on every library page: Quartz Reader, then Import, Shelves, Sync and Settings. */
@Composable
fun QuartzHeader(actions: HeaderActions, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(35.u)
    Row(
        modifier
            .fillMaxWidth()
            .height(112.u)
            .quartzShadow(shape, 12.u)
            .clip(shape)
            .background(Ink)
            .padding(start = 40.u, end = 26.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Quartz ") }
                append("Reader")
            },
            style = qz(46, FontWeight.Normal, Paper),
            maxLines = 1,
            modifier = Modifier.bounceClick(pressedScale = 0.97f, label = "Home", onClick = actions.onHome),
        )
        Spacer(Modifier.weight(1f))
        HeaderIcon(Glyph.Download, "Import", actions.onImport)
        HeaderIcon(Glyph.Shelves, "Shelves", actions.onShelves)
        HeaderIcon(Glyph.Sync, "Sync", actions.onSync)
        HeaderIcon(Glyph.Gear, "Settings", actions.onSettings)
    }
}

@Composable
private fun HeaderIcon(glyph: Glyph, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(88.u)
            .bounceClick(pressedScale = 0.85f, label = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, Paper, Modifier.size(56.u))
    }
}

/**
 * A library page: the rounded card in the page's style, with the black header at the top. The
 * outer black edge and the design scale come from [QuartzRoot].
 */
@Composable
fun QuartzFrame(
    style: ShelfStyle,
    header: HeaderActions,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(LocalShadows provides style.shadows) {
        SurfaceBox(
            style.background,
            RoundedCornerShape(42.u),
            modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(18.u),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.u),
            ) {
                Spacer(Modifier.height(14.u))
                QuartzHeader(header)
                content()
            }
        }
    }
}

// ---- Widgets ---------------------------------------------------------------------------------

/** The card everything on a page sits on. */
@Composable
fun Widget(style: ShelfStyle, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(34.u)
    val color by animateColorAsState(Color(style.widget), tween(500), label = "widget")
    Column(
        modifier
            .fillMaxWidth()
            .quartzShadow(shape, 10.u)
            .clip(shape)
            .background(color)
            .padding(16.u),
        verticalArrangement = Arrangement.spacedBy(20.u),
        content = content,
    )
}

/** A section's title in a pill, with an optional link such as View All at the end. */
@Composable
fun SectionPill(
    text: String,
    look: PillLook,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    onTrailing: (() -> Unit)? = null,
) {
    val fill by animateColorAsState(Color(look.fill), tween(500), label = "pill")
    val ink = Color(look.text)
    Row(
        modifier
            .fillMaxWidth()
            .height(76.u)
            .clip(RoundedCornerShape(38.u))
            .background(fill)
            .padding(start = 22.u, end = 30.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = qz(44, FontWeight.Bold, ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (trailing != null && onTrailing != null) {
            Text(
                trailing,
                style = qz(36, FontWeight.Normal, ink),
                maxLines = 1,
                modifier = Modifier
                    .padding(start = 16.u)
                    .bounceClick(pressedScale = 0.9f, label = "$trailing $text", onClick = onTrailing),
            )
        }
    }
}

/** A filled pill button in the style's button colors. */
@Composable
fun QuartzButton(text: String, look: PillLook, modifier: Modifier = Modifier, height: Int = 80, textSize: Int = 46, onClick: () -> Unit) {
    val shape = RoundedCornerShape((height / 2).u)
    val fill by animateColorAsState(Color(look.fill), tween(500), label = "button")
    Box(
        modifier
            .height(height.u)
            .bounceClick(label = text, onClick = onClick)
            .quartzShadow(shape, 8.u)
            .clip(shape)
            .background(fill)
            .padding(horizontal = 20.u),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = qz(textSize, FontWeight.Bold, Color(look.text)), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

// ---- Covers ----------------------------------------------------------------------------------

/** A small circle with how much has been read, its ring filling in when it first shows. */
@Composable
fun ProgressBadge(progress: Float, modifier: Modifier = Modifier) {
    val target = progress.coerceIn(0f, 1f)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(target) { shown.animateTo(target, tween(900)) }
    val percent = (target * 100).toInt()
    val finished = percent >= 100
    Box(
        modifier
            .size(70.u)
            .semantics { contentDescription = if (finished) "Finished" else "$percent percent read" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = size.minDimension * 0.1f
            drawCircle(Ink.copy(alpha = 0.82f))
            val inset = ring * 1.1f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            drawArc(Paper.copy(alpha = 0.28f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(ring))
            drawArc(Paper, -90f, 360f * shown.value, false, Offset(inset, inset), arcSize, style = Stroke(ring, cap = StrokeCap.Round))
        }
        Text(if (finished) "✓" else "$percent", style = qz(if (finished) 30 else if (percent < 10) 26 else 22, FontWeight.ExtraBold, Paper))
    }
}

/**
 * A cover: rounded, cut to the same shape as its neighbors, springing when pressed. A book shows
 * how much has been read; a series shows how many volumes it has. Inside the split view the one
 * shown on the right is ringed.
 */
@Composable
fun CoverTile(
    item: ShelfItem,
    actions: BookActions,
    modifier: Modifier = Modifier,
    inCoverPane: Boolean = false,
    showProgress: Boolean = true,
    /** Where on the page this cover is, so the same book in two places flies from the one tapped. */
    slot: String = "",
) {
    val selection = if (inCoverPane) null else LocalCoverSelection.current
    val peek = if (inCoverPane) null else LocalBookPeek.current
    val selected by remember(selection, item.key) { derivedStateOf { selection?.key == item.key } }
    val ring by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "ring")
    val (book, label) = when (item) {
        is ShelfItem.Single -> item.book to item.book.title
        is ShelfItem.Stack -> item.volumes.first() to item.series.title
    }
    val shape = RoundedCornerShape(20.u)
    val flight = "$slot/${book.id}"
    Box(
        modifier
            .aspectRatio(COVER_RATIO)
            .bounceClick(
                label = label,
                onLongClick = {
                    CoverFlight.key = flight
                    when (item) {
                        is ShelfItem.Single -> actions.onDetails(item.book)
                        is ShelfItem.Stack -> actions.onSeriesEdit(item.series.id)
                    }
                },
                onClick = {
                    CoverFlight.key = flight
                    tapItem(item, selection, peek, actions)
                },
            ),
    ) {
        if (item is ShelfItem.Stack) {
            // The volumes underneath peek out above the top one.
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        translationY = -6.dp.toPx()
                        scaleX = 0.9f
                    }
                    .clip(shape)
                    .background(Ink.copy(alpha = 0.35f)),
            )
        }
        // Only the cover that was tapped flies, so the same book elsewhere on two pages stays put.
        CoverImage(book, shape, Modifier.matchParentSize().then(if (CoverFlight.key == flight) Modifier.sharedCover(flight) else Modifier))
        if (ring > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = ring }
                    .border((3 + 3 * ring).dp, Color(0xFF4C8DFF), shape),
            )
        }
        when {
            item is ShelfItem.Stack -> CountBadge(item.volumes.size, Modifier.align(Alignment.TopEnd).padding(10.u))
            showProgress && book.progress > 0f -> ProgressBadge(book.progress, Modifier.align(Alignment.BottomEnd).padding(10.u))
        }
    }
}

/** A cover's picture, or its title on a plain card when there's no picture. */
@Composable
fun CoverImage(book: Book, shape: Shape, modifier: Modifier = Modifier) {
    val cover by rememberCover(book.displayCover)
    Box(
        modifier
            .quartzShadow(shape, 10.u)
            .clip(shape)
            .background(Color(0xFF2A2A2A)),
    ) {
        val picture = cover
        if (picture != null) {
            Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
        } else {
            Text(
                book.title,
                style = qz(30, FontWeight.ExtraBold, Paper),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(14.u),
            )
        }
    }
}

@Composable
private fun CountBadge(count: Int, modifier: Modifier) {
    Box(
        modifier
            .heightIn(min = 56.u)
            .clip(RoundedCornerShape(28.u))
            .background(Ink.copy(alpha = 0.82f))
            .padding(horizontal = 18.u, vertical = 6.u),
        contentAlignment = Alignment.Center,
    ) {
        Text("$count", style = qz(30, FontWeight.ExtraBold, Paper))
    }
}

/** A row of covers, the same width as a full row even when there are fewer. */
@Composable
fun CoverRow(items: List<ShelfItem>, columns: Int, actions: BookActions, modifier: Modifier = Modifier, slot: String = "") {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(COVER_GAP.u)) {
        items.take(columns).forEach { item ->
            androidx.compose.runtime.key(item.key) {
                CoverTile(item, actions, Modifier.weight(1f), slot = slot)
            }
        }
        repeat(columns - items.size.coerceAtMost(columns)) { Spacer(Modifier.weight(1f)) }
    }
}

/** The space between covers in a row, in design pixels. */
const val COVER_GAP = 26

/** How many covers fit across [widthDp] at the design scale [scale]: four on a phone, more when wider. */
fun coverColumns(widthDp: Float, scale: Float): Int {
    val cover = 214f * scale
    val gap = COVER_GAP * scale
    return ((widthDp + gap) / (cover + gap)).toInt().coerceAtLeast(3)
}

// ---- Currently Reading -----------------------------------------------------------------------

/** Where a book is up to: a percentage for EPUBs, the page for comics and manga. */
fun progressLine(book: Book): String =
    if (book.format.equals("EPUB", ignoreCase = true) || book.pageCount <= 0) {
        "${(book.progress * 100).toInt()}% read"
    } else {
        "Pg ${(book.position + 1).coerceIn(1, book.pageCount)}/${book.pageCount}"
    }

/** How long the rest of a book should take at this reader's pace. */
fun timeLeftLine(book: Book, speeds: ReadingSpeeds): String? {
    if (book.pageCount <= 0) return null
    return if (book.format.equals("EPUB", ignoreCase = true)) {
        val left = book.pageCount * (1f - book.progress.coerceIn(0f, 1f))
        if (left < 1f) null else "${formatTimeLeft(left / speeds.positionsPerMinute)} left in book"
    } else {
        imageTimeLeft(speeds, book.type, book.pageCount - book.position - 1)
    }
}

/** The reader's own speeds, worked out from their history once it has loaded. */
@Composable
fun rememberReadingSpeeds(): ReadingSpeeds {
    val context = LocalContext.current
    val speeds by produceState(ReadingSpeeds.Default) {
        value = runCatching { ReadingSpeeds.from(LibraryRepository.get(context).readingHistory()) }.getOrDefault(ReadingSpeeds.Default)
    }
    return speeds
}

/** The book being read: its cover and details, with More Info and Continue. */
@Composable
fun CurrentlyReadingWidget(book: Book, style: ShelfStyle, actions: BookActions, modifier: Modifier = Modifier) {
    val ink = Color(style.widgetText)
    val speeds = rememberReadingSpeeds()
    Widget(style, modifier) {
        // As tall as the cover, or the words if they need more, so the buttons sit at the bottom.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(18.u)) {
            CoverTile(ShelfItem.Single(book), actions, Modifier.width(232.u), inCoverPane = true, showProgress = false, slot = "current")
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val started = book.lastReadAt != null
                SectionPill(if (started) "Currently Reading" else "Up Next", style.section)
                Spacer(Modifier.height(14.u))
                Text(book.title, style = qz(44, FontWeight.Bold, ink), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.u))
                if (book.author.isNotBlank()) {
                    Text("By ${book.author}", style = qz(40, FontWeight.Normal, ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.u))
                }
                Text(progressLine(book), style = qz(34, FontWeight.Normal, ink), maxLines = 1, modifier = Modifier.padding(horizontal = 12.u))
                timeLeftLine(book, speeds)?.let { line ->
                    Text(line, style = qz(34, FontWeight.Normal, ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.u))
                }
                Spacer(Modifier.weight(1f).heightIn(min = 16.u))
                Row(horizontalArrangement = Arrangement.spacedBy(14.u)) {
                    QuartzButton("More Info", style.button, Modifier.weight(1f), textSize = 40) {
                        CoverFlight.key = "current/${book.id}"
                        actions.onDetails(book)
                    }
                    QuartzButton(if (started) "Continue" else "Start", style.button, Modifier.weight(1f), textSize = 40) { actions.onOpen(book) }
                }
            }
        }
    }
}
