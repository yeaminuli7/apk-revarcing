@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.DocumentViewModel
import com.example.ui.BatchDubItem
import com.example.ui.DubberV2Screen
import com.example.ui.VideoTranscribeScreen
import com.example.ui.MediaTaskHistoryDialog
import com.example.ui.theme.BalaSpeakTheme
import com.example.util.SubtitleTranslator
import com.example.util.LanguageOption
import com.example.util.SubtitleEntry
import com.example.tts.VoiceCast
import com.example.ui.InAppFileExplorerDialog
import com.example.ui.OfflineTranslateCard
import com.example.ui.FilePickerMode
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.flow.collectLatest


/**
 * Voice selection dialog (split from MainActivity.kt)
 */


@Composable
fun VoiceSelectionDialog(
    viewModel: DocumentViewModel? = null,
    currentTarget: BatchDubItem,
    friendlyVoicesList: List<com.example.tts.FriendlyVoice>,
    onSelectVoice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedLanguageFilter by remember { mutableStateOf("All") }   // locale code or "All"
    var selectedGenderFilter by remember { mutableStateOf("All") }     // "Female" / "Male" / "All"

    // Every language actually present in the list — all countries the device offers,
    // not a hard-coded handful. English/Bengali/Hindi stay first, then alphabetical.
    val languageOptions = remember(friendlyVoicesList) {
        val rank = listOf("en", "bn", "hi", "ur", "ar")
        friendlyVoicesList
            .map { it.locale.language.lowercase(Locale.ROOT) }
            .distinct()
            .sortedWith(
                compareBy<String> { rank.indexOf(it).let { i -> if (i >= 0) i else rank.size } }
                    .thenBy { Locale(it).getDisplayLanguage(Locale.ENGLISH) }
            )
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.98f)
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Choose a speaker",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Every voice is installed on your phone (Google Speech Services) — pick any language, tap 🔊 to hear it.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Search field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search voice by name or language...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Quick language filter chips — built from the voices that actually exist
                // on this device, so every country's language shows up by itself.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedLanguageFilter == "All",
                        onClick = { selectedLanguageFilter = "All" },
                        label = { Text("All", style = MaterialTheme.typography.labelSmall) }
                    )
                    languageOptions.forEach { code ->
                        val label = Locale(code).getDisplayLanguage(Locale.ENGLISH)
                            .replaceFirstChar { it.uppercase(Locale.ROOT) }
                        FilterChip(
                            selected = selectedLanguageFilter == code,
                            onClick = { selectedLanguageFilter = code },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Gender filter — ♀ / ♂ on every row, decided by the role (neural cast)
                // or by the device voice's name/features.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("All" to "All", "Female" to "♀ Female", "Male" to "♂ Male").forEach { (value, label) ->
                        FilterChip(
                            selected = selectedGenderFilter == value,
                            onClick = { selectedGenderFilter = value },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                val filteredList = friendlyVoicesList.filter { voice ->
                    val gender = VoiceCast.genderOfFriendlyOrGuess(voice)
                    val genderWords = when (gender) {
                        "female" -> "female ♀ মেয়ে নারী মহিলা"
                        "male" -> "male ♂ ছেলে পুরুষ"
                        else -> ""
                    }
                    val matchesSearch = searchQuery.isBlank() ||
                            voice.displayName.contains(searchQuery, ignoreCase = true) ||
                            voice.languageGroup.contains(searchQuery, ignoreCase = true) ||
                            voice.locale.displayName.contains(searchQuery, ignoreCase = true) ||
                            genderWords.contains(searchQuery, ignoreCase = true)

                    val matchesLanguage = selectedLanguageFilter == "All" ||
                            voice.locale.language.equals(selectedLanguageFilter, ignoreCase = true)
                    val matchesGender = selectedGenderFilter == "All" ||
                            gender.equals(selectedGenderFilter, ignoreCase = true)

                    matchesSearch && matchesLanguage && matchesGender
                }

                if (filteredList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No voices found on this phone.\n\nOpen the system Settings → Languages → Text-to-speech output and make sure Google Speech Services (or your phone's TTS engine) is installed and up to date — the voices it provides appear here automatically.",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredList) { voice ->
                            val isSelected = currentTarget.itemVoiceName == voice.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectVoice(voice.id) },
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val gender = VoiceCast.genderOfFriendlyOrGuess(voice)
                                        val genderMark = when (gender) {
                                            "female" -> "♀ "
                                            "male" -> "♂ "
                                            else -> "◇ "
                                        }
                                        Text(
                                            genderMark + voice.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                voice.languageGroup,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            // Always says whether this is a woman or a man.
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = when (gender) {
                                                    "female" -> Color(0xFFEC407A).copy(alpha = 0.18f)
                                                    "male" -> Color(0xFF1E88E5).copy(alpha = 0.18f)
                                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                                }
                                            ) {
                                                Text(
                                                    VoiceCast.genderLabel(voice),
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = when (gender) {
                                                        "female" -> Color(0xFFC2185B)
                                                        "male" -> Color(0xFF1565C0)
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (!voice.ready) {
                                            Text(
                                                "⏳ মডেল কপি হচ্ছে — প্রথমবার এক-দুই মিনিট",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (viewModel != null) {
                                            IconButton(
                                                onClick = {
                                                    viewModel.previewVoice(voice.id, voice.locale)
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.VolumeUp,
                                                    contentDescription = "Audition voice",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
