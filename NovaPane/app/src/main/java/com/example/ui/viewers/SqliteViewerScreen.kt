package com.example.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.SqliteQueryResult
import com.example.data.SqliteTableInfo
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SqliteViewerScreen(
    filePath: String,
    displayName: String,
    onBack: () -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var tables by remember { mutableStateOf<List<SqliteTableInfo>>(emptyList()) }
    var selectedTable by remember { mutableStateOf<SqliteTableInfo?>(null) }
    var sqlInput by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<SqliteQueryResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun execute(sql: String) {
        scope.launch {
            result = DevToolsEngine.runSqliteQuery(filePath, sql)
            if (!sql.trim().startsWith("SELECT", true) && result?.isError == false) {
                DevToolsEngine.loadSqliteTables(filePath).onSuccess { tables = it }
            }
        }
    }

    fun refreshTables() {
        loading = true
        scope.launch {
            DevToolsEngine.loadSqliteTables(filePath)
                .onSuccess { list ->
                    tables = list
                    if (selectedTable == null && list.isNotEmpty()) {
                        selectedTable = list.first()
                        val defaultSql = "SELECT * FROM \"${list.first().name}\" LIMIT 50;"
                        sqlInput = defaultSql
                        execute(defaultSql)
                    }
                    errorMsg = null
                }
                .onFailure { errorMsg = it.message ?: "Unable to open SQLite DB" }
            loading = false
        }
    }

    LaunchedEffect(filePath) { refreshTables() }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("SQLite • ${tables.size} table(s)", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = nova.dbTint)
                    }
                },
                actions = {
                    IconButton(onClick = { refreshTables() }) { Icon(Icons.Rounded.Refresh, "Refresh tables") }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Scaffold
            }
            errorMsg?.let {
                Surface(color = nova.dangerContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(it, color = nova.danger, modifier = Modifier.padding(12.dp))
                }
                return@Scaffold
            }

            // Tables Strip
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tables) { t ->
                    FilterChip(
                        selected = selectedTable?.name == t.name,
                        onClick = {
                            selectedTable = t
                            val q = "SELECT * FROM \"${t.name}\" LIMIT 50;"
                            sqlInput = q
                            execute(q)
                        },
                        leadingIcon = { Icon(Icons.Rounded.TableChart, null, Modifier.size(16.dp)) },
                        label = { Text("${t.name} (${t.rowCount})", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) }
                    )
                }
            }

            // Selected table schema badges
            selectedTable?.let { st ->
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(st.columns) { col ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${if (col.isPrimaryKey) "PK " else ""}${col.name}: ${col.type}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                color = if (col.isPrimaryKey) nova.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            // SQL Query Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = sqlInput,
                    onValueChange = { sqlInput = it },
                    label = { Text("SQL Query") },
                    textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
                    maxLines = 3,
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = { if (sqlInput.isNotBlank()) execute(sqlInput) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Run SQL")
                }
            }

            // Status Banner
            result?.let { res ->
                Text(
                    text = res.message,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.5.sp,
                    color = if (res.isError) nova.danger else nova.success
                )
                if (res.columns.isNotEmpty()) {
                    val hScroll = rememberScrollState()
                    Surface(
                        color = nova.codeBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(hScroll)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                        .padding(vertical = 7.dp)
                                ) {
                                    res.columns.forEach { col ->
                                        Text(
                                            text = col,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.width(136.dp).padding(horizontal = 8.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = nova.divider)
                            }
                            itemsIndexed(res.rows) { idx, row ->
                                Row(
                                    modifier = Modifier
                                        .background(
                                            if (idx % 2 == 0) nova.codeBg
                                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                                        )
                                        .clickable { }
                                        .padding(vertical = 6.dp)
                                ) {
                                    row.forEach { cell ->
                                        Text(
                                            text = cell,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.width(136.dp).padding(horizontal = 8.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = nova.divider.copy(alpha = 0.3f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
