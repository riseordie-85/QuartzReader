package com.tim.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tim.reader.R
import com.tim.reader.library.PlayerDark
import com.tim.reader.library.PlayerPlace
import com.tim.reader.link.LinkChapter
import com.tim.reader.link.LorePlayer
import com.tim.reader.link.LoreSleep
import com.tim.reader.link.QuartzLink
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil

/** An audiobook's colors from Quartz Lore, and the ink that reads on them. */
@Immutable
data class PlayerColors(val primary: Color, val secondary: Color) {
    val ink: Color get() = if (primary.luminance() > 0.36f) Ink else Paper

    companion object {
        /** Lore's own yellow and pink, for an audiobook it hasn't picked colors for. */
        val Lore = PlayerColors(Color(0xFFFBC134), Color(0xFFFF0A78))

        fun of(primary: Int?, secondary: Int?) = PlayerColors(
            primary?.let { Color(it) } ?: Lore.primary,
            secondary?.let { Color(it) } ?: Lore.secondary,
        )
    }
}

/** The color around the page: the audiobook's primary, or black once the player is dark. */
fun playerFrame(colors: PlayerColors, dark: PlayerDark): Color = if (dark == PlayerDark.Off) colors.primary else Ink

/** How each part of the player is colored, in the audiobook's colors or dark with colored outlines. */
@Immutable
private data class PlayerLook(
    val ink: Color,
    /** The fill inside the skip buttons, or null in dark mode, where they're outlines only. */
    val accent: Color?,
    val pill: Color,
    val playFill: Color,
    val playInk: Color,
    val moonFill: Color,
    val moonInk: Color,
    val dark: Boolean,
)

private fun playerLook(colors: PlayerColors, dark: Boolean) = if (dark) {
    PlayerLook(
        ink = colors.primary,
        accent = null,
        pill = Ink,
        playFill = Ink,
        playInk = colors.primary,
        moonFill = Ink,
        moonInk = colors.primary,
        dark = true,
    )
} else {
    PlayerLook(
        ink = colors.ink,
        accent = colors.secondary,
        pill = colors.primary,
        playFill = Ink,
        playInk = Paper,
        moonFill = Ink,
        moonInk = Paper,
        dark = false,
    )
}

private val OUTLINE = 2.5.dp
private val GAP = 12.dp
private val ROW_HEIGHT = 96.dp
private val COLUMN_WIDTH = 100.dp

private enum class PlayerOption { Speed, Sleep, Chapters, Bookmark }

private fun text(size: TextUnit, weight: FontWeight, color: Color) =
    TextStyle(fontFamily = OpenSans, fontWeight = weight, fontSize = size, color = color, lineHeight = size * 1.2f)

private fun speedLabel(speed: Float): String =
    String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.') + "x"

private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * Read-Along: Quartz Lore's player beside the page. The page itself sits in the card this leaves
 * free, which [onCard] reports in pixels from the top left of the screen, so the reader can shrink
 * into it. Along the top or bottom only the playback buttons show, with dark mode on the left and
 * a menu button on the right that grows into the bar of options. Down a side, everything shows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadAlongPlayer(
    player: LorePlayer,
    /** The audiobook in Lore this book is linked to. */
    loreBookId: String,
    chapters: List<LinkChapter>,
    colors: PlayerColors,
    place: PlayerPlace,
    dark: PlayerDark,
    onDarkTap: () -> Unit,
    onDarkHold: () -> Unit,
    onCard: (IntRect) -> Unit,
    onBookmark: () -> Unit,
    /** Lore has moved on to another book: brings this one back, from the page being read. */
    onBackToBook: () -> Unit,
    /** Whether the page is keeping up with the narration. */
    following: Boolean,
    /** Back to where Lore is reading, and keeping up again. */
    onFollow: () -> Unit,
    /** Has Lore read from the page on screen. */
    onListenHere: () -> Unit,
) {
    val look = remember(colors, dark) { playerLook(colors, dark != PlayerDark.Off) }
    val elsewhere = player.connected && player.bookId != null && player.bookId != loreBookId
    var menuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<PlayerOption?>(null) }
    BackHandler(enabled = menuOpen) { menuOpen = false }

    fun choose(option: PlayerOption) {
        menuOpen = false
        if (option == PlayerOption.Bookmark) onBookmark() else dialog = option
    }

    Box(Modifier.fillMaxSize()) {
        // With the bar open, a tap anywhere else closes it.
        if (menuOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menuOpen = false },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                // The bars come and go while reading; the page shouldn't jump when they do.
                .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)),
        ) {
            val card = Modifier.onGloballyPositioned { onCard(it.boundsInRoot().roundToIntRect()) }
            // Turned away from the narration: back to it, or have it read from here.
            val followChoices: @Composable BoxScope.() -> Unit = {
                if (!following && player.connected && player.bookId == loreBookId) {
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PillChoice("Follow along", look, selected = true, onClick = onFollow)
                        PillChoice("Listen from here", look, selected = false, onClick = onListenHere)
                    }
                }
            }
            when (place) {
                PlayerPlace.Top, PlayerPlace.Bottom -> Column(Modifier.fillMaxSize()) {
                    val row: @Composable () -> Unit = {
                        PlayerRow(
                            player, look, dark, menuOpen,
                            onMenu = { menuOpen = true },
                            onDarkTap = onDarkTap,
                            onDarkHold = onDarkHold,
                            onOption = ::choose,
                            modifier = Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(horizontal = GAP),
                        )
                    }
                    if (place == PlayerPlace.Top) row()
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = GAP, end = GAP, top = if (place == PlayerPlace.Top) 0.dp else GAP, bottom = if (place == PlayerPlace.Top) GAP else 0.dp)
                            .then(card),
                        content = followChoices,
                    )
                    if (place == PlayerPlace.Bottom) row()
                }
                PlayerPlace.Left, PlayerPlace.Right -> Row(Modifier.fillMaxSize()) {
                    val column: @Composable () -> Unit = {
                        PlayerColumn(
                            player, look, dark,
                            onDarkTap = onDarkTap,
                            onDarkHold = onDarkHold,
                            onOption = ::choose,
                            modifier = Modifier.width(COLUMN_WIDTH).fillMaxHeight(),
                        )
                    }
                    if (place == PlayerPlace.Left) column()
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = GAP)
                            .padding(start = if (place == PlayerPlace.Left) 0.dp else GAP, end = if (place == PlayerPlace.Left) GAP else 0.dp)
                            .then(card),
                        content = followChoices,
                    )
                    if (place == PlayerPlace.Right) column()
                }
            }
            // Lore was switched to another book from its own screen, the notification or a car.
            if (elsewhere) {
                PillChoice(
                    "Lore is playing another book. Back to this one",
                    look,
                    selected = true,
                    modifier = Modifier
                        .align(if (place == PlayerPlace.Top) Alignment.BottomCenter else Alignment.TopCenter)
                        .padding(24.dp),
                    onClick = onBackToBook,
                )
            }
        }
    }

    when (dialog) {
        PlayerOption.Speed -> SpeedDialog(player, look) { dialog = null }
        PlayerOption.Sleep -> SleepDialog(player, look) { dialog = null }
        PlayerOption.Chapters -> ChaptersDialog(player, loreBookId, chapters, look) { dialog = null }
        else -> Unit
    }
}

// ---- Along the top or bottom -------------------------------------------------------------------

private val MENU = 52.dp

@Composable
private fun PlayerRow(
    player: LorePlayer,
    look: PlayerLook,
    dark: PlayerDark,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onDarkTap: () -> Unit,
    onDarkHold: () -> Unit,
    onOption: (PlayerOption) -> Unit,
    modifier: Modifier,
) {
    // The menu button grows into the bar: wider first, then the options fade in.
    val open by animateFloatAsState(
        if (menuOpen) 1f else 0f,
        spring(dampingRatio = 0.78f, stiffness = 380f),
        label = "menu",
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Everything fits a 392 dp row; narrower phones get it a little smaller.
        val s = (maxWidth / 392.dp).coerceIn(0.7f, 1f)
        // Gone, not just hidden, while the bar is open, so a tap on its ends can't reach them.
        if (!menuOpen) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = (1f - open * 1.8f).coerceIn(0f, 1f) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MoonButton(look, dark, MENU * s, onDarkTap, onDarkHold)
                Transport(player, look, s, vertical = false)
                Spacer(Modifier.size(MENU * s))
            }
        }
        val width = lerp(MENU * s, maxWidth, open)
        val height = lerp(MENU * s, 76.dp, open)
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(width, height)
                .clip(CircleShape)
                .background(look.pill)
                .border(OUTLINE, look.ink, CircleShape)
                .then(
                    if (menuOpen) {
                        // The bar's own ends take a tap too, rather than letting it through.
                        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    } else {
                        Modifier.bounceClick(pressedScale = 0.9f, label = "Speed, sleep timer, chapters and bookmarks", onClick = onMenu)
                    },
                ),
        ) {
            if (open < 0.5f) {
                PlayerIcon(
                    PlayerGlyph.Menu,
                    Modifier
                        .align(Alignment.Center)
                        .size(24.dp * s)
                        .graphicsLayer { alpha = 1f - open * 2f },
                    color = look.ink,
                )
            }
            if (open > 0.4f) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp)
                        .graphicsLayer { alpha = ((open - 0.45f) / 0.55f).coerceIn(0f, 1f) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Options(player, look, Modifier.weight(1f).fillMaxHeight(), onOption)
                }
            }
        }
    }
}

// ---- Down a side ---------------------------------------------------------------------------------

@Composable
private fun PlayerColumn(
    player: LorePlayer,
    look: PlayerLook,
    dark: PlayerDark,
    onDarkTap: () -> Unit,
    onDarkHold: () -> Unit,
    onOption: (PlayerOption) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Everything fits 820 dp of height; shorter screens get it smaller.
        val s = (maxHeight / 820.dp).coerceIn(0.5f, 1f)
        Column(
            Modifier.fillMaxSize().padding(vertical = GAP),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Transport(player, look, s, vertical = true)
            Column(
                Modifier
                    .width(84.dp)
                    .height(330.dp * s)
                    .clip(CircleShape)
                    .background(look.pill)
                    .border(OUTLINE, look.ink, CircleShape)
                    .padding(vertical = 22.dp * s),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Options(player, look, Modifier.weight(1f).fillMaxWidth(), onOption)
            }
            MoonButton(look, dark, MENU * s, onDarkTap, onDarkHold)
        }
    }
}

// ---- Buttons ---------------------------------------------------------------------------------------

/** Previous chapter, back, play, forward, next chapter: in a row, or down a column. */
@Composable
private fun Transport(player: LorePlayer, look: PlayerLook, s: Float, vertical: Boolean) {
    val buttons: @Composable () -> Unit = {
        SkipButton(PlayerGlyph.SkipPrev, 40.dp * s, look, "Previous chapter", player::previousChapter)
        SpinButton(48.dp * s, look, back = true, onClick = player::back)
        PlayButton(player.playing, 72.dp * s, look, player::togglePlay)
        SpinButton(48.dp * s, look, back = false, onClick = player::forward)
        SkipButton(PlayerGlyph.SkipNext, 40.dp * s, look, "Next chapter", player::nextChapter)
    }
    if (vertical) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp * s), horizontalAlignment = Alignment.CenterHorizontally) { buttons() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp * s), verticalAlignment = Alignment.CenterVertically) { buttons() }
    }
}

@Composable
private fun SkipButton(glyph: PlayerGlyph, size: Dp, look: PlayerLook, label: String, onClick: () -> Unit) {
    PlayerIcon(
        glyph,
        Modifier
            .size(size)
            .bounceClick(pressedScale = 0.86f, label = label, onClick = onClick),
        color = look.ink,
        fill = look.accent,
        outline = look.accent == null,
        strokeWidth = 1.25f,
    )
}

/** Back and forward, which give a little spin the way they jump, as in Lore. */
@Composable
private fun SpinButton(size: Dp, look: PlayerLook, back: Boolean, onClick: () -> Unit) {
    var spins by remember { mutableIntStateOf(0) }
    val turn by animateFloatAsState(
        spins * 360f,
        spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessLow),
        label = "spin",
    )
    PlayerIcon(
        PlayerGlyph.Refresh,
        Modifier
            .size(size)
            .bounceClick(pressedScale = 0.86f, label = if (back) "Back" else "Forward") {
                spins += 1
                onClick()
            }
            .graphicsLayer { rotationZ = if (back) -turn else turn },
        color = look.ink,
        fill = look.accent,
        outline = look.accent == null,
        mirror = back,
        strokeWidth = 1.3f,
    )
}

@Composable
private fun PlayButton(playing: Boolean, size: Dp, look: PlayerLook, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(look.playFill)
            .then(if (look.dark) Modifier.border(OUTLINE, look.ink, CircleShape) else Modifier)
            .bounceClick(pressedScale = 0.9f, label = if (playing) "Pause" else "Play", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), initialScale = 0.4f))
                    .togetherWith(fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.4f))
            },
            label = "play",
        ) { isPlaying ->
            // The play triangle sits a touch right of center so it looks centered.
            PlayerIcon(
                if (isPlaying) PlayerGlyph.Pause else PlayerGlyph.Play,
                Modifier
                    .size(size * 0.46f)
                    .graphicsLayer { translationX = if (isPlaying) 0f else (size * 0.46f).toPx() * 0.04f },
                color = look.playInk,
            )
        }
    }
}

/**
 * Dark mode. A tap steps through a black player, then a dark page too, then back to color; a
 * long press goes straight to all dark, or back. The moon fills in when the page is dark too.
 */
@Composable
private fun MoonButton(look: PlayerLook, dark: PlayerDark, size: Dp, onTap: () -> Unit, onHold: () -> Unit) {
    val moonFill by animateColorAsState(if (dark == PlayerDark.Full) look.moonInk else look.moonFill, label = "moon")
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(look.moonFill)
            .then(if (look.dark) Modifier.border(OUTLINE, look.ink, CircleShape) else Modifier)
            .bounceClick(pressedScale = 0.88f, label = "Dark mode: ${dark.label}", onLongClick = onHold, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        PlayerIcon(PlayerGlyph.Moon, Modifier.size(size * 0.52f), color = look.moonInk, fill = moonFill, strokeWidth = 1.6f)
    }
}

/** Speed, sleep timer, chapters and a bookmark: across the bar, or down the side. */
@Composable
private fun Options(player: LorePlayer, look: PlayerLook, itemModifier: Modifier, onOption: (PlayerOption) -> Unit) {
    var marked by remember { mutableIntStateOf(0) }
    var solid by remember { mutableStateOf(false) }
    LaunchedEffect(marked) {
        if (marked > 0) {
            solid = true
            delay(1_400)
            solid = false
        }
    }
    val pop by animateFloatAsState(
        if (solid) 1.25f else 1f,
        spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium),
        label = "bookmark pop",
    )
    val label = text(11.sp, FontWeight.Bold, look.ink)
    val icon = Modifier.size(26.dp)

    @Composable
    fun Item(option: PlayerOption, name: String, content: @Composable () -> Unit) {
        Column(
            itemModifier
                .bounceClick(pressedScale = 0.9f, label = name) {
                    if (option == PlayerOption.Bookmark) marked++
                    onOption(option)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
    }

    Item(PlayerOption.Speed, "Speed") {
        AnimatedContent(
            targetState = speedLabel(player.speed),
            transitionSpec = { (fadeIn() + slideInVertically { it / 2 }).togetherWith(fadeOut() + slideOutVertically { -it / 2 }) },
            label = "speed",
        ) { Text(it, style = text(20.sp, FontWeight.Bold, look.ink), maxLines = 1, softWrap = false) }
        Text("Speed", style = label)
    }
    Item(PlayerOption.Sleep, "Sleep timer") {
        PlayerIcon(PlayerGlyph.Timer, icon, color = look.ink, fill = if (player.sleep != LoreSleep.Off) look.accent ?: look.ink else null)
        val sleepLabel = when (player.sleep) {
            LoreSleep.Off -> "Sleep Timer"
            LoreSleep.Chapter -> "End of Ch."
            LoreSleep.Minutes -> "${ceil(player.sleepLeft / 60_000.0).toInt().coerceAtLeast(1)} min"
        }
        Text(sleepLabel, style = label, maxLines = 1, softWrap = false)
    }
    Item(PlayerOption.Chapters, "Chapters") {
        PlayerIcon(PlayerGlyph.Menu, icon, color = look.ink)
        Text("Chapters", style = label, maxLines = 1, softWrap = false)
    }
    Item(PlayerOption.Bookmark, "Add a bookmark in Quartz Lore") {
        PlayerIcon(
            if (solid) PlayerGlyph.BookmarkSolid else PlayerGlyph.Bookmark,
            icon.graphicsLayer { scaleX = pop; scaleY = pop },
            color = look.ink,
        )
        Text("Add a Bookmark", style = label, textAlign = TextAlign.Center, maxLines = 2)
    }
}

// ---- Choosing speed, sleep timer and chapter ----------------------------------------------------------

@Composable
private fun PlayerDialog(look: PlayerLook, title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .clip(shape)
                .background(look.pill)
                .border(3.dp, look.ink, shape)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = text(24.sp, FontWeight.ExtraBold, look.ink))
            content()
        }
    }
}

/** A rounded button in the player's colors; [selected] fills it with the ink. */
@Composable
private fun PillChoice(text: String, look: PlayerLook, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) look.ink else look.pill)
            .border(OUTLINE, look.ink, CircleShape)
            .bounceClick(pressedScale = 0.94f, label = text, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = text(16.sp, FontWeight.Bold, if (selected) look.pill else look.ink), maxLines = 1)
    }
}

private val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@Composable
private fun SpeedDialog(player: LorePlayer, look: PlayerLook, onDismiss: () -> Unit) {
    PlayerDialog(look, "Speed", onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundGlyph(PlayerGlyph.Minus, look, "Slower") { player.changeSpeed(player.speed - 0.05f) }
            Text(
                speedLabel(player.speed),
                style = text(40.sp, FontWeight.ExtraBold, look.ink),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            RoundGlyph(PlayerGlyph.Plus, look, "Faster") { player.changeSpeed(player.speed + 0.05f) }
        }
        SPEEDS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { speed ->
                    PillChoice(speedLabel(speed), look, kotlin.math.abs(player.speed - speed) < 0.01f, Modifier.weight(1f)) {
                        player.changeSpeed(speed)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundGlyph(glyph: PlayerGlyph, look: PlayerLook, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .border(OUTLINE, look.ink, CircleShape)
            .bounceClick(pressedScale = 0.88f, label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PlayerIcon(glyph, Modifier.size(28.dp), color = look.ink, strokeWidth = 2f)
    }
}

private val SLEEP_MINUTES = listOf(5, 10, 15, 30, 45, 60)

@Composable
private fun SleepDialog(player: LorePlayer, look: PlayerLook, onDismiss: () -> Unit) {
    fun choose(minutes: Int) {
        player.sleep(minutes)
        onDismiss()
    }
    PlayerDialog(look, "Sleep Timer", onDismiss) {
        if (player.sleep != LoreSleep.Off) {
            val left = if (player.sleep == LoreSleep.Chapter) "Stops at the end of this chapter." else
                "About ${ceil(player.sleepLeft / 60_000.0).toInt().coerceAtLeast(1)} minutes left."
            Text(left, style = text(16.sp, FontWeight.Normal, look.ink))
        }
        SLEEP_MINUTES.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { minutes -> PillChoice("$minutes min", look, false, Modifier.weight(1f)) { choose(minutes) } }
            }
        }
        PillChoice("End of chapter", look, player.sleep == LoreSleep.Chapter, Modifier.fillMaxWidth()) { choose(-1) }
        if (player.sleep != LoreSleep.Off) {
            PillChoice("Turn off", look, false, Modifier.fillMaxWidth()) { choose(0) }
        }
    }
}

@Composable
private fun ChaptersDialog(player: LorePlayer, loreBookId: String, chapters: List<LinkChapter>, look: PlayerLook, onDismiss: () -> Unit) {
    val current = QuartzLink.chapterAt(chapters, player.position.toDouble())?.let { chapters.indexOf(it) } ?: 0
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    PlayerDialog(look, "Chapters", onDismiss) {
        if (chapters.isEmpty()) {
            Text("This audiobook has no chapters.", style = text(16.sp, FontWeight.Normal, look.ink))
        }
        LazyColumn(Modifier.heightIn(max = 440.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(chapters) { index, chapter ->
                val here = index == current
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (here) look.ink else Color.Transparent)
                        .bounceClick(pressedScale = 0.97f, label = chapter.title) {
                            player.seek(loreBookId, chapter.start.toLong())
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = if (here) look.pill else look.ink
                    Text(
                        chapter.title.ifBlank { "Chapter ${index + 1}" },
                        style = text(16.sp, if (here) FontWeight.Bold else FontWeight.Normal, ink),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(clock(chapter.start.toLong()), style = text(14.sp, FontWeight.Normal, ink), modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

// ---- The button that turns it on ------------------------------------------------------------------------

/**
 * Turns Read-Along on and off, beside the page timeline: the audiobook's color with Tim's
 * book-and-headphones icon, and filled black while it's on.
 */
@Composable
fun ReadAlongButton(colors: PlayerColors, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val fill by animateColorAsState(if (on) Ink else colors.primary, label = "read along fill")
    val ink by animateColorAsState(if (on) colors.primary else colors.ink, label = "read along ink")
    Box(
        modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(fill)
            .border(OUTLINE, if (on) colors.primary else Ink, CircleShape)
            .bounceClick(pressedScale = 0.88f, label = if (on) "Stop reading along" else "Read along with Quartz Lore", onClick = onClick)
            .semantics { contentDescription = if (on) "Stop reading along" else "Read along with Quartz Lore" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_read_along), contentDescription = null, tint = ink, modifier = Modifier.size(34.dp))
    }
}
