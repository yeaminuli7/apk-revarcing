package com.example.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppScreen
import com.example.data.ToolboxTab
import com.example.ui.theme.LocalNovaColors

private data class ToolTile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    onOpenScreen: (AppScreen) -> Unit
) {
    val nova = LocalNovaColors.current

    val sections = listOf(
        "APK & REVERSE ENGINEERING" to listOf(
            ToolTile("APK Function Lab", "AXML · DEX · ARSC · ZIP Test", Icons.Rounded.Science, nova.apkTint) { onOpenScreen(AppScreen.ApkLab()) },
            ToolTile("App Extractor", "Export installed app APKs", Icons.Rounded.Android, nova.success) { onOpenScreen(AppScreen.AppManager) },
            ToolTile("Smali Reference", "Dalvik opcode lookup", Icons.Rounded.MenuBook, nova.warning) { onOpenScreen(AppScreen.SmaliRef) },
            ToolTile("Folder Compare", "Left ⇄ Right directory diff", Icons.Rounded.Difference, nova.archiveTint) { onOpenScreen(AppScreen.FolderCompare) }
        ),
        "NETWORK CLIENT" to listOf(
            ToolTile("HTTP Tester", "NPMan REST client (OkHttp)", Icons.Rounded.Http, nova.codeTint) { onOpenScreen(AppScreen.HttpTester) }
        ),
        "ENCODING, HASH & CODE" to listOf(
            ToolTile("Encoding & Hash", "B64 · Hex · MD5 · SHA-256", Icons.Rounded.Lock, nova.warning) { onOpenScreen(AppScreen.Toolbox(ToolboxTab.ENCODING)) },
            ToolTile("File Checksum", "Verify MD5 / SHA / CRC32", Icons.Rounded.Fingerprint, nova.apkTint) { onOpenScreen(AppScreen.Toolbox(ToolboxTab.HASH_FILE)) },
            ToolTile("JSON Studio", "Pretty print, minify, save", Icons.Rounded.DataObject, nova.codeTint) { onOpenScreen(AppScreen.Toolbox(ToolboxTab.JSON)) },
            ToolTile("Regex Lab", "Pattern tester & matches", Icons.Rounded.ManageSearch, nova.archiveTint) { onOpenScreen(AppScreen.Toolbox(ToolboxTab.REGEX)) }
        ),
        "MEDIA, VECTOR & DOCS" to listOf(
            ToolTile("SVG → Vector XML", "Android drawable converter", Icons.Rounded.Draw, nova.mediaTint) { onOpenScreen(AppScreen.SvgVectorTool) },
            ToolTile("PDF → PNG", "Render pages to workspace", Icons.Rounded.PictureAsPdf, nova.danger) { onOpenScreen(AppScreen.PdfTool()) },
            ToolTile("Color Converter", "HEX · ARGB · Compose", Icons.Rounded.Palette, nova.warning) { onOpenScreen(AppScreen.Toolbox(ToolboxTab.COLOR)) },
            ToolTile("Device Info", "Storage, RAM, CPU, ABIs", Icons.Rounded.Memory, MaterialTheme.colorScheme.primary) { onOpenScreen(AppScreen.DeviceInfo) }
        )
    )

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                title = {
                    Column {
                        Text("Function Center", style = MaterialTheme.typography.titleMedium)
                        Text("NP Manager–inspired power toolbox", fontSize = 11.sp, color = nova.mutedText)
                    }
                },
                actions = {
                    IconButton(onClick = { onOpenScreen(AppScreen.Settings) }) {
                        Icon(Icons.Rounded.Settings, "Settings")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            sections.forEach { (heading, tiles) ->
                item(key = "hdr_$heading") {
                    Text(
                        text = heading,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                    )
                }
                items(tiles.chunked(2)) { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { tile ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 84.dp)
                                    .clickable(onClick = tile.onClick)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(tile.tint.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(tile.icon, null, tint = tile.tint, modifier = Modifier.size(21.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(tile.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(tile.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, lineHeight = 13.sp)
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
