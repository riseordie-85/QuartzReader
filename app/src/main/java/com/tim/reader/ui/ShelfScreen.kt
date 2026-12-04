package com.tim.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import android.os.SystemClock
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tim.reader.data.Book
import com.tim.reader.data.LibraryRepository
import com.tim.reader.data.LibraryState
import com.tim.reader.data.ShelfItem
import com.tim.reader.data.SortOrder
import com.tim.reader.data.shelfItems
import com.tim.reader.library.DeviceSettings
import com.tim.reader.theme.ShelfStyle
import com.tim.reader.theme.ShelfTheme
import com.tim.reader.theme.ThemedText
import com.tim.reader.theme.look
import com.tim.reader.theme.themedFill
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A shelf: what's being read on it, a widget for each series, then every other book. */
@Composable
fun ShelfPage(
    state: LibraryState,
    shelfId: String,
    header: HeaderActions,
    actions: BookActions,
    onEditStyle: (String) -> Unit,
    onPageSettings: (String) -> Unit,
    onChooseBooks: (String) -> Unit,
) {
    val shelf = state.shelf(shelfId) ?: return
    val repository = LibraryRepository.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    BookPage(
        pageKey = "shelf:${shelf.id}",
        title = shelf.name,
        style = shelf.theme.look,
        books = state.booksOn(shelf.id),
        state = state,
        sort = shelf.sort,
        seriesWidgets = shelf.groupSeries,
        header = header,
        actions = actions,
        onSort = { order -> scope.launch { repository.setShelfSort(shelf.id, order) } },
        onSeriesWidgets = { on -> scope.launch { repository.setShelfGrouping(shelf.id, on) } },
        menu = listOf(
            "Shelf Style" to { onEditStyle(shelf.id) },
            "Page Settings" to { onPageSettings(shelf.id) },
            "Add or Remove Books" to { onChooseBooks(shelf.id) },
        ),
        onEmpty = { onChooseBooks(shelf.id) },
    )
}

/** Recently Read and the Read List, in their own order. */
@Composable
fun ListPage(title: String, theme: ShelfTheme, books: List<Book>, state: LibraryState, header: HeaderActions, actions: BookActions) {
    BookPage(
        pageKey = "list:$title",
        title = title,
        style = theme.look,
        books = books,
        state = state,
        sort = null,
        seriesWidgets = false,
        header = header,
        actions = actions,
        showCurrent = false,
    )
}

/** Everything in the library, sorted the reader's way. */
@Composable
fun LibraryPage(state: LibraryState, theme: ShelfTheme, header: HeaderActions, actions: BookActions) {
    val sort = SortOrder.entries.firstOrNull { it.name == DeviceSettings.librarySort } ?: SortOrder.FileName
    val group = DeviceSettings.libraryGroup
    BookPage(
        pageKey = "library",
        title = "Library",
        style = theme.look,
        books = state.books,
        state = state,
        sort = sort,
        seriesWidgets = group,
        header = header,
        actions = actions,
        onSort = { DeviceSettings.updateLibrarySort(it.name, group) },
        onSeriesWidgets = { DeviceSettings.updateLibrarySort(sort.name, it) },
    )
}

/** The book being read most recently among [books], if it isn't finished. */
fun currentlyReading(books: List<Book>): Book? =
    books.filter { it.lastReadAt != null && it.progress < 0.995f }.maxByOrNull { it.lastReadAt ?: 0L }

/**
 * The page every shelf, list and the Library share: the title bar with Sort, Currently Reading,
 * a widget for each series, then everything else in one grid.
 */
@Composable
internal fun BookPage(
    pageKey: String,
    title: String,
    style: ShelfStyle,
    books: List<Book>,
    state: LibraryState,
    sort: SortOrder?,
    seriesWidgets: Boolean,
    header: HeaderActions,
    actions: BookActions,
    onSort: (SortOrder) -> Unit = {},
    onSeriesWidgets: (Boolean) -> Unit = {},
    menu: List<Pair<String, () -> Unit>> = emptyList(),
    showCurrent: Boolean = true,
    /** Shown as Up Next when nothing here has been started yet. */
    upNext: Book? = null,
    onEmpty: (() -> Unit)? = null,
) {
    val items = remember(books, sort, seriesWidgets, state.series) {
        if (sort == null) books.map { ShelfItem.Single(it) } else shelfItems(books, sort, seriesWidgets, state)
    }
    val current = remember(books, showCurrent, upNext) { if (showCurrent) currentlyReading(books) ?: upNext else null }
    // With series widgets, a series has its own row; without, it's one stacked cover in the grid.
    val stacks = if (seriesWidgets) items.filterIsInstance<ShelfItem.Stack>() else emptyList()
    val grid = if (seriesWidgets) items.filterIsInstance<ShelfItem.Single>() else items
    // Every cover on the page, in page order, for the large covers in the split view.
    val paneItems = remember(items, current) {
        (listOfNotNull(current?.let { ShelfItem.Single(it) }) +
            items.flatMap { item -> if (item is ShelfItem.Stack) item.volumes.map { ShelfItem.Single(it) } else listOf(item) })
            .distinctBy { it.key }
    }
    val bottom = LocalBottomBarSpace.current

    QuartzFrame(style, header) {
        CoverSplit(paneItems, style, actions, pageKey) { pageModifier ->
            BoxWithConstraints(pageModifier) {
                // The covers sit inside a widget, so their room is the widget's inside.
                val inside = maxWidth.value - 2 * 16 * LocalScale.current
                val columns = coverColumns(inside, LocalScale.current)
                val rows = remember(grid, columns) { grid.chunked(columns) }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(top = 22.u, bottom = 24.u + bottom),
                ) {
                    item(key = "title") {
                        TitleBar(title, style, sort, seriesWidgets, menu, onSort, onSeriesWidgets, Modifier.easeIn(0))
                    }
                    current?.let { book ->
                        item(key = "current") {
                            CurrentlyReadingWidget(book, style, actions, Modifier.padding(top = 24.u).easeIn(1).animateItem())
                        }
                    }
                    itemsIndexed(stacks, key = { _, stack -> stack.key }) { index, stack ->
                        SeriesWidget(stack, style, columns, actions, Modifier.padding(top = 24.u).easeIn(index + 2).animateItem())
                    }
                    itemsIndexed(rows, key = { _, row -> "row:" + row.first().key }) { index, row ->
                        GridRow(row, columns, style, actions, first = index == 0, last = index == rows.lastIndex, ease = stacks.size + index + 2)
                    }
                    if (items.isEmpty()) {
                        item(key = "empty") {
                            Widget(style, Modifier.padding(top = 24.u).easeIn(1)) {
                                Text("Nothing here yet.", style = qz(40, FontWeight.Normal, Color(style.widgetText)), modifier = Modifier.padding(12.u))
                                if (onEmpty != null) QuartzButton("Add Books", style.button, Modifier.fillMaxWidth(), onClick = onEmpty)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One row of the grid. The rows together make one long card, rounded at its ends. */
@Composable
private fun LazyItemScope.GridRow(
    row: List<ShelfItem>,
    columns: Int,
    style: ShelfStyle,
    actions: BookActions,
    first: Boolean,
    last: Boolean,
    ease: Int,
) {
    val corner = 34.u
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    Box(
        Modifier
            .padding(top = if (first) 24.u else 0.dp)
            .easeIn(ease)
            .animateItem()
            .fillMaxWidth()
            .background(Color(style.widget), shape)
            .padding(start = 16.u, end = 16.u, top = if (first) 16.u else 13.u, bottom = if (last) 16.u else 13.u),
    ) {
        CoverRow(row, columns, actions)
    }
}

/** A series: its name with View All, and its first volumes. */
@Composable
private fun SeriesWidget(stack: ShelfItem.Stack, style: ShelfStyle, columns: Int, actions: BookActions, modifier: Modifier) {
    Widget(style, modifier) {
        SectionPill(stack.series.title, style.section, trailing = "View All") { actions.onSeries(stack.series.id) }
        CoverRow(stack.volumes.map { ShelfItem.Single(it) }, columns, actions)
    }
}

/** The shelf's name, which opens its menu, and Sort. */
@Composable
private fun TitleBar(
    title: String,
    style: ShelfStyle,
    sort: SortOrder?,
    seriesWidgets: Boolean,
    menu: List<Pair<String, () -> Unit>>,
    onSort: (SortOrder) -> Unit,
    onSeriesWidgets: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = Color(style.titleText)
    SurfaceBox(
        style.titleBar,
        RoundedCornerShape(35.u),
        modifier
            .fillMaxWidth()
            .height(112.u)
            .quartzShadow(RoundedCornerShape(35.u), 10.u),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 34.u, end = 30.u),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                var open by remember { mutableStateOf(false) }
                // The first word bold and the rest regular, like the header's "Quartz Reader".
                val words = title.trim().split(' ', limit = 2)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words.first()) }
                        if (words.size > 1) append(" " + words[1])
                    },
                    style = qz(64, FontWeight.Normal, ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (menu.isEmpty()) Modifier else Modifier.bounceClick(pressedScale = 0.97f, label = "$title menu") { open = true },
                )
                QuartzMenu(open, { open = false }) {
                    menu.forEach { (label, action) ->
                        MenuRow(label) {
                            open = false
                            action()
                        }
                    }
                }
            }
            if (sort != null) {
                Box {
                    var open by remember { mutableStateOf(false) }
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Sort: ") }
                            append(sort.shortLabel())
                        },
                        style = qz(38, FontWeight.Normal, ink),
                        maxLines = 1,
                        modifier = Modifier
                            .padding(start = 16.u)
                            .bounceClick(pressedScale = 0.92f, label = "Sort") { open = true },
                    )
                    QuartzMenu(open, { open = false }) {
                        SORT_CHOICES.forEach { option ->
                            MenuRow(option.shortLabel(), checked = option == sort) {
                                open = false
                                onSort(option)
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Row(
                            Modifier
                                .clickable(role = Role.Switch) { onSeriesWidgets(!seriesWidgets) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Series Widgets", style = qz(40, FontWeight.Bold), modifier = Modifier.padding(end = 16.dp))
                            QuartzToggle(seriesWidgets)
                        }
                    }
                }
            }
        }
    }
}

/** The sorts offered, most used first. */
private val SORT_CHOICES = listOf(
    SortOrder.RecentlyAdded,
    SortOrder.OldestAdded,
    SortOrder.Title,
    SortOrder.Author,
    SortOrder.FileName,
    SortOrder.RecentlyRead,
    SortOrder.Progress,
)

fun SortOrder.shortLabel(): String = when (this) {
    SortOrder.RecentlyAdded -> "New/Old"
    SortOrder.OldestAdded -> "Old/New"
    SortOrder.Title -> "Title A/Z"
    SortOrder.Author -> "Author A/Z"
    SortOrder.FileName -> "File Name"
    SortOrder.Series -> "Series"
    SortOrder.RecentlyRead -> "Last Read"
    SortOrder.Progress -> "Progress"
}

/** A white rounded menu that drops open from what was tapped. */
@Composable
fun QuartzMenu(open: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    DropdownMenu(
        expanded = open,
        onDismissRequest = onClose,
        shape = RoundedCornerShape(28.u),
        containerColor = Paper,
    ) {
        content()
    }
}

@Composable
fun MenuRow(label: String, checked: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(label, style = qz(40, if (checked) FontWeight.ExtraBold else FontWeight.Normal))
        },
        trailingIcon = if (checked) {
            { Text("✓", style = qz(40, FontWeight.ExtraBold)) }
        } else {
            null
        },
        onClick = onClick,
    )
}

/** The on/off switch from Quartz Lore: a black pill whose knob springs across. */
@Composable
fun QuartzToggle(on: Boolean, modifier: Modifier = Modifier) {
    val knob by animateDpAsState(
        if (on) 46.u else 6.u,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "toggle",
    )
    Box(
        modifier
            .width(100.u)
            .height(60.u)
            .background(if (on) Ink else Color(0xFFBDBDBD), RoundedCornerShape(30.u)),
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 6.u)
                .size(48.u)
                .background(Paper, CircleShape),
        )
    }
}

/** When the page on screen opened, so parts that only scroll into view later don't play the entrance. */
val LocalPageOpenedAt = staticCompositionLocalOf { 0L }

/**
 * Comes in from a little below as the page opens, one part after another. Only the parts there
 * when the page opens play it, and only once, so scrolling never leaves gaps waiting to fill in.
 */
@Composable
fun Modifier.easeIn(order: Int): Modifier {
    val opened = LocalPageOpenedAt.current
    var played by rememberSaveable { mutableStateOf(SystemClock.uptimeMillis() - opened > 600) }
    val progress = remember { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!played) {
            delay((order.coerceAtMost(6) * 60).toLong())
            progress.animateTo(1f, tween(420))
            played = true
        }
    }
    val rise = with(LocalDensity.current) { 40.u.toPx() }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * rise
    }
}

// ---- The old look's shelf-to-shelf bar, still drawn by the style editor's preview until it's redone ----

class ShelfNeighbors(val previous: String, val next: String, val onPrevious: () -> Unit, val onNext: () -> Unit)

@Composable
fun BottomBar(neighbors: ShelfNeighbors, theme: ShelfTheme, modifier: Modifier) {
    val look = theme.bottom
    val font = theme.title.copy(sizeSp = 20f, color = look.labelColor, stroke = null, shadow = null)
    val labelBack = look.labelFill?.let {
        Modifier
            .themedFill(it, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    } ?: Modifier
    Box(
        modifier
            .fillMaxWidth()
            .height(look.heightDp.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(look.fadeColor)))),
    ) {
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ThemedText(neighbors.previous, font, labelBack.clickable(onClickLabel = "Previous shelf", onClick = neighbors.onPrevious))
            ThemedText(neighbors.next, font, labelBack.clickable(onClickLabel = "Next shelf", onClick = neighbors.onNext))
        }
    }
}

/** A page's name in the style's title bar, for pages without a menu or Sort. */
@Composable
fun PageTitle(title: String, style: ShelfStyle, modifier: Modifier = Modifier) {
    TitleBar(title, style, null, false, emptyList(), {}, {}, modifier)
}
