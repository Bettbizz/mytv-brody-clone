package app.bizflix.tv.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import app.bizflix.tv.tmdb.TmdbApi
import app.bizflix.tv.ui.theme.BX

/**
 * Origin-country pill used everywhere a title's info is shown (Home billboard, details).
 * Shows up to two countries with their real flag image and the country name.
 */
@Composable
fun CountryTag(countries: List<TmdbApi.CountryInfo>, modifier: Modifier = Modifier) {
    if (countries.isEmpty()) return
    Row(
        modifier
            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        countries.take(2).forEachIndexed { index, country ->
            if (index > 0) Text("·", color = BX.Muted, fontSize = 11.sp)
            AsyncImage(
                model = "https://flagcdn.com/w40/${country.code.lowercase()}.png",
                contentDescription = country.name,
                modifier = Modifier
                    .size(width = 20.dp, height = 14.dp)
                    .clip(RoundedCornerShape(2.dp)),
                contentScale = ContentScale.Crop
            )
            Text(
                country.name,
                color = BX.Ink2,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}
