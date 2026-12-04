package com.tim.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.tim.reader.data.Book
import com.tim.reader.data.LibraryState
import com.tim.reader.data.Series
import com.tim.reader.data.nextVolume
import com.tim.reader.data.volumeOrder
import com.tim.reader.theme.ShelfTheme
import com.tim.reader.theme.look

/** Every volume of a series in order, in the style of the shelf it was opened from. */
@Composable
fun SeriesScreen(
    series: Series,
    volumes: List<Book>,
    theme: ShelfTheme,
    state: LibraryState,
    header: HeaderActions,
    actions: BookActions,
    onPageSettings: () -> Unit,
    onEdit: () -> Unit,
) {
    val ordered = remember(volumes) { volumes.sortedWith(volumeOrder) }
    BookPage(
        pageKey = "series:${series.id}",
        title = series.title,
        style = theme.look,
        books = ordered,
        state = state,
        sort = null,
        seriesWidgets = false,
        header = header,
        actions = actions,
        menu = listOf("Edit Series" to onEdit, "Page Settings" to onPageSettings),
        upNext = ordered.takeIf { it.isNotEmpty() }?.let { nextVolume(it) },
    )
}
