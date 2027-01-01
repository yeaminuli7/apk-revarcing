@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)
package com.example

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tts.VoiceCast
import com.example.ui.DocumentViewModel
import com.example.ui.FilePickerMode
import com.example.ui.InAppFileExplorerDialog
import com.example.ui.TurboPerformanceProfile
import com.example.util.ApiKeyHelp
import com.example.util.AppText
import com.example.util.uiText
import java.util.Locale

/**
 * Settings sheet — grouped rows instead of one long column of boxes.
 *
 * Every section is a single card made of rows: an icon, a title, a one-line
 * explanation and one control on the right. Colours come from the app theme, so
 * dark and light mode both stay consistent.
 */
@Composable
fun SettingsModalDialog(
    viewModel: DocumentViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val showHiddenFiles by viewModel.showHiddenFiles.collectAsStateWithLifecycle()
    val backgroundProcessing by viewModel.backgroundProcessing.collectAsStateWithLifecycle()
    val customOutputPath by viewModel.customOutputPath.collectAsStateWithLifecycle()

    val globalPitch by viewModel.globalPitch.collectAsStateWithLifecycle()
    val autoFitEnabled by viewModel.autoFitDuration.collectAsStateWithLifecycle()

    val performanceProfile by viewModel.performanceProfile.collectAsStateWithLifecycle()
    val workerThreads by viewModel.workerThreads.collectAsStateWithLifecycle()
    val ramBufferSizeKb by viewModel.ramBufferSizeKb.collectAsStateWithLifecycle()
    val translationConcurrency by viewModel.translationConcurrency.collectAsStateWithLifecycle()
    val hardwareAcceleration by viewModel.hardwareAcceleration.collectAsStateWithLifecycle()
    val geminiApiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val uiLanguage by viewModel.uiLanguage.collectAsStateWithLifecycle()
    val voices by viewModel.friendlyVoicesList.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.globalSelectedVoice.collectAsStateWithLifecycle()

    var showFolderPicker by remember { mutableStateOf(false) }
    // The key field stays collapsed until tapped (see the AI keys section).
    var editingKeys by remember { mutableStateOf(false) }
    var tempKey by remember { mutableStateOf(geminiApiKey) }
    // Keep the field in sync when the stored key changes elsewhere.
    LaunchedEffect(geminiApiKey) { tempKey = geminiApiKey }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.98f)
                .fillMaxHeight(0.94f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                SettingsSheetHeader(onDismiss = onDismiss)

                // The sheet must always open at the top. Compose scrolls a
                // verticalScroll container to whatever child holds focus, and the
                // dialog window gives focus to *some* child on first layout — that is
                // what used to open Settings half way down (fighting it with
                // scrollTo() never worked, because the focus follow-up wins the race).
                // So we park the initial focus on an invisible marker at the very top:
                // the natural target of the focus follow-up is then the top itself.
                val settingsScroll = rememberScrollState()
                val topFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(50)   // let the dialog window attach
                    runCatching { topFocus.requestFocus() }
                    settingsScroll.scrollTo(0)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(settingsScroll)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Invisible focus anchor — keeps the sheet pinned to the top.
                    Box(
                        Modifier
                            .size(1.dp)
                            .focusRequester(topFocus)
                            .focusable()
                    )

                    // ---------------------------------------------------------------
                    // Interface language
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.Language, uiText("sec_language"), "interface")
                        SettingsGroup {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    uiText("language"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    uiText("language_sub"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                AppText.languages.chunked(2).forEach { row ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        row.forEach { lang ->
                                            ChoiceChip(
                                                label = lang.nativeName,
                                                icon = null,
                                                selected = uiLanguage == lang.code,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("ui_lang_${lang.code}"),
                                                onClick = { viewModel.setUiLanguage(lang.code) }
                                            )
                                        }
                                        if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            RowDivider()
                            SettingsRow(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Show the welcome screen again",
                                subtitle = "Brings back the first-run introduction and language picker",
                                trailing = {
                                    TextButton(onClick = { viewModel.replayOnboarding() }) {
                                        Text(
                                            uiText("open"),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            )
                        }
                    }

                    // ---------------------------------------------------------------
                    // Appearance
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.Palette, uiText("sec_appearance"), "theme & files")
                        SettingsGroup {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    uiText("row_theme"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                        Triple("system", "System", Icons.Rounded.BrightnessAuto),
                                        Triple("dark", "Dark", Icons.Rounded.DarkMode),
                                        Triple("light", "Light", Icons.Rounded.LightMode)
                                    ).forEach { (mode, label, icon) ->
                                        ChoiceChip(
                                            label = label,
                                            icon = icon,
                                            selected = themeMode == mode,
                                            modifier = Modifier.weight(1f),
                                            onClick = { viewModel.setThemeMode(mode) }
                                        )
                                    }
                                }
                            }
                            RowDivider()
                            SettingsSwitchRow(
                                icon = Icons.Rounded.Visibility,
                                title = uiText("row_hidden"),
                                subtitle = uiText("row_hidden_sub"),
                                checked = showHiddenFiles,
                                onCheckedChange = { viewModel.setShowHiddenFiles(it) }
                            )
                        }
                    }

                    // ---------------------------------------------------------------
                    // Engine & timing
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.Bolt, uiText("sec_engine"))
                        SettingsGroup {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.PowerOff,
                                title = uiText("row_bg"),
                                subtitle = uiText("row_bg_sub"),
                                checked = backgroundProcessing,
                                onCheckedChange = { viewModel.setBackgroundProcessing(it) }
                            )
                            RowDivider()
                            SettingsSwitchRow(
                                icon = Icons.Rounded.Speed,
                                title = uiText("row_auto"),
                                subtitle = if (autoFitEnabled) {
                                    uiText("row_auto_on")
                                } else {
                                    uiText("row_auto_off")
                                },
                                checked = autoFitEnabled,
                                onCheckedChange = { viewModel.setAutoFitDuration(it) },
                                tag = "settings_auto_adjust_switch"
                            )
                            RowDivider()
                            SettingsSwitchRow(
                                icon = Icons.Rounded.Movie,
                                title = uiText("row_hw"),
                                subtitle = uiText("row_hw_sub"),
                                checked = hardwareAcceleration,
                                onCheckedChange = { viewModel.setHardwareAcceleration(it) }
                            )
                        }
                    }

                    // ---------------------------------------------------------------
                    // Performance
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Outlined.Tune, uiText("sec_performance"), "profiles & threads")
                        SettingsGroup {
                            TurboPerformanceProfile.values().forEachIndexed { index, profile ->
                                if (index > 0) RowDivider()
                                ProfileRow(
                                    profile = profile,
                                    selected = performanceProfile == profile,
                                    onClick = { viewModel.setPerformanceProfile(profile) }
                                )
                            }
                            RowDivider()
                            SliderBlock(
                                title = "Worker threads",
                                valueText = "$workerThreads",
                                value = workerThreads.toFloat(),
                                range = 1f..16f,
                                steps = 14,
                                hint = "Transcription uses up to 4 at once so API keys are not rate-limited",
                                onChange = { viewModel.setWorkerThreads(it.toInt()) }
                            )
                            RowDivider()
                            SliderBlock(
                                title = "Translation streams",
                                valueText = "$translationConcurrency",
                                value = translationConcurrency.toFloat(),
                                range = 1f..16f,
                                steps = 14,
                                hint = "Parallel online translation requests",
                                onChange = { viewModel.setTranslationConcurrency(it.toInt()) }
                            )
                            RowDivider()
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Mix cache preset",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Pill(text = "${ramBufferSizeKb / 1024} MB")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(
                                        16384 to "16",
                                        65536 to "64",
                                        131072 to "128",
                                        262144 to "256",
                                        524288 to "512"
                                    ).forEach { (sizeKb, label) ->
                                        ChoiceChip(
                                            label = label,
                                            icon = null,
                                            selected = ramBufferSizeKb == sizeKb,
                                            modifier = Modifier.weight(1f),
                                            onClick = { viewModel.setRamBufferSizeKb(sizeKb) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "Only a safe slice (64 KB – 1 MB) is really allocated while mixing, so long videos cannot run out of memory.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            RowDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TelemetryTile(
                                    label = "CPU cores",
                                    value = "${viewModel.detectedCpuCores}",
                                    modifier = Modifier.weight(1f)
                                )
                                TelemetryTile(
                                    label = "Max heap",
                                    value = "${viewModel.detectedMaxMemoryMb} MB",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // ---------------------------------------------------------------
                    // Storage
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.FolderOpen, uiText("sec_storage"), "where files land")
                        SettingsGroup {
                            SettingsRow(
                                icon = Icons.Rounded.Folder,
                                title = uiText("row_output"),
                                subtitle = customOutputPath ?: uiText("row_output_default"),
                                trailing = {
                                    OutlinedButton(
                                        onClick = { showFolderPicker = true },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(uiText("change"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            )
                            RowDivider()
                            SettingsRow(
                                icon = Icons.Rounded.Restore,
                                title = uiText("row_reset"),
                                subtitle = uiText("row_reset_sub"),
                                trailing = {
                                    TextButton(
                                        onClick = { viewModel.setCustomOutputPath(null) },
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text(uiText("reset"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            )
                        }
                    }

                    // ---------------------------------------------------------------
                    // AI keys
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.Key, uiText("sec_keys"), "free tiers")
                        SettingsGroup {
                            val effectiveKeys = viewModel.getEffectiveApiKeys()
                            SettingsRow(
                                icon = Icons.Rounded.Security,
                                title = "Key status",
                                subtitle = if (effectiveKeys.isEmpty()) {
                                    "No key yet — transcription and online translation need one"
                                } else {
                                    "Active keys: ${effectiveKeys.size}"
                                },
                                trailing = {
                                    Pill(
                                        text = if (effectiveKeys.isEmpty()) "EMPTY" else "${effectiveKeys.size} OK",
                                        color = if (effectiveKeys.isEmpty()) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.primary,
                                        container = if (effectiveKeys.isEmpty()) MaterialTheme.colorScheme.errorContainer
                                        else MaterialTheme.colorScheme.primaryContainer
                                    )
                                }
                            )
                            RowDivider()

                            // Free-key providers: tap → real browser → login → copy →
                            // paste below. Nothing to configure inside the app.
                            ApiKeyHelp.providers.forEachIndexed { index, provider ->
                                if (index > 0) RowDivider()
                                ProviderKeyRow(
                                    viewModel = viewModel,
                                    provider = provider
                                )
                            }
                            RowDivider()
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Paste your key(s)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(6.dp))

                                // The field only exists after a tap. A focusable text field
                                // that is present the moment the sheet opens makes Compose
                                // scroll the whole list down to it — which is exactly why
                                // Settings used to open at the bottom.
                                if (!editingKeys) {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { editingKeys = true }
                                            .testTag("api_key_field"),
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                        )
                                    ) {
                                        Text(
                                            if (tempKey.isBlank()) {
                                                "Tap to paste your key — AIzaSy… (Gemini) or gsk_… (Groq), one per line"
                                            } else {
                                                "✓ Key saved — tap to edit"
                                            },
                                            fontSize = 11.sp,
                                            color = if (tempKey.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.primary,
                                            fontWeight = if (tempKey.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                                        )
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = tempKey,
                                        onValueChange = {
                                            tempKey = it
                                            viewModel.setGeminiApiKey(it)
                                        },
                                        placeholder = {
                                            Text(
                                                "AIzaSy… (Gemini) or gsk_… (Groq)\nOne per line for a key pool",
                                                fontSize = 11.sp
                                            )
                                        },
                                        minLines = 2,
                                        maxLines = 5,
                                        shape = RoundedCornerShape(10.dp),
                                        trailingIcon = {
                                            IconButton(onClick = {
                                                tempKey = ""
                                                viewModel.setGeminiApiKey("")
                                                editingKeys = false
                                            }) {
                                                Icon(
                                                    Icons.Default.Clear,
                                                    contentDescription = "Clear keys",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("api_key_input")
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "Keys stay on this phone: ${viewModel.apiKeyFile().absolutePath}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // ---------------------------------------------------------------
                    // Voice
                    // ---------------------------------------------------------------
                    Column {
                        SectionHeader(Icons.Rounded.RecordVoiceOver, uiText("sec_voice"), "phone TTS")
                        SettingsGroup {
                            SettingsRow(
                                icon = Icons.Rounded.VolumeUp,
                                title = uiText("row_test_voice"),
                                subtitle = if (voices.isEmpty()) {
                                    "No voice found on this phone yet — install one below"
                                } else {
                                    uiText("row_test_voice_sub")
                                },
                                trailing = {
                                    Button(
                                        onClick = {
                                            val chosen = voices.firstOrNull { it.id == selectedVoice }
                                                ?: voices.firstOrNull()
                                            if (chosen != null) {
                                                viewModel.previewVoice(chosen)
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    "Install a voice in Google Speech Services first",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        enabled = voices.isNotEmpty(),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(30.dp)
                                            .testTag("test_voice_button")
                                    ) {
                                        Text(uiText("play"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            )
                            RowDivider()
                            SliderBlock(
                                title = uiText("row_pitch"),
                                valueText = String.format(Locale.US, "%.2fx", globalPitch),
                                value = globalPitch,
                                range = 0.5f..2.0f,
                                onChange = { viewModel.setGlobalPitch(it) }
                            )
                            RowDivider()
                            SettingsRow(
                                icon = Icons.Outlined.RecordVoiceOver,
                                title = uiText("row_voice_settings"),
                                subtitle = uiText("row_voice_settings_sub"),
                                trailing = {
                                    OutlinedButton(
                                        onClick = { VoiceCast.openVoiceSettings(context) },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(uiText("open"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            )
                            RowDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "BalaSpeak has no voices of its own — dubbing always uses the voices installed on this phone.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Text(
                        "BalaSpeak Studio · all processing stays on this phone unless you add an online key",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                // Footer
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .height(46.dp)
                            .testTag("settings_done_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(uiText("done"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showFolderPicker) {
        InAppFileExplorerDialog(
            mode = FilePickerMode.DIRECTORY,
            showHiddenFiles = showHiddenFiles,
            onFileSelected = { folder ->
                viewModel.setCustomOutputPath(folder.absolutePath)
                showFolderPicker = false
            },
            onDismiss = { showFolderPicker = false }
        )
    }
}

// =====================================================================================
// Building blocks
// =====================================================================================

@Composable
private fun SettingsSheetHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                uiText("settings"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                uiText("settings_sub"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Close settings")
        }
    }
    HorizontalDivider(
        thickness = 0.8.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, subtitle: String? = null) {
    Row(
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            title.uppercase(Locale.US),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 0.6.sp
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "· $subtitle",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(content = content)
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp),
        thickness = 0.7.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    )
}

@Composable
private fun RowIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowIcon(icon)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(6.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String? = null
) {
    SettingsRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = if (tag != null) Modifier.testTag(tag) else Modifier
            )
        }
    )
}

@Composable
private fun ChoiceChip(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        shape = RoundedCornerShape(9.dp)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun Pill(
    text: String,
    color: Color = MaterialTheme.colorScheme.primary,
    container: Color = MaterialTheme.colorScheme.primaryContainer
) {
    Surface(color = container, shape = RoundedCornerShape(7.dp)) {
        Text(
            text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ProfileRow(
    profile: TurboPerformanceProfile,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(6.dp))
                Pill(text = profile.cpuTarget)
            }
            Text(
                profile.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SliderBlock(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    steps: Int = 0,
    hint: String? = null
) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Pill(text = valueText)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps
        )
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TelemetryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * One provider card: what the free tier gives you, the exact click-path and a
 * button that opens the provider page in the phone's browser.
 */
@Composable
private fun ProviderKeyRow(viewModel: DocumentViewModel, provider: ApiKeyHelp.Provider) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val keys = viewModel.getEffectiveApiKeys()
    val added = keys.any { ApiKeyHelp.providerFor(it)?.id == provider.id }

    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(Icons.Rounded.Key)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        provider.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Pill(text = provider.badge)
                }
                Text(
                    provider.what,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (added) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "Key added",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                provider.steps,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = {
                    val opened = ApiKeyHelp.open(context, provider.url)
                    if (!opened) {
                        clipboard.setText(AnnotatedString(provider.url))
                        Toast.makeText(
                            context,
                            "No browser found — link copied, paste it in Chrome",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("Get free key", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(provider.url))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("Copy link", fontSize = 11.sp)
            }
        }
        Text(
            provider.url,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = 4.dp)
                .clickable { ApiKeyHelp.open(context, provider.url) }
        )
    }
}
