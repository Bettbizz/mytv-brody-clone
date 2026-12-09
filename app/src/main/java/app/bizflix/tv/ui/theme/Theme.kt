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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.cos
import kotlin.math.sin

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

enum class Ic { Play, Pause, Info, Search, Back, Back10, Fwd10, Next, Episodes, Subs, Quality, Plus, Check, Close }

/** Hand-drawn icons so the app needs no icon library. */
@Composable
fun DrawIcon(ic: Ic, size: Dp = 24.dp, color: Color = BX.Ink, modifier: Modifier = Modifier) {
    val path = remember { ic.path }
    Box(
        modifier
            .size(size)
            .graphicsLayer { scaleX = 1f; scaleY = 1f }
    ) {
        Canvas(modifier.size(size)) {
            val s = size.toPx() / 24f
            scale(s) { drawPath(path, color, style = Stroke(2f * s, StrokeCap.Round, StrokeJoin.Round)) }
        }
    }
}

private val Ic.path: Path
    get() = when (this) {
        Ic.Play -> Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
        Ic.Pause -> Path().apply { rect(8f, 5f, 10f, 19f); rect(14f, 5f, 16f, 19f) }
        Ic.Info -> Path().apply { addCircle(12f, 12f, 10f); moveTo(12f, 7f); lineTo(12f, 13f); moveTo(12f, 16f); lineTo(12f, 16f) }
        Ic.Search -> Path().apply { addCircle(11f, 11f, 7f); moveTo(16f, 16f); lineTo(21f, 21f) }
        Ic.Back -> Path().apply { moveTo(15f, 18f); lineTo(9f, 12f); lineTo(15f, 6f) }
        Ic.Back10 -> Path().apply { moveTo(15f, 18f); lineTo(9f, 12f); lineTo(15f, 6f); moveTo(9f, 12f); lineTo(9f, 12f); Text("10", 12f) }
        Ic.Fwd10 -> Path().apply { moveTo(9f, 18f); lineTo(15f, 12f); lineTo(9f, 6f) }
        Ic.Next -> Path().apply { moveTo(9f, 18f); lineTo(15f, 12f); lineTo(9f, 6f) }
        Ic.Episodes -> Path().apply { rect(4f, 8f, 8f, 16f); rect(10f, 8f, 14f, 16f); rect(16f, 8f, 20f, 16f) }
        Ic.Subs -> Path().apply { rect(6f, 10f, 18f, 14f); moveTo(6f, 12f); lineTo(18f, 12f) }
        Ic.Quality -> Path().apply { rect(6f, 10f, 18f, 14f); moveTo(12f, 10f); lineTo(12f, 14f); moveTo(6f, 12f); lineTo(18f, 12f) }
        Ic.Plus -> Path().apply { moveTo(12f, 6f); lineTo(12f, 18f); moveTo(6f, 12f); lineTo(18f, 12f) }
        Ic.Check -> Path().apply { moveTo(6f, 12f); lineTo(10f, 16f); lineTo(18f, 8f) }
        Ic.Close -> Path().apply { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    }

// ---------------------------------------------------------------------------- focus ring

/**
 * A box that draws Netflix-style focus ring + scale + glow.
 * Wrap any tile content with this and it will animate when focused.
 */
@Composable
fun FocusBox(
    modifier: Modifier = Modifier,
    hasFocus: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "")
    val scale by animateFloatAsState(
        targetValue = if (hasFocus) 1.06f else 1f,
        animationSpec = tween(150, easing = LinearEasing)
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (hasFocus) 1f else 0f,
        animationSpec = tween(200)
    )

    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                transformOrigin = TransformOrigin.Center
            }
            .zIndex(if (hasFocus) 10 else 0)
    ) {
        if (hasFocus) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = glowAlpha }
                    .background(BX.Red.copy(alpha = 0.15f))
                    .border(4.dp, BX.Red, RoundedCornerShape(8.dp))
            )
        }
        content()
    }
}

// ---------------------------------------------------------------------------- skeleton

@Composable
fun SkeletonBox(modifier: Modifier = Modifier.size(160.dp, 240.dp)) {
    val shimmer = rememberInfiniteTransition(label = "")
    val alpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, delayMillis = 500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        )
    )
    Box(
        modifier
            .fillMaxSize()
            .background(BX.PanelHi)
            .graphicsLayer { this.alpha = 0.4f + 0.3f * alpha }
            .clip(RoundedCornerShape(8.dp))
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
    val isPressed = interactionSource.collectIsPressedAsState().value
    val bgColor = if (filled) BX.Red else BX.PanelHi
    val textColor = BX.Ink
    val borderColor = if (filled) Color.Transparent else BX.Muted

    Row(
        modifier
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(44.dp)
            .fillMaxWidth()
            .background(if (enabled) bgColor else bgColor.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
            .border(if (filled) 0.dp else 1.dp, borderColor, RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, interactionSource = interactionSource, onClick = onClick)
            .graphicsLayer { scaleX = if (isPressed) 0.97f else 1f; scaleY = if (isPressed) 0.97f else 1f }
            .then(modifier),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let {
            DrawIcon(it, 20.dp, textColor)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(end = 8.dp))
        }
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) textColor else textColor.copy(alpha = 0.5f)
        )
    }
}