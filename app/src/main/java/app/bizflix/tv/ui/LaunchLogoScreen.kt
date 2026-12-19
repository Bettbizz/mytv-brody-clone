package app.bizflix.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bizflix.tv.ui.theme.BX

/** Branded cold-start screen: the "b" builds itself like Netflix's N, then reveals Home. */
@Composable
fun LaunchLogoScreen(onDone: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(BX.Bg),
        contentAlignment = Alignment.Center
    ) {
        BrandBuildLogo(Modifier.size(230.dp), onFinished = onDone)
    }
}
