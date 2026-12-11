package app.bizflix.tv.ui.browse

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.theme.BX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Netflix/Brody-style title treatment: the title logo artwork when TMDB has one, otherwise a
 * clean text fallback. Just the name — no other artwork is changed.
 */
@Composable
fun TitleArtwork(
    id: Int?,
    isTv: Boolean,
    title: String,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    fallbackColor: Color = BX.Ink,
    fallbackSize: TextUnit = 38.sp,
    maxWidth: Dp = 700.dp
) {
    var logo by remember(id, isTv) { mutableStateOf<String?>(null) }
    LaunchedEffect(id, isTv) {
        if (id == null || id <= 0) return@LaunchedEffect
        logo = withContext(Dispatchers.IO) {
            runCatching { TmdbApi.shared.titleLogo(id, isTv) }.getOrNull()
        }
    }
    val art = logo
    if (art != null) {
        AsyncImage(
            model = art,
            contentDescription = title,
            modifier = modifier.height(height).widthIn(max = maxWidth),
            contentScale = ContentScale.Fit
        )
    } else {
        Text(
            text = title,
            color = fallbackColor,
            fontSize = fallbackSize,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    }
}
