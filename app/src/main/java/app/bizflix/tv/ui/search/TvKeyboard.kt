package app.bizflix.tv.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bizflix.tv.ui.theme.BX

/**
 * The compact D-pad keyboard used by Search and by the Movies/Series catalog.
 * `firstKey` receives focus when the screen opens (caller-controlled).
 */
@Composable
fun TvKeyboard(
    firstKey: FocusRequester,
    onKey: (String) -> Unit,
    onDel: () -> Unit,
    onClear: () -> Unit
) {
    val layout = listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        layout.forEachIndexed { rowIndex, letters ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                letters.forEach { ch ->
                    Key(
                        label = ch.toString(),
                        width = 62.dp,
                        modifier = if (rowIndex == 0 && ch == 'A') Modifier.focusRequester(firstKey) else Modifier
                    ) { onKey(ch.toString()) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            "1234567890".forEach { ch -> Key(label = ch.toString(), width = 41.dp) { onKey(ch.toString()) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("SPACE", width = 250.dp) { onKey(" ") }
            Key("DEL", width = 100.dp, onPress = onDel)
            Key("CLEAR", width = 108.dp, onPress = onClear)
        }
    }
}

@Composable
private fun Key(
    label: String,
    width: Dp = 40.dp,
    modifier: Modifier = Modifier,
    onPress: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .width(width)
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onPress)
            .background(if (focused) BX.Ink else BX.PanelHi, RoundedCornerShape(6.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) BX.Red else Color.Transparent, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (focused) BX.Black else BX.Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
