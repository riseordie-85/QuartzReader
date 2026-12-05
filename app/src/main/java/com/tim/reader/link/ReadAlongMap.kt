package com.tim.reader.link

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.tim.reader.data.Book
import com.tim.reader.library.LibraryFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * A Read-Along map, made by Quartz Calibrator on a computer: when each sentence of the book is
 * said in the audiobook. Places in the book are counted the way Follow counts them, over a
 * chapter file's text one node after another (script, style and whitespace-only nodes left
 * out), in JavaScript's characters.
 */
class ReadAlongMap private constructor(
    val title: String,
    /** Chapter files, as paths in the EPUB. */
    private val chapters: List<String>,
    /** Audio files, by name, in the order Lore plays them. */
    private val audio: List<String>,
    val sentences: List<Sentence>,
) {
    /** One sentence: its chapter file, where it starts and ends in that file's text, and when it starts. */
    class Sentence(val chapter: Int, val start: Int, val end: Int, val file: Int, val ms: Long)

    // Per audio file, its sentences in the order they're said; per chapter file, in reading order.
    private val byFile: Map<Int, List<Sentence>> = sentences.groupBy { it.file }.mapValues { (_, list) -> list.sortedBy { it.ms } }
    private val byChapter: Map<Int, List<Sentence>> = sentences.groupBy { it.chapter }.mapValues { (_, list) -> list.sortedBy { it.start } }

    /** The audio file with this name, or null when the map doesn't know it. */
    fun fileIndex(name: String?): Int? {
        if (name == null) return null
        val i = audio.indexOfFirst { it.equals(name, ignoreCase = true) }
        return i.takeIf { it >= 0 }
    }

    /** The chapter file the reader has open, found by its path in the EPUB. */
    fun chapterIndex(href: String): Int? {
        val path = Uri.decode(href).substringBefore('#').trimStart('/')
        val exact = chapters.indexOf(path)
        if (exact >= 0) return exact
        // Readium and the EPUB can disagree on a leading folder; the end of the path settles it.
        return chapters.indexOfFirst { it.endsWith("/$path") || path.endsWith("/$it") }.takeIf { it >= 0 }
    }

    fun href(chapter: Int): String? = chapters.getOrNull(chapter)

    /**
     * What's being said at [ms] into audio file [file]: the sentence, and how far through it the
     * narration is (0 to 1, from when it starts to when the next one does).
     */
    fun at(file: Int, ms: Long): Pair<Sentence, Double>? {
        val list = byFile[file] ?: return null
        var lo = 0
        var hi = list.size - 1
        if (hi < 0 || ms < list[0].ms) return null
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (list[mid].ms <= ms) lo = mid else hi = mid - 1
        }
        val sentence = list[lo]
        val next = list.getOrNull(lo + 1)
        // The last sentence of a file, or one before a long gap, gets about as long as its words take.
        val ends = next?.ms?.takeIf { it - sentence.ms < 60_000 } ?: (sentence.ms + (sentence.end - sentence.start) * 65L)
        val through = ((ms - sentence.ms).toDouble() / (ends - sentence.ms).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        return sentence to through
    }

    /** The sentence at a place in a chapter file, for "Listen from here". */
    fun sentenceAt(chapter: Int, offset: Int): Sentence? =
        byChapter[chapter]?.lastOrNull { it.start <= offset } ?: byChapter[chapter]?.firstOrNull()

    fun audioName(file: Int): String? = audio.getOrNull(file)

    companion object {
        const val SUFFIX = ".readalong.json"

        fun parse(text: String): ReadAlongMap? = runCatching {
            val root = JSONObject(text)
            if (root.optString("format") != "quartz-readalong" || root.optInt("version") > 1) return null
            val chapters = root.getJSONArray("chapters").let { a -> List(a.length()) { a.getString(it) } }
            val audio = root.getJSONArray("audio").let { a -> List(a.length()) { a.getJSONObject(it).getString("name") } }
            val fields = root.getJSONArray("sentence_fields").let { a -> List(a.length()) { a.getString(it) } }
            fun at(name: String) = fields.indexOf(name).also { require(it >= 0) { "No $name in the map" } }
            val ci = at("chapter")
            val si = at("start")
            val ei = at("end")
            val fi = at("file")
            val mi = at("ms")
            val rows = root.getJSONArray("sentences")
            val sentences = List(rows.length()) { r ->
                val row = rows.getJSONArray(r)
                Sentence(row.getInt(ci), row.getInt(si), row.getInt(ei), row.getInt(fi), row.getLong(mi))
            }
            ReadAlongMap(root.optJSONObject("book")?.optString("title").orEmpty(), chapters, audio, sentences)
        }.getOrNull()

        /** The map, or why there isn't one, in words for the reader. */
        class Lookup(val map: ReadAlongMap?, val note: String)

        /**
         * The map for [book]: a .readalong.json beside it in the library folder (kept in the app
         * too, so it still works if the folder can't be reached), or the copy kept before.
         */
        suspend fun find(context: Context, book: Book): Lookup = withContext(Dispatchers.IO) {
            val kept = File(context.filesDir, "readalong/${book.id}.json")
            val (beside, note) = runCatching { besideBook(context, book) }
                .getOrElse { null to "Couldn't look in the book's folder (${it.javaClass.simpleName})" }
            if (beside != null) {
                val map = parse(beside) ?: return@withContext Lookup(null, "The Read-Along map beside this book couldn't be read")
                kept.parentFile?.mkdirs()
                val partial = File(kept.path + ".tmp")
                partial.writeText(beside)
                partial.renameTo(kept)
                return@withContext Lookup(map, "Following sentence by sentence")
            }
            kept.takeIf { it.exists() }?.let { parse(it.readText()) }?.let { return@withContext Lookup(it, "Following sentence by sentence") }
            Lookup(null, note)
        }

        private fun besideBook(context: Context, book: Book): Pair<String?, String> {
            val folder = LibraryFolder.get(context)
            val tree = folder.treeUri ?: return null to "No library folder"
            val documentId = DocumentsContract.getDocumentId(Uri.parse(book.documentUri))
            val parent = documentId.substringBeforeLast('/', "").ifEmpty { return null to "Couldn't tell which folder this book is in" }
            val place = parent.substringAfter(':').substringAfterLast('/').ifEmpty { parent }
            val maps = folder.children(tree, parent).filter { !it.isFolder && it.name.endsWith(SUFFIX, ignoreCase = true) }
            if (maps.isEmpty()) return null to "No Read-Along map in this book's folder ($place)"
            fun read(id: String) = context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))
                ?.use { it.readBytes().decodeToString() }
            // The one named after the book's file, or the one made for this title, or the only one there.
            val base = book.fileName.substringBeforeLast('.')
            maps.firstOrNull { it.name.equals(base + SUFFIX, ignoreCase = true) }?.let { return read(it.documentId) to "" }
            for (candidate in maps) {
                val text = read(candidate.documentId) ?: continue
                val title = parse(text)?.title ?: continue
                if (QuartzLink.mainTitle(title) == QuartzLink.mainTitle(book.title)) return text to ""
            }
            if (maps.size == 1) return read(maps[0].documentId) to ""
            return null to "None of the Read-Along maps in $place is for this book"
        }
    }
}
