package com.tim.reader.ui

import com.tim.reader.data.Book
import com.tim.reader.data.ShelfItem

/** How many books fit across at this width. */
fun columnsFor(widthDp: Float) = (widthDp / 90f).toInt().coerceIn(3, 8)

class HeaderActions(
    val onHome: () -> Unit,
    val onImport: () -> Unit,
    val onShelves: () -> Unit,
    val onSettings: () -> Unit,
    val onSearch: () -> Unit = {},
    val onSync: () -> Unit = {},
)

class BookActions(
    val onOpen: (Book) -> Unit,
    val onDetails: (Book) -> Unit,
    val onSeries: (String) -> Unit,
    val onSeriesEdit: (String) -> Unit,
)

fun ShelfItem.displayTitle() = when (this) {
    is ShelfItem.Single -> book.title
    is ShelfItem.Stack -> series.title
}
