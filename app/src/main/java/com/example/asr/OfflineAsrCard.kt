package com.example.asr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Step 3 of the Transcribe screen: choose the online API engine or an on-device
 * TinyASR model, and download the model for the language you need.
 */
@Composable
fun OfflineAsrCard(
    engineAvailable: Boolean,
    engineVersion: Int,
    engineMode: String,
    offlineLanguage: String,
    installedPacks: Set<String>,
    downloads: Map<String, AsrDownload>,
    modelNotes: Map<String, String>,
    installedBytes: Long,
    isProcessing: Boolean,
    onSelectMode: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onDownloadPack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onDeleteAll: () -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    val language = AsrCatalog.languageFor(offlineLanguage)
    val pack = language?.let { AsrCatalog.packForLanguage(it.code) }
    val installed = pack != null && pack.name in installedPacks
    val download = pack?.let { downloads[it.name] }
    val offline = engineMode == AsrEngineMode.OFFLINE

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().testTag("offline_asr_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "3. Speech engine",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (offline) {
                    "TinyASR runs on this phone: one downloaded model per language, no key, no upload."
                } else {
                    "Online API (Gemini / Groq). Switch to the on-device model when you have no key or no network."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !offline,
                    enabled = !isProcessing,
                    onClick = { onSelectMode(AsrEngineMode.ONLINE) },
                    label = { Text("Online API") },
                    modifier = Modifier.testTag("engine_online")
                )
                FilterChip(
                    selected = offline,
                    enabled = !isProcessing,
                    onClick = { onSelectMode(AsrEngineMode.OFFLINE) },
                    label = { Text("Offline (TinyASR)") },
                    modifier = Modifier.testTag("engine_offline")
                )
            }

            if (offline) {
                Spacer(modifier = Modifier.height(10.dp))
                if (!engineAvailable) {
                    Text(
                        text = "This build has no offline engine (the native library is missing). Use the online engine, or install the arm64/x86_64 build.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    return@Column
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = language?.label ?: offlineLanguage,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                installed && pack != null ->
                                    "Model ready · ${AsrCatalog.megabytes(pack.compressedBytes)} download"
                                pack != null ->
                                    "Needs a ${AsrCatalog.megabytes(pack.compressedBytes)} download (" +
                                        "${AsrCatalog.megabytes(AsrCatalog.onDiskBytes(pack.compressedBytes))} on disk)"
                                else -> "No model for this language"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = { showDialog = true },
                        enabled = !isProcessing
                    ) {
                        Text("Models", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                val note = pack?.let { modelNotes[it.name] }
                if (note != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("asr_model_note")
                    )
                }

                if (download != null && !download.done && download.error == null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { download.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Downloading ${download.label}: ${(download.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (download?.error != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Download failed: ${download.error}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (!installed && pack != null && isProcessing.not()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onDownloadPack(pack.name) }) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Download ${AsrCatalog.megabytes(pack.compressedBytes)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Engine v$engineVersion · saved in the app's storage · ${AsrCatalog.megabytes(installedBytes)} used" +
                        if (installed) "" else " · download once, then it works offline forever",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showDialog) {
        OfflineModelDialog(
            activeLanguage = offlineLanguage,
            installedPacks = installedPacks,
            downloads = downloads,
            installedBytes = installedBytes,
            onSelectLanguage = onSelectLanguage,
            onDownloadPack = onDownloadPack,
            onDeletePack = onDeletePack,
            onDeleteAll = onDeleteAll,
            onDismiss = { showDialog = false }
        )
    }
}

/** Language picker + model manager: one row per language, download or delete. */
@Composable
private fun OfflineModelDialog(
    activeLanguage: String,
    installedPacks: Set<String>,
    downloads: Map<String, AsrDownload>,
    installedBytes: Long,
    onSelectLanguage: (String) -> Unit,
    onDownloadPack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = if (installedBytes > 0L) {
            {
                TextButton(onClick = onDeleteAll) { Text("Delete all") }
            }
        } else null,
        title = {
            Column {
                Text("Offline speech models")
                Text(
                    text = "TinyASR · one model per language · stored on this phone",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(AsrCatalog.languages, key = { it.code }) { language ->
                    val pack = AsrCatalog.packForLanguage(language.code)
                    val installed = pack != null && pack.name in installedPacks
                    val download = pack?.let { downloads[it.name] }
                    val active = language.code == activeLanguage
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("asr_lang_${language.code}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    color = when {
                                        active -> MaterialTheme.colorScheme.primary
                                        installed -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = language.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                            Text(
                                text = when {
                                    installed -> "Downloaded · ${pack?.let { AsrCatalog.megabytes(it.compressedBytes) }}"
                                    download != null && download.error == null && !download.done ->
                                        "Downloading ${(download.progress * 100).toInt()}%"
                                    pack == null -> "No model"
                                    else -> "Not downloaded · ${AsrCatalog.megabytes(pack.compressedBytes)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    download?.error != null -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (download != null && download.error != null) {
                                Text(
                                    text = download.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        when {
                            installed && pack != null -> IconButton(onClick = { onDeletePack(pack.name) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete ${language.label} model",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            download != null && download.error == null && !download.done -> Box(
                                modifier = Modifier.size(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            }

                            pack != null -> TextButton(onClick = {
                                onSelectLanguage(language.code)
                                onDownloadPack(pack.name)
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Get", fontSize = 11.sp)
                            }
                        }
                        if (!active) {
                            TextButton(onClick = { onSelectLanguage(language.code) }) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Use ${language.label}",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    )
}
