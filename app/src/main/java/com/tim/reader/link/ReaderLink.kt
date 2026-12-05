package com.tim.reader.link

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.tim.reader.data.Book
import com.tim.reader.data.LibraryRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions

/** Where each chapter of an EPUB starts, saved when it's opened so Quartz Lore can line up with it. */
object EpubChapters {
    private fun file(context: Context, bookId: String) = File(context.filesDir, "link/$bookId.json")

    private fun flatten(links: List<Link>): List<Link> = links.flatMap { listOf(it) + flatten(it.children) }

    /** Works out the chapters from the open book and keeps them for the link. */
    suspend fun save(context: Context, bookId: String, publication: Publication) {
        val positions = publication.positions()
        val chapters = withContext(Dispatchers.Default) {
            val firstAt = HashMap<String, Double>()
            positions.forEach { located ->
                val progression = located.locations.totalProgression ?: return@forEach
                firstAt.putIfAbsent(located.href.toString().substringBefore('#'), progression)
            }
            flatten(publication.tableOfContents)
                .mapNotNull { link -> firstAt[link.url().toString().substringBefore('#')]?.let { LinkChapter(link.title.orEmpty(), it) } }
                .distinctBy { it.start }
                .sortedBy { it.start }
        }
        withContext(Dispatchers.IO) {
            val target = file(context, bookId)
            target.parentFile?.mkdirs()
            // Written beside it and swapped in, so Lore never reads half a file.
            val temporary = File(target.path + ".tmp")
            temporary.writeText(JSONArray().apply { chapters.forEach { put(JSONArray().put(it.title).put(it.start)) } }.toString())
            temporary.renameTo(target)
        }
    }

    fun load(context: Context, bookId: String): List<LinkChapter> = runCatching {
        val a = JSONArray(file(context, bookId).readText())
        List(a.length()) { i -> a.getJSONArray(i).let { LinkChapter(it.getString(0), it.getDouble(1)) } }
    }.getOrDefault(emptyList())
}

/** Answers to "is this the same book?", kept on this phone only. */
object LinkAnswers {
    private fun prefs(context: Context) = context.getSharedPreferences("quartz_link", Context.MODE_PRIVATE)

    /** True when linked, false when it was turned down, null when never asked. */
    fun answer(context: Context, localId: String, otherId: String): Boolean? =
        prefs(context).getString(localId + "|" + otherId, null)?.let { it == "yes" }

    fun remember(context: Context, localId: String, otherId: String, same: Boolean) {
        prefs(context).edit().putString(localId + "|" + otherId, if (same) "yes" else "no").apply()
    }
}

/** This app's EPUBs as Quartz Lore sees them. Only apps signed with the same key can ask. */
class ReaderLinkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val context = requireNotNull(context)
        if (!QuartzLink.trusted(context)) return QuartzLink.cursor(emptyList())
        val repository = LibraryRepository.get(context)
        val books = runBlocking {
            if (repository.state.value.books.isEmpty()) repository.load()
            repository.state.value.books
        }
        return QuartzLink.cursor(books.filter { it.format.equals("EPUB", ignoreCase = true) }.map { it.link(context) })
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

fun Book.link(context: Context) = LinkedBook(
    id = id,
    title = title,
    author = author,
    chapters = EpubChapters.load(context, id),
    length = 1.0,
    place = progress.toDouble(),
    placedAt = lastReadAt ?: 0L,
    finished = progress >= 0.995f,
)
