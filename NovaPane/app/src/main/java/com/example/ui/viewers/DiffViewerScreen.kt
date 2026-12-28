package com.example.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.DiffLine
import com.example.data.DiffType
import com.example.data.WorkspaceRepository
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffViewerScreen(
    initialLeftPath: String,
    initialRightPath: String,
    repository: WorkspaceRepository,
    onBack: () -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var leftPath by remember { mutableStateOf(initialLeftPath) }
    var rightPath by remember { mutableStateOf(initialRightPath) }
    var diffLines by remember { mutableStateOf<List<DiffLine>>(emptyList()) }
    var onlyChanges by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(leftPath, rightPath) {
        loading = true
        scope.launch {
            val lText = repository.readTextFile(leftPath).getOrDefault("")
            val rText = repository.readTextFile(rightPath).getOrDefault("")
            diffLines = DevToolsEngine.computeDiff(lText, rText)
            loading = false
        }
    }

    val addedCount = remember(diffLines) { diffLines.count { it.type == DiffType.ADDED } }
    val removedCount = remember(diffLines) { diffLines.count { it.type == DiffType.REMOVED } }
    val visible = remember(diffLines, onlyChanges) {
        if (onlyChanges) diffLines.filter { it.type != DiffType.SAME } else diffLines
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text("Text Diff Viewer", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${File(leftPath).name}  ⇄  ${File(rightPath).name}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val tmp = leftPath; leftPath = rightPath; rightPath = tmp
                    }) {
                        Icon(Icons.Rounded.SwapHoriz, "Swap left and right files")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(nova.codeBg)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(color = nova.successContainer, shape = RoundedCornerShape(6.dp)) {
                    Text("+$addedCount added", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = nova.success, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Surface(color = nova.dangerContainer, shape = RoundedCornerShape(6.dp)) {
                    Text("-$removedCount removed", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = nova.danger, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = onlyChanges,
                    onClick = { onlyChanges = !onlyChanges },
                    label = { Text("Changes Only", fontSize = 11.sp) }
                )
            }
            HorizontalDivider(color = nova.divider)

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier.fillMaxSize().horizontalScroll(hScroll),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    items(visible) { line ->
                        val bg = when (line.type) {
                            DiffType.ADDED -> nova.successContainer.copy(alpha = 0.55f)
                            DiffType.REMOVED -> nova.dangerContainer.copy(alpha = 0.55f)
                            DiffType.SAME -> Color.Transparent
                        }
                        val marker = when (line.type) {
                            DiffType.ADDED -> "+"
                            DiffType.REMOVED -> "-"
                            DiffType.SAME -> " "
                        }
                        val markerColor = when (line.type) {
                            DiffType.ADDED -> nova.success
                            DiffType.REMOVED -> nova.danger
                            DiffType.SAME -> nova.mutedText
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 8.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = (line.leftLineNo?.toString() ?: "").padStart(3),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = nova.mutedText
                            )
                            Text(" ", fontSize = 10.sp)
                            Text(
                                text = (line.rightLineNo?.toString() ?: "").padStart(3),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = nova.mutedText
                            )
                            Text(
                                text = " $marker ",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = markerColor
                            )
                            Text(
                                text = line.content,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        }
    }
}
