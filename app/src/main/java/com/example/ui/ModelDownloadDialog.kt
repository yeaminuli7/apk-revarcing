package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tts.neural.ModelSources
import com.example.tts.neural.NeuralVoiceManager
import kotlinx.coroutines.launch

/**
 * "This language is not downloaded yet — download it?" prompt.
 *
 * Shown when the user taps a language whose neural pack is not on the phone (lean/slim builds,
 * or an extra Hindi speaker). The Download button uses the URLs from
 * `assets/tts/model-sources.json` (or the user's own link map), so the host can be swapped
 * without touching the app.
 */
@Composable
fun MissingVoiceDownloadDialog(
    manager: NeuralVoiceManager,
    initialLang: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val states by manager.states.collectAsState()
    val scope = rememberCoroutineScope()
    val host = remember { ModelSources.current(context).host() }
    var showLinks by remember { mutableStateOf(false) }

    val ordered = remember(initialLang, manager.packs) {
        manager.packs.sortedByDescending { it.langCode == initialLang }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⬇ ভয়েস ডাউনলোড করতে হবে", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "এই ভাষার অফলাইন কণ্ঠ এখনো ফোনে নেই। নিচের ডাউনলোড বাটনে চাপলে " +
                        "মডেলটা $host থেকে নামবে — একবারই লাগে, এরপর ইন্টারনেট ছাড়াই চলবে।",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                for (pack in ordered) {
                    val state = states[pack.langCode] ?: NeuralVoiceManager.PackState.NotDownloaded
                    val installed = manager.isInstalled(pack.langCode)
                    val downloading = state is NeuralVoiceManager.PackState.Downloading
                    val extracting = state is NeuralVoiceManager.PackState.Extracting
                    val failed = state is NeuralVoiceManager.PackState.Failed
                    val empty = !installed && !downloading && !extracting

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(
                                "${pack.displayName}  ·  ${mbOf(pack.totalBytes)} MB",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(pack.qualityNote, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            when {
                                installed -> Text("✅ ডাউনলোড হয়ে গেছে — ব্যবহার করতে পারবেন", fontSize = 11.sp)
                                extracting -> Text("⏳ ফাইল খুলছে…", fontSize = 11.sp)
                                downloading && state.total > 0 ->
                                    Text("↓ ডাউনলোড ${state.received * 100 / state.total}%", fontSize = 11.sp)
                                downloading -> Text("↓ শুরু হচ্ছে…", fontSize = 11.sp)
                                failed -> Text(
                                    "❌ ${state.message}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                                else -> Text(
                                    "⬇ এখনো ডাউনলোড করা হয়নি",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (downloading && state.total > 0) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { state.received.toFloat() / state.total.toFloat() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (empty || failed) {
                                Spacer(Modifier.height(6.dp))
                                Button(
                                    onClick = { scope.launch { manager.downloadPack(pack) } }
                                ) {
                                    Text(
                                        if (failed) "আবার চেষ্টা করুন" else "⬇ ডাউনলোড (${mbOf(pack.totalBytes)} MB)",
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                Text(
                    "লিংক কাজ না করলে নিচের \"লিংক বদলান\" চেপে নিজের লিংক বসাতে পারেন " +
                        "(gofile, Dropbox, যেকোনো সার্ভার)।",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { showLinks = true }) { Text("লিংক বদলান") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("পরে") }
        }
    )

    if (showLinks) {
        ModelLinkEditorDialog(onDismiss = { showLinks = false })
    }
}

/**
 * Small JSON editor for the download host.
 *
 * Keys are the destination paths the app uses (`tts/bn/model.onnx`, …), values are full URLs.
 * Anything left out falls back to `base` + file name, so a single `base` line is enough when
 * the files sit in one folder.
 */
@Composable
fun ModelLinkEditorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(ModelSources.currentText(context)) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🌐 মডেলের ডাউনলোড লিংক", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "নিজের আপলোড করা ফাইলের লিংক এখানে বসান। \"files\"-এর ভেতরে বাঁ দিকে অ্যাপের " +
                        "পাথ, ডান দিকে পুরো লিংক। শুধু একটা ফোল্ডার হলে \"base\" লাইনটাই যথেষ্ট।",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text("model-sources.json", fontSize = 11.sp) },
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 8,
                    maxLines = 16
                )
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = ModelSources.saveOverride(context, text)
                if (error == null) onDismiss()
            }) { Text("সেভ") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    ModelSources.clearOverride(context)
                    text = ModelSources.currentText(context)
                    error = null
                }) { Text("ডিফল্ট", fontSize = 12.sp) }
                TextButton(onClick = onDismiss) { Text("বন্ধ", fontSize = 12.sp) }
            }
        }
    )
}

private fun mbOf(bytes: Long): Long = (bytes + 1_048_575L) / 1_048_576L
