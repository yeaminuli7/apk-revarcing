package com.example.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.HttpResponseData
import com.example.ui.components.formatFileSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HttpTesterScreen(
    onBack: () -> Unit,
    onSaveResponse: (String, String) -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var method by remember { mutableStateOf("GET") }
    var url by remember { mutableStateOf("https://httpbin.org/get") }
    var headers by remember { mutableStateOf("Accept: application/json\nUser-Agent: NovaPane-NPMan/1.0") }
    var body by remember { mutableStateOf("") }
    var reqTab by remember { mutableIntStateOf(0) }
    var respTab by remember { mutableIntStateOf(0) }
    var response by remember { mutableStateOf<HttpResponseData?>(null) }
    var sending by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text("HTTP Tester (NPMan)", style = MaterialTheme.typography.titleMedium)
                        Text("Real OkHttp REST client", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = MaterialTheme.colorScheme.primary)
                    }
                },
                actions = {
                    response?.let { resp ->
                        IconButton(onClick = {
                            val name = "http_${resp.statusCode}_${System.currentTimeMillis() % 10000}.txt"
                            onSaveResponse(name, resp.body)
                            onMessage("Saved $name to active panel")
                        }) {
                            Icon(Icons.Rounded.Save, "Save response to active panel")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("GET", "POST", "PUT", "DELETE", "HEAD").forEach { m ->
                    FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) })
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Endpoint URL") },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.5.sp),
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = {
                        if (url.isBlank()) return@FilledIconButton
                        sending = true
                        scope.launch {
                            response = DevToolsEngine.sendHttpRequest(method, url, headers, body)
                            sending = false
                        }
                    },
                    enabled = !sending,
                    modifier = Modifier.size(48.dp)
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Icon(Icons.AutoMirrored.Rounded.Send, "Send request")
                }
            }

            PrimaryTabRow(selectedTabIndex = reqTab) {
                Tab(reqTab == 0, { reqTab = 0 }, text = { Text("Headers") })
                Tab(reqTab == 1, { reqTab = 1 }, text = { Text("Body") })
            }
            if (reqTab == 0) {
                OutlinedTextField(
                    value = headers,
                    onValueChange = { headers = it },
                    label = { Text("Key: Value per line") },
                    minLines = 3,
                    textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Request body (JSON / raw)") },
                    minLines = 4,
                    textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            response?.let { resp ->
                HorizontalDivider(color = nova.divider)
                val badgeColor = when {
                    resp.isError || resp.statusCode >= 400 -> nova.danger
                    resp.statusCode in 200..299 -> nova.success
                    else -> nova.warning
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(color = badgeColor.copy(alpha = 0.18f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            "${resp.statusCode} ${resp.statusMessage}",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text("${resp.durationMs} ms", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.mutedText)
                    Text(formatFileSize(resp.sizeBytes), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.mutedText)
                }

                PrimaryTabRow(selectedTabIndex = respTab) {
                    Tab(respTab == 0, { respTab = 0 }, text = { Text("Body") })
                    Tab(respTab == 1, { respTab = 1 }, text = { Text("Headers (${resp.headers.size})") })
                }

                Surface(color = nova.codeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (respTab == 0) {
                        Text(
                            text = resp.body.take(20000),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(12.dp).horizontalScroll(rememberScrollState())
                        )
                    } else {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            resp.headers.forEach { (k, v) ->
                                Text("$k: $v", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
