package com.tim.reader.library

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.util.UUID

enum class TwoPageMode(val label: String) {
    Auto("In landscape"),
    Always("Always"),
    Never("Never"),
}

/** Which edge a camera sits on, for keeping text clear of it. */
enum class CameraEdge(val label: String) {
    Auto("Auto"),
    Top("Top"),
    Sides("Sides"),
    Bottom("Bottom"),
}

/** Where Read-Along puts Quartz Lore's player around the page. */
enum class PlayerPlace(val label: String) {
    Top("Top"),
    Bottom("Bottom"),
    Left("Left"),
    Right("Right"),
}

/** How Read-Along starts out: in the audiobook's colors, with a black player, or all dark. */
enum class PlayerDark(val label: String) {
    Off("In the audiobook's colors"),
    Player("Black player"),
    Full("Black player and dark page"),
}

/** Settings for this device only, which are not synced between devices. */
object DeviceSettings {
    private const val KEY_SPLIT_VIEW = "split_view"
    private const val KEY_TWO_PAGE = "two_page"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_SHOW_TIME_LEFT = "show_time_left"
    private const val KEY_HOME_GOALS = "home_goals"
    private const val KEY_REMINDER_ON = "reminder_on"
    private const val KEY_SYNC_FOLDER = "sync_folder"
    private const val KEY_AUTO_ADD = "auto_add"
    private const val KEY_SORT_IMPORT = "sort_import"
    private const val KEY_REMINDER_MINUTES = "reminder_minutes"
    private const val KEY_CAMERA_GAP = "camera_gap"
    private const val KEY_GOOGLE_BOOKS = "google_books_key"
    private const val KEY_COMIC_VINE = "comic_vine_key"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_EREADER_ADDRESS = "ereader_address"
    const val DEFAULT_EREADER_ADDRESS = "http://quartzink.local/"
    private const val KEY_LIBRARY_SORT = "library_sort"
    private const val KEY_LIBRARY_GROUP = "library_group"
    private const val KEY_HOME_SECTIONS = "home_sections"
    private const val KEY_CHART_SUNDAY = "chart_week_sunday"
    private const val KEY_BOOK_POPUP = "book_popup"
    private const val KEY_PLAYER_PHONE = "player_place_phone"
    private const val KEY_PLAYER_WIDE = "player_place_wide"
    private const val KEY_PLAYER_DARK = "player_dark"
    private const val PREFIX_BOOKS_PER_ROW = "books_per_row:"
    private const val PREFIX_CAMERA_GAP = "camera_gap:"
    private const val PREFIX_CAMERA_EDGE = "camera_edge:"
    private var preferences: SharedPreferences? = null
    private val rows = mutableStateMapOf<String, Int>()

    /** A random name for this device, so history synced from several devices can tell them apart. */
    var deviceId = "unknown"
        private set

    var splitView by mutableStateOf(true)
        private set

    /** One tap on a cover shows the book's details first, and a second opens it. */
    var bookPopup by mutableStateOf(true)
        private set

    var twoPage by mutableStateOf(TwoPageMode.Auto)
        private set

    /** Read-Along's player on a phone held upright or sideways: top or bottom. */
    var playerOnPhone by mutableStateOf(PlayerPlace.Bottom)
        private set

    /** Read-Along's player on a tablet or an unfolded phone, where it can also go down a side. */
    var playerOnWide by mutableStateOf(PlayerPlace.Right)
        private set

    var playerDark by mutableStateOf(PlayerDark.Off)
        private set

    var keepScreenOn by mutableStateOf(true)
        private set

    /** Keeps the time left in a corner while reading, not just with the controls. */
    var showTimeLeft by mutableStateOf(false)
        private set

    /** How the Library page sorts, by a SortOrder name, and whether it groups series. */
    var librarySort by mutableStateOf("FileName")
        private set
    var libraryGroup by mutableStateOf(false)
        private set

    /** Home's sections in order, by key. Null until the reader changes them, so the default can follow goals. */
    var homeSections by mutableStateOf<List<String>?>(null)
        private set

    /** The finished-by-weekday chart starts on Sunday instead of Monday. */
    var chartStartsSunday by mutableStateOf(false)
        private set

    /** Shows goal rings on Home. */
    var homeGoals by mutableStateOf(false)
        private set

    fun updateShowTimeLeft(enabled: Boolean) {
        showTimeLeft = enabled
        preferences?.edit { putBoolean(KEY_SHOW_TIME_LEFT, enabled) }
    }

    /** Adds new files found in the type folders, such as books synced from another device. */
    var autoAdd by mutableStateOf(true)
        private set

    /** Sorts books dropped in the Import folder. Only one synced device should do this. */
    var sortImport by mutableStateOf(false)
        private set

    fun updateAutoAdd(enabled: Boolean) {
        autoAdd = enabled
        preferences?.edit { putBoolean(KEY_AUTO_ADD, enabled) }
    }

    fun updateSortImport(enabled: Boolean) {
        sortImport = enabled
        preferences?.edit { putBoolean(KEY_SORT_IMPORT, enabled) }
    }

    /** Keeps the library's data in the library folder, for backup and folder sync. */
    var syncFolder by mutableStateOf(true)
        private set

    fun updateSyncFolder(enabled: Boolean) {
        syncFolder = enabled
        preferences?.edit { putBoolean(KEY_SYNC_FOLDER, enabled) }
    }

    /** The evening reminder, and its time as minutes after midnight. */
    var reminderOn by mutableStateOf(false)
        private set
    var reminderMinutes by mutableStateOf(20 * 60)
        private set

    fun updateReminder(enabled: Boolean, minutes: Int = reminderMinutes) {
        reminderOn = enabled
        reminderMinutes = minutes.coerceIn(0, 24 * 60 - 1)
        preferences?.edit {
            putBoolean(KEY_REMINDER_ON, enabled)
            putInt(KEY_REMINDER_MINUTES, reminderMinutes)
        }
    }

    fun updateHomeGoals(enabled: Boolean) {
        homeGoals = enabled
        preferences?.edit { putBoolean(KEY_HOME_GOALS, enabled) }
    }

    /** Extra space in dp, for a camera in the screen that Android doesn't report. */
    var cameraGap by mutableStateOf(0)
        private set

    /** Optional keys for online lookups. They stay on this device. */
    var googleBooksKey by mutableStateOf("")
        private set

    var comicVineKey by mutableStateOf("")
        private set

    fun updateLookupKeys(googleBooks: String, comicVine: String) {
        googleBooksKey = googleBooks.trim()
        comicVineKey = comicVine.trim()
        preferences?.edit {
            putString(KEY_GOOGLE_BOOKS, googleBooksKey)
            putString(KEY_COMIC_VINE, comicVineKey)
        }
    }

    /** The address an e-reader's File Transfer page showed last time stats were imported from it. */
    var ereaderAddress by mutableStateOf("")
        private set

    fun updateEreaderAddress(address: String) {
        ereaderAddress = address.trim()
        preferences?.edit { putString(KEY_EREADER_ADDRESS, ereaderAddress) }
    }

    /** Loads settings unless the app already has, for work that runs without the app open. */
    fun ensureLoaded(context: Context) {
        if (preferences == null) load(context)
    }

    fun load(context: Context) {
        val saved = context.applicationContext.getSharedPreferences("device", Context.MODE_PRIVATE)
        preferences = saved
        deviceId = saved.getString(KEY_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also { id -> saved.edit { putString(KEY_DEVICE_ID, id) } }
        splitView = saved.getBoolean(KEY_SPLIT_VIEW, true)
        bookPopup = saved.getBoolean(KEY_BOOK_POPUP, true)
        playerOnPhone = PlayerPlace.entries.firstOrNull { it.name == saved.getString(KEY_PLAYER_PHONE, null) }
            ?.takeIf { it == PlayerPlace.Top || it == PlayerPlace.Bottom } ?: PlayerPlace.Bottom
        playerOnWide = PlayerPlace.entries.firstOrNull { it.name == saved.getString(KEY_PLAYER_WIDE, null) } ?: PlayerPlace.Right
        playerDark = PlayerDark.entries.firstOrNull { it.name == saved.getString(KEY_PLAYER_DARK, null) } ?: PlayerDark.Off
        twoPage = TwoPageMode.entries.firstOrNull { it.name == saved.getString(KEY_TWO_PAGE, null) } ?: TwoPageMode.Auto
        keepScreenOn = saved.getBoolean(KEY_KEEP_SCREEN_ON, true)
        showTimeLeft = saved.getBoolean(KEY_SHOW_TIME_LEFT, false)
        homeGoals = saved.getBoolean(KEY_HOME_GOALS, false)
        librarySort = saved.getString(KEY_LIBRARY_SORT, null) ?: "FileName"
        libraryGroup = saved.getBoolean(KEY_LIBRARY_GROUP, false)
        homeSections = saved.getString(KEY_HOME_SECTIONS, null)?.split(',')?.filter { it.isNotBlank() }
        chartStartsSunday = saved.getBoolean(
            KEY_CHART_SUNDAY,
            java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek == java.time.DayOfWeek.SUNDAY,
        )
        reminderOn = saved.getBoolean(KEY_REMINDER_ON, false)
        syncFolder = saved.getBoolean(KEY_SYNC_FOLDER, true)
        autoAdd = saved.getBoolean(KEY_AUTO_ADD, true)
        sortImport = saved.getBoolean(KEY_SORT_IMPORT, false)
        reminderMinutes = saved.getInt(KEY_REMINDER_MINUTES, 20 * 60).coerceIn(0, 24 * 60 - 1)
        cameraGap = saved.getInt(KEY_CAMERA_GAP, 0)
        googleBooksKey = saved.getString(KEY_GOOGLE_BOOKS, null).orEmpty()
        comicVineKey = saved.getString(KEY_COMIC_VINE, null).orEmpty()
        // QuartzInk answers to quartzink.local (it used to be crosspoint.local), so an
        // empty or old address points at the new name.
        ereaderAddress = saved.getString(KEY_EREADER_ADDRESS, null).orEmpty()
            .replace("crosspoint.local", "quartzink.local", ignoreCase = true)
            .ifBlank { DEFAULT_EREADER_ADDRESS }
        rows.clear()
        saved.all.forEach { (key, value) ->
            if (key.startsWith(PREFIX_BOOKS_PER_ROW) && value is Int) {
                rows[key.removePrefix(PREFIX_BOOKS_PER_ROW)] = value
            }
            if (key.startsWith(PREFIX_CAMERA_GAP) && value is Int) cameraGaps[key.removePrefix(PREFIX_CAMERA_GAP)] = value
            if (key.startsWith(PREFIX_CAMERA_EDGE) && value is String) {
                CameraEdge.entries.firstOrNull { it.name == value }?.let { cameraEdges[key.removePrefix(PREFIX_CAMERA_EDGE)] = it }
            }
        }
    }

    /** The chosen number of books across, or null to fit the screen automatically. */
    fun booksPerRow(key: String): Int? = rows[key]

    fun updateBooksPerRow(key: String, count: Int?) {
        if (count == null) rows.remove(key) else rows[key] = count
        preferences?.edit {
            if (count == null) remove(PREFIX_BOOKS_PER_ROW + key) else putInt(PREFIX_BOOKS_PER_ROW + key, count)
        }
    }

    // A folding phone has two screens, and a camera moves edges when the screen turns, so the camera
    // gap is kept for each screen size and orientation. Keys look like "large:landscape".
    private val cameraGaps = mutableStateMapOf<String, Int>()
    private val cameraEdges = mutableStateMapOf<String, CameraEdge>()

    /** The camera gap for this screen and orientation, falling back to the one set before there were several. */
    fun cameraGap(key: String): Int = cameraGaps[key] ?: cameraGap

    fun cameraEdge(key: String): CameraEdge = cameraEdges[key] ?: CameraEdge.Auto

    fun updateCameraGap(key: String, dp: Int) {
        cameraGaps[key] = dp
        preferences?.edit { putInt(PREFIX_CAMERA_GAP + key, dp) }
    }

    fun updateCameraEdge(key: String, edge: CameraEdge) {
        cameraEdges[key] = edge
        preferences?.edit { putString(PREFIX_CAMERA_EDGE + key, edge.name) }
    }

    /** Names the screen being used: the big or small one, held upright or sideways. */
    fun screenKey(smallestWidthDp: Int, landscape: Boolean) =
        "${if (smallestWidthDp >= 600) "large" else "small"}:${if (landscape) "landscape" else "portrait"}"

    fun updateTwoPage(mode: TwoPageMode) {
        twoPage = mode
        preferences?.edit { putString(KEY_TWO_PAGE, mode.name) }
    }

    fun updateKeepScreenOn(enabled: Boolean) {
        keepScreenOn = enabled
        preferences?.edit { putBoolean(KEY_KEEP_SCREEN_ON, enabled) }
    }

    fun updateLibrarySort(sort: String, group: Boolean) {
        librarySort = sort
        libraryGroup = group
        preferences?.edit {
            putString(KEY_LIBRARY_SORT, sort)
            putBoolean(KEY_LIBRARY_GROUP, group)
        }
    }

    fun updateHomeSections(sections: List<String>) {
        homeSections = sections
        preferences?.edit { putString(KEY_HOME_SECTIONS, sections.joinToString(",")) }
    }

    fun updateChartStartsSunday(sunday: Boolean) {
        chartStartsSunday = sunday
        preferences?.edit { putBoolean(KEY_CHART_SUNDAY, sunday) }
    }

    fun updatePlayerOnPhone(place: PlayerPlace) {
        if (place != PlayerPlace.Top && place != PlayerPlace.Bottom) return
        playerOnPhone = place
        preferences?.edit { putString(KEY_PLAYER_PHONE, place.name) }
    }

    fun updatePlayerOnWide(place: PlayerPlace) {
        playerOnWide = place
        preferences?.edit { putString(KEY_PLAYER_WIDE, place.name) }
    }

    fun updatePlayerDark(dark: PlayerDark) {
        playerDark = dark
        preferences?.edit { putString(KEY_PLAYER_DARK, dark.name) }
    }

    fun updateBookPopup(enabled: Boolean) {
        bookPopup = enabled
        preferences?.edit { putBoolean(KEY_BOOK_POPUP, enabled) }
    }

    fun updateSplitView(enabled: Boolean) {
        splitView = enabled
        preferences?.edit { putBoolean(KEY_SPLIT_VIEW, enabled) }
    }
}
