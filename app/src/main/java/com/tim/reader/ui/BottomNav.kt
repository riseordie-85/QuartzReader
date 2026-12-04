package com.tim.reader.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The four places the bottom bar goes. Home is the app's name in the header. */
enum class NavTab(val label: String, val glyph: Glyph) {
    Files("Files", Glyph.Folder),
    Library("Library", Glyph.Library),
    Search("Search", Glyph.Search),
    Stats("Stats", Glyph.Chart),
}

/** How much room the bottom bar takes over a page, so lists can scroll their ends clear of it. */
val LocalBottomBarSpace = compositionLocalOf { 0.dp }

/** The bar's height plus its margins inside the page card, in design pixels. */
const val BOTTOM_BAR_SPACE_U = 146

/** Room to leave at the end of a list so the bottom bar never covers the last thing in it. */
@Composable
fun BottomBarSpacer(extra: Dp = 0.dp) {
    val space = LocalBottomBarSpace.current
    if (space > 0.dp || extra > 0.dp) Spacer(Modifier.height(space + extra))
}

/**
 * The black bar at the bottom of the page card, matching the header. The open page's icon has a
 * short line under it that springs to the next one.
 */
@Composable
fun BottomNav(current: NavTab?, onTab: (NavTab) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(38.u)
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 30.u, end = 30.u, bottom = 32.u),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(112.u)
                .quartzShadow(shape, 14.u)
                .clip(shape)
                .background(Ink),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavTab.entries.forEach { tab ->
                val active = tab == current
                val line by animateDpAsState(
                    if (active) 40.u else 0.dp,
                    spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
                    label = "tab",
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { selected = active }
                        .bounceClick(pressedScale = 0.85f, role = Role.Tab, label = tab.label) { onTab(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    GlyphIcon(tab.glyph, Paper, Modifier.size(62.u))
                    Spacer(Modifier.height(8.u))
                    Box(
                        Modifier
                            .width(line)
                            .height(7.u)
                            .background(Paper, RoundedCornerShape(4.u)),
                    )
                }
            }
        }
    }
}
