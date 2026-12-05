package com.tim.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.graphics.Outline
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.os.SystemClock
import android.view.animation.PathInterpolator
import com.tim.reader.link.LinkChapter
import com.tim.reader.link.ReadAlongMap
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlin.math.floor
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tim.reader.library.PlayerDark
import com.tim.reader.library.PlayerPlace
import com.tim.reader.link.LorePlayer
import com.tim.reader.ui.PlayerColors
import com.tim.reader.ui.ReadAlongButton
import com.tim.reader.ui.ReadAlongPlayer
import com.tim.reader.ui.playerFrame
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import org.readium.r2.shared.publication.services.locateProgression
import kotlinx.coroutines.withContext
import com.tim.reader.data.Book
import com.tim.reader.link.QuartzLink
import com.tim.reader.link.Match
import com.tim.reader.link.LinkedBook
import com.tim.reader.link.LinkAnswers
import com.tim.reader.link.EpubChapters
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import com.tim.reader.data.LibraryRepository
import com.tim.reader.stats.ReadingTracker
import com.tim.reader.sync.ClippingSync
import com.tim.reader.sync.CrossPointSettings
import com.tim.reader.sync.EpubHighlightBook
import com.tim.reader.sync.PrefsClipMemory
import com.tim.reader.sync.EpubSync
import com.tim.reader.sync.ProgressSync
import com.tim.reader.ui.SyncOfferDialog
import com.tim.reader.theme.BookFonts
import com.tim.reader.data.ReadDirection
import com.tim.reader.data.ReaderLook
import com.tim.reader.library.CameraEdge
import com.tim.reader.library.DeviceSettings
import com.tim.reader.library.LibrarySync
import com.tim.reader.reader.epubPreferences
import com.tim.reader.ui.EpubControls
import com.tim.reader.ui.showsTwoPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.util.AbsoluteUrl

/**
 * For Follow: finds the word a share of the way through the chapter's text, and answers with the
 * page it's on and the page showing, as "word page,showing page". Pages are screens of columns.
 */
private const val TEXT_PAGES = """(function(f){
var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null),nodes=[],total=0,n;
while((n=w.nextNode())){var p=n.parentElement;if(!p||/^(script|style)${'$'}/i.test(p.tagName)||!n.nodeValue.trim())continue;nodes.push([n,total]);total+=n.nodeValue.length;}
var pw=window.innerWidth,shown=Math.round(window.scrollX/pw);
if(!total||!pw)return '-1,'+shown;
var want=Math.min(total-1,f*total),lo=0,hi=nodes.length-1;
while(lo<hi){var m=(lo+hi+1)>>1;if(nodes[m][1]<=want)lo=m;else hi=m-1;}
var node=nodes[lo][0],off=Math.max(0,Math.min(node.nodeValue.length-1,Math.floor(want-nodes[lo][1])));
var r=document.createRange();r.setStart(node,off);r.setEnd(node,off+1);
var rects=r.getClientRects(),rect=rects.length?rects[0]:node.parentElement.getBoundingClientRect();
return Math.floor((rect.left+window.scrollX)/pw)+','+shown;
})(FRACTION)"""

/**
 * For Read-Along with a map: highlights the sentence being read (START to END in the chapter's
 * text) and answers "page of the word being read,page showing,share of the file one screen
 * shows". Counts text the same way as above and as Calibrator. The highlight uses the CSS
 * Custom Highlight API, which marks text without changing the page.
 */
private const val MAP_PAGES = """(function(s,e,at,color,scroll){
var q=window.__qzRA;
if(!q){q=window.__qzRA={};
q.nodes=function(){if(q.list)return q.list;var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null),l=[],t=0,n;
while((n=w.nextNode())){var p=n.parentElement;if(!p||/^(script|style)${'$'}/i.test(p.tagName)||!n.nodeValue.trim())continue;l.push([n,t]);t+=n.nodeValue.length;}q.list=l;return l;};
q.find=function(o,end){var l=q.nodes(),lo=0,hi=l.length-1;if(hi<0)return null;while(lo<hi){var m=(lo+hi+1)>>1;if(l[m][1]<=o)lo=m;else hi=m-1;}if(end&&lo>0&&l[lo][1]===o)lo--;var n=l[lo][0];return [n,Math.max(0,Math.min(n.nodeValue.length,o-l[lo][1]))];};
q.style=document.createElement('style');(document.head||document.documentElement).appendChild(q.style);}
var se=document.scrollingElement,pw=window.innerWidth,span=pw/Math.max(se.scrollWidth,1),shown=Math.round(window.scrollX/pw);
var a=q.find(s),b=q.find(e,1),c=q.find(at);if(!a||!b||!c)return '-1,'+shown+','+span;
if(window.CSS&&CSS.highlights&&window.Highlight){var r=document.createRange();r.setStart(a[0],a[1]);r.setEnd(b[0],b[1]);
CSS.highlights.set('qz-readalong',new Highlight(r));q.style.textContent='::highlight(qz-readalong){background-color:'+color+';}';}
var off=Math.max(0,Math.min(c[1],c[0].nodeValue.length-1)),cr=document.createRange();cr.setStart(c[0],off);cr.setEnd(c[0],off+1);
var rs=cr.getClientRects(),rect=rs.length?rs[0]:c[0].parentElement.getBoundingClientRect();
if(scroll){var h=window.innerHeight;if(rect.top<h*0.08||rect.bottom>h*0.85){se.scrollTop+=rect.top-h*0.2;return 'scrolled';}return 'still';}
return Math.floor((rect.left+window.scrollX)/pw)+','+shown+','+span;
})(START,END,AT,'COLOR',SCROLL)"""

/** Clears Read-Along's highlight. */
private const val MAP_CLEAR = "(function(){if(window.CSS&&CSS.highlights)CSS.highlights.delete('qz-readalong');})()"

/** Where the selection starts, counted the same way, or -1. */
private const val SELECTION_OFFSET = """(function(){var q=window.__qzRA,sel=window.getSelection();if(!q||!sel||!sel.rangeCount)return -1;
var r=sel.getRangeAt(0),node=r.startContainer,l=q.nodes();
if(node.nodeType!==3){var w=document.createTreeWalker(node,NodeFilter.SHOW_TEXT,null);node=w.nextNode()||node;}
for(var i=0;i<l.length;i++){if(l[i][0]===node)return l[i][1]+(node===r.startContainer?r.startOffset:0);}return -1;})()"""

/** The text reader: Readium draws the book, and floating Compose controls sit over it. */
private const val MENU_COPY = 1
private const val MENU_LISTEN = 2
private const val SPOT_DELAY_MS = 700L

@OptIn(ExperimentalReadiumApi::class)
class EpubActivity : AppCompatActivity(), EpubNavigatorFragment.Listener {
    private var opened: Publication? = null
    private var navigator: EpubNavigatorFragment? = null
    private var controls by mutableStateOf(false)
    private var selecting by mutableStateOf(false)
    private var selectionMode: ActionMode? = null
    private var animatedTurns = true
    private var pageContainer: FragmentContainerView? = null
    private var cutout = Insets.NONE
    private var outerMargin = 0
    private var verticalMargin = 0
    private var cameraGap = 0
    private var cameraEdge = CameraEdge.Auto
    private var progressSync: ProgressSync? = null
    private var epubSync: EpubSync? = null
    private var clippingSync: ClippingSync? = null
    /** The latest highlight sync, which the book stays open for. */
    private var clippingJob: Job? = null

    /** A question from the link with Quartz Lore: is this the same book, or go to where it's at? */
    private sealed interface LinkOffer {
        data class Same(val other: LinkedBook) : LinkOffer
        data class Jump(val chapter: String?, val progression: Double) : LinkOffer
    }

    private var linkOffer by mutableStateOf<LinkOffer?>(null)

    /** This book's audiobook in Quartz Lore, once the two are linked. */
    private var loreBook by mutableStateOf<LinkedBook?>(null)

    /** Read-Along: Quartz Lore's player beside the page. */
    private var readingAlong by mutableStateOf(false)
    private var playerDark by mutableStateOf(PlayerDark.Off)
    private var lorePlayer: LorePlayer? = null

    /** Where the page sits while reading along, in pixels, or null when it fills the screen. */
    private var cardRect: Rect? = null
    /** The same in dp, for laying out columns to the page rather than the screen. */
    private var cardSizeDp by mutableStateOf<IntSize?>(null)
    /** How far the page's foot is from the bottom of the screen, while reading along. */
    private var belowCardDp by mutableStateOf(0)

    /** A start sent to Lore that hasn't been answered yet, sent again if the reader was left first. */
    private var pendingStart: Pair<String, Long>? = null

    /** Follow: while Lore plays, the page keeps up with it, until the reader turns away on their own. */
    private var following by mutableStateOf(true)
    /** This book's chapters as the link sees them, loaded when reading along starts. */
    private var myChapters: List<LinkChapter> = emptyList()

    /**
     * Finds this book's audiobook in Quartz Lore. A clear match links on its own and a doubtful
     * one asks first. When Lore has been listened to since this book was last read, it offers
     * to go to the same place.
     */
    private fun checkLore(book: Book, publication: Publication, saveChapters: Boolean = true) {
        val readAt = book.lastReadAt ?: 0L
        readBefore = readAt
        lifecycleScope.launch {
            if (saveChapters) runCatching { EpubChapters.save(this@EpubActivity, book.id, publication) }
            val others = withContext(Dispatchers.IO) { QuartzLink.read(this@EpubActivity, QuartzLink.LORE) }
            val (other, match) = QuartzLink.find(book.title, book.author, others) ?: run {
                // Lore was removed, or the audiobook was. Reading along, keep what's showing.
                if (!readingAlong) loreBook = null
                return@launch
            }
            when (LinkAnswers.answer(this@EpubActivity, book.id, other.id) ?: if (match == Match.Clear) true else null) {
                null -> linkOffer = LinkOffer.Same(other)
                true -> {
                    loreBook = other
                    offerJump(book.id, other, readAt)
                }
                false -> Unit
            }
        }
    }

    private fun offerJump(bookId: String, other: LinkedBook, readAt: Long) {
        // Reading along, the audio is already where it should be.
        if (readingAlong) return
        if (other.finished || other.placedAt <= readAt || other.place <= 0.0 || other.length <= 0.0) return
        val mine = EpubChapters.load(this, bookId)
        val target = QuartzLink.translate(other.chapters, other.length, other.place, mine, 1.0)
        val here = navigatorOrNull()?.currentLocator?.value?.locations?.totalProgression ?: 0.0
        // Only when Lore is ahead, by more than the page this one lands on.
        if (target - here <= 0.003) return
        linkOffer = LinkOffer.Jump(QuartzLink.chapterAt(other.chapters, other.place)?.title?.takeIf { it.isNotBlank() }, target)
    }

    private fun navigatorOrNull(): EpubNavigatorFragment? =
        supportFragmentManager.findFragmentById(R.id.navigator_container) as? EpubNavigatorFragment

    @Composable
    private fun LinkDialogs() {
        when (val offer = linkOffer) {
            is LinkOffer.Same -> AlertDialog(
                onDismissRequest = { linkOffer = null },
                properties = DialogProperties(dismissOnClickOutside = false),
                title = { Text("Same book?") },
                text = {
                    Text("\u201c${offer.other.title}\u201d${offer.other.author.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()} in Quartz Lore looks like this book. Keep the two in step?")
                },
                confirmButton = {
                    TextButton({
                        val bookId = OpenEpub.bookId
                        linkOffer = null
                        if (bookId != null) {
                            LinkAnswers.remember(this, bookId, offer.other.id, true)
                            loreBook = offer.other
                            offerJump(bookId, offer.other, readBefore)
                        }
                    }) { Text("Same book") }
                },
                dismissButton = {
                    TextButton({
                        OpenEpub.bookId?.let { LinkAnswers.remember(this, it, offer.other.id, false) }
                        linkOffer = null
                    }) { Text("Not the same") }
                },
            )
            is LinkOffer.Jump -> AlertDialog(
                onDismissRequest = { linkOffer = null },
                properties = DialogProperties(dismissOnClickOutside = false),
                title = { Text("Go to where you're listening?") },
                text = { Text("Quartz Lore is further along" + (offer.chapter?.let { ", in $it." } ?: ".")) },
                confirmButton = {
                    TextButton({
                        linkOffer = null
                        val publication = opened ?: return@TextButton
                        lifecycleScope.launch {
                            publication.locateProgression(offer.progression)?.let { navigatorOrNull()?.go(it) }
                        }
                    }) { Text("Go there") }
                },
                dismissButton = { TextButton({ linkOffer = null }) { Text("Stay here") } },
            )
            null -> Unit
        }
    }

    /** When this book was last read before it opened, so reading now doesn't hide a newer place in Lore. */
    private var readBefore = 0L

    /** When the reader last left this book for another app, 0 until then. */
    private var leftAt = 0L

    // ---- Read-Along ---------------------------------------------------------------------------

    /** Phones get the player along the top or bottom; tablets and unfolded phones can also have it down a side. */
    private fun playerPlace(screen: Configuration): PlayerPlace {
        val w = screen.screenWidthDp
        val h = screen.screenHeightDp
        val wide = screen.smallestScreenWidthDp >= 600 || (w > 0 && h > 0 && minOf(w, h).toFloat() / maxOf(w, h) >= 0.7f)
        return if (wide) DeviceSettings.playerOnWide else DeviceSettings.playerOnPhone
    }

    /** Starts Lore from the page being read, or stops reading along. */
    private fun toggleReadAlong() {
        if (readingAlong) {
            readingAlong = false
            pendingStart = null
            lorePlayer?.stop()
            clearHighlight()
            return
        }
        if (loreBook == null) return
        val player = lorePlayer ?: LorePlayer(this).also { lorePlayer = it }
        player.onUnreachable = {
            readingAlong = false
            pendingStart = null
            Toast.makeText(this, "Couldn't reach Quartz Lore", Toast.LENGTH_SHORT).show()
        }
        playerDark = DeviceSettings.playerDark
        linkOffer = null
        controls = false
        OpenEpub.bookId?.let { myChapters = EpubChapters.load(this, it) }
        opened?.let { publication -> lifecycleScope.launch { fileBounds = fileBoundsOf(publication) } }
        OpenEpub.bookId?.let { id -> LibraryRepository.get(this).state.value.book(id) }?.let { book ->
            lifecycleScope.launch {
                val lookup = ReadAlongMap.find(this@EpubActivity, book)
                readAlongMap = lookup.map
                mapMismatchShown = false
                Toast.makeText(this@EpubActivity, lookup.note, Toast.LENGTH_LONG).show()
            }
        }
        following = true
        readingAlong = true
        startFromPage(carryOn = true)
    }

    // ---- Follow ------------------------------------------------------------------------------

    /** One look at Lore's place at a time, so two can't both turn the page. */
    private val followLock = Mutex()
    /** True while Follow is turning the page, so the turn isn't taken for the reader's own. */
    private var followMoving = false
    /** Until when the page may move by laying itself out again: a resize or new text settings. */
    private var settleUntil = 0L
    /** Until when Follow waits for Lore to report the place it was just sent to. */
    private var holdUntil = 0L
    /** How much of its chapter file one screen showed last, to tell a page turn from a reflow. */
    private var lastSpan = 0.0
    private var lastSeen: Locator? = null
    /** This book's Read-Along map from Quartz Calibrator, when there is one. */
    private var readAlongMap: ReadAlongMap? = null
    private var mapMismatchShown = false
    private var highlighted = false

    /** Where each chapter file starts and ends, as shares of the book. */
    private var fileBounds: Map<String, Pair<Double, Double>> = emptyMap()

    private suspend fun fileBoundsOf(publication: Publication): Map<String, Pair<Double, Double>> {
        val starts = LinkedHashMap<String, Double>()
        publication.positions().forEach { located ->
            val start = located.locations.totalProgression ?: return@forEach
            starts.putIfAbsent(located.href.toString().substringBefore('#'), start)
        }
        val files = starts.entries.toList()
        return files.mapIndexed { i, (href, start) -> href to (start to (files.getOrNull(i + 1)?.value ?: 1.0)) }.toMap()
    }

    /**
     * When the chapter being narrated is a chapter file of its own, which page holds the word
     * being read and which page is showing. Counts the words, which is what's read aloud,
     * rather than the file, whose formatting is read as nothing. Null otherwise.
     */
    private suspend fun textPages(nav: EpubNavigatorFragment, here: Locator): Pair<Int, Int>? {
        val other = loreBook ?: return null
        val player = lorePlayer ?: return null
        val bounds = fileBounds[here.href.toString().substringBefore('#')] ?: return null
        val listened = player.position.toDouble()
        val stretch = QuartzLink.stretchAt(other.chapters, other.length, listened, myChapters, 1.0) ?: return null
        if (kotlin.math.abs(stretch.toStart - bounds.first) > 1e-4 || kotlin.math.abs(stretch.toEnd - bounds.second) > 1e-4) return null
        val script = TEXT_PAGES.replace("FRACTION", stretch.fraction(listened).toString())
        val answer = withTimeoutOrNull(1_000) { nav.evaluateJavascript(script) } ?: return null
        val pages = answer.trim('"').split(',').mapNotNull { it.trim().toIntOrNull() }
        return if (pages.size == 2 && pages[0] >= 0) pages[0] to pages[1] else null
    }

    /** Where Lore is, as a share of this book. */
    private fun listenedProgression(): Double? {
        val other = loreBook ?: return null
        val player = lorePlayer ?: return null
        if (player.bookId != other.id || other.length <= 0.0) return null
        return QuartzLink.translate(other.chapters, other.length, player.position.toDouble(), myChapters, 1.0)
    }

    /** How much of the current chapter file one screen shows, from the page's own layout. */
    private suspend fun pageSpan(nav: EpubNavigatorFragment): Double? {
        val script = if (nav.overflow.value.scroll) {
            "(function(){return window.innerHeight/Math.max(document.scrollingElement.scrollHeight,1);})()"
        } else {
            "(function(){return window.innerWidth/Math.max(document.scrollingElement.scrollWidth,1);})()"
        }
        // A chapter still loading may never answer.
        return withTimeoutOrNull(1_000) { nav.evaluateJavascript(script) }
            ?.trim('"')?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 1.0 }
    }

    /** Whether pages show two at a time, as Readium lays out fixed-layout books in spreads. */
    private fun spreads(): Boolean {
        val screen = resources.configuration
        val book = OpenEpub.bookId?.let { LibraryRepository.get(this).state.value.book(it) }
        val size = cardSizeDp
        return showsTwoPages(
            DeviceSettings.twoPage,
            book?.direction ?: ReadDirection.LeftToRight,
            (size?.width ?: screen.screenWidthDp).toFloat(),
            (size?.height ?: screen.screenHeightDp).toFloat(),
        )
    }

    /** Turns the page Follow's way and waits for it to get there, so the turn isn't taken for the reader's. */
    private suspend fun followMove(nav: EpubNavigatorFragment, move: () -> Unit) {
        val before = nav.currentLocator.value
        followMoving = true
        try {
            move()
            withTimeoutOrNull(4_000) { nav.currentLocator.first { it != before } }
            // Readium can report once more as the page settles.
            delay(300)
        } finally {
            lastSeen = nav.currentLocator.value
            followMoving = false
        }
    }

    /**
     * Keeps the page on what Lore is reading: the next page as the narration reaches it, or
     * straight there after a skip, a rewind or a chapter jump.
     */
    private suspend fun keepUp() {
        if (!followLock.tryLock()) return
        try {
            keepUpLocked()
        } finally {
            followLock.unlock()
        }
    }

    private suspend fun keepUpLocked() {
        val nav = navigatorOrNull() ?: return
        val publication = opened ?: return
        if (SystemClock.uptimeMillis() < holdUntil) return
        val map = readAlongMap
        if (map != null && keepUpByMap(nav, publication, map)) return
        if (!following || lorePlayer?.playing != true) return
        val target = listenedProgression() ?: return
        val goal = publication.locateProgression(target) ?: return
        val here = nav.currentLocator.value

        if (publication.metadata.layout == Layout.FIXED) {
            // A page is a position, and a spread shows two.
            val at = goal.locations.position ?: return
            val shown = here.locations.position ?: return
            val showing = if (spreads()) 1 else 0
            if (at < shown || at > shown + showing) followMove(nav) { nav.go(goal) }
            return
        }
        if (!goal.href.isEquivalent(here.href)) {
            followMove(nav) { nav.go(goal, animatedTurns) }
            return
        }
        val start = here.locations.progression ?: return
        val at = goal.locations.progression ?: return
        val span = pageSpan(nav) ?: return
        lastSpan = span
        // The reader may have moved, or stopped Follow, while the page was measured.
        if (!following || nav.currentLocator.value != here) return
        if (nav.overflow.value.scroll) {
            when {
                at < start - span * 0.02 || at >= start + span * 2 -> followMove(nav) { nav.go(goal) }
                at >= start + span -> followMove(nav) { scrollOneScreen(nav, isForward = true) }
            }
            return
        }
        // Readium puts a place on the nearest page, so Follow goes by page numbers instead: by the
        // words where it can, or by how far through the file the narration should be.
        val (goalPage, shownPage) = textPages(nav, here)
            ?: (floor(at / span + 1e-6).toInt() to (start / span).roundToInt())
        if (!following || nav.currentLocator.value != here) return
        when (goalPage) {
            shownPage -> Unit
            shownPage + 1 -> followMove(nav) { nav.goForward(animatedTurns) }
            shownPage - 1 -> followMove(nav) { nav.goBackward(animatedTurns) }
            else -> followMove(nav) { nav.go(here.copyWithLocations(progression = (goalPage + 0.25) * span)) }
        }
    }

    /**
     * With a map: highlights the sentence being read, and while following, turns to the page
     * with the word being read, guessed by how far through its sentence the narration is.
     * False when the map can't say (another audiobook file than it knows, say), so the chapter
     * estimate takes over.
     */
    private suspend fun keepUpByMap(nav: EpubNavigatorFragment, publication: Publication, map: ReadAlongMap): Boolean {
        val player = lorePlayer ?: return false
        val other = loreBook ?: return false
        if (player.bookId != other.id) return false
        val file = map.fileIndex(player.trackName)
        if (file == null) {
            // Say once why the map isn't being used, rather than leave it a mystery.
            if (!mapMismatchShown && player.connected && player.bookId == other.id) {
                mapMismatchShown = true
                val why = if (player.trackName == null) "Update Quartz Lore to follow sentence by sentence"
                else "The map's audio files don't match \"${player.trackName}\" in Lore"
                Toast.makeText(this, why, Toast.LENGTH_LONG).show()
            }
            return false
        }
        // A tenth of a second early, so a short first word like "I" is never missed.
        val (sentence, through) = map.at(file, player.trackPosition + 100) ?: return true
        val here = nav.currentLocator.value
        val turn = following && player.playing
        if (map.chapterIndex(here.href.toString()) != sentence.chapter) {
            clearHighlight()
            if (!turn) return true
            val link = publication.readingOrder.firstOrNull { map.chapterIndex(it.url().toString()) == sentence.chapter } ?: return false
            followMove(nav) { nav.go(link, animatedTurns) }
            return true
        }
        val at = sentence.start + ((sentence.end - sentence.start) * through).toInt()
        val scroll = nav.overflow.value.scroll
        val color = PlayerColors.of(other.primary, other.secondary).primary.copy(alpha = 0.38f).let {
            "rgba(${(it.red * 255).toInt()},${(it.green * 255).toInt()},${(it.blue * 255).toInt()},0.38)"
        }
        val script = MAP_PAGES.replace("START", sentence.start.toString()).replace("END", sentence.end.toString())
            .replace("AT", at.toString()).replace("COLOR", color).replace("SCROLL", if (turn && scroll) "true" else "false")
        if (turn && scroll) settleUntil = SystemClock.uptimeMillis() + 1_000
        val answer = withTimeoutOrNull(1_000) { nav.evaluateJavascript(script) }?.trim('"') ?: return true
        highlighted = true
        if (!turn || scroll) return true
        val parts = answer.split(',')
        val goalPage = parts.getOrNull(0)?.toIntOrNull() ?: return true
        val shownPage = parts.getOrNull(1)?.toIntOrNull() ?: return true
        val span = parts.getOrNull(2)?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 1.0 } ?: return true
        if (goalPage < 0 || !following || nav.currentLocator.value != here) return true
        when (goalPage) {
            shownPage -> Unit
            shownPage + 1 -> followMove(nav) { nav.goForward(animatedTurns) }
            shownPage - 1 -> followMove(nav) { nav.goBackward(animatedTurns) }
            else -> followMove(nav) { nav.go(here.copyWithLocations(progression = (goalPage + 0.25) * span)) }
        }
        return true
    }

    private fun clearHighlight() {
        if (!highlighted) return
        highlighted = false
        val nav = navigatorOrNull() ?: return
        lifecycleScope.launch { runCatching { nav.evaluateJavascript(MAP_CLEAR) } }
    }

    /** Long-press "Listen from here" with a map: Lore goes to the sentence chosen. */
    private suspend fun listenFromSelection() {
        val map = readAlongMap ?: return
        val nav = navigatorOrNull() ?: return
        val other = loreBook ?: return
        val chapter = map.chapterIndex(nav.currentLocator.value.href.toString()) ?: return
        val offset = nav.evaluateJavascript(SELECTION_OFFSET)?.trim('"')?.toIntOrNull()?.takeIf { it >= 0 } ?: return
        val sentence = map.sentenceAt(chapter, offset) ?: return
        val name = map.audioName(sentence.file) ?: return
        lorePlayer?.seekInFile(other.id, name, sentence.ms)
        holdUntil = SystemClock.uptimeMillis() + 1_200
        following = true
    }

    /** "Follow along": back to where Lore is, and keeping up again. */
    private fun followAgain() {
        following = true
        lifecycleScope.launch { keepUp() }
    }

    /** "Listen from here": Lore moves to this page, and once it's there the page keeps up again. */
    private fun listenFromHere() {
        startFromPage {
            // Lore's player reports its new place a moment after it answers.
            holdUntil = SystemClock.uptimeMillis() + 1_200
            following = true
        }
    }

    /**
     * Has Lore play the linked audiobook from the page being read. With [carryOn], a Lore that's
     * already playing it keeps its own place.
     */
    private fun startFromPage(carryOn: Boolean = false, then: (() -> Unit)? = null) {
        val other = loreBook ?: return
        val bookId = OpenEpub.bookId ?: return
        val player = lorePlayer ?: return
        val here = navigatorOrNull()?.currentLocator?.value?.locations?.totalProgression ?: 0.0
        val target = QuartzLink.translate(EpubChapters.load(this, bookId), 1.0, here, other.chapters, other.length).toLong()
        val start = other.id to target
        pendingStart = start
        val done: (Boolean) -> Unit = { ok ->
            if (pendingStart == start) pendingStart = null
            when {
                // Turned off, or the book closed, before Lore got going.
                !readingAlong -> player.pause()
                !ok -> {
                    readingAlong = false
                    Toast.makeText(this, "Quartz Lore couldn't open the audiobook", Toast.LENGTH_SHORT).show()
                }
                else -> then?.invoke()
            }
        }
        if (carryOn) player.startAt(other.id, target, done) else player.open(other.id, target, play = true, onDone = done)
    }

    private fun bookmarkInLore() {
        val other = loreBook ?: return
        lorePlayer?.bookmark(other.id) { ok ->
            Toast.makeText(this, if (ok) "Bookmarked in Quartz Lore" else "Quartz Lore couldn't add the bookmark", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Fits the page into the card Read-Along leaves for it, or back to the whole screen with
     * [card] null. The book lays itself out at the new size straight away, and the page grows or
     * shrinks from where it was.
     */
    private fun placeCard(card: IntRect?) {
        val container = pageContainer ?: return
        val frame = container.parent as? View ?: return
        val target = card?.let { Rect(it.left, it.top, it.right, it.bottom) }
        if (target == cardRect) return
        val full = Rect(0, 0, frame.width, frame.height)
        if (full.isEmpty || (target != null && target.isEmpty)) return
        val from = cardRect ?: full
        val to = target ?: full
        cardRect = target
        val density = resources.displayMetrics.density
        cardSizeDp = target?.let { IntSize((it.width() / density).toInt(), (it.height() / density).toInt()) }
        belowCardDp = target?.let { ((frame.height - it.bottom) / density).toInt() } ?: 0
        // The page settles into its new size; that isn't the reader turning away.
        settleUntil = SystemClock.uptimeMillis() + 2_500
        // Compose reports the card while it lays itself out; the page follows just after.
        container.post { movePage(container, frame, from, to, target != null) }
    }

    private fun movePage(container: View, frame: View, from: Rect, to: Rect, inCard: Boolean) {
        (container.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
            params.setMargins(to.left, to.top, frame.width - to.right, frame.height - to.bottom)
            container.layoutParams = params
        }
        val radius = if (inCard) 28f * resources.displayMetrics.density else 0f
        container.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        container.clipToOutline = inCard
        updatePagePadding()
        if (from != to) {
            container.animate().cancel()
            container.pivotX = 0f
            container.pivotY = 0f
            container.scaleX = from.width().toFloat() / to.width()
            container.scaleY = from.height().toFloat() / to.height()
            container.translationX = (from.left - to.left).toFloat()
            container.translationY = (from.top - to.top).toFloat()
            container.animate()
                .scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                .setDuration(420)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                .start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val publication = OpenEpub.publication
        if (publication == null) {
            // Android restarted the app, so the user goes back to the library to reopen the book.
            supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
            super.onCreate(savedInstanceState)
            finish()
            return
        }

        opened = publication
        val start = OpenEpub.locator?.let { saved ->
            runCatching { Locator.fromJSON(JSONObject(saved)) }.getOrNull()
        }
        BookFonts.init(this)
        val repository = LibraryRepository.get(this)
        val book = OpenEpub.bookId?.let { repository.state.value.book(it) }
        val look = book?.let { repository.state.value.readerLook(it) } ?: ReaderLook()
        val direction = book?.direction ?: ReadDirection.LeftToRight
        val screen = resources.configuration
        val twoColumns = showsTwoPages(
            DeviceSettings.twoPage,
            direction,
            screen.screenWidthDp.toFloat(),
            screen.screenHeightDp.toFloat(),
        )
        supportFragmentManager.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
            initialLocator = start,
            initialPreferences = epubPreferences(look, direction, twoColumns, publication.metadata.layout == Layout.FIXED),
            listener = this,
            // The activity keeps pages clear of the cutout, so Readium shouldn't add it again.
            configuration = EpubNavigatorFragment.Configuration(
                servedAssets = listOf(BookFonts.SERVED),
                shouldApplyInsetsPadding = false,
                // Readium can't read a selection from a fixed-layout page, so those keep Android's menu.
                selectionActionModeCallback = selectionWatcher.takeIf { publication.metadata.layout != Layout.FIXED },
            ).also(BookFonts::declareIn),
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_epub)

        // The bars come and go, but text should stay clear of a camera cutout.
        val container = findViewById<FragmentContainerView>(R.id.navigator_container)
        pageContainer = container
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            val found = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            if (found != cutout) {
                cutout = found
                ResultsLog.add("Screen cutout: $found, shapes ${insets.displayCutout?.boundingRects}")
            }
            updatePagePadding()
            insets
        }

        val tag = "epub"
        if (savedInstanceState == null) {
            supportFragmentManager.commitNow {
                add(R.id.navigator_container, EpubNavigatorFragment::class.java, Bundle(), tag)
            }
        }
        val navigator = supportFragmentManager.findFragmentByTag(tag) as EpubNavigatorFragment
        this.navigator = navigator
        CrossPointSettings.ensureLoaded(this)
        val epubSync = EpubSync(publication, navigator)
        this.epubSync = epubSync
        val sync = book?.takeIf { it.documentUri.isNotBlank() && !it.isFolder }?.let { syncedBook ->
            // Messages can arrive after the reader has closed, so they use the app rather than this screen.
            val app = applicationContext
            ProgressSync(app, syncedBook, epubSync) { text ->
                appScope.launch(Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
            }
        }
        progressSync = sync
        val clippingSync = if (sync != null && book != null) {
            val app = applicationContext
            ClippingSync(EpubHighlightBook(repository, book.id, epubSync), PrefsClipMemory(app), sync::documentId) { text ->
                appScope.launch(Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
            }
        } else {
            null
        }
        this.clippingSync = clippingSync
        val animated = DirectionalNavigationAdapter(navigator, animatedTransition = true)
        val instant = DirectionalNavigationAdapter(navigator, animatedTransition = false)
        navigator.addInputListener(object : InputListener {
            private val adapter get() = if (animatedTurns) animated else instant

            // The side thirds turn pages, and anything else that reaches here toggles the controls.
            override fun onTap(event: TapEvent): Boolean {
                if (adapter.onTap(event)) return true
                controls = !controls
                return true
            }

            override fun onDrag(event: DragEvent) = adapter.onDrag(event)

            override fun onKey(event: org.readium.r2.navigator.input.KeyEvent) = adapter.onKey(event)
        })

        addContentView(
            ComposeView(this).apply {
                setContent {
                    MaterialTheme(colorScheme = darkColorScheme()) {
                        val linked = loreBook
                        val colors = linked?.let { PlayerColors.of(it.primary, it.secondary) }
                        val player = lorePlayer
                        if (readingAlong && linked != null && colors != null && player != null) {
                            val frame by animateColorAsState(playerFrame(colors, playerDark), label = "frame")
                            // Read here, not inside the effect, so every step of the fade reaches the screen.
                            val frameArgb = frame.toArgb()
                            SideEffect { (container.parent as? View)?.setBackgroundColor(frameArgb) }
                            ReadAlongPlayer(
                                player = player,
                                loreBookId = linked.id,
                                chapters = linked.chapters,
                                colors = colors,
                                place = playerPlace(LocalConfiguration.current),
                                dark = playerDark,
                                onDarkTap = {
                                    playerDark = when (playerDark) {
                                        PlayerDark.Off -> PlayerDark.Player
                                        PlayerDark.Player -> PlayerDark.Full
                                        PlayerDark.Full -> PlayerDark.Off
                                    }
                                },
                                onDarkHold = { playerDark = if (playerDark == PlayerDark.Full) PlayerDark.Off else PlayerDark.Full },
                                onCard = ::placeCard,
                                onBookmark = ::bookmarkInLore,
                                onBackToBook = ::startFromPage,
                                following = following || selecting,
                                onFollow = ::followAgain,
                                onListenHere = ::listenFromHere,
                            )
                        } else {
                            SideEffect { placeCard(null) }
                        }
                        EpubControls(
                            book = book,
                            publication = publication,
                            navigator = navigator,
                            showControls = controls,
                            isSelecting = selecting,
                            onEndSelection = ::endSelection,
                            onShowControls = { controls = it },
                            onAnimatedTurns = { animatedTurns = it },
                            onPageColor = container::setBackgroundColor,
                            onPagePadding = { outer, vertical, gap, edge ->
                                outerMargin = outer
                                verticalMargin = vertical
                                cameraGap = gap
                                cameraEdge = edge
                                updatePagePadding()
                            },
                            onRelayout = { settleUntil = SystemClock.uptimeMillis() + 2_500 },
                            onSync = sync?.takeIf { CrossPointSettings.enabled }?.let {
                                {
                                    it.syncNow()
                                    syncClippings(manual = true)
                                }
                            },
                            readAlong = colors?.let { c -> { ReadAlongButton(c, readingAlong, onClick = ::toggleReadAlong) } },
                            darkPage = readingAlong && playerDark == PlayerDark.Full,
                            pageSizeDp = cardSizeDp,
                            belowPage = belowCardDp.dp,
                        )
                        if (sync != null) {
                            val offer by sync.offer.collectAsState()
                            offer?.let { SyncOfferDialog(it, onGo = sync::accept, onStay = sync::decline) }
                        }
                        // One question at a time: the sync server's goes first.
                        val serverOffer = sync?.offer?.collectAsState()?.value
                        if (serverOffer == null) LinkDialogs()
                    }
                }
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        // Follow: every moment Lore is playing, the page catches up with it.
        lifecycleScope.launch {
            while (isActive) {
                // With a map the highlight moves sentence by sentence, so it looks more often.
                delay(if (readAlongMap != null) 250 else 600)
                val player = lorePlayer
                if (readingAlong && player != null && player.connected && linkOffer == null) keepUp()
            }
        }
        // The reader turning pages, searching or jumping on their own stops Follow until they ask again.
        lifecycleScope.launch {
            navigator.currentLocator.collect { locator ->
                val before = lastSeen
                lastSeen = locator
                // Choosing text isn't turning away from the narration.
                if (!readingAlong || !following || before == null || followMoving || selecting) return@collect
                val turned = if (!locator.href.isEquivalent(before.href)) {
                    true
                } else if (SystemClock.uptimeMillis() < settleUntil) {
                    // Laying itself out again after a resize or new settings, the page shifts by less than a turn.
                    false
                } else {
                    val moved = kotlin.math.abs((locator.locations.progression ?: 0.0) - (before.locations.progression ?: 0.0))
                    moved > if (lastSpan > 0.0) lastSpan * 0.6 else 1e-4
                }
                if (turned) following = false
            }
        }

        val bookId = OpenEpub.bookId
        if (book != null) checkLore(book, publication)
        if (bookId != null) {
            lifecycleScope.launch {
                val positions = publication.positions().size
                var tracking = false
                navigator.currentLocator.collect { locator ->
                    // Readium's last position reports just under 100%, so it counts as finished here.
                    val position = locator.locations.position ?: 0
                    val atEnd = positions > 0 && position >= positions
                    val progress = if (atEnd) 1f else locator.locations.totalProgression?.toFloat() ?: 0f
                    // Readium reports position 0 before the first page is laid out.
                    if (position >= 1 && book != null) {
                        if (!tracking) {
                            tracking = true
                            ReadingTracker.start(this@EpubActivity, book, positions, position, progress)
                        } else {
                            ReadingTracker.turn(this@EpubActivity, position, progress, atEnd)
                        }
                    }
                    repository.savePosition(bookId, 0, progress, locator.toJSON().toString(), pageCount = positions.takeIf { it > 0 })
                }
            }
        }

        if (sync != null) {
            lifecycleScope.launch {
                var started = false
                // Working out the place on screen waits for the page to settle after each turn.
                navigator.currentLocator.collectLatest { locator ->
                    if ((locator.locations.position ?: 0) < 1) return@collectLatest
                    delay(SPOT_DELAY_MS)
                    val spot = epubSync.locate(locator) ?: return@collectLatest
                    sync.update(spot)
                    if (!started) {
                        started = true
                        sync.start()
                        syncClippings(manual = false)
                    }
                }
            }
        }
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) = Unit

    /** Readium hands text selection to this, so the app knows when to show its buttons. */
    private val selectionWatcher = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            selecting = true
            selectionMode = mode
            menu.add(Menu.NONE, MENU_COPY, Menu.NONE, "Copy")
            if (readingAlong && readAlongMap != null) menu.add(Menu.NONE, MENU_LISTEN, Menu.NONE, "Listen from here")
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val current = navigator ?: return false
            if (item.itemId == MENU_LISTEN) {
                lifecycleScope.launch {
                    listenFromSelection()
                    endSelection()
                }
                return true
            }
            lifecycleScope.launch {
                val text = current.currentSelection()?.locator?.text?.highlight
                if (text != null) {
                    val clipboard = getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Book text", text))
                }
                endSelection()
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            selecting = false
            selectionMode = null
        }
    }

    private fun endSelection() {
        navigator?.clearSelection()
        selectionMode?.finish()
    }

    /**
     * Keeps text clear of the camera. Both sides match even when only one has a camera, so the
     * spine stays in the middle. Auto follows a cutout Android reports, and otherwise guesses: a
     * big screen held sideways has its camera on top, like an unfolded Fold or a tablet, and a
     * phone held sideways has it on a side.
     */
    private fun updatePagePadding() {
        val configuration = resources.configuration
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val isLarge = configuration.smallestScreenWidthDp >= 600
        val edge = when {
            cameraEdge != CameraEdge.Auto -> cameraEdge
            cutout.top > 0 -> CameraEdge.Top
            cutout.bottom > 0 -> CameraEdge.Bottom
            cutout.left > 0 || cutout.right > 0 -> CameraEdge.Sides
            isLandscape && !isLarge -> CameraEdge.Sides
            else -> CameraEdge.Top
        }
        // Reading along, the page is already clear of the camera and the bars.
        val inCard = cardRect != null
        val cut = if (inCard) Insets.NONE else cutout
        val gap = if (inCard) 0 else cameraGap
        val sideGap = if (edge == CameraEdge.Sides) gap else 0
        val topGap = if (edge == CameraEdge.Top) gap else 0
        val bottomGap = if (edge == CameraEdge.Bottom) gap else 0
        val side = maxOf(cut.left, cut.right) + outerMargin + sideGap
        pageContainer?.setPadding(side, cut.top + topGap + verticalMargin, side, cut.bottom + bottomGap + verticalMargin)
    }

    /** Volume keys turn pages, as they do in the image reader. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isForward = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> true
            KeyEvent.KEYCODE_VOLUME_UP -> false
            else -> return super.dispatchKeyEvent(event)
        }
        val current = navigator ?: return super.dispatchKeyEvent(event)
        // A selection stays on its old page if the chapter changes under it.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !selecting) {
            if (current.overflow.value.scroll) {
                scrollOneScreen(current, isForward)
            } else if (isForward) {
                current.goForward(animated = animatedTurns)
            } else {
                current.goBackward(animated = animatedTurns)
            }
        }
        return true
    }

    /** In scroll mode, Readium's forward jumps a whole chapter, so this moves one screen instead. */
    private fun scrollOneScreen(current: EpubNavigatorFragment, isForward: Boolean) {
        val direction = if (isForward) "1" else "-1"
        val script = "(function(){var s=document.scrollingElement,b=s.scrollTop;" +
            "s.scrollTop+=$direction*window.innerHeight*0.9;return s.scrollTop!==b})()"
        lifecycleScope.launch {
            // At the end of a chapter there's nothing left to scroll, so it moves to the next one.
            if (current.evaluateJavascript(script) != "true") {
                if (isForward) current.goForward() else current.goBackward()
            }
        }
    }

    private fun syncClippings(manual: Boolean) {
        val clips = clippingSync ?: return
        val previous = clippingJob
        clippingJob = appScope.launch {
            previous?.join()
            clips.run(manual)
        }
    }

    /**
     * Sends this page's place on leaving. A page turned just before may not have been worked out
     * yet, so it's worked out now, while the page is still there.
     */
    private fun sendPlace() {
        val sync = progressSync ?: return
        sync.pausing()
        // Highlights made or changed while reading go out on leaving too.
        syncClippings(manual = false)
        val reader = epubSync
        val locator = navigator?.currentLocator?.value
        if (reader == null || locator == null) {
            sync.sendAfterPause()
            return
        }
        appScope.launch(Dispatchers.Main) {
            withTimeoutOrNull(1_500) { reader.locate(locator) }?.let(sync::update)
            sync.sendAfterPause()
        }
    }

    override fun onResume() {
        super.onResume()
        ReadingTracker.resume(this)
        progressSync?.resumed()
        // Back from Quartz Lore: it may have played on since this book was last read.
        if (leftAt > 0L && linkOffer == null) {
            val bookId = OpenEpub.bookId
            val book = bookId?.let { LibraryRepository.get(this).state.value.book(it) }
            val publication = opened
            if (book != null && publication != null) {
                // Whatever was read here before leaving counts, so only listening since then shows up.
                checkLore(book.copy(lastReadAt = maxOf(book.lastReadAt ?: 0L, leftAt)), publication, saveChapters = false)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (readingAlong) {
            lorePlayer?.connect()
            // Left before Lore answered: the start went nowhere, so it goes again.
            pendingStart?.let { (id, position) -> lorePlayer?.open(id, position, play = true) { pendingStart = null } }
        }
    }

    override fun onStop() {
        super.onStop()
        // Lore keeps playing on its own; this only lets go of it while the reader isn't showing.
        lorePlayer?.release()
    }

    override fun onPause() {
        super.onPause()
        // Closing the book ends reading along, and the audio with it.
        if (isFinishing && readingAlong) lorePlayer?.stop()
        leftAt = System.currentTimeMillis()
        sendPlace()
        if (isFinishing) ReadingTracker.stop(this) else ReadingTracker.pause(this)
        LibrarySync.save(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) ReadingTracker.stop(this)
        val mine = opened
        if (isFinishing && mine != null) {
            if (OpenEpub.publication === mine) OpenEpub.publication = null
            val clips = clippingJob
            appScope.launch {
                // A highlight sync still reading chapters keeps the book open until it's done.
                runCatching { withTimeout(30_000) { clips?.join() } }
                mine.close()
            }
        }
    }
}
