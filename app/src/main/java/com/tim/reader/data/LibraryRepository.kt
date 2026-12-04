package com.tim.reader.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.tim.reader.library.DeviceSettings
import com.tim.reader.library.seriesMatchKey
import com.tim.reader.stats.EREADER_SOURCE
import com.tim.reader.stats.EventRow
import com.tim.reader.stats.ReadingHistory
import com.tim.reader.theme.Presets
import com.tim.reader.theme.ShelfTheme
import com.tim.reader.theme.Styles
import com.tim.reader.theme.ThemeJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

private class ReaderDatabase(context: Context) : SQLiteOpenHelper(context, "library.db", null, Schema.VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        Schema.CREATE_ALL.forEach { db.execSQL(it) }
        Schema.UPGRADE_TO_2.forEach { db.execSQL(it) }
        Schema.UPGRADE_TO_3.forEach { db.execSQL(it) }
        Schema.UPGRADE_TO_4.forEach { db.execSQL(it) }
        Schema.UPGRADE_TO_5.forEach { db.execSQL(it) }
        Schema.UPGRADE_TO_6.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            Schema.UPGRADE_TO_2.forEach { db.execSQL(it) }
            separateSeriesByType(db)
        }
        if (oldVersion < 3) Schema.UPGRADE_TO_3.forEach { db.execSQL(it) }
        if (oldVersion < 4) Schema.UPGRADE_TO_4.forEach { db.execSQL(it) }
        if (oldVersion < 5) Schema.UPGRADE_TO_5.forEach { db.execSQL(it) }
        if (oldVersion < 6) Schema.UPGRADE_TO_6.forEach { db.execSQL(it) }
    }

    /** Series used to be shared by every book with the same name, whatever its type. */
    private fun separateSeriesByType(db: SQLiteDatabase) {
        class Row(val id: String, val title: String, val key: String, val type: String)

        val time = now()
        val rows = db.rawQuery(Schema.SELECT_SERIES_TYPES, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(Row(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
                }
            }
        }
        val kept = HashSet<String>()
        for (row in rows) {
            val key = "${row.type}:${row.key}"
            if (kept.add(row.id)) {
                val values = ContentValues().apply {
                    put("match_key", key)
                    put("updated_at", time)
                }
                db.update("series", values, "id = ?", arrayOf(row.id))
            } else {
                val id = UUID.randomUUID().toString()
                val series = ContentValues().apply {
                    put("id", id)
                    put("title", row.title)
                    put("match_key", key)
                    put("updated_at", time)
                }
                db.insertOrThrow("series", null, series)
                val books = ContentValues().apply {
                    put("series_id", id)
                    put("updated_at", time)
                }
                db.update("books", books, "series_id = ? AND type = ? AND deleted_at IS NULL", arrayOf(row.id, row.type))
            }
        }
        db.execSQL(Schema.DELETE_EMPTY_SERIES, arrayOf<Any>(time, time))
    }
}

private fun now() = System.currentTimeMillis()

class LibraryRepository private constructor(context: Context) {
    private val helper = ReaderDatabase(context.applicationContext)
    private val mutableState = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = mutableState.asStateFlow()

    private val db get() = helper.writableDatabase

    /** Every database job runs one at a time, in order, so a reload can't undo a newer save. */
    private val serial = Dispatchers.IO.limitedParallelism(1)

    /** Loads the library. Called once at launch. */
    suspend fun load() = withContext(serial) {
        seedShelves()
        reload()
    }

    private fun reload() {
        val books = db.rawQuery(Schema.SELECT_BOOKS, null).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.toBook()) }
        }
        val series = db.rawQuery(Schema.SELECT_SERIES, null).use { rows ->
            buildList { while (rows.moveToNext()) add(Series(rows.getString(0), rows.getString(1), rows.getLong(2))) }
        }
        val shelves = db.rawQuery(Schema.SELECT_SHELVES, null).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.toShelf()) }
        }
        val membership = HashMap<String, MutableSet<String>>()
        db.rawQuery(Schema.SELECT_SHELF_BOOKS, null).use { rows ->
            while (rows.moveToNext()) {
                membership.getOrPut(rows.getString(0)) { HashSet() }.add(rows.getString(1))
            }
        }
        val home = setting(KEY_HOME_THEME)?.let { ThemeJson.read(it) } ?: Presets.default
        val bookmarks = db.rawQuery(Schema.SELECT_BOOKMARKS, null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(Bookmark(rows.getString(0), rows.getString(1), rows.getInt(2), rows.getString(3), rows.getLong(4)))
                }
            }
        }
        val highlights = db.rawQuery(Schema.SELECT_HIGHLIGHTS, null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(
                        Highlight(
                            rows.getString(0),
                            rows.getString(1),
                            rows.getString(2),
                            rows.getString(3),
                            rows.getString(4),
                            rows.getLong(5),
                        ),
                    )
                }
            }
        }
        mutableState.value = LibraryState(
            books = books,
            series = series,
            shelves = shelves,
            shelfBooks = membership,
            homeTheme = home,
            globalPrefs = readPrefs(setting(KEY_PREFS_GLOBAL)),
            typePrefs = BookType.entries.associateWith { readPrefs(setting(KEY_PREFS_TYPE + it.name)) },
            colorSets = readColorSets(setting(KEY_COLOR_SETS)),
            highlights = highlights.groupBy { it.bookId },
            userPresets = readPresets(setting(KEY_USER_PRESETS)),
            bookmarks = bookmarks.groupBy { it.bookId },
        )
    }

    private fun Cursor.toBook() = Book(
        id = getString(0),
        hash = getString(1),
        type = enumOr(getString(2), BookType.Book),
        format = getString(3),
        title = getString(4),
        author = getString(5),
        seriesId = getString(6),
        seriesNumber = if (isNull(7)) null else getDouble(7),
        documentUri = getString(8),
        isFolder = getInt(9) != 0,
        pageCount = getInt(10),
        coverPath = getString(11),
        customCoverPath = getString(12),
        addedAt = getLong(13),
        updatedAt = getLong(14),
        lastReadAt = if (isNull(15)) null else getLong(15),
        position = getInt(16),
        locator = getString(17),
        progress = getFloat(18),
        inReadList = getInt(19) != 0,
        direction = enumOr(getString(20), ReadDirection.LeftToRight),
        readerPrefs = readPrefs(getString(21)),
        spreadShift = getInt(22) != 0,
        info = readInfo(if (isNull(23)) null else getString(23)),
    )

    private fun readInfo(json: String?): BookInfo = try {
        val root = JSONObject(json ?: "{}")
        val genres = root.optJSONArray("genres")
        BookInfo(
            description = root.optString("description"),
            genres = if (genres == null) emptyList() else List(genres.length()) { genres.optString(it) },
            publisher = root.optString("publisher"),
            year = root.optString("year"),
            source = root.optString("source"),
        )
    } catch (_: JSONException) {
        BookInfo()
    }

    private fun writeInfo(info: BookInfo): String = JSONObject().apply {
        if (info.description.isNotBlank()) put("description", info.description)
        if (info.genres.isNotEmpty()) put("genres", JSONArray(info.genres))
        if (info.publisher.isNotBlank()) put("publisher", info.publisher)
        if (info.year.isNotBlank()) put("year", info.year)
        if (info.source.isNotBlank()) put("source", info.source)
    }.toString()

    /** Puts looked-up details on books. Fields left null in [update] keep their current value. */
    suspend fun applyInfo(ids: Collection<String>, update: InfoUpdate) = write {
        ids.forEach { id ->
            val book = state.value.book(id) ?: return@forEach
            val description = update.description?.takeIf { it.isNotBlank() }
            val genres = update.genres?.takeIf { it.isNotEmpty() }
            val publisher = update.publisher?.takeIf { it.isNotBlank() }
            val year = update.year?.takeIf { it.isNotBlank() }
            val changesInfo = listOf(description, genres, publisher, year).any { it != null }
            val info = book.info.copy(
                description = description ?: book.info.description,
                genres = genres ?: book.info.genres,
                publisher = publisher ?: book.info.publisher,
                year = year ?: book.info.year,
                source = if (changesInfo) update.source else book.info.source,
            )
            updateBookField(id) {
                update.title?.takeIf { it.isNotBlank() }?.let { put("title", it) }
                update.author?.takeIf { it.isNotBlank() }?.let { put("author", it) }
                put("info", writeInfo(info))
            }
        }
    }

    suspend fun setCustomCover(id: String, path: String?) = write {
        updateBookField(id) { put("custom_cover_path", path) }
    }

    /** Sets a cover that came from another device, without making it look like an edit here. */
    suspend fun setSyncedCover(id: String, path: String) = write {
        db.update("books", ContentValues().apply { put("custom_cover_path", path) }, "id = ?", arrayOf(id))
    }

    /** Takes the books out of a series, which then disappears. The books stay. */
    suspend fun ungroupSeries(seriesId: String) = write {
        val time = now()
        db.execSQL(Schema.UNGROUP_SERIES, arrayOf<Any>(time, seriesId))
        db.execSQL(Schema.DELETE_EMPTY_SERIES, arrayOf<Any>(time, time))
    }

    private fun readPrefs(json: String?): ReaderPrefs = try {
        val root = JSONObject(json ?: "{}")
        ReaderPrefs(
            fit = root.optString("fit").takeIf { it.isNotEmpty() }?.let { enumOr(it, FitMode.Screen) },
            animation = root.optString("animation").takeIf { it.isNotEmpty() }?.let { enumOr(it, PageAnimation.Slide) },
            background = root.longOrNull("background"),
            pageBackground = root.longOrNull("pageBackground"),
            textColor = root.longOrNull("textColor"),
            fontFamily = root.optString("fontFamily").takeIf { it.isNotEmpty() },
            fontSize = root.doubleOrNull("fontSize"),
            lineHeight = root.doubleOrNull("lineHeight"),
            paragraphSpacing = root.doubleOrNull("paragraphSpacing"),
            pageMargins = root.doubleOrNull("pageMargins"),
            alignment = root.optString("alignment").takeIf { it.isNotEmpty() }?.let { enumOr(it, TextAlignment.Start) },
            scrolling = if (root.has("scrolling")) root.getBoolean("scrolling") else null,
            bookLayout = if (root.has("bookLayout")) root.getBoolean("bookLayout") else null,
        )
    } catch (_: JSONException) {
        ReaderPrefs()
    }

    private fun JSONObject.longOrNull(key: String) = if (has(key)) getLong(key) else null

    private fun JSONObject.doubleOrNull(key: String) = if (has(key)) getDouble(key) else null

    private fun writePrefs(prefs: ReaderPrefs): String = JSONObject().apply {
        prefs.fit?.let { put("fit", it.name) }
        prefs.animation?.let { put("animation", it.name) }
        prefs.background?.let { put("background", it) }
        prefs.pageBackground?.let { put("pageBackground", it) }
        prefs.textColor?.let { put("textColor", it) }
        prefs.fontFamily?.let { put("fontFamily", it) }
        prefs.fontSize?.let { put("fontSize", it) }
        prefs.lineHeight?.let { put("lineHeight", it) }
        prefs.paragraphSpacing?.let { put("paragraphSpacing", it) }
        prefs.pageMargins?.let { put("pageMargins", it) }
        prefs.alignment?.let { put("alignment", it.name) }
        prefs.scrolling?.let { put("scrolling", it) }
        prefs.bookLayout?.let { put("bookLayout", it) }
    }.toString()

    private fun readPresets(json: String?): List<Pair<String, ShelfTheme>> = try {
        val rows = JSONArray(json ?: "[]")
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            row.getString("name") to ThemeJson.read(row.getString("theme"))
        }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun readColorSets(json: String?): List<ColorSet> = try {
        val rows = JSONArray(json ?: "[]")
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            ColorSet(row.getLong("background"), row.getLong("text"))
        }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun Cursor.toShelf() = Shelf(
        id = getString(0),
        name = getString(1),
        order = getInt(2),
        theme = ThemeJson.read(getString(3)),
        viewMode = enumOr(getString(4), ViewMode.Shelf),
        sort = enumOr(getString(5), SortOrder.Title),
        groupSeries = getInt(6) != 0,
        defaultType = if (isNull(7)) null else enumOr(getString(7), BookType.Book),
        updatedAt = getLong(8),
        readerPrefs = readPrefs(if (isNull(9)) null else getString(9)),
        defaultDirection = if (isNull(10)) null else enumOr(getString(10), ReadDirection.LeftToRight),
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun setting(key: String): String? = db.rawQuery(Schema.SELECT_SETTING, arrayOf(key)).use { rows ->
        if (rows.moveToFirst()) rows.getString(0) else null
    }

    private fun saveSetting(key: String, value: String) {
        db.execSQL(Schema.UPSERT_SETTING, arrayOf<Any>(key, value, now()))
    }

    private fun seedShelves() {
        if (setting(KEY_SEEDED) != null) return
        val seeds = listOf(
            Triple("Books", Presets.books.copy(style = Styles.books), BookType.Book),
            Triple("Comics", Presets.comics.copy(style = Styles.comics), BookType.Comic),
            Triple("Manga", Presets.manga.copy(style = Styles.manga), BookType.Manga),
            Triple("Manhwa", Presets.manhwa.copy(style = Styles.manhwa), BookType.Manhwa),
        )
        db.beginTransaction()
        try {
            // Starting shelves are defaults, so their changes from another device or a backup win.
            seeds.forEachIndexed { index, (name, theme, type) -> insertShelf(name, index, theme, type, updatedAt = 0L) }
            saveSetting(KEY_SEEDED, "1")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertShelf(name: String, order: Int, theme: ShelfTheme, type: BookType?, updatedAt: Long = now()): String {
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", id)
            put("name", name)
            put("sort_position", order)
            put("theme", ThemeJson.write(theme))
            put("view_mode", ViewMode.Shelf.name)
            put("sort_order", SortOrder.Title.name)
            put("group_series", 1)
            put("default_type", type?.name)
            put("updated_at", updatedAt)
        }
        db.insertOrThrow("shelves", null, values)
        return id
    }

    private suspend fun write(block: () -> Unit) = withContext(serial) {
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reload()
        editCount.value++
    }

    private fun updateShelfField(id: String, build: ContentValues.() -> Unit) {
        val values = ContentValues().apply(build)
        values.put("updated_at", now())
        db.update("shelves", values, "id = ?", arrayOf(id))
    }

    suspend fun addShelf(name: String, theme: ShelfTheme) = write {
        insertShelf(name, state.value.shelves.maxOfOrNull { it.order + 1 } ?: 0, theme, null)
    }

    /** Makes a shelf with its books in one save. */
    suspend fun createShelf(name: String, theme: ShelfTheme, bookIds: Set<String>) = write {
        val id = insertShelf(name, state.value.shelves.maxOfOrNull { it.order + 1 } ?: 0, theme, null)
        val time = now()
        bookIds.forEach { db.execSQL(Schema.UPSERT_SHELF_BOOK, arrayOf<Any>(id, it, time)) }
    }

    /** Renames a shelf and makes its books match [bookIds]. */
    suspend fun updateShelf(id: String, name: String, bookIds: Set<String>) = write {
        val time = now()
        updateShelfField(id) { put("name", name) }
        val current = state.value.shelfBooks[id].orEmpty()
        (current - bookIds).forEach { db.execSQL(Schema.REMOVE_SHELF_BOOK, arrayOf<Any>(time, time, id, it)) }
        (bookIds - current).forEach { bookId ->
            db.execSQL(Schema.UPSERT_SHELF_BOOK, arrayOf<Any>(id, bookId, time))
            state.value.book(bookId)?.let { applyShelfDefaults(it, listOf(id)) }
        }
    }

    suspend fun renameShelf(id: String, name: String) = write { updateShelfField(id) { put("name", name) } }

    suspend fun setShelfTheme(id: String, theme: ShelfTheme) =
        write { updateShelfField(id) { put("theme", ThemeJson.write(theme)) } }

    suspend fun setShelfView(id: String, mode: ViewMode) =
        write { updateShelfField(id) { put("view_mode", mode.name) } }

    suspend fun setShelfSort(id: String, sort: SortOrder) =
        write { updateShelfField(id) { put("sort_order", sort.name) } }

    suspend fun setShelfGrouping(id: String, group: Boolean) =
        write { updateShelfField(id) { put("group_series", if (group) 1 else 0) } }

    /** Moves a shelf up or down, which sets both the home buttons and the swipe order. */
    suspend fun moveShelf(id: String, delta: Int) = write {
        val order = state.value.shelves.map { it.id }.toMutableList()
        val from = order.indexOf(id)
        val to = from + delta
        if (from >= 0 && to in order.indices) {
            order.add(to, order.removeAt(from))
            order.forEachIndexed { index, shelfId -> updateShelfField(shelfId) { put("sort_position", index) } }
        }
    }

    /** Puts the shelves in this order, as dragged on the Shelves page. Shelves not listed keep their place after. */
    suspend fun setShelfOrder(ids: List<String>) = write {
        val rest = state.value.shelves.map { it.id }.filter { it !in ids }
        (ids + rest).forEachIndexed { index, shelfId -> updateShelfField(shelfId) { put("sort_position", index) } }
    }

    /** Removes a shelf. Its books stay in the library. */
    suspend fun deleteShelf(id: String) = write {
        val time = now()
        updateShelfField(id) { put("deleted_at", time) }
        db.execSQL(Schema.REMOVE_SHELF_MEMBERSHIPS, arrayOf<Any>(time, time, id))
    }

    suspend fun setHomeTheme(theme: ShelfTheme) = write { saveSetting(KEY_HOME_THEME, ThemeJson.write(theme)) }

    /** Applies one edit to every volume. Matching an existing series of the same type merges the two. */
    suspend fun updateSeries(seriesId: String, edit: SeriesEdit) = write {
        val time = now()
        val title = edit.title.trim()
        val type = edit.type ?: state.value.books.firstOrNull { it.seriesId == seriesId }?.type ?: BookType.Book
        val key = seriesMatchKey(title, type)
        val match = db.rawQuery(Schema.SELECT_SERIES_BY_KEY, arrayOf(key)).use { rows ->
            if (rows.moveToFirst()) rows.getString(0) else null
        }
        val targetId = if (match == null || match == seriesId) {
            val values = ContentValues().apply {
                put("title", title)
                put("match_key", key)
                put("updated_at", time)
            }
            db.update("series", values, "id = ?", arrayOf(seriesId))
            seriesId
        } else {
            match
        }

        val volumes = state.value.books.filter { it.seriesId == seriesId }
        val bookIds = volumes.map { it.id }
        // These run first, so a direction chosen in this same edit still wins.
        volumes.forEach { applyShelfDefaults(it, edit.addShelves) }
        val values = ContentValues().apply {
            put("series_id", targetId)
            put("updated_at", time)
            edit.author?.let { put("author", it) }
            edit.type?.let { put("type", it.name) }
            edit.direction?.let { put("direction", it.name) }
        }
        db.update("books", values, "series_id = ? AND deleted_at IS NULL", arrayOf(seriesId))
        for (bookId in bookIds) {
            edit.removeShelves.forEach { db.execSQL(Schema.REMOVE_SHELF_BOOK, arrayOf<Any>(time, time, it, bookId)) }
            edit.addShelves.forEach { db.execSQL(Schema.UPSERT_SHELF_BOOK, arrayOf<Any>(it, bookId, time)) }
        }
        db.execSQL(Schema.DELETE_EMPTY_SERIES, arrayOf<Any>(time, time))
    }

    /** Records where books moved to in the library folder. */
    suspend fun setDocumentUris(moved: Map<String, String>) = write {
        moved.forEach { (id, uri) ->
            // Where a file sits is this device's own business, so moving it isn't an edit to sync.
            val values = ContentValues().apply { put("document_uri", uri) }
            db.update("books", values, "id = ?", arrayOf(id))
        }
    }

    suspend fun setGlobalPrefs(prefs: ReaderPrefs) = write { saveSetting(KEY_PREFS_GLOBAL, writePrefs(prefs)) }

    suspend fun setTypePrefs(type: BookType, prefs: ReaderPrefs) =
        write { saveSetting(KEY_PREFS_TYPE + type.name, writePrefs(prefs)) }

    private fun updateBookField(id: String, build: ContentValues.() -> Unit) {
        val values = ContentValues().apply(build)
        values.put("updated_at", now())
        db.update("books", values, "id = ?", arrayOf(id))
    }

    /** Saves a change at the chosen level, clearing narrower levels that would hide it. */
    suspend fun changePrefs(book: Book, scope: SettingScope, change: (ReaderPrefs) -> ReaderPrefs) = write {
        val current = state.value
        val bookPrefs = current.book(book.id)?.readerPrefs ?: book.readerPrefs
        val changed = change(ReaderPrefs())
        when (scope) {
            SettingScope.ThisBook -> saveBookPrefs(book.id, change(bookPrefs))
            SettingScope.ThisType -> {
                val typePrefs = current.typePrefs[book.type] ?: ReaderPrefs()
                saveSetting(KEY_PREFS_TYPE + book.type.name, writePrefs(change(typePrefs)))
                saveBookPrefs(book.id, bookPrefs.clearFieldsSetIn(changed))
            }
            SettingScope.AllBooks -> {
                saveSetting(KEY_PREFS_GLOBAL, writePrefs(change(current.globalPrefs)))
                current.typePrefs.forEach { (type, prefs) ->
                    saveSetting(KEY_PREFS_TYPE + type.name, writePrefs(prefs.clearFieldsSetIn(changed)))
                }
                saveBookPrefs(book.id, bookPrefs.clearFieldsSetIn(changed))
            }
        }
    }

    private fun saveBookPrefs(id: String, prefs: ReaderPrefs) =
        updateBookField(id) { put("reader_prefs", writePrefs(prefs)) }

    /** Saves a style by name, replacing any saved style with the same name. */
    suspend fun saveUserPreset(name: String, theme: ShelfTheme) =
        saveUserPresets { presets -> presets.filter { it.first != name } + (name to theme) }

    suspend fun removeUserPreset(name: String) = saveUserPresets { presets -> presets.filter { it.first != name } }

    private suspend fun saveUserPresets(change: (List<Pair<String, ShelfTheme>>) -> List<Pair<String, ShelfTheme>>) = write {
        val rows = JSONArray()
        change(state.value.userPresets).forEach { (name, theme) ->
            rows.put(JSONObject().apply {
                put("name", name)
                put("theme", ThemeJson.write(theme))
            })
        }
        saveSetting(KEY_USER_PRESETS, rows.toString())
    }

    /** Puts settings on many books in one save, leaving anything not set in [prefs] as it was. */
    suspend fun applyToBooks(ids: List<String>, prefs: ReaderPrefs, direction: ReadDirection?) = write {
        val current = state.value
        ids.forEach { id ->
            val book = current.book(id) ?: return@forEach
            updateBookField(id) {
                put("reader_prefs", writePrefs(book.readerPrefs.overlaidWith(prefs)))
                direction?.let { put("direction", it.name) }
            }
        }
    }

    /** Gives a book what the shelves it just joined set for new books. */
    private fun applyShelfDefaults(book: Book, shelfIds: Collection<String>) {
        val shelves = shelfIds.mapNotNull { state.value.shelf(it) }
        if (shelves.isEmpty()) return
        val prefs = shelves.fold(book.readerPrefs) { merged, shelf -> merged.overlaidWith(shelf.readerPrefs) }
        val direction = shelves.mapNotNull { it.defaultDirection }.lastOrNull() ?: book.direction
        updateBookField(book.id) {
            put("reader_prefs", writePrefs(prefs))
            put("direction", direction.name)
        }
    }

    suspend fun setShelfDefaults(id: String, prefs: ReaderPrefs, direction: ReadDirection?) = write {
        updateShelfField(id) {
            put("reader_prefs", writePrefs(prefs))
            put("default_direction", direction?.name)
        }
    }

    suspend fun addColorSet(set: ColorSet) = saveColorSets { it + set }

    suspend fun removeColorSet(set: ColorSet) = saveColorSets { it - set }

    private suspend fun saveColorSets(change: (List<ColorSet>) -> List<ColorSet>) = write {
        val rows = JSONArray()
        change(state.value.colorSets).distinct().forEach { set ->
            rows.put(JSONObject().apply {
                put("background", set.background)
                put("text", set.text)
            })
        }
        saveSetting(KEY_COLOR_SETS, rows.toString())
    }

    suspend fun setBookPrefs(id: String, prefs: ReaderPrefs) =
        write { updateBookField(id) { put("reader_prefs", writePrefs(prefs)) } }

    suspend fun setSpreadShift(id: String, shift: Boolean) =
        write { updateBookField(id) { put("spread_shift", if (shift) 1 else 0) } }

    suspend fun setDirection(id: String, direction: ReadDirection) =
        write { updateBookField(id) { put("direction", direction.name) } }

    suspend fun addBookmark(bookId: String, page: Int, label: String) = write {
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("book_id", bookId)
            put("page", page)
            put("label", label)
            put("created_at", now())
            put("updated_at", now())
        }
        db.insertOrThrow("bookmarks", null, values)
    }

    suspend fun addHighlight(bookId: String, locator: String, text: String, note: String) = write {
        val time = now()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("book_id", bookId)
            put("locator", locator)
            put("text", text)
            put("note", note)
            put("created_at", time)
            put("updated_at", time)
        }
        db.insertOrThrow("highlights", null, values)
    }

    /** A book's highlights for sync, including removed ones, so their removal can be passed on. */
    suspend fun highlightRecords(bookId: String): List<HighlightRecord> = withContext(serial) {
        db.rawQuery(
            "SELECT id, locator, text, note, created_at, deleted_at FROM highlights WHERE book_id = ?",
            arrayOf(bookId),
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(
                        HighlightRecord(
                            id = rows.getString(0),
                            locator = rows.getString(1),
                            text = rows.getString(2),
                            note = rows.getString(3),
                            createdAt = rows.getLong(4),
                            removed = !rows.isNull(5),
                        ),
                    )
                }
            }
        }
    }

    /**
     * Adds highlights made on other devices, keeping their IDs so every side knows they're the same.
     * One left behind by a removed copy of the book moves to this one. Returns the IDs now here.
     */
    suspend fun addSyncedHighlights(bookId: String, highlights: List<HighlightRecord>): Set<String> {
        val added = HashSet<String>()
        write {
            val liveBooks = state.value.books.mapTo(HashSet()) { it.id }
            for (highlight in highlights) {
                val values = ContentValues().apply {
                    put("id", highlight.id)
                    put("book_id", bookId)
                    put("locator", highlight.locator)
                    put("text", highlight.text)
                    put("note", highlight.note)
                    put("created_at", highlight.createdAt)
                    put("updated_at", now())
                }
                val owner = db.rawQuery("SELECT book_id, deleted_at FROM highlights WHERE id = ?", arrayOf(highlight.id)).use { rows ->
                    if (rows.moveToFirst()) rows.getString(0) to rows.isNull(1) else null
                }
                when {
                    owner == null -> {
                        db.insertOrThrow("highlights", null, values)
                        added += highlight.id
                    }
                    // Kept by a copy of the book that's gone: it belongs to this one now.
                    owner.first != bookId && owner.first !in liveBooks -> {
                        values.putNull("deleted_at")
                        db.update("highlights", values, "id = ?", arrayOf(highlight.id))
                        added += highlight.id
                    }
                }
            }
        }
        return added
    }

    suspend fun updateNote(id: String, note: String) = write {
        val values = ContentValues().apply {
            put("note", note)
            put("updated_at", now())
        }
        db.update("highlights", values, "id = ?", arrayOf(id))
    }

    suspend fun removeHighlight(id: String) = write {
        val time = now()
        db.execSQL(Schema.REMOVE_HIGHLIGHT, arrayOf<Any>(time, time, id))
    }

    suspend fun removeBookmark(id: String) = write {
        val time = now()
        db.execSQL(Schema.REMOVE_BOOKMARK, arrayOf<Any>(time, time, id))
    }

    /** Puts a book in a series, for when a later import shows which series it belongs to. */
    suspend fun assignSeries(id: String, seriesTitle: String, number: Double?) = write {
        val type = state.value.books.firstOrNull { it.id == id }?.type ?: BookType.Book
        val values = ContentValues().apply {
            put("series_id", seriesIdFor(seriesTitle.trim(), type))
            put("series_number", number)
            put("updated_at", now())
        }
        db.update("books", values, "id = ?", arrayOf(id))
    }

    private fun seriesIdFor(title: String, type: BookType): String {
        val key = seriesMatchKey(title, type)
        db.rawQuery(Schema.SELECT_SERIES_BY_KEY, arrayOf(key)).use { rows ->
            if (rows.moveToFirst()) return rows.getString(0)
        }
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", id)
            put("title", title)
            put("match_key", key)
            put("updated_at", now())
        }
        db.insertOrThrow("series", null, values)
        return id
    }

    suspend fun addBook(book: Book, seriesTitle: String?, shelfIds: Collection<String>) = write {
        val seriesId = seriesTitle?.takeIf { it.isNotBlank() }?.let { seriesIdFor(it.trim(), book.type) }
        val shelves = shelfIds.mapNotNull { state.value.shelf(it) }
        val prefs = shelves.fold(book.readerPrefs) { merged, shelf -> merged.overlaidWith(shelf.readerPrefs) }
        val direction = shelves.mapNotNull { it.defaultDirection }.lastOrNull() ?: book.direction
        val values = ContentValues().apply {
            put("id", book.id)
            put("hash", book.hash)
            put("type", book.type.name)
            put("format", book.format)
            put("title", book.title)
            put("author", book.author)
            put("series_id", seriesId)
            put("series_number", book.seriesNumber)
            put("document_uri", book.documentUri)
            put("is_folder", if (book.isFolder) 1 else 0)
            put("page_count", book.pageCount)
            put("cover_path", book.coverPath)
            put("added_at", book.addedAt)
            put("updated_at", book.updatedAt)
            put("in_read_list", if (book.inReadList) 1 else 0)
            put("direction", direction.name)
            put("reader_prefs", writePrefs(prefs))
            if (!book.info.isEmpty) put("info", writeInfo(book.info))
        }
        db.insertOrThrow("books", null, values)
        // Shelves a book starts on are a default, so a removal synced from another device wins.
        shelfIds.forEach { db.execSQL(Schema.UPSERT_SHELF_BOOK, arrayOf<Any>(it, book.id, 0L)) }
    }

    suspend fun updateBookDetails(
        id: String,
        title: String,
        author: String,
        seriesTitle: String,
        seriesNumber: Double?,
        type: BookType,
        direction: ReadDirection,
    ) = write {
        val seriesId = seriesTitle.takeIf { it.isNotBlank() }?.let { seriesIdFor(it.trim(), type) }
        val values = ContentValues().apply {
            put("title", title)
            put("author", author)
            put("series_id", seriesId)
            put("series_number", seriesNumber)
            put("type", type.name)
            put("direction", direction.name)
            put("updated_at", now())
        }
        db.update("books", values, "id = ?", arrayOf(id))
        val time = now()
        db.execSQL(Schema.DELETE_EMPTY_SERIES, arrayOf<Any>(time, time))
    }

    suspend fun setReadList(id: String, inList: Boolean) = write {
        val values = ContentValues().apply {
            put("in_read_list", if (inList) 1 else 0)
            put("updated_at", now())
        }
        db.update("books", values, "id = ?", arrayOf(id))
    }

    suspend fun setBookShelves(bookId: String, shelfIds: Set<String>) = write {
        val time = now()
        val current = state.value.shelfBooks.filterValues { bookId in it }.keys
        (current - shelfIds).forEach { db.execSQL(Schema.REMOVE_SHELF_BOOK, arrayOf<Any>(time, time, it, bookId)) }
        (shelfIds - current).forEach { db.execSQL(Schema.UPSERT_SHELF_BOOK, arrayOf<Any>(it, bookId, time)) }
        state.value.book(bookId)?.let { applyShelfDefaults(it, shelfIds - current) }
    }

    /** Marks a book deleted. The marker stays so that sync can pass the deletion to other devices. */
    suspend fun deleteBook(id: String) = write {
        val time = now()
        val values = ContentValues().apply {
            put("deleted_at", time)
            put("updated_at", time)
        }
        db.update("books", values, "id = ?", arrayOf(id))
        db.execSQL(Schema.REMOVE_BOOK_MEMBERSHIPS, arrayOf<Any>(time, time, id))
        db.execSQL(Schema.DELETE_EMPTY_SERIES, arrayOf<Any>(time, time))
    }

    // Reading history. It isn't part of the library snapshot, so these write without reloading it.

    /** Adds one event to the reading history. */
    suspend fun addEvent(kind: String, book: Book?, readId: String?, startedAt: Long, endedAt: Long?, data: JSONObject) =
        withContext(serial) { insertEvent(kind, book, readId, startedAt, endedAt, data) }

    private fun insertEvent(kind: String, book: Book?, readId: String?, startedAt: Long, endedAt: Long?, data: JSONObject): String {
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", id)
            put("kind", kind)
            put("book_id", book?.id)
            put("book_hash", book?.hash)
            put("read_id", readId)
            put("started_at", startedAt)
            put("ended_at", endedAt)
            put("data", data.toString())
            put("device", DeviceSettings.deviceId)
            put("updated_at", now())
        }
        db.insertOrThrow("events", null, values)
        editCount.value++
        return id
    }

    /** Every event in the reading history, oldest first. */
    suspend fun events(): List<EventRow> = withContext(serial) {
        db.rawQuery(
            "SELECT id, kind, book_hash, read_id, started_at, ended_at, data FROM events " +
                "WHERE deleted_at IS NULL ORDER BY started_at, rowid",
            null,
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(
                        EventRow(
                            id = rows.getString(0),
                            kind = rows.getString(1),
                            bookHash = rows.getString(2),
                            readId = rows.getString(3),
                            startedAt = rows.getLong(4),
                            endedAt = if (rows.isNull(5)) null else rows.getLong(5),
                            data = runCatching { JSONObject(rows.getString(6)) }.getOrElse { JSONObject() },
                        ),
                    )
                }
            }
        }
    }

    /** The reading history, sorted into sessions, reads, ratings, goals and unlocks. */
    suspend fun readingHistory(): ReadingHistory = ReadingHistory.from(events())

    /** The read of this book that's under way, as its ID and start time, or null. */
    private fun openReadWithStart(book: Book): Pair<String, Long>? =
        db.rawQuery(Schema.SELECT_OPEN_READ, arrayOf(book.hash)).use { rows ->
            if (rows.moveToFirst() && !rows.isNull(0)) rows.getString(0) to rows.getLong(1) else null
        }

    private fun openRead(book: Book): String? = openReadWithStart(book)?.first

    private fun hasFinished(book: Book): Boolean =
        db.rawQuery(
            "SELECT 1 FROM events WHERE book_hash = ? AND kind = ? AND deleted_at IS NULL LIMIT 1",
            arrayOf(book.hash, EventKind.READ_FINISHED),
        ).use { it.moveToFirst() }

    /**
     * Starts a read of this book unless one is under way. A book that was already finished only
     * starts again from early on, so a quick look back near the end isn't counted as a reread.
     */
    suspend fun startReadIfNeeded(book: Book, progress: Float, at: Long) = withContext(serial) {
        if (openRead(book) != null) return@withContext
        if (hasFinished(book) && progress >= EventKind.REREAD_BEFORE) return@withContext
        val readId = UUID.randomUUID().toString()
        insertEvent(EventKind.READ_STARTED, book, readId, at, null, JSONObject().put("source", "reader"))
        Unit
    }

    /** Finishes the read under way, if there is one. Returns whether a read was finished. */
    suspend fun finishRead(book: Book, at: Long): Boolean = withContext(serial) {
        val readId = openRead(book) ?: return@withContext false
        insertEvent(EventKind.READ_FINISHED, book, readId, at, null, JSONObject().put("source", "reader"))
        true
    }

    /**
     * Marks a book as read at [at]. A read under way is finished; otherwise a new read starts and
     * finishes at once. [dateUnknown] reads count in totals but not by month or year.
     */
    suspend fun markAsRead(book: Book, requestedAt: Long, dateUnknown: Boolean) = withContext(serial) {
        // A finish can't be in the future, or it would look newer than reading still to come.
        val at = minOf(requestedAt, now())
        val data = JSONObject().put("source", "manual").put("dateUnknown", dateUnknown)
        db.beginTransaction()
        try {
            // A read under way is finished, unless the chosen date is before it began: that's an earlier read.
            val open = openReadWithStart(book)?.takeIf { (_, start) -> !dateUnknown && at >= start }
            val readId = open?.first ?: UUID.randomUUID().toString().also { id ->
                insertEvent(EventKind.READ_STARTED, book, id, at, null, JSONObject(data.toString()))
            }
            insertEvent(EventKind.READ_FINISHED, book, readId, at, null, data)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Removes one read, both its start and its finish. Kept as a deletion so sync can pass it on. */
    suspend fun deleteRead(readId: String) = withContext(serial) {
        val values = ContentValues().apply {
            put("deleted_at", now())
            put("updated_at", now())
        }
        db.update(
            "events",
            values,
            "read_id = ? AND kind IN (?, ?) AND deleted_at IS NULL",
            arrayOf(readId, EventKind.READ_STARTED, EventKind.READ_FINISHED),
        )
        editCount.value++
        Unit
    }

    /** One finished read to add in bulk, such as from a Goodreads export. */
    class ImportedRead(val book: Book?, val at: Long, val data: JSONObject, val rating: JSONObject?)

    /** Adds many finished reads, and their ratings, in one go. */
    suspend fun importReads(reads: List<ImportedRead>) = withContext(serial) {
        db.beginTransaction()
        try {
            val latest = now()
            for (read in reads) {
                val readId = UUID.randomUUID().toString()
                val at = minOf(read.at, latest)
                insertEvent(EventKind.READ_STARTED, read.book, readId, at, null, JSONObject(read.data.toString()))
                insertEvent(EventKind.READ_FINISHED, read.book, readId, at, null, read.data)
                read.rating?.let { insertEvent(EventKind.RATING, read.book, null, at, null, it) }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** One event to add in bulk, such as from an e-reader's stats. */
    class PlannedEvent(val kind: String, val book: Book?, val readId: String?, val startedAt: Long, val endedAt: Long?, val data: JSONObject)

    /**
     * Replaces everything imported before from this e-reader with [events], in one go. The old rows
     * are kept as deletions, so sync passes the replacement on to other devices.
     */
    suspend fun replaceEreaderImport(ereaderId: String, events: List<PlannedEvent>) = withContext(serial) {
        db.beginTransaction()
        try {
            val time = now()
            // Every imported row carries "eink":"<reader ID>" in its data. The ID is letters and digits only.
            db.execSQL(
                "UPDATE events SET deleted_at = ?, updated_at = ? WHERE deleted_at IS NULL AND data LIKE ?",
                arrayOf<Any>(time, time, "%\"${EREADER_SOURCE}\":\"$ereaderId\"%"),
            )
            for (event in events) {
                insertEvent(event.kind, event.book, event.readId, minOf(event.startedAt, time), event.endedAt?.let { minOf(it, time) }, event.data)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        editCount.value++
        Unit
    }

    // Library-folder sync. A count that goes up with every change, so sync knows when to save.
    private val editCount = MutableStateFlow(0L)
    val edits: StateFlow<Long> = editCount

    /** The whole library as a snapshot for the library folder. */
    suspend fun exportSnapshot(device: String, deviceName: String): JSONObject =
        withContext(serial) { SnapshotCodec(db).export(device, deviceName, now()) }

    /** Merges another device's snapshot, then reloads. */
    suspend fun mergeSnapshot(remote: JSONObject): MergeResult = withContext(serial) {
        val result = SnapshotCodec(db).merge(remote)
        if (result.changed > 0) reload()
        result
    }

    /** Returns once every write queued before it is done. */
    suspend fun awaitWrites() = withContext(serial) { }

    /** Saves a reading position. Runs on every page turn, so it patches the snapshot directly. */
    suspend fun savePosition(id: String, position: Int, progress: Float, locator: String? = null, pageCount: Int? = null) =
        withContext(serial) {
            val time = now()
            val values = ContentValues().apply {
                put("position", position)
                // EPUBs pass their Readium position count, which the time left on Home works from.
                pageCount?.let { put("page_count", it) }
                put("progress", progress)
                put("locator", locator)
                // Reading moves last_read_at only, so sync can tell a new page from an edit to the book.
                put("last_read_at", time)
            }
            db.update("books", values, "id = ?", arrayOf(id))
            editCount.value++
            mutableState.update { current ->
                current.copy(
                    books = current.books.map { book ->
                        if (book.id == id) {
                            book.copy(
                                position = position,
                                progress = progress,
                                locator = locator,
                                lastReadAt = time,
                            )
                        } else {
                            book
                        }
                    },
                )
            }
        }

    companion object {
        private const val KEY_SEEDED = "seeded"
        private const val KEY_HOME_THEME = "home_theme"
        private const val KEY_PREFS_GLOBAL = "reader_prefs"
        private const val KEY_PREFS_TYPE = "reader_prefs:"
        private const val KEY_COLOR_SETS = "color_sets"
        private const val KEY_USER_PRESETS = "user_presets"

        @Volatile
        private var instance: LibraryRepository? = null

        fun get(context: Context): LibraryRepository =
            instance ?: synchronized(this) {
                instance ?: LibraryRepository(context).also { instance = it }
            }
    }
}
