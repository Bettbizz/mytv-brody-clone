package app.bizflix.tv.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.ui.theme.BX
import app.bizflix.tv.ui.theme.DrawIcon
import app.bizflix.tv.ui.theme.Ic

/**
 * Back control that visibly highlights when focused, so Up from a filter row lands on a clear,
 * selectable Back rather than appearing to go nowhere. Used by every screen's header.
 */
@Composable
fun FocusBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (focused) Color.White else BX.Panel)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.16f),
                shape = shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = if (label == null) 10.dp else 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DrawIcon(Ic.Back, 22.dp, if (focused) Color.Black else BX.Ink)
        if (label != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                color = if (focused) Color.Black else BX.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
