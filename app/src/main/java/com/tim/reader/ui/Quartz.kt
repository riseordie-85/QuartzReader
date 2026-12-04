package com.tim.reader.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tim.reader.R

/*
 * The look shared with Quartz Lore. Sizes are written in the mockups' pixels (a 1080-wide canvas),
 * so every measurement can be checked against Tim's designs, and [LocalScale] turns them into dp
 * for the screen the app is on.
 */

val LocalScale = staticCompositionLocalOf { 0.38f }

/** Design pixels to dp. */
val Int.u: Dp
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).dp

val Float.u: Dp
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).dp

/** Design pixels to text size. */
val Int.tu: TextUnit
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).sp

/** The scale for a screen this size: the mockup's width, held in a sensible range for folds and tablets. */
fun designScale(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp / 1080f, heightDp / 1920f * 1.12f).coerceIn(0.3f, 0.46f)

val OpenSans = FontFamily(
    Font(R.font.open_sans_400, FontWeight.Normal),
    Font(R.font.open_sans_600, FontWeight.SemiBold),
    Font(R.font.open_sans_700, FontWeight.Bold),
    Font(R.font.open_sans_800, FontWeight.ExtraBold),
)

val Ink = Color(0xFF000000)
val Paper = Color(0xFFFFFFFF)

/** Whether cards and buttons cast shadows. */
val LocalShadows = staticCompositionLocalOf { true }

/** Open Sans at a size in design pixels. */
@Composable
@ReadOnlyComposable
fun qz(size: Int, weight: FontWeight = FontWeight.Bold, color: Color = Ink): TextStyle = TextStyle(
    fontFamily = OpenSans,
    fontWeight = weight,
    fontSize = size.tu,
    lineHeight = (size * 1.22f).toInt().tu,
    color = color,
)

/** A press that squashes a little and springs back, as everything tappable does in the Quartz apps. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bounceClick(
    pressedScale: Float = 0.94f,
    enabled: Boolean = true,
    role: Role = Role.Button,
    label: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = label,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/** A soft shadow under a card or button, unless the style turns shadows off. */
fun Modifier.quartzShadow(shape: Shape, elevation: Dp): Modifier = composed {
    if (!LocalShadows.current || elevation <= 0.dp) this
    else this.shadow(elevation, shape, clip = false, ambientColor = Ink, spotColor = Ink)
}
