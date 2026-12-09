package app.bizzflix.tv.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Settings screen with Netflix-style options:
 * - Auto-preview on hover (toggleable)
 * - Video quality preference (Auto / 4K / 1080p / 720p / 480p)
 * - Audio language preference
 */
class SettingsActivity : ComponentActivity() {

    private val prefsName = "mytv_settings"
    private val keyAutoPreview = "auto_preview"
    private val keyVideoQuality = "video_quality"
    private val keyAudioLanguage = "audio_language"

    private fun getPrefs(): SharedPreferences = getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SettingsScreenContent(prefs = getPrefs())
            }
        }
    }
}

@Composable
fun SettingsScreenContent(prefs: SharedPreferences) {
    val keyAutoPreview = "auto_preview"
    val keyVideoQuality = "video_quality"
    val keyAudioLanguage = "audio_language"

    var autoPreview by remember { mutableStateOf(prefs.getBoolean(keyAutoPreview, true)) }
    var videoQuality by remember { mutableStateOf(prefs.getString(keyVideoQuality, "Auto") ?: "Auto") }
    var audioLanguage by remember { mutableStateOf(prefs.getString(keyAudioLanguage, "en") ?: "en") }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text(
            text = "Settings",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(bottom = 24.dp)
        )

        // Auto Preview Toggle
        SettingsRow(
            title = "Auto Preview",
            subtitle = "Play preview when hovering over a title",
            trailing = {
                Switch(
                    checked = autoPreview,
                    onCheckedChange = { newValue ->
                        autoPreview = newValue
                        prefs.edit().putBoolean(keyAutoPreview, newValue).apply()
                    },
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = Color.Red,
                        checkedTrackColor = Color.Red.copy(alpha = 0.3f),
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.3f)
                    )
                )
            }
        )

        Spacer(Modifier.height(16.dp))

        // Video Quality Selector
        SettingsRow(
            title = "Video Quality",
            subtitle = "Preferred playback quality",
            trailing = {
                QualityDropdown(
                    selected = videoQuality,
                    onChange = { newValue ->
                        videoQuality = newValue
                        prefs.edit().putString(keyVideoQuality, newValue).apply()
                    }
                )
            }
        )

        Spacer(Modifier.height(16.dp))

        // Audio Language Selector
        SettingsRow(
            title = "Audio Language",
            subtitle = "Preferred audio language",
            trailing = {
                LanguageDropdown(
                    selected = audioLanguage,
                    onChange = { newValue ->
                        audioLanguage = newValue
                        prefs.edit().putString(keyAudioLanguage, newValue).apply()
                    }
                )
            }
        )
    }
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = Color(0xFF181818)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
            trailing()
        }
    }
}

@Composable
fun QualityDropdown(
    selected: String,
    onChange: (String) -> Unit
) {
    val options = listOf("Auto", "4K", "1080p", "720p", "480p")
    var expanded by remember { mutableStateOf(false) }
    
    Box(
        modifier = Modifier
            .fillMaxWidth(0.3f)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Text(
            text = selected,
            fontSize = 16.sp,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clickable { expanded = !expanded }
        )
        
        if (expanded) {
            androidx.compose.material3.DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(text = option, color = Color.White) },
                        onClick = {
                            onChange(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageDropdown(
    selected: String,
    onChange: (String) -> Unit
) {
    val options = listOf("en", "es", "fr", "de", "it", "pt", "hi", "ar")
    var expanded by remember { mutableStateOf(false) }
    
    Box(
        modifier = Modifier
            .fillMaxWidth(0.3f)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Text(
            text = selected.toUpperCase(),
            fontSize = 16.sp,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clickable { expanded = !expanded }
        )
        
        if (expanded) {
            androidx.compose.material3.DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(text = option.toUpperCase(), color = Color.White) },
                        onClick = {
                            onChange(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}