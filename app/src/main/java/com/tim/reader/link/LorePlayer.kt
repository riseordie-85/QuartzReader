package com.tim.reader.link

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** What the sleep timer in Lore is doing. */
enum class LoreSleep { Off, Minutes, Chapter }

/**
 * Read-Along's handle on Quartz Lore's player. Lore keeps playing on its own; this only sends it
 * commands and keeps what it's doing as Compose state for the player bar. Only works when Lore is
 * signed with the same key, since Lore turns the extra commands away otherwise.
 */
class LorePlayer(private val context: Context) {
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private val handler = Handler(Looper.getMainLooper())

    /** False until Lore answers, and again if it can't be reached. */
    var connected by mutableStateOf(false)
        private set
    /** Set when Lore couldn't be reached, so the reader can say so. */
    var failed by mutableStateOf(false)
        private set
    /** Called when Lore can't be reached: not installed, or signed with another key. */
    var onUnreachable: (() -> Unit)? = null
    var playing by mutableStateOf(false)
        private set
    /** The audiobook loaded in Lore's player, by Lore's ID. */
    var bookId by mutableStateOf<String?>(null)
        private set
    /** Where Lore is on the whole book, in milliseconds. */
    var position by mutableLongStateOf(0L)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    /** The audio file playing, by name, and where in it: what Read-Along maps go by. */
    var trackName by mutableStateOf<String?>(null)
        private set
    var trackPosition by mutableLongStateOf(0L)
        private set
    var sleep by mutableStateOf(LoreSleep.Off)
        private set
    /** Roughly how long the sleep timer has left, to the minute. */
    var sleepLeft by mutableLongStateOf(0L)
        private set

    private val ticker = object : Runnable {
        override fun run() {
            refreshPosition()
            if (playing) handler.postDelayed(this, 250)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync()
    }

    fun connect() {
        if (future != null) return
        failed = false
        // Throws when Lore isn't installed, or is being updated.
        val f = runCatching {
            val token = SessionToken(context, ComponentName(QuartzLink.Player.PACKAGE, QuartzLink.Player.SERVICE))
            MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) = readExtras(extras)

                override fun onDisconnected(controller: MediaController) {
                    if (this@LorePlayer.controller === controller) forget()
                }
            })
            .buildAsync()
        }.getOrElse {
            failed = true
            waiting.clear()
            onUnreachable?.invoke()
            return
        }
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (future !== f) {
                c?.release()
                return@addListener
            }
            if (c == null) {
                future = null
                failed = true
                waiting.clear()
                onUnreachable?.invoke()
                return@addListener
            }
            controller = c
            connected = true
            c.addListener(listener)
            readExtras(c.sessionExtras)
            sync()
            waiting.toList().forEach { it(c) }
            waiting.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    /** Lets go of Lore. It keeps playing on its own. */
    fun release() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        forget()
    }

    private fun forget() {
        handler.removeCallbacks(ticker)
        controller = null
        future = null
        connected = false
        playing = false
        waiting.clear()
    }

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else {
            waiting += action
            connect()
        }
    }

    private fun sync() {
        val c = controller ?: return
        bookId = c.currentMediaItem?.mediaId?.substringBefore('#')
        playing = c.isPlaying
        speed = c.playbackParameters.speed
        refreshPosition()
        handler.removeCallbacks(ticker)
        if (playing) handler.postDelayed(ticker, 250)
    }

    private fun refreshPosition() {
        val c = controller ?: return
        val extras = c.currentMediaItem?.mediaMetadata?.extras
        val start = extras?.getLong(QuartzLink.Player.TRACK_START) ?: 0L
        trackName = extras?.getString(QuartzLink.Player.TRACK_NAME)
        trackPosition = c.currentPosition.coerceAtLeast(0)
        position = start + trackPosition
    }

    private fun readExtras(extras: Bundle) {
        sleep = when (extras.getString(QuartzLink.Player.SLEEP_MODE)) {
            "minutes" -> LoreSleep.Minutes
            "chapter" -> LoreSleep.Chapter
            else -> LoreSleep.Off
        }
        sleepLeft = extras.getLong(QuartzLink.Player.SLEEP_LEFT)
    }

    private fun command(action: String, args: Bundle = Bundle.EMPTY, onDone: ((Boolean) -> Unit)? = null) {
        withController { c ->
            val result = c.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
            if (onDone != null) {
                result.addListener({
                    val ok = runCatching { result.get().resultCode == SessionResult.RESULT_SUCCESS }.getOrDefault(false)
                    onDone(ok)
                }, ContextCompat.getMainExecutor(context))
            }
        }
    }

    // ---- What the player bar can do ----------------------------------------------------------

    /** Loads [loreBookId] in Lore at [positionMs] on its whole timeline. */
    fun open(loreBookId: String, positionMs: Long, play: Boolean, onDone: ((Boolean) -> Unit)? = null) {
        command(
            QuartzLink.Player.OPEN,
            Bundle().apply {
                putString(QuartzLink.Player.BOOK, loreBookId)
                putLong(QuartzLink.Player.POSITION, positionMs)
                putBoolean(QuartzLink.Player.PLAY, play)
            },
            onDone,
        )
    }

    /**
     * Plays [loreBookId] from [positionMs], unless Lore is already playing it, in which case it
     * carries on from where it is.
     */
    fun startAt(loreBookId: String, positionMs: Long, onDone: (Boolean) -> Unit) {
        withController { c ->
            if (c.isPlaying && c.currentMediaItem?.mediaId?.substringBefore('#') == loreBookId) {
                onDone(true)
            } else {
                open(loreBookId, positionMs, play = true, onDone = onDone)
            }
        }
    }

    fun togglePlay() = withController { if (it.isPlaying) it.pause() else it.play() }
    fun pause() = controller?.pause()

    /** Stops Lore, and drops anything still waiting to be sent, like a start that hasn't gone yet. */
    fun stop() {
        waiting.clear()
        withController { it.pause() }
    }
    fun back() = withController { it.seekBack() }
    fun forward() = withController { it.seekForward() }
    fun previousChapter() = withController { it.seekToPrevious() }
    fun nextChapter() = withController { it.seekToNext() }

    /** Goes to [positionMs] in [loreBookId], if that's still the book Lore has loaded. */
    fun seek(loreBookId: String, positionMs: Long) {
        command(
            QuartzLink.Player.SEEK,
            Bundle().apply {
                putString(QuartzLink.Player.BOOK, loreBookId)
                putLong(QuartzLink.Player.POSITION, positionMs)
            },
        )
    }

    /** Goes to [ms] into the audio file named [fileName] of [loreBookId], as a Read-Along map gives places. */
    fun seekInFile(loreBookId: String, fileName: String, ms: Long) {
        command(
            QuartzLink.Player.SEEK,
            Bundle().apply {
                putString(QuartzLink.Player.BOOK, loreBookId)
                putString(QuartzLink.Player.TRACK_NAME, fileName)
                putLong(QuartzLink.Player.POSITION, ms)
            },
        )
    }

    fun changeSpeed(value: Float) {
        val v = (Math.round(value * 100f) / 100f).coerceIn(0.5f, 3.5f)
        speed = v
        withController { it.setPlaybackSpeed(v) }
    }

    /** Minutes for the sleep timer: 0 turns it off, and -1 stops at the end of the chapter. */
    fun sleep(minutes: Int) {
        command(QuartzLink.Player.SLEEP, Bundle().apply { putInt(QuartzLink.Player.MINUTES, minutes) })
    }

    /** Bookmarks where Lore is in [loreBookId], if that's still the book Lore has loaded. */
    fun bookmark(loreBookId: String, onDone: (Boolean) -> Unit) =
        command(QuartzLink.Player.BOOKMARK, Bundle().apply { putString(QuartzLink.Player.BOOK, loreBookId) }, onDone)
}
