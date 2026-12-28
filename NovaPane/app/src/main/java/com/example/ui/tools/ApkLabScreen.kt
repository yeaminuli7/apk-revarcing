package com.example.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.components.formatFileSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

private enum class ApkLabTool(val label: String, val icon: ImageVector) {
    HUB("Overview", Icons.Rounded.Dashboard),
    AXML("AXML", Icons.Rounded.Code),
    DEX("DEX", Icons.Rounded.Memory),
    ARSC("ARSC", Icons.Rounded.Translate),
    SIGNATURE("Sign Info", Icons.Rounded.VerifiedUser),
    ZIPALIGN("Zipalign", Icons.Rounded.AlignHorizontalLeft),
    SIGNER("Sign APK", Icons.Rounded.Key),
    REPAIR("ZIP Test", Icons.Rounded.Healing)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkLabScreen(
    prefillPath: String?,
    workspaceDir: String,
    activePanelDir: String,
    onBack: () -> Unit,
    onOpenInEditor: (String, String) -> Unit,
    onOpenAppManager: () -> Unit,
    onOpenSmaliRef: () -> Unit,
    onRecordLog: (String, String, Long) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()

    val selfApkPath = remember { context.applicationInfo.sourceDir }
    var targetPath by remember { mutableStateOf(prefillPath?.takeIf { File(it).exists() } ?: selfApkPath) }
    var activeTool by remember { mutableStateOf(if (prefillPath != null) ApkLabTool.SIGNATURE else ApkLabTool.HUB) }

    // Available APKs/ZIPs in workspace for quick picking
    var workspaceArchives by remember { mutableStateOf<List<File>>(emptyList()) }
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(workspaceDir) {
        workspaceArchives = File(workspaceDir).walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in setOf("apk", "zip", "jar", "dex", "apks", "xapk") }
            .take(40)
            .toList()
    }

    // Tool result states
    var loading by remember { mutableStateOf(false) }
    var axmlResult by remember { mutableStateOf<String?>(null) }
    var dexEntries by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedDexEntry by remember { mutableStateOf<String?>(null) }
    var dexReport by remember { mutableStateOf<DexHeaderInfo?>(null) }
    var dexFilter by remember { mutableStateOf("") }
    var dexShowClasses by remember { mutableStateOf(false) }
    var arscStrings by remember { mutableStateOf<List<String>>(emptyList()) }
    var arscFilter by remember { mutableStateOf("") }
    var sigReport by remember { mutableStateOf<ApkSignatureReport?>(null) }
    var alignReport by remember { mutableStateOf<ZipAlignReport?>(null) }
    var repairReport by remember { mutableStateOf<ZipTestReport?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun runTool(tool: ApkLabTool) {
        activeTool = tool
        errorMsg = null
        if (tool == ApkLabTool.HUB) return
        loading = true
        scope.launch {
            when (tool) {
                ApkLabTool.AXML -> {
                    ApkReverseEngine.decodeAndroidManifest(targetPath)
                        .onSuccess { axmlResult = it }
                        .onFailure { errorMsg = it.message }
                }
                ApkLabTool.DEX -> {
                    val entries = ApkReverseEngine.listDexEntriesInApk(targetPath)
                    dexEntries = entries
                    val chosen = entries.firstOrNull()
                    selectedDexEntry = chosen
                    ApkReverseEngine.inspectDexFromPath(targetPath, chosen)
                        .onSuccess { dexReport = it }
                        .onFailure { errorMsg = it.message }
                }
                ApkLabTool.ARSC -> {
                    ApkReverseEngine.extractArscStrings(targetPath)
                        .onSuccess { arscStrings = it }
                        .onFailure { errorMsg = it.message }
                }
                ApkLabTool.SIGNATURE -> {
                    ApkReverseEngine.inspectApkSignature(targetPath)
                        .onSuccess { sigReport = it }
                        .onFailure { errorMsg = it.message }
                }
                ApkLabTool.ZIPALIGN -> {
                    ApkReverseEngine.checkZipAlign(targetPath)
                        .onSuccess { alignReport = it }
                        .onFailure { errorMsg = it.message }
                }
                ApkLabTool.REPAIR -> {
                    ApkReverseEngine.testZipIntegrity(targetPath)
                        .onSuccess { repairReport = it }
                        .onFailure { errorMsg = it.message }
                }
                else -> {}
            }
            loading = false
        }
    }

    LaunchedEffect(targetPath) {
        if (activeTool != ApkLabTool.HUB) runTool(activeTool)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(
                        onClick = { if (activeTool != ApkLabTool.HUB) activeTool = ApkLabTool.HUB else onBack() }
                    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text(
                            if (activeTool == ApkLabTool.HUB) "APK Function Lab" else activeTool.label,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = File(targetPath).name + " · " + formatFileSize(File(targetPath).length()),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = nova.apkTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { showPicker = true }) {
                        Text("Switch APK", fontSize = 11.sp)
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
        ) {
            // Target Bar Strip
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ApkLabTool.entries.forEach { t ->
                        FilterChip(
                            selected = activeTool == t,
                            onClick = { runTool(t) },
                            leadingIcon = { Icon(t.icon, null, Modifier.size(15.dp)) },
                            label = { Text(t.label, fontSize = 11.sp) }
                        )
                    }
                }
            }
            HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("Parsing binary structure…", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.mutedText)
                    }
                }
                return@Scaffold
            }

            errorMsg?.let { err ->
                Surface(color = nova.dangerContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(err, color = nova.danger, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }

            when (activeTool) {
                ApkLabTool.HUB -> {
                    val primaryTint = MaterialTheme.colorScheme.primary
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Android, null, tint = nova.apkTint, modifier = Modifier.size(34.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (targetPath == selfApkPath) "Active Target: NovaPane APK (Live)" else File(targetPath).name,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            "${formatFileSize(File(targetPath).length())} · Real binary inspection",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = nova.mutedText
                                        )
                                    }
                                    OutlinedButton(onClick = onOpenAppManager) { Text("Apps", fontSize = 11.sp) }
                                }
                            }
                        }

                        // NP Manager style Function Grid (2 columns)
                        val cards = listOf(
                            Triple("AXML Decoder", "Decode binary AndroidManifest.xml", Triple(Icons.Rounded.Code, nova.codeTint, ApkLabTool.AXML)),
                            Triple("DEX Inspector", "Header, classes & string pool", Triple(Icons.Rounded.Memory, nova.warning, ApkLabTool.DEX)),
                            Triple("ARSC Strings", "Read resources.arsc string table", Triple(Icons.Rounded.Translate, nova.archiveTint, ApkLabTool.ARSC)),
                            Triple("Signature Check", "V1/V2/V3 & X.509 fingerprints", Triple(Icons.Rounded.VerifiedUser, nova.apkTint, ApkLabTool.SIGNATURE)),
                            Triple("Zipalign (4B)", "Verify & 4-byte align APK/ZIP", Triple(Icons.Rounded.AlignHorizontalLeft, primaryTint, ApkLabTool.ZIPALIGN)),
                            Triple("Sign APK (V1)", "Generate RSA-2048 & sign archive", Triple(Icons.Rounded.Key, nova.dbTint, ApkLabTool.SIGNER)),
                            Triple("ZIP Test / Fix", "CRC32 check & rebuild archive", Triple(Icons.Rounded.Healing, nova.mediaTint, ApkLabTool.REPAIR))
                        )
                        items(cards.chunked(2)) { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { (title, sub, meta) ->
                                    LabGridCard(title, sub, meta.first, meta.second, Modifier.weight(1f)) { runTool(meta.third) }
                                }
                                if (pair.size == 1) {
                                    LabGridCard("Smali Ref", "Dalvik opcode cheat sheet", Icons.Rounded.MenuBook, nova.folderTint, Modifier.weight(1f)) {
                                        onOpenSmaliRef()
                                    }
                                }
                            }
                        }
                    }
                }

                ApkLabTool.AXML -> {
                    val xml = axmlResult.orEmpty()
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${xml.lines().size} decoded XML lines", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = nova.apkTint)
                            Button(
                                onClick = {
                                    val out = File(activePanelDir, "${File(targetPath).nameWithoutExtension}_Manifest.xml")
                                    out.writeText(xml)
                                    onRecordLog("AXML", "Decoded manifest → ${out.name}", out.length())
                                    onMessage("Saved ${out.name}")
                                    onOpenInEditor(out.absolutePath, out.name)
                                },
                                enabled = xml.isNotBlank()
                            ) { Text("Save & Edit", fontSize = 11.sp) }
                        }
                        Surface(color = nova.codeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(10.dp)) {
                                items(xml.lines()) { line ->
                                    Text(line, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, lineHeight = 16.sp)
                                }
                            }
                        }
                    }
                }

                ApkLabTool.DEX -> {
                    val r = dexReport
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (dexEntries.size > 1) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                dexEntries.forEach { dName ->
                                    FilterChip(
                                        selected = selectedDexEntry == dName,
                                        onClick = {
                                            selectedDexEntry = dName
                                            loading = true
                                            scope.launch {
                                                ApkReverseEngine.inspectDexFromPath(targetPath, dName)
                                                    .onSuccess { dexReport = it }
                                                    .onFailure { errorMsg = it.message }
                                                loading = false
                                            }
                                        },
                                        label = { Text(dName, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp) }
                                    )
                                }
                            }
                        }
                        if (r != null) {
                            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${r.sourceName}  •  DEX v${r.version}  •  CRC ${r.checksumHex}", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = nova.warning)
                                    Text(
                                        "Strings: ${r.stringCount}  |  Types: ${r.typeCount}  |  Methods: ${r.methodCount}  |  Classes: ${r.classCount}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text("Fields: ${r.fieldCount}  |  Protos: ${r.protoCount}  |  SHA-1: ${r.signatureHex}", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = nova.mutedText)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(!dexShowClasses, { dexShowClasses = false }, label = { Text("Strings (${r.extractedStrings.size})") })
                                FilterChip(dexShowClasses, { dexShowClasses = true }, label = { Text("Classes (${r.extractedClasses.size})") })
                            }
                            OutlinedTextField(
                                value = dexFilter,
                                onValueChange = { dexFilter = it },
                                placeholder = { Text("Filter DEX ${if (dexShowClasses) "classes" else "strings"}…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val list = remember(r, dexShowClasses, dexFilter) {
                                val src = if (dexShowClasses) r.extractedClasses else r.extractedStrings
                                if (dexFilter.isBlank()) src else src.filter { it.contains(dexFilter, true) }
                            }
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(list) { item ->
                                    Surface(color = nova.codeBg, shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            item,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.5.sp,
                                            color = if (dexShowClasses) nova.codeTint else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ApkLabTool.ARSC -> {
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = arscFilter,
                            onValueChange = { arscFilter = it },
                            label = { Text("Search ${arscStrings.size} ARSC strings") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val filtered = remember(arscStrings, arscFilter) {
                            if (arscFilter.isBlank()) arscStrings else arscStrings.filter { it.contains(arscFilter, true) }
                        }
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filtered) { s ->
                                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(s, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                                }
                            }
                        }
                    }
                }

                ApkLabTool.SIGNATURE -> {
                    val s = sigReport
                    if (s != null) {
                        LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SigSchemePill("V1 JAR", s.hasV1, Modifier.weight(1f))
                                    SigSchemePill("V2 APK", s.hasV2, Modifier.weight(1f))
                                    SigSchemePill("V3 APK", s.hasV3, Modifier.weight(1f))
                                }
                            }
                            item {
                                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Certificate Details", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                        LabKV("Subject", s.certSubject ?: "Not found / V2-only")
                                        LabKV("Issuer", s.certIssuer ?: "--")
                                        LabKV("Serial", s.certSerial ?: "--")
                                        LabKV("Algorithm", s.algorithm ?: "--")
                                        LabKV("Valid From", s.validFrom ?: "--")
                                        LabKV("Valid Until", s.validUntil ?: "--")
                                    }
                                }
                            }
                            if (s.sha256Fingerprint != null) {
                                item {
                                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Fingerprints", style = MaterialTheme.typography.titleSmall, color = nova.warning)
                                            LabKV("MD5", s.md5Fingerprint ?: "--")
                                            LabKV("SHA-1", s.sha1Fingerprint ?: "--")
                                            LabKV("SHA-256", s.sha256Fingerprint ?: "--")
                                        }
                                    }
                                }
                            }
                            item {
                                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("META-INF Files (${s.signatureFiles.size})", style = MaterialTheme.typography.titleSmall, color = nova.apkTint)
                                        if (s.signatureFiles.isEmpty()) Text("No META-INF signature entries", fontSize = 11.sp, color = nova.mutedText)
                                        else s.signatureFiles.forEach { Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp) }
                                    }
                                }
                            }
                        }
                    }
                }

                ApkLabTool.ZIPALIGN -> {
                    val a = alignReport
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (a != null) {
                            Surface(
                                color = if (a.isFullyAligned) nova.successContainer else nova.warningContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(
                                        if (a.isFullyAligned) "FULLY 4-BYTE ALIGNED" else "${a.unalignedEntries.size} UNALIGNED ENTRIES",
                                        fontWeight = FontWeight.Bold,
                                        color = if (a.isFullyAligned) nova.success else nova.warning
                                    )
                                    Text(
                                        "Aligned ${a.alignedCount}/${a.totalUncompressed} uncompressed stored entries",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.5.sp
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    loading = true
                                    scope.launch {
                                        val out = File(activePanelDir, "${File(targetPath).nameWithoutExtension}_aligned.${File(targetPath).extension}")
                                        ApkReverseEngine.performZipAlign(targetPath, out.absolutePath)
                                            .onSuccess {
                                                onRecordLog("ZIPALIGN", "Aligned → ${it.name}", it.length())
                                                onMessage("Saved ${it.name}")
                                                targetPath = it.absolutePath
                                                runTool(ApkLabTool.ZIPALIGN)
                                            }
                                            .onFailure { errorMsg = it.message }
                                        loading = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Run 4-Byte Zipalign & Save to Active Panel") }

                            if (a.unalignedEntries.isNotEmpty()) {
                                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    items(a.unalignedEntries) { e ->
                                        Text(e, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = nova.warning)
                                    }
                                }
                            }
                        }
                    }
                }

                ApkLabTool.SIGNER -> {
                    var alias by remember { mutableStateOf("NovaPane Release Key") }
                    var outName by remember { mutableStateOf("${File(targetPath).nameWithoutExtension}_signed.${File(targetPath).extension}") }
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("V1 JAR/APK Signer (RSA-2048 + SHA-256)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    "Rebuilds META-INF/MANIFEST.MF, NOVAKEY.SF, and RSA signature inside a clean signed copy saved to your active panel.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = nova.mutedText
                                )
                            }
                        }
                        OutlinedTextField(alias, { alias = it }, label = { Text("Signer Alias") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(outName, { outName = it }, label = { Text("Output file name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                loading = true
                                scope.launch {
                                    val out = File(activePanelDir, outName.trim())
                                    ApkReverseEngine.signArchiveV1(targetPath, out.absolutePath, alias.trim())
                                        .onSuccess { f ->
                                            onRecordLog("SIGN_APK", "Signed → ${f.name}", f.length())
                                            onMessage("Signed ${f.name}!")
                                            targetPath = f.absolutePath
                                            runTool(ApkLabTool.SIGNATURE)
                                        }
                                        .onFailure { errorMsg = it.message }
                                    loading = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Sign Archive Now") }
                    }
                }

                ApkLabTool.REPAIR -> {
                    val rep = repairReport
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (rep != null) {
                            Surface(
                                color = if (rep.corruptedEntries.isEmpty()) nova.successContainer else nova.dangerContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(
                                        if (rep.corruptedEntries.isEmpty()) "ARCHIVE INTEGRITY OK" else "${rep.corruptedEntries.size} CORRUPTED ENTRY(IES)",
                                        fontWeight = FontWeight.Bold,
                                        color = if (rep.corruptedEntries.isEmpty()) nova.success else nova.danger
                                    )
                                    Text("Passed CRC32: ${rep.okEntries}/${rep.totalEntries} entries", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp)
                                }
                            }
                            Button(
                                onClick = {
                                    loading = true
                                    scope.launch {
                                        val out = File(activePanelDir, "${File(targetPath).nameWithoutExtension}_repaired.zip")
                                        ApkReverseEngine.repairZipArchive(targetPath, out.absolutePath)
                                            .onSuccess { count ->
                                                onRecordLog("ZIP_FIX", "Recovered $count entries → ${out.name}", out.length())
                                                onMessage("Recovered $count entries → ${out.name}")
                                            }
                                            .onFailure { errorMsg = it.message }
                                        loading = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Rebuild / Repair Archive to Active Panel") }
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(rep.corruptedEntries) { c ->
                                    Text(c, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = nova.danger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Select APK / ZIP / DEX") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        ListItem(
                            headlineContent = { Text("NovaPane App APK (Live)") },
                            supportingContent = { Text(formatFileSize(File(selfApkPath).length()), fontFamily = JetBrainsMonoFamily, fontSize = 10.sp) },
                            leadingContent = { Icon(Icons.Rounded.Android, null, tint = nova.apkTint) },
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                targetPath = selfApkPath; showPicker = false
                            }
                        )
                    }
                    items(workspaceArchives) { f ->
                        ListItem(
                            headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(formatFileSize(f.length()), fontFamily = JetBrainsMonoFamily, fontSize = 10.sp) },
                            leadingContent = { Icon(Icons.Rounded.FolderZip, null, tint = nova.archiveTint) },
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                targetPath = f.absolutePath; showPicker = false
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun LabGridCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .heightIn(min = 104.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun SigSchemePill(label: String, present: Boolean, modifier: Modifier) {
    val nova = LocalNovaColors.current
    Surface(
        color = if (present) nova.successContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (present) Icons.Rounded.Verified else Icons.Rounded.RadioButtonUnchecked,
                null,
                tint = if (present) nova.success else nova.mutedText,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(if (present) "Signed" else "Missing", fontSize = 9.sp, color = nova.mutedText)
        }
    }
}

@Composable
private fun LabKV(k: String, v: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(k, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(v, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp)
    }
}
