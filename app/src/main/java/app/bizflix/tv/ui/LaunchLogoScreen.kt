package app.bizflix.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.bizflix.tv.R
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Short Netflix-style launch mark on cold start. The window theme already shows the same logo
 * as a static splash the instant the process window appears, so the first seconds are branded
 * instead of a blank black screen; this adds a subtle fade/scale before Home or the guide.
 */
@Composable
fun LaunchLogoScreen(onDone: () -> Unit) {
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.86f) }
    LaunchedEffect(Unit) {
        launch { alpha.animateTo(1f, tween(220)) }
        launch { scale.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
        delay(900)
        onDone()
    }
    Box(
        Modifier.fillMaxSize().background(BX.Bg),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.bizflix_b),
            contentDescription = "Bizflix",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(230.dp)
                .graphicsLayer {
                    this.alpha = alpha.value
                    this.scaleX = scale.value
                    this.scaleY = scale.value
                }
        )
    }
}
