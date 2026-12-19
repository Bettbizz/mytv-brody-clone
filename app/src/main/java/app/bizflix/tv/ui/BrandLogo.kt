package app.bizflix.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.bizflix.tv.R
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.delay

/**
 * Netflix-style build animation for the Bizflix "b": the stem draws first, then the bowl sweeps
 * around, then the glow settles into the final logo. Used on cold launch and at movie/series start.
 */
@Composable
fun BrandBuildLogo(
    modifier: Modifier = Modifier,
    onFinished: (() -> Unit)? = null
) {
    val progress = remember { Animatable(0f) }
    val fill = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1050, easing = FastOutSlowInEasing))
        fill.animateTo(1f, tween(380))
        delay(220)
        onFinished?.invoke()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val p = progress.value
        val f = fill.value
        if (f < 0.99f) {
            Canvas(
                Modifier.fillMaxSize().graphicsLayer { alpha = (1f - f).coerceIn(0f, 1f) }
            ) {
                val w = size.width
                val h = size.height
                val stemX = w * 0.36f
                val top = h * 0.10f
                val bottom = h * 0.90f
                val stroke = w * 0.115f
                val glow = stroke * 2.1f

                val stemP = (p / 0.46f).coerceIn(0f, 1f)
                if (stemP > 0f) {
                    val y = top + (bottom - top) * stemP
                    drawLine(Color(0x44E50914), Offset(stemX, top), Offset(stemX, y), glow, StrokeCap.Round)
                    drawLine(BX.Red, Offset(stemX, top), Offset(stemX, y), stroke, StrokeCap.Round)
                }

                val bowlP = ((p - 0.40f) / 0.60f).coerceIn(0f, 1f)
                if (bowlP > 0f) {
                    val cx = w * 0.545f
                    val cy = h * 0.615f
                    val r = w * 0.235f
                    val tl = Offset(cx - r, cy - r)
                    val arcSize = Size(r * 2f, r * 2f)
                    val sweep = 285f * bowlP
                    drawArc(
                        color = Color(0x44E50914),
                        startAngle = 128f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(glow, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = BX.Red,
                        startAngle = 128f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
            }
        }
        if (f > 0f) {
            Image(
                painter = painterResource(R.drawable.bizflix_b),
                contentDescription = "Bizflix",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = f
                    scaleX = 0.95f + 0.05f * f
                    scaleY = 0.95f + 0.05f * f
                }
            )
        }
    }
}

/** Fullscreen movie/series start sting. */
@Composable
fun BrandIntroOverlay(onFinished: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        BrandBuildLogo(Modifier.size(200.dp), onFinished = onFinished)
    }
}
