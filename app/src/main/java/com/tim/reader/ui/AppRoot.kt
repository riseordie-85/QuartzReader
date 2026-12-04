@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.tim.reader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tim.reader.EpubActivity
import com.tim.reader.OpenEpub
import com.tim.reader.appScope
import com.tim.reader.data.Book
import com.tim.reader.data.LibraryRepository
import com.tim.reader.data.LibraryState
import com.tim.reader.data.ShelfItem
import com.tim.reader.data.SortOrder
import com.tim.reader.data.shelfItems
import com.tim.reader.data.volumeOrder
import com.tim.reader.engine.Kind
import com.tim.reader.engine.PageSource
import com.tim.reader.library.ImportItem
import com.tim.reader.library.Importer
import com.tim.reader.library.LibraryFolder
import com.tim.reader.library.DeviceSettings
import com.tim.reader.library.LibrarySync
import com.tim.reader.library.LibraryWatcher
import com.tim.reader.stats.AchievementCenter
import com.tim.reader.stats.ReadingTracker
import com.tim.reader.openBookSource
import com.tim.reader.openEpub
import com.tim.reader.theme.Presets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Route {
    data object Home : Route
    data class ShelfPages(val shelfId: String) : Route
    data object RecentlyRead : Route
    data object ReadList : Route
    data object AllBooks : Route
    data object Shelves : Route
    data object Settings : Route
    data object Tools : Route
    data class SeriesPage(val seriesId: String, val shelfId: String?) : Route
    data class SeriesEditor(val seriesId: String) : Route
    /** Styles a shelf, or Home when there's no shelf. */
    data class ThemeEditor(val shelfId: String?) : Route
    data class PageSettings(val shelfId: String?, val seriesId: String?) : Route
    /** Makes a new shelf, or changes the books on one. */
    data class ShelfMaker(val shelfId: String?) : Route
    /** Looks a book or a whole series up online. */
    data class InfoLookup(val bookId: String?, val seriesId: String?) : Route
    data object Search : Route
    data object Files : Route
    data object Stats : Route
    data object Goals : Route
    data object Achievements : Route
    data class Details(val bookId: String) : Route
    data class Reader(val book: Book) : Route
}

private class PendingImport(val items: List<ImportItem>, val skipped: List<String>)

@Composable
fun ReaderApp(incoming: List<Uri>, onIncomingHandled: () -> Unit) {
    val context = LocalContext.current
    val folder = remember { LibraryFolder.get(context) }
    val repository = remember { LibraryRepository.get(context) }
    var folderReady by remember { mutableStateOf(folder.isReady()) }
    var justChose by remember { mutableStateOf(false) }
    val loaded by produceState(false) {
        repository.load()
        value = true
    }

    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            folder.choose(uri)
            folderReady = folder.isReady()
            justChose = true
        }
    }

    when {
        !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        !folderReady -> Welcome { choose.launch(null) }
        else -> Library(repository, incoming, onIncomingHandled, findExisting = justChose)
    }
}

@Composable
private fun Welcome(onChoose: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Quartz Reader", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Choose a folder for your library. Quartz Reader keeps your books there and organizes them for you, " +
                "so they stay safe if the app is ever removed. Used Quartz Reader before? Choose the same folder to bring back your books, progress, shelves and stats.",
            textAlign = TextAlign.Center,
        )
        Button(onChoose) { Text("Choose library folder") }
    }
}

private suspend fun openBook(context: Context, book: Book, push: (Route) -> Unit) {
    when {
        book.format == Kind.MOBI.name ->
            Toast.makeText(context, "MOBI books can't be opened yet. Converting them to EPUB is coming in a later version.", Toast.LENGTH_LONG).show()
        book.format == Kind.EPUB.name -> {
            try {
                val publication = withContext(Dispatchers.IO) { openEpub(context, Uri.parse(book.documentUri)) }
                OpenEpub.publication = publication
                OpenEpub.bookId = book.id
                OpenEpub.locator = book.locator
                context.startActivity(Intent(context, EpubActivity::class.java))
            } catch (error: Exception) {
                Toast.makeText(context, "Couldn't open this book: ${error.message}", Toast.LENGTH_LONG).show()
            }
        }
        else -> push(Route.Reader(book))
    }
}

@Composable
private fun Library(
    repository: LibraryRepository,
    incoming: List<Uri>,
    onIncomingHandled: () -> Unit,
    findExisting: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by repository.state.collectAsState()
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    var chooser by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val filesPath = remember { mutableStateListOf<FolderPlace>() }
    var pending by remember { mutableStateOf<PendingImport?>(null) }
    var restore by remember { mutableStateOf<PendingImport?>(null) }

    /** Reads files to bring in. Ones already in the library folder are added where they are, not copied. */
    fun scan(files: List<Uri>, folders: List<Uri>, inPlace: Boolean = false) {
        if (files.isEmpty() && folders.isEmpty()) return
        scanning = true
        scope.launch {
            try {
                val (items, skipped) = Importer(context).scan(files, folders)
                pending = PendingImport(if (inPlace) items.map { it.copy(inPlace = true) } else items, skipped)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Toast.makeText(context, "Couldn't read that: ${error.message}", Toast.LENGTH_LONG).show()
            } finally {
                scanning = false
            }
        }
    }

    /** Looks for books already in the library folder that the library doesn't know yet. */
    fun lookForExisting(sayIfNone: Boolean) {
        scanning = true
        scope.launch {
            try {
                val (items, skipped) = Importer(context).scanLibrary()
                if (items.isNotEmpty()) {
                    restore = PendingImport(items, skipped)
                } else if (sayIfNone) {
                    Toast.makeText(context, "No new books in the library folder", Toast.LENGTH_LONG).show()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Toast.makeText(context, "Couldn't read the library folder: ${error.message}", Toast.LENGTH_LONG).show()
            } finally {
                scanning = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (findExisting) lookForExisting(sayIfNone = false)
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        scan(uris, emptyList())
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) scan(emptyList(), listOf(uri))
    }

    // A file shared while the sheet is open waits until it closes.
    val sheetBusy = pending != null || restore != null || scanning
    LaunchedEffect(incoming, sheetBusy) {
        if (incoming.isNotEmpty() && !sheetBusy) {
            scan(incoming, emptyList())
            onIncomingHandled()
        }
    }

    fun push(route: Route) {
        // A quick second tap on the same thing doesn't open it twice.
        if (stack.lastOrNull() == route) return
        stack.add(route)
    }

    val header = HeaderActions(
        onHome = {
            stack.clear()
            stack.add(Route.Home)
        },
        onImport = { chooser = true },
        onShelves = { push(Route.Shelves) },
        onSettings = { push(Route.Settings) },
        onSearch = { if (stack.last() != Route.Search) push(Route.Search) },
        onSync = {
            // Library data and new files come in now, rather than when the app next opens.
            LibraryWatcher.check(context, force = true)
            if (DeviceSettings.syncFolder) {
                LibrarySync.save(context)
                LibrarySync.check(context, force = true)
                Toast.makeText(context, "Syncing with the library folder", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    context,
                    "Looking for new books. Turn on library data sync in Settings to keep progress in step across devices.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        },
    )

    /** The page the bottom bar has open, or null when this page has no bottom bar. */
    fun tabOf(route: Route): NavTab? = when (route) {
        Route.Files -> NavTab.Files
        Route.AllBooks -> NavTab.Library
        Route.Search -> NavTab.Search
        Route.Stats -> NavTab.Stats
        else -> null
    }

    fun openTab(tab: NavTab) {
        val target = when (tab) {
            NavTab.Files -> Route.Files
            NavTab.Library -> Route.AllBooks
            NavTab.Search -> Route.Search
            NavTab.Stats -> Route.Stats
        }
        if (stack.last() == target) return
        // Moving between tabs replaces the open one, so Back always goes to where the tabs were opened from.
        if (tabOf(stack.last()) != null) stack.removeAt(stack.lastIndex)
        push(target)
    }
    val actions = BookActions(
        onOpen = { book -> scope.launch { openBook(context, book, ::push) } },
        onDetails = { book -> push(Route.Details(book.id)) },
        // A series keeps the style of the shelf it was opened from.
        onSeries = { id -> push(Route.SeriesPage(id, (stack.last() as? Route.ShelfPages)?.shelfId)) },
        onSeriesEdit = { id -> push(Route.SeriesEditor(id)) },
    )

    // Back follows the finger: the page shrinks a little as the gesture goes, then settles back
    // while the page under it fades in.
    val backProgress = remember { Animatable(0f) }
    PredictiveBackHandler(enabled = stack.size > 1) { events ->
        try {
            events.collect { backProgress.snapTo(it.progress) }
            if (stack.size > 1) stack.removeAt(stack.lastIndex)
        } finally {
            appScope.launch { backProgress.animateTo(0f, tween(280)) }
        }
    }

    val top = stack.last()
    // Light pages get dark status bar icons; the black library frame and the readers get light ones.
    val lightPage = top is Route.PageSettings || top is Route.ShelfMaker ||
        top is Route.InfoLookup || top == Route.Settings
    val window = LocalActivity.current?.window
    val view = LocalView.current
    SideEffect {
        window?.let { WindowCompat.getInsetsController(it, view) }?.apply {
            isAppearanceLightStatusBars = lightPage
            isAppearanceLightNavigationBars = lightPage
        }
    }

    val showNav = top == Route.Home || tabOf(top) != null
    val peek = remember { BookPeek() }
    // A book's details close when the page under them changes.
    LaunchedEffect(top) { peek.bookId = null }
    // Black behind everything, as in Quartz Lore: library pages are rounded cards on it. Sizes
    // follow Tim's mockups, scaled to this screen.
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
    val scale = designScale(maxWidth.value, maxHeight.value)
    CompositionLocalProvider(
        LocalScale provides scale,
        LocalBottomBarSpace provides if (showNav) (BOTTOM_BAR_SPACE_U * scale).dp else 0.dp,
        LocalBookPeek provides peek,
        LocalLibraryState provides state,
        LocalPageOpenedAt provides remember(top) { android.os.SystemClock.uptimeMillis() },
    ) {
    // Each page keeps its scroll and other saved state while another is on top of it.
    val pageStates = rememberSaveableStateHolder()
    // Covers fly between pages: the same cover on both pages is one element while they change.
    SharedTransitionLayout(Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalSharedScope provides this) {
    AnimatedContent(
        targetState = top,
        modifier = Modifier.fillMaxSize().graphicsLayer {
            val shrink = 1f - 0.08f * backProgress.value
            scaleX = shrink
            scaleY = shrink
            alpha = 1f - 0.3f * backProgress.value
        },
        transitionSpec = {
            // A page opened over another grows in; going back, the page leaving shrinks away.
            if (initialState in stack) {
                (fadeIn(tween(280, delayMillis = 60)) + scaleIn(tween(340), initialScale = 0.95f))
                    .togetherWith(fadeOut(tween(180)))
            } else {
                fadeIn(tween(280, delayMillis = 60))
                    .togetherWith(fadeOut(tween(180)) + scaleOut(tween(280), targetScale = 0.95f))
            }
        },
        label = "page",
    ) { shown ->
    CompositionLocalProvider(LocalScreenScope provides this) {
    pageStates.SaveableStateProvider(shown.toString()) {
    Box(Modifier.fillMaxSize()) {
    when (val route = shown) {
        Route.Home -> HomeScreen(
            state = state,
            header = header,
            actions = actions,
            onRecentlyRead = { push(Route.RecentlyRead) },
            onReadList = { push(Route.ReadList) },
            onShelf = { push(Route.ShelfPages(it)) },
            onStats = { push(Route.Stats) },
            onGoals = { push(Route.Goals) },
            onAchievements = { push(Route.Achievements) },
        )
        is Route.ShelfPages -> if (state.shelf(route.shelfId) != null) {
            ShelfPage(
                state,
                route.shelfId,
                header,
                actions,
                onEditStyle = { push(Route.ThemeEditor(it)) },
                onPageSettings = { push(Route.PageSettings(it, null)) },
                onChooseBooks = { push(Route.ShelfMaker(it)) },
            )
        } else {
            // The shelf was deleted while open.
            LaunchedEffect(route) { stack.remove(route) }
        }
        Route.RecentlyRead -> SystemList("Recently Read", state.recentlyRead, state, header, actions, keepOrder = true)
        Route.ReadList -> SystemList("Read List", state.readList, state, header, actions, keepOrder = true)
        Route.AllBooks -> state.homeTheme?.let { theme -> LibraryPage(state, theme, header, actions) }
        Route.Files -> FilesScreen(state, header, actions, filesPath) { uri -> scan(listOf(uri), emptyList(), inPlace = true) }
        Route.Shelves -> ShelvesListScreen(
            state = state,
            header = header,
            onAllBooks = { push(Route.AllBooks) },
            onShelf = { push(Route.ShelfPages(it)) },
            onEditStyle = { push(Route.ThemeEditor(it)) },
            onNewShelf = { push(Route.ShelfMaker(null)) },
            onChooseBooks = { push(Route.ShelfMaker(it)) },
        )
        Route.Stats -> StatsScreen(state, header, onGoals = { push(Route.Goals) }, onAchievements = { push(Route.Achievements) })
        Route.Goals -> GoalsScreen(state, header)
        Route.Achievements -> AchievementsScreen(state, header)
        Route.Search -> LibrarySearchScreen(state, header, actions)
        is Route.InfoLookup -> {
            val series = route.seriesId?.let { state.seriesFor(it) }
            val books = when {
                series != null -> state.books.filter { it.seriesId == series.id }.sortedWith(volumeOrder)
                else -> listOfNotNull(route.bookId?.let { state.book(it) })
            }
            if (books.isEmpty()) {
                LaunchedEffect(route) { stack.remove(route) }
            } else {
                InfoLookupScreen(books, series?.title) { stack.remove(route) }
            }
        }
        is Route.ShelfMaker -> {
            val shelf = route.shelfId?.let { state.shelf(it) }
            ShelfMakerScreen(shelf, state) { stack.remove(route) }
        }
        Route.Settings -> SettingsScreen(
            onHomeStyle = { push(Route.ThemeEditor(null)) },
            onTestTools = { push(Route.Tools) },
            onFindExisting = { lookForExisting(sayIfNone = true) },
            onStats = { push(Route.Stats) },
            onGoals = { push(Route.Goals) },
        )
        is Route.ThemeEditor -> {
            val shelf = route.shelfId?.let { state.shelf(it) }
            val start = shelf?.theme ?: state.homeTheme ?: Presets.default
            StyleEditorScreen(
                name = shelf?.name ?: "Home",
                start = start,
                isHome = shelf == null,
                state = state,
                header = header,
                shelfId = shelf?.id,
                onSave = { theme ->
                    stack.remove(route)
                    appScope.launch {
                        if (shelf != null) repository.setShelfTheme(shelf.id, theme) else repository.setHomeTheme(theme)
                    }
                },
                onClose = { stack.remove(route) },
            )
        }
        is Route.PageSettings -> {
            val shelf = route.shelfId?.let { state.shelf(it) }
            val series = route.seriesId?.let { state.seriesFor(it) }
            when {
                shelf != null -> PageSettingsScreen(shelf.name, state.booksOn(shelf.id), shelf) { stack.remove(route) }
                series != null -> PageSettingsScreen(
                    series.title,
                    state.books.filter { it.seriesId == series.id },
                    null,
                ) { stack.remove(route) }
                else -> LaunchedEffect(route) { stack.remove(route) }
            }
        }
        Route.Tools -> TestToolsScreen(onExit = { stack.removeAt(stack.lastIndex) })
        is Route.SeriesPage -> {
            val series = state.seriesFor(route.seriesId)
            val theme = route.shelfId?.let { state.shelf(it)?.theme } ?: state.homeTheme
            if (series != null && theme != null) {
                SeriesScreen(
                    series,
                    state.books.filter { it.seriesId == series.id },
                    theme,
                    state,
                    header,
                    actions,
                    onPageSettings = { push(Route.PageSettings(null, series.id)) },
                ) {
                    push(Route.SeriesEditor(series.id))
                }
            } else {
                LaunchedEffect(route) { stack.remove(route) }
            }
        }
        is Route.SeriesEditor -> {
            val series = state.seriesFor(route.seriesId)
            if (series != null) {
                SeriesEditScreen(
                    series,
                    state.books.filter { it.seriesId == series.id },
                    state,
                    onFindInfo = { push(Route.InfoLookup(null, series.id)) },
                ) {
                    stack.remove(route)
                }
            } else {
                LaunchedEffect(route) { stack.remove(route) }
            }
        }
        is Route.Details -> {
            val book = state.book(route.bookId)
            if (book != null) {
                BookDetailsScreen(
                    book = book,
                    state = state,
                    onOpen = { scope.launch { openBook(context, book, ::push) } },
                    onFindInfo = { push(Route.InfoLookup(book.id, null)) },
                    onGone = { stack.remove(route) },
                )
            } else {
                LaunchedEffect(route) { stack.remove(route) }
            }
        }
        is Route.Reader -> BookReader(route.book, repository)
    }
    // The page on its way out takes no more taps, so nothing opens twice mid-change.
    if (shown != top) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
        )
    }
    }
    }
    }
    }
    }
    }
    if (showNav && state.homeTheme != null) {
        BottomNav(tabOf(top), ::openTab, Modifier.align(Alignment.BottomCenter))
    }

    val peeking = peek.bookId?.let { state.book(it) }
    if (peeking != null) {
        BookPeekDialog(peeking, state, state.homeTheme ?: Presets.default, actions) { peek.bookId = null }
    } else if (peek.bookId != null) {
        // The book went away while its details were up, so they don't come back on their own.
        SideEffect { peek.bookId = null }
    }
    }
    }

    if (chooser) {
        AlertDialog(
            onDismissRequest = { chooser = false },
            title = { Text("Import") },
            text = { Text("Choose files, or a folder of images or volumes.") },
            confirmButton = {
                TextButton({
                    chooser = false
                    pickFiles.launch(arrayOf("*/*"))
                }) { Text("Files") }
            },
            dismissButton = {
                TextButton({
                    chooser = false
                    pickFolder.launch(null)
                }) { Text("Folder") }
            },
        )
    }
    if (scanning) ImportBusy()
    pending?.let { waiting ->
        val startShelf = (stack.last() as? Route.ShelfPages)?.shelfId
        ImportSheet(waiting.items, waiting.skipped, state.shelves, startShelf) { pending = null }
    }
    restore?.let { found -> RestoreSheet(found.items, found.skipped) { restore = null } }

    // A book finished in either reader gets its card once the reader has closed.
    val finishedId by ReadingTracker.finished.collectAsState()
    val reading = stack.last() is Route.Reader
    if (!reading) {
        finishedId?.let { id -> FinishedCard(id, state) { ReadingTracker.finished.value = null } }
    }
    // Tapping a toast mid-read doesn't close the book.
    GemToastHost(paused = finishedId != null && !reading) { toast ->
        val target = if (toast.isGoal) Route.Goals else Route.Achievements
        if (!reading && stack.last() != target) push(target)
    }
    LaunchedEffect(Unit) { AchievementCenter.check(context) }
    // New files in the library folder, from another device or the Import folder, come in when the app comes back.
    val resumes = rememberResumeCount()
    LaunchedEffect(resumes, state.books.isEmpty()) { LibraryWatcher.check(context) }
}

@Composable
private fun SystemList(
    title: String,
    books: List<Book>,
    state: LibraryState,
    header: HeaderActions,
    actions: BookActions,
    keepOrder: Boolean,
) {
    val theme = state.homeTheme ?: return
    val items = if (keepOrder) {
        books.map { ShelfItem.Single(it) }
    } else {
        shelfItems(books, SortOrder.Title, false, state)
    }
    ListPage(title, theme, items.map { (it as ShelfItem.Single).book }, state, header, actions)
}

@Composable
private fun BookReader(book: Book, repository: LibraryRepository) {
    val context = LocalContext.current
    val opened by produceState<Result<PageSource>?>(null, book.id) {
        // Opening carries on if Back is pressed meanwhile, so the finished book can still be closed.
        val opening = appScope.async { runCatching { openBookSource(context, book) } }
        try {
            value = opening.await()
        } catch (error: CancellationException) {
            appScope.launch { opening.await().getOrNull()?.close() }
            throw error
        }
    }
    val result = opened
    val source = result?.getOrNull()
    when {
        result == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        source == null -> Text(
            "Couldn't open this book: ${result.exceptionOrNull()?.message}",
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(24.dp),
        )
        source.pageCount == 0 -> Text(
            "This book has no readable pages",
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(24.dp),
        )
        else -> {
            DisposableEffect(source) {
                onDispose { appScope.launch { source.close() } }
            }
            val activity = LocalActivity.current as? ComponentActivity
            DisposableEffect(source, activity) {
                activity?.let { ReadingTracker.start(it, book, source.pageCount, book.position, book.progress) }
                onDispose { activity?.let { ReadingTracker.stop(it) } }
            }
            ImageReaderScreen(
                source = source,
                book = book,
                onPage = { page ->
                    val last = source.pageCount - 1
                    val progress = if (last <= 0) 1f else page.toFloat() / last
                    activity?.let { ReadingTracker.turn(it, page, progress) }
                    // Starting right away keeps saves in page order.
                    appScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        repository.savePosition(book.id, page, progress)
                    }
                },
            )
        }
    }
}
