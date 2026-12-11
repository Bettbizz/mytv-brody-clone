package app.bizflix.tv.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/** Bizflix design tokens: the Netflix palette. */
object BX {
    val Red = Color(0xFFE50914)
    val RedDark = Color(0xFFB20710)
    val Bg = Color(0xFF141414)
    val Black = Color(0xFF000000)
    val Panel = Color(0xFF1F1F1F)
    val PanelHi = Color(0xFF2B2B2B)
    val Ink = Color(0xFFFFFFFF)
    val Ink2 = Color(0xFFD2D2D2)
    val Muted = Color(0xFF8C8C8C)
    val Green = Color(0xFF46D369)
    val Glass = Color(0xB36D6D6E)
}

// ---------------------------------------------------------------------------- icons

enum class Ic { Play, Pause, Info, Search, Back, Back10, Fwd10, Next, Episodes, Subs, Quality, Plus, Check, Close, Home, Series, Movies, Live, Sports }

/** Hand-drawn icons so the app needs no icon library. */
@Composable
fun DrawIcon(ic: Ic, size: Dp = 24.dp, color: Color = BX.Ink, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawIcon(ic, color) }
}

private fun DrawScope.drawIcon(ic: Ic, color: Color) {
    val u = size.minDimension / 24f
    val w = 2f * u
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = w, cap = StrokeCap.Round)
    fun box(l: Float, t: Float, r: Float, b: Float) =
        drawRect(color, topLeft = p(l, t), size = Size((r - l) * u, (b - t) * u), style = Stroke(w))
    fun circle(cx: Float, cy: Float, r: Float) =
        drawCircle(color, radius = r * u, center = p(cx, cy), style = Stroke(w))

    when (ic) {
        Ic.Play -> {
            val path = Path().apply {
                moveTo(8 * u, 4.5f * u)
                lineTo(19.5f * u, 12 * u)
                lineTo(8 * u, 19.5f * u)
                close()
            }
            drawPath(path, color)
        }
        Ic.Pause -> {
            drawRect(color, p(8f, 5f), Size(3 * u, 14 * u))
            drawRect(color, p(13f, 5f), Size(3 * u, 14 * u))
        }
        Ic.Info -> {
            circle(12f, 12f, 9f)
            line(12f, 11f, 12f, 17f)
            drawCircle(color, radius = 1.3f * u, center = p(12f, 7.6f))
        }
        Ic.Search -> {
            circle(10.5f, 10.5f, 6.5f)
            line(15.5f, 15.5f, 20.5f, 20.5f)
        }
        Ic.Back -> {
            line(15f, 4.5f, 8f, 12f)
            line(8f, 12f, 15f, 19.5f)
        }
        Ic.Back10 -> {
            line(11f, 6f, 5f, 12f)
            line(5f, 12f, 11f, 18f)
            line(18f, 6f, 12f, 12f)
            line(12f, 12f, 18f, 18f)
        }
        Ic.Fwd10 -> {
            line(13f, 6f, 19f, 12f)
            line(19f, 12f, 13f, 18f)
            line(6f, 6f, 12f, 12f)
            line(12f, 12f, 6f, 18f)
        }
        Ic.Next -> {
            line(8f, 6f, 16f, 12f)
            line(16f, 12f, 8f, 18f)
            line(19f, 6f, 19f, 18f)
        }
        Ic.Episodes -> {
            box(3f, 6f, 9f, 18f)
            box(9f, 6f, 15f, 18f)
            box(15f, 6f, 21f, 18f)
        }
        Ic.Subs -> {
            box(3f, 7f, 21f, 17f)
            line(7f, 11f, 12f, 11f)
            line(7f, 14f, 17f, 14f)
        }
        Ic.Quality -> {
            box(3f, 7f, 21f, 17f)
            line(8f, 10f, 8f, 14f)
            line(12f, 10f, 12f, 14f)
            line(16f, 10f, 16f, 14f)
        }
        Ic.Plus -> {
            line(12f, 5f, 12f, 19f)
            line(5f, 12f, 19f, 12f)
        }
        Ic.Check -> {
            line(5f, 12.5f, 10f, 17.5f)
            line(10f, 17.5f, 19f, 7f)
        }
        Ic.Home -> {
            val path = Path().apply {
                moveTo(4f * u, 11f * u); lineTo(12f * u, 4f * u); lineTo(20f * u, 11f * u)
                lineTo(20f * u, 20f * u); lineTo(4f * u, 20f * u); close()
            }
            drawPath(path, color, style = Stroke(w, join = StrokeJoin.Round))
        }
        Ic.Series -> {
            box(3f, 5f, 21f, 16f)
            line(9f, 20f, 15f, 20f)
            line(12f, 16f, 12f, 20f)
        }
        Ic.Movies -> {
            box(4f, 9f, 20f, 20f)
            line(4f, 9f, 6f, 4f)
            line(6f, 4f, 20f, 7f)
            line(10f, 8.5f, 8.5f, 4.5f)
            line(15f, 8f, 13.5f, 5.5f)
        }
        Ic.Sports -> {
            circle(12f, 12f, 8.5f)
            circle(12f, 12f, 3.2f)
            line(12f, 3.5f, 12f, 8.8f); line(12f, 15.2f, 12f, 20.5f)
            line(4.6f, 7.8f, 9.4f, 10.6f); line(14.6f, 13.4f, 19.4f, 16.2f)
            line(19.4f, 7.8f, 14.6f, 10.6f); line(9.4f, 13.4f, 4.6f, 16.2f)
        }
        Ic.Live -> {
            drawCircle(color, radius = 2f * u, center = p(12f, 12f))
            line(7.5f, 7.5f, 6f, 6f); line(16.5f, 7.5f, 18f, 6f)
            line(7.5f, 16.5f, 6f, 18f); line(16.5f, 16.5f, 18f, 18f)
            circle(12f, 12f, 6.5f)
        }
        Ic.Close -> {
            line(6f, 6f, 18f, 18f)
            line(18f, 6f, 6f, 18f)
        }
    }
}

// ---------------------------------------------------------------------------- focus ring

/**
 * A box that draws the Netflix-style focus ring + scale + glow.
 * Wrap any tile content with this and it will animate when focused.
 */
@Composable
fun FocusBox(
    modifier: Modifier = Modifier,
    hasFocus: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (hasFocus) 1.06f else 1f,
        animationSpec = tween(160, easing = LinearEasing),
        label = "focusScale"
    )
    val glow by animateFloatAsState(
        targetValue = if (hasFocus) 1f else 0f,
        animationSpec = tween(200),
        label = "focusGlow"
    )

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin.Center
            }
            .zIndex(if (hasFocus) 10f else 0f)
    ) {
        content()
        if (glow > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.06f * glow), RoundedCornerShape(8.dp))
                    .border(3.dp, BX.Ink.copy(alpha = glow), RoundedCornerShape(8.dp))
            )
        }
    }
}

// ---------------------------------------------------------------------------- skeleton

@Composable
fun SkeletonBox(modifier: Modifier = Modifier.size(160.dp, 240.dp)) {
    // Static placeholder: the old shimmer animated a full-screen alpha every frame, adding
    // noticeable CPU while details/search were loading on the TV.
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BX.PanelHi)
    )
}

// ---------------------------------------------------------------------------- pill button

@Composable
fun PillButton(
    text: String,
    icon: Ic? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    enabled: Boolean = true,
    filled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = when {
            !enabled -> 1f
            isPressed -> 0.96f
            focused -> 1.05f
            else -> 1f
        },
        animationSpec = tween(120),
        label = "pillScale"
    )

    val bgColor = if (filled) BX.Red else BX.PanelHi
    val textColor = if (enabled) BX.Ink else BX.Ink.copy(alpha = 0.5f)

    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(48.dp)
            .background(if (enabled) bgColor else bgColor.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
            .border(
                width = if (focused) 2.dp else if (filled) 0.dp else 1.dp,
                color = if (focused) BX.Ink else BX.Muted,
                shape = RoundedCornerShape(24.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let {
            DrawIcon(it, 20.dp, textColor)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = textColor
        )
    }
}
