package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tts.neural.NeuralVoiceManager
import com.example.tts.neural.VoicePackCatalog
import com.example.tts.neural.VoicePackImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Add a voice pack" — the three ways the user can get voices onto the phone:
 *
 *  1. tap a pack from [VoicePackCatalog] (a GitHub release link) → download → unzip → install,
 *  2. pick a ZIP the user downloaded themselves (`VoicePack-1-Bengali.zip`) → unzip → install,
 *  3. paste any link (their own repo, Dropbox with ?dl=1, …) → download → unzip → install.
 *
 * The link lives in `VoicePackCatalog.kt` (or `assets/tts/model-sources.json`, or the in-app
 * editor) — never in the download code, so changing it never needs a rebuild of this screen.
 */
@Composable
fun AddVoicePackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { NeuralVoiceManager.get(context) }
    val scope = rememberCoroutineScope()

    val packs = remember { VoicePackCatalog.packs(context) }
    var customUrl by remember { mutableStateOf("") }
    var showLinkField by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }        // what is running
    var progress by remember { mutableStateOf<Float?>(null) }     // 0..1 when known
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun finish(imported: VoicePackImporter.Imported) {
        manager.refreshInstalled(imported.lang)
        busy = null
        progress = null
        error = null
        message = "✅ ইনস্টল হয়েছে — ${imported.lang.uppercase()}, ${imported.files} ফাইল " +
            "(${mb(imported.bytes)} MB), উৎস: ${imported.from}"
    }

    fun fail(t: Throwable) {
        busy = null
        progress = null
        message = null
        error = "❌ ${t.message ?: t.javaClass.simpleName}"
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "জিপ পড়া হচ্ছে…"
        progress = null
        scope.launch {
            runCatching { VoicePackImporter.importFromUri(context, uri) { bytes ->
                progress = null
                busy = "জিপ পড়া হচ্ছে… (${mb(bytes)} MB)"
            } }.onSuccess { finish(it) }.onFailure { fail(it) }
        }
    }

    fun downloadFrom(url: String, label: String) {
        if (busy != null) return
        busy = "$label নামানো হচ্ছে…"
        progress = 0f
        error = null
        message = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    VoicePackImporter.importFromUrl(context, url) { received, total ->
                        if (total > 0) progress = received.toFloat() / total.toFloat()
                    }
                }
            }.onSuccess { finish(it) }.onFailure { fail(it) }
        }
    }

    AlertDialog(
        onDismissRequest = { if (busy == null) onDismiss() },
        title = { Text("➕ ভয়েস প্যাক যোগ করুন", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "প্রতিটা প্যাক একটা জিপ ফাইল (VoicePack-1-Bengali.zip …)। নিচের যেকোনো একটা " +
                        "উপায়ে কণ্ঠগুলো ফোনে বসাতে পারবেন — ডাউনলোড শেষে অ্যাপ নিজেই জিপটা খুলে ইনস্টল করে নেয়।",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                for (pack in packs) {
                    val installed = manager.isInstalled(pack.lang)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(pack.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(pack.engine, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            Text(
                                "${pack.speakers} কণ্ঠ (${pack.female} মেয়ে · ${pack.male} ছেলে) · " +
                                    "${pack.roles} রোল · ${pack.sizeMb} MB",
                                fontSize = 11.sp
                            )
                            Text(
                                "মেয়ে: ${pack.femaleNames.joinToString(", ").ifBlank { "—" }}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "ছেলে: ${pack.maleNames.joinToString(", ").ifBlank { "—" }}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "লাইসেন্স: ${pack.licence} · ফাইল: ${pack.fileName}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            if (installed) {
                                Text("✅ ইনস্টল করা আছে", fontSize = 11.sp)
                            } else if (pack.zipUrl.startsWith("http")) {
                                Button(
                                    enabled = busy == null,
                                    onClick = { downloadFrom(pack.zipUrl, pack.title) }
                                ) { Text("⬇ ডাউনলোড (${pack.sizeMb} MB)", fontSize = 11.sp) }
                            } else {
                                Text(
                                    "⚠ এই প্যাকে কোনো লিংক বসানো নেই — VoicePackCatalog.kt-এ zipUrl দিন",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                Spacer(Modifier.height(4.dp))
                Text("অথবা", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))

                OutlinedButton(
                    enabled = busy == null,
                    onClick = {
                        runCatching {
                            picker.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        }.onFailure { error = "ফাইল পিকার খোলা যাচ্ছে না: ${it.message}" }
                    }
                ) { Text("📁 ফোন থেকে জিপ ফাইল বাছুন", fontSize = 12.sp) }

                Spacer(Modifier.height(6.dp))

                if (showLinkField) {
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it; error = null },
                        label = { Text("https://…/VoicePack-1-Bengali.zip", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        enabled = busy == null && customUrl.trim().startsWith("http"),
                        onClick = { downloadFrom(customUrl.trim(), "লিংক থেকে") }
                    ) { Text("⬇ নামাও ও ইনস্টল করো", fontSize = 11.sp) }
                } else {
                    OutlinedButton(
                        enabled = busy == null,
                        onClick = { showLinkField = true }
                    ) { Text("🔗 নিজের লিংক বসান", fontSize = 12.sp) }
                }

                if (busy != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.height(0.dp))
                        Text("  $busy", fontSize = 11.sp)
                    }
                    progress?.let { p ->
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { p.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                message?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    "লিংক কোথায় বদলাবেন: app/src/main/assets/tts/model-sources.json (\"packs\"), " +
                        "অথবা VoicePackCatalog.kt, অথবা এখানেই — 🌐 লিংক।",
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = busy == null) { Text("বন্ধ") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDismiss() }) { Text("আরও পরে", fontSize = 12.sp) }
            }
        }
    )
}

private fun mb(bytes: Long): Long = (bytes + 1_048_575L) / 1_048_576L
