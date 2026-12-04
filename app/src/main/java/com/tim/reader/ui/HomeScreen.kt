package com.tim.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.Dp
import com.tim.reader.theme.BarLook
import com.tim.reader.theme.SolidFill
import com.tim.reader.theme.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tim.reader.data.LibraryState
import com.tim.reader.data.Shelf
import com.tim.reader.data.ShelfItem
import com.tim.reader.data.ViewMode
import com.tim.reader.data.shelfItems
import com.tim.reader.library.DeviceSettings
import com.tim.reader.theme.ButtonLook
import com.tim.reader.theme.ShelfStyle
import com.tim.reader.theme.ShelfTheme
import com.tim.reader.theme.look
import com.tim.reader.theme.ThemedBackground
import com.tim.reader.theme.ThemedText
import com.tim.reader.theme.cornerShape
import com.tim.reader.theme.fontFamily
import com.tim.reader.theme.themedFill
import com.tim.reader.theme.themedShadow
import com.tim.reader.theme.themedStroke
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

private val TWO_PANE_WIDTH = 700.dp
private const val MAX_ANIMATED_JUMP = 6

@Composable
fun HomeScreen(
    state: LibraryState,
    header: HeaderActions,
    actions: BookActions,
    onRecentlyRead: () -> Unit,
    onReadList: () -> Unit,
    onShelf: (String) -> Unit,
    onStats: () -> Unit = {},
    onGoals: () -> Unit = {},
    onAchievements: () -> Unit = {},
) {
    val theme = state.homeTheme ?: return
    val style = theme.look
    QuartzFrame(style, header) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= TWO_PANE_WIDTH && DeviceSettings.splitView) {
                val paneWidth = maxWidth / 2
                val selection = remember { CoverSelection() }
                ClosePeekInSplitView()
                // Every title Home can show is on the right, so any tile can bring up its cover.
                val covers = (state.recentlyRead + state.readList + state.books.sortedByDescending { it.addedAt })
                    .distinctBy { it.id }
                    .map { ShelfItem.Single(it) }
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalCoverSelection provides selection) {
                            HomeList(state, style, paneWidth, actions, onRecentlyRead, onReadList, onShelf, onGoals, onAchievements)
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        CoverPager(covers, style, actions, selection)
                    }
                }
            } else {
                HomeList(state, style, maxWidth, actions, onRecentlyRead, onReadList, onShelf, onGoals, onAchievements)
            }
        }
    }
}

/** The style's widgets as a card look, for the stats and goals cards that still take one. */
fun ShelfStyle.cardBar(): BarLook = BarLook(
    fill = SolidFill(widget),
    cornerDp = 13f,
    textColor = widgetText,
    iconColor = widgetText,
)

@Composable
private fun HomeList(
    state: LibraryState,
    style: ShelfStyle,
    width: Dp,
    actions: BookActions,
    onRecentlyRead: () -> Unit,
    onReadList: () -> Unit,
    onShelf: (String) -> Unit,
    onGoals: () -> Unit,
    onAchievements: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = editing) { editing = false }
    val sections = homeSections(state)
    val card = style.cardBar()
    val homeStats = rememberHomeStats(state, sections.any { HomeSection.of(it)?.isStats == true })
    val columns = DeviceSettings.booksPerRow(booksPerRowKey("home", ViewMode.Shelf))
        ?: coverColumns(width.value - 2 * 16 * LocalScale.current, LocalScale.current)
    val ink = Color(style.widgetText)
    val bottom = LocalBottomBarSpace.current

    // Holding a section's title, or any empty part of Home, opens edit mode. Books and buttons
    // take their own presses first, and a scroll cancels the hold, so neither opens it.
    val holdToEdit = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (down.isConsumed) return@awaitEachGesture
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation(PointerEventPass.Final)
                true
            }
            if (ended == null) editing = true
        }
    }

    @Composable
    fun Hint(text: String) {
        Text(text, style = qz(36, FontWeight.Normal, ink.copy(alpha = 0.7f)), modifier = Modifier.padding(horizontal = 12.u, vertical = 18.u))
    }

    LazyColumn(
        Modifier.fillMaxSize().then(holdToEdit),
        contentPadding = PaddingValues(top = 22.u, bottom = 24.u + bottom),
        verticalArrangement = Arrangement.spacedBy(24.u),
    ) {
        if (editing) {
            item(key = "editor") { HomeEditor(state, card) { editing = false } }
            return@LazyColumn
        }
        sections.forEachIndexed { order, key ->
            val shelfId = key.removePrefix(SHELF_SECTION).takeIf { key.startsWith(SHELF_SECTION) }
            when {
                shelfId != null -> state.shelf(shelfId)?.let { shelf ->
                    val books = shelfItems(state.booksOn(shelf.id), shelf.sort, shelf.groupSeries, state).take(columns)
                    item(key = key) {
                        Widget(style, Modifier.easeIn(order).animateItem()) {
                            SectionPill(shelf.name, style.section, trailing = "View All") { onShelf(shelf.id) }
                            if (books.isEmpty()) Hint("No books on this shelf yet") else CoverRow(books, columns, actions)
                        }
                    }
                }
                else -> when (HomeSection.of(key)) {
                    HomeSection.CurrentlyReading -> currentlyReading(state.recentlyRead)?.let { book ->
                        item(key = key) { CurrentlyReadingWidget(book, style, actions, Modifier.easeIn(order).animateItem()) }
                    }
                    HomeSection.Goals -> item(key = key) {
                        Box(Modifier.easeIn(order).animateItem()) { HomeGoalsStrip(state, card, onGoals) }
                    }
                    HomeSection.RecentlyRead -> item(key = key) {
                        val recent = state.recentlyRead.take(columns).map { ShelfItem.Single(it) }
                        Widget(style, Modifier.easeIn(order).animateItem()) {
                            SectionPill("Recently Read", style.section, trailing = "View All", onTrailing = onRecentlyRead)
                            when {
                                recent.isNotEmpty() -> CoverRow(recent, columns, actions)
                                state.books.isEmpty() -> Hint("Tap the import button to add your first book")
                                else -> Hint("Books you open appear here")
                            }
                        }
                    }
                    HomeSection.ReadList -> item(key = key) {
                        val readList = state.readList.take(columns).map { ShelfItem.Single(it) }
                        Widget(style, Modifier.easeIn(order).animateItem()) {
                            SectionPill("Read List", style.section, trailing = "View All", onTrailing = onReadList)
                            if (readList.isEmpty()) Hint("Hold a book to add it here") else CoverRow(readList, columns, actions)
                        }
                    }
                    HomeSection.ShelfButtons -> if (state.shelves.isNotEmpty()) {
                        item(key = key) {
                            Widget(style, Modifier.easeIn(order).animateItem()) {
                                state.shelves.chunked(2).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.u)) {
                                        row.forEach { shelf ->
                                            ShelfButton(shelf.name, shelf.theme.look, style, Modifier.weight(1f)) { onShelf(shelf.id) }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    HomeSection.ReadingTime -> homeStats?.let { loaded -> item(key = key) { Box(Modifier.easeIn(order)) { Summary(card, loaded.stats) } } }
                    HomeSection.Achievements -> homeStats?.let { loaded ->
                        item(key = key) { Box(Modifier.easeIn(order)) { AchievementsPanel(card, loaded.achievements, onAchievements) } }
                    }
                    HomeSection.ReadingDays -> homeStats?.let { loaded -> item(key = key) { Box(Modifier.easeIn(order)) { Calendar(card, loaded.stats) } } }
                    HomeSection.FinishedByType -> homeStats?.let { loaded -> item(key = key) { Box(Modifier.easeIn(order)) { FinishedByType(card, loaded.stats) } } }
                    HomeSection.FinishedByWeekday -> homeStats?.let { loaded ->
                        item(key = key) { Box(Modifier.easeIn(order)) { FinishedByWeekday(card, loaded.stats, DeviceSettings.chartStartsSunday) } }
                    }
                    HomeSection.FinishedThisYear -> homeStats?.let { loaded -> item(key = key) { Box(Modifier.easeIn(order)) { FinishedByMonth(card, loaded.stats) } } }
                    null -> Unit
                }
            }
        }
        if (sections.isEmpty()) {
            item(key = "empty") {
                Widget(style) { Hint("Home is empty. Hold here to add sections.") }
            }
        }
    }
}

/**
 * A shelf's button on Home: its background picture when the shelf has one and shows it, otherwise
 * the shelf's button colors. All of them take Home's shape so they line up.
 */
@Composable
fun ShelfButton(name: String, shelf: ShelfStyle, home: ShelfStyle, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(32.u)
    val picture = shelf.buttonImage && shelf.background.image != null
    val surface = if (picture) shelf.background else Surface(shelf.button.fill)
    val text = if (picture) Color(shelf.titleText) else Color(shelf.button.text)
    SurfaceBox(
        surface,
        shape,
        modifier
            .height(96.u)
            .bounceClick(label = name, onClick = onClick)
            .quartzShadow(shape, 8.u),
    ) {
        Text(
            name,
            style = qz(44, FontWeight.Bold, text).copy(
                // Words over a picture get a soft shadow so they read on any part of it.
                shadow = if (picture) Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 8f) else null,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.u),
        )
    }
}

/** The 1.x shelf button, still used by the goals page and the style editor's preview until they're redone. */
@Composable
fun ShelfButton(name: String, look: ButtonLook, modifier: Modifier, onClick: () -> Unit) {
    val shape = cornerShape(look.cornerDp)
    Box(
        modifier
            .height(76.dp)
            .themedShadow(look.shadow, shape)
            .themedFill(look.fill, shape)
            .themedStroke(look.stroke, shape)
            .clickable(onClickLabel = name, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val style = TextStyle(
            fontFamily = fontFamily(look.font),
            fontSize = 26.sp,
            fontWeight = if (look.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (look.italic) FontStyle.Italic else FontStyle.Normal,
        )
        val outline = look.textStroke
        if (outline != null) {
            // The outline is the same words drawn as a stroke underneath, twice as wide since half falls inside.
            val width = with(LocalDensity.current) { outline.widthDp.dp.toPx() * 2 }
            Text(
                text = name,
                color = Color(outline.color),
                style = style.copy(drawStyle = Stroke(width = width, join = StrokeJoin.Round)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        Text(
            text = name,
            color = Color(look.textColor),
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/** Large covers to swipe through, in the right pane when unfolded. */
@Composable
fun CoverPager(items: List<ShelfItem>, style: ShelfStyle, actions: BookActions, selection: CoverSelection) {
    if (items.isEmpty()) return
    val pager = rememberPagerState { items.size }
    // True while a tap moves the pager, so the pages it passes don't take over the highlight.
    val jumping = remember { booleanArrayOf(false) }

    LaunchedEffect(pager, selection, items) {
        snapshotFlow { selection.key }.collectLatest { key ->
            val index = items.indexOfFirst { it.key == key }
            if (index >= 0 && index != pager.currentPage) {
                jumping[0] = true
                try {
                    if (abs(index - pager.currentPage) > MAX_ANIMATED_JUMP) {
                        pager.scrollToPage(index)
                    } else {
                        pager.animateScrollToPage(index)
                    }
                } finally {
                    jumping[0] = false
                }
            }
        }
    }
    LaunchedEffect(pager, selection, items) {
        snapshotFlow { pager.currentPage }.collect { page ->
            if (!jumping[0]) items.getOrNull(page)?.let { selection.key = it.key }
        }
    }

    // The bottom bar runs under this pane too, so the details stop above it.
    val bottom = LocalBottomBarSpace.current
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
        val item = items[page]
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 24.u, end = 12.u, top = 22.u, bottom = 24.u + bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                // No fill, so the cover takes the largest size that fits and sits right on the details.
                CoverTile(item, actions, inCoverPane = true, showProgress = false)
            }
            CoverInfoWidget(
                item,
                style,
                actions,
                Modifier
                    .padding(top = 24.u)
                    .widthIn(max = 480.dp),
            )
        }
    }
}

/**
 * Keeps the Home split on every library page when unfolded: the page on the left, and that page's
 * titles to swipe through on the right. Narrow screens show the page alone.
 */
@Composable
fun CoverSplit(
    items: List<ShelfItem>,
    style: ShelfStyle,
    actions: BookActions,
    paneKey: Any,
    page: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= TWO_PANE_WIDTH && DeviceSettings.splitView) {
            val selection = remember(paneKey) { CoverSelection() }
            ClosePeekInSplitView()
            Row(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalCoverSelection provides selection) {
                    page(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                // The large covers share the page's card, beside the page.
                key(paneKey) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        CoverPager(items, style, actions, selection)
                    }
                }
            }
        } else {
            page(Modifier.fillMaxSize())
        }
    }
}

/** Unfolding into the split view shows details beside the shelf, so a popup from before closes. */
@Composable
private fun ClosePeekInSplitView() {
    val peek = LocalBookPeek.current ?: return
    LaunchedEffect(peek) { peek.bookId = null }
}
