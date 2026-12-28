package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.util.Base64
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.theme.NovaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.ZipFile

object DevToolsEngine {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    // --- Hashing & Encoding ---
    fun computeHash(input: ByteArray, algorithm: String): String {
        if (algorithm == "CRC32") {
            val crc = CRC32()
            crc.update(input)
            return crc.value.toString(16).padStart(8, '0').uppercase()
        }
        val md = MessageDigest.getInstance(algorithm)
        val digest = md.digest(input)
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun computeFileHashes(path: String): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val crc = CRC32()
            FileInputStream(file).use { fis ->
                val buf = ByteArray(16384)
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    md5.update(buf, 0, n)
                    sha1.update(buf, 0, n)
                    sha256.update(buf, 0, n)
                    crc.update(buf, 0, n)
                }
            }
            linkedMapOf(
                "MD5" to md5.digest().joinToString("") { "%02x".format(it) },
                "SHA-1" to sha1.digest().joinToString("") { "%02x".format(it) },
                "SHA-256" to sha256.digest().joinToString("") { "%02x".format(it) },
                "CRC32" to crc.value.toString(16).padStart(8, '0').uppercase()
            )
        }
    }

    fun encodeBase64(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    fun decodeBase64(text: String): String =
        String(Base64.decode(text.trim(), Base64.DEFAULT), Charsets.UTF_8)

    fun encodeUrl(text: String): String = URLEncoder.encode(text, "UTF-8")

    fun decodeUrl(text: String): String = URLDecoder.decode(text, "UTF-8")

    fun textToHex(text: String): String =
        text.toByteArray(Charsets.UTF_8).joinToString(" ") { "%02X".format(it) }

    fun hexToText(hex: String): String {
        val clean = hex.trim()
            .replace("\\s+".toRegex(), "")
            .removePrefix("0x")
            .removePrefix("0X")
        require(clean.length % 2 == 0) { "Hex length must be even" }
        require(clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            "Hex input contains non-hexadecimal characters"
        }
        val bytes = ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return String(bytes, Charsets.UTF_8)
    }

    fun textToUnicodeEscape(text: String): String =
        text.map { ch ->
            if (ch.code < 128) ch.toString() else "\\u%04x".format(ch.code)
        }.joinToString("")

    fun unicodeEscapeToText(input: String): String =
        "\\\\u([0-9a-fA-F]{4})".toRegex().replace(input) {
            it.groupValues[1].toInt(16).toChar().toString()
        }

    fun textToBinary(text: String): String =
        text.toByteArray(Charsets.UTF_8).joinToString(" ") {
            (it.toInt() and 0xFF).toString(2).padStart(8, '0')
        }

    fun rot13(text: String): String = buildString {
        for (c in text) {
            append(
                when (c) {
                    in 'a'..'z' -> 'a' + ((c - 'a' + 13) % 26)
                    in 'A'..'Z' -> 'A' + ((c - 'A' + 13) % 26)
                    else -> c
                }
            )
        }
    }

    // --- JSON Formatting ---
    fun formatJson(input: String, indentSpaces: Int = 2): Result<String> = runCatching {
        val trimmed = input.trim()
        when {
            trimmed.startsWith("{") -> JSONObject(trimmed).toString(indentSpaces)
            trimmed.startsWith("[") -> JSONArray(trimmed).toString(indentSpaces)
            else -> throw IllegalArgumentException("JSON must start with '{' or '['")
        }
    }

    fun minifyJson(input: String): Result<String> = runCatching {
        val trimmed = input.trim()
        when {
            trimmed.startsWith("{") -> JSONObject(trimmed).toString()
            trimmed.startsWith("[") -> JSONArray(trimmed).toString()
            else -> throw IllegalArgumentException("JSON must start with '{' or '['")
        }
    }

    // --- Magic Header Detection (Hex Viewer) ---
    fun detectFileMagic(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "Empty file"
        val hex = bytes.take(12).joinToString(" ") { "%02X".format(it) }
        return when {
            hex.startsWith("50 4B 03 04") -> "ZIP / APK / JAR Archive (PK\\x03\\x04)"
            hex.startsWith("64 65 78 0A") -> "Dalvik Executable (DEX)"
            hex.startsWith("53 51 4C 69 74 65") -> "SQLite 3 Database"
            hex.startsWith("89 50 4E 47") -> "PNG Image"
            hex.startsWith("FF D8 FF") -> "JPEG Image"
            hex.startsWith("47 49 46 38") -> "GIF Image"
            hex.startsWith("25 50 44 46") -> "PDF Document"
            hex.startsWith("7F 45 4C 46") -> "ELF Native Binary (.so)"
            hex.startsWith("CA FE BA BE") -> "Java Class File"
            hex.startsWith("52 49 46 46") -> "RIFF Container (WEBP/WAV/AVI)"
            hex.startsWith("1F 8B") -> "GZIP Compressed Stream"
            else -> "Text / Raw Binary"
        }
    }

    // --- LCS Line-by-Line Diff ---
    suspend fun computeDiff(leftText: String, rightText: String): List<DiffLine> = withContext(Dispatchers.Default) {
        val a = leftText.lines()
        val b = rightText.lines()
        val maxLines = 450
        val aTrim = if (a.size > maxLines) a.take(maxLines) else a
        val bTrim = if (b.size > maxLines) b.take(maxLines) else b
        val n = aTrim.size
        val m = bTrim.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (aTrim[i] == bTrim[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val out = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                aTrim[i] == bTrim[j] -> {
                    out.add(DiffLine(i + 1, j + 1, aTrim[i], DiffType.SAME))
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    out.add(DiffLine(i + 1, null, aTrim[i], DiffType.REMOVED))
                    i++
                }
                else -> {
                    out.add(DiffLine(null, j + 1, bTrim[j], DiffType.ADDED))
                    j++
                }
            }
        }
        while (i < n) {
            out.add(DiffLine(i + 1, null, aTrim[i], DiffType.REMOVED))
            i++
        }
        while (j < m) {
            out.add(DiffLine(null, j + 1, bTrim[j], DiffType.ADDED))
            j++
        }
        out
    }

    // --- Folder Compare ---
    suspend fun compareFolders(leftDir: String, rightDir: String): List<FolderCompareItem> =
        withContext(Dispatchers.IO) {
            val leftFiles = File(leftDir).listFiles()?.associateBy { it.name }.orEmpty()
            val rightFiles = File(rightDir).listFiles()?.associateBy { it.name }.orEmpty()
            val allNames = (leftFiles.keys + rightFiles.keys).sortedBy { it.lowercase() }
            allNames.map { name ->
                val l = leftFiles[name]
                val r = rightFiles[name]
                val le = l?.let {
                    FileEntry(it.name, it.absolutePath, it.isDirectory, if (it.isDirectory) 0 else it.length(), it.lastModified(), "")
                }
                val re = r?.let {
                    FileEntry(it.name, it.absolutePath, it.isDirectory, if (it.isDirectory) 0 else it.length(), it.lastModified(), "")
                }
                val status = when {
                    l != null && r == null -> CompareStatus.ONLY_LEFT
                    l == null && r != null -> CompareStatus.ONLY_RIGHT
                    l != null && r != null && l.isDirectory && r.isDirectory -> CompareStatus.SAME
                    l != null && r != null && l.length() == r.length() && (l.lastModified() / 1000 == r.lastModified() / 1000) -> CompareStatus.SAME
                    else -> CompareStatus.MODIFIED
                }
                FolderCompareItem(name, l?.isDirectory ?: r!!.isDirectory, le, re, status)
            }.sortedWith(compareByDescending<FolderCompareItem> { it.isDirectory }.thenBy { it.relativeName.lowercase() })
        }

    // --- Archive & APK Inspector ---
    suspend fun inspectArchive(context: Context, archivePath: String): Result<ArchiveInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(archivePath)
                var totalEntries = 0
                var totalUncompressed = 0L
                var totalCompressed = 0L
                val dexFiles = mutableListOf<String>()
                val nativeAbis = linkedSetOf<String>()
                val metaInf = mutableListOf<String>()
                var resCount = 0
                var assetCount = 0
                var hasManifest = false
                var hasArsc = false
                val items = mutableListOf<ArchiveItem>()

                ZipFile(file).use { zip ->
                    val enum = zip.entries()
                    while (enum.hasMoreElements()) {
                        val e = enum.nextElement()
                        totalEntries++
                        val uSize = e.size.coerceAtLeast(0L)
                        val cSize = e.compressedSize.coerceAtLeast(0L)
                        totalUncompressed += uSize
                        totalCompressed += cSize
                        val name = e.name
                        when {
                            name == "AndroidManifest.xml" -> hasManifest = true
                            name == "resources.arsc" -> hasArsc = true
                            name.endsWith(".dex") -> dexFiles.add(name)
                            name.startsWith("lib/") -> {
                                val parts = name.split("/")
                                if (parts.size >= 3) nativeAbis.add(parts[1])
                            }
                            name.startsWith("META-INF/") && !e.isDirectory -> metaInf.add(name.removePrefix("META-INF/"))
                            name.startsWith("res/") && !e.isDirectory -> resCount++
                            name.startsWith("assets/") && !e.isDirectory -> assetCount++
                        }
                        if (items.size < 250) {
                            items.add(ArchiveItem(name, e.isDirectory, uSize, cSize, e.crc))
                        }
                    }
                }

                // Real PackageManager archive parsing for .apk files (zero restricted permissions!)
                var pkgName: String? = null
                var verName: String? = null
                var verCode: Long? = null
                var minSdk: Int? = null
                var targetSdk: Int? = null
                var perms: List<String> = emptyList()
                var acts: List<String> = emptyList()

                if (file.extension.equals("apk", ignoreCase = true)) {
                    runCatching {
                        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES
                        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            context.packageManager.getPackageArchiveInfo(
                                archivePath,
                                PackageManager.PackageInfoFlags.of(flags.toLong())
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            context.packageManager.getPackageArchiveInfo(archivePath, flags)
                        }
                        if (info != null) {
                            pkgName = info.packageName
                            verName = info.versionName
                            verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
                                @Suppress("DEPRECATION")
                                info.versionCode.toLong()
                            }
                            minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) info.applicationInfo?.minSdkVersion else null
                            targetSdk = info.applicationInfo?.targetSdkVersion
                            perms = info.requestedPermissions?.toList().orEmpty()
                            acts = info.activities?.map { it.name }.orEmpty()
                        }
                    }
                }

                ArchiveInfo(
                    path = archivePath,
                    fileName = file.name,
                    fileSize = file.length(),
                    totalEntries = totalEntries,
                    totalUncompressed = totalUncompressed,
                    totalCompressed = totalCompressed,
                    dexFiles = dexFiles.sorted(),
                    nativeAbis = nativeAbis.toList(),
                    metaInfFiles = metaInf.sorted(),
                    resCount = resCount,
                    assetCount = assetCount,
                    hasManifest = hasManifest,
                    hasResourcesArsc = hasArsc,
                    packageName = pkgName,
                    versionName = verName,
                    versionCode = verCode,
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    permissions = perms,
                    activities = acts,
                    topEntries = items
                )
            }
        }

    // --- Real SQLite Inspector ---
    suspend fun loadSqliteTables(dbPath: String): Result<List<SqliteTableInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)
            val tables = mutableListOf<SqliteTableInfo>()
            try {
                val c = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
                    null
                )
                val tableNames = mutableListOf<String>()
                c.use { while (it.moveToNext()) tableNames.add(it.getString(0)) }

                for (tName in tableNames) {
                    val count = db.rawQuery("SELECT COUNT(*) FROM \"$tName\"", null).use { cc ->
                        if (cc.moveToFirst()) cc.getInt(0) else 0
                    }
                    val cols = mutableListOf<SqliteColumnInfo>()
                    db.rawQuery("PRAGMA table_info(\"$tName\")", null).use { pc ->
                        while (pc.moveToNext()) {
                            cols.add(
                                SqliteColumnInfo(
                                    name = pc.getString(1),
                                    type = pc.getString(2) ?: "TEXT",
                                    isPrimaryKey = pc.getInt(5) > 0
                                )
                            )
                        }
                    }
                    tables.add(SqliteTableInfo(tName, count, cols))
                }
            } finally {
                db.close()
            }
            tables
        }
    }

    suspend fun runSqliteQuery(dbPath: String, sql: String): SqliteQueryResult = withContext(Dispatchers.IO) {
        val trimmed = sql.trim()
        val isSelect = trimmed.startsWith("SELECT", ignoreCase = true) ||
            trimmed.startsWith("PRAGMA", ignoreCase = true) ||
            trimmed.startsWith("EXPLAIN", ignoreCase = true)
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(
                dbPath,
                null,
                if (isSelect) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
            )
            if (isSelect) {
                db.rawQuery(trimmed, null).use { cursor ->
                    val cols = cursor.columnNames.toList()
                    val rows = mutableListOf<List<String>>()
                    var limit = 0
                    while (cursor.moveToNext() && limit < 200) {
                        rows.add(cols.indices.map { i ->
                            when (cursor.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                android.database.Cursor.FIELD_TYPE_BLOB -> "<BLOB ${cursor.getBlob(i).size}B>"
                                else -> cursor.getString(i) ?: ""
                            }
                        })
                        limit++
                    }
                    SqliteQueryResult(cols, rows, "${rows.size} row(s) returned")
                }
            } else {
                db.execSQL(trimmed)
                SqliteQueryResult(emptyList(), emptyList(), "Query executed successfully")
            }
        } catch (e: Exception) {
            SqliteQueryResult(emptyList(), emptyList(), e.message ?: "SQL error", isError = true)
        } finally {
            db?.close()
        }
    }

    // --- Real OkHttp Network Tester (NPMan style) ---
    suspend fun sendHttpRequest(
        method: String,
        url: String,
        headersText: String,
        bodyText: String
    ): HttpResponseData = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val builder = Request.Builder().url(url.trim())
            headersText.lines().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    if (key.isNotEmpty()) builder.addHeader(key, value)
                }
            }
            val upperMethod = method.uppercase()
            val reqBody = if (upperMethod in setOf("POST", "PUT", "PATCH")) {
                val contentType = if (bodyText.trim().startsWith("{") || bodyText.trim().startsWith("[")) {
                    "application/json; charset=utf-8"
                } else {
                    "text/plain; charset=utf-8"
                }
                bodyText.toRequestBody(contentType.toMediaTypeOrNull())
            } else null
            builder.method(upperMethod, reqBody)

            httpClient.newCall(builder.build()).execute().use { resp ->
                val duration = System.currentTimeMillis() - start
                val rawBody = resp.body?.string().orEmpty()
                val formattedBody = formatJson(rawBody, 2).getOrDefault(rawBody)
                val respHeaders = resp.headers.toMultimap().flatMap { (k, vals) -> vals.map { k to it } }
                HttpResponseData(
                    statusCode = resp.code,
                    statusMessage = resp.message.ifEmpty { "OK" },
                    durationMs = duration,
                    headers = respHeaders,
                    body = formattedBody,
                    sizeBytes = rawBody.toByteArray(Charsets.UTF_8).size.toLong()
                )
            }
        } catch (e: Exception) {
            HttpResponseData(
                statusCode = 0,
                statusMessage = e.javaClass.simpleName,
                durationMs = System.currentTimeMillis() - start,
                headers = emptyList(),
                body = e.message ?: "Request failed",
                sizeBytes = 0L,
                isError = true
            )
        }
    }

    // --- Lightweight Code Syntax Highlighter ---
    fun highlightCode(code: String, extension: String, colors: NovaColors): AnnotatedString {
        if (code.length > 30_000) return AnnotatedString(code)
        val ext = extension.lowercase()
        return buildAnnotatedString {
            append(code)
            when (ext) {
                "json" -> {
                    Regex("\"[^\"]*\"\\s*:").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeTag, fontWeight = FontWeight.Medium), it.range.first, it.range.last)
                    }
                    Regex(":\\s*\"[^\"]*\"").findAll(code).forEach {
                        val s = code.indexOf('"', it.range.first)
                        if (s >= 0) addStyle(SpanStyle(color = colors.codeString), s, it.range.last + 1)
                    }
                    Regex("\\b(true|false|null)\\b").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeKeyword, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                    }
                    Regex("\\b-?\\d+(\\.\\d+)?\\b").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeNumber), it.range.first, it.range.last + 1)
                    }
                }
                "xml", "html", "svg" -> {
                    Regex("</?[a-zA-Z0-9_:.-]+|/?>").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeTag, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                    }
                    Regex("\\b[a-zA-Z_:][a-zA-Z0-9_:.-]*=").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeKeyword), it.range.first, it.range.last)
                    }
                    Regex("\"[^\"]*\"").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeString), it.range.first, it.range.last + 1)
                    }
                    Regex("<!--[\\s\\S]*?-->").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeComment), it.range.first, it.range.last + 1)
                    }
                }
                "smali" -> {
                    Regex("^\\s*\\.[a-zA-Z-]+", RegexOption.MULTILINE).findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeTag, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                    }
                    Regex("\\b(invoke-[a-z]+|const-string|return-void|return|move-[a-z]+|goto|if-[a-z]+|new-instance)\\b").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeKeyword), it.range.first, it.range.last + 1)
                    }
                    Regex("\"[^\"]*\"").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeString), it.range.first, it.range.last + 1)
                    }
                    Regex("#.*$", RegexOption.MULTILINE).findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeComment), it.range.first, it.range.last + 1)
                    }
                }
                else -> {
                    Regex("\\b(fun|val|var|class|object|interface|if|else|when|for|while|return|import|package|public|private|protected|void|int|String|boolean|true|false|null|SELECT|FROM|WHERE|INSERT|UPDATE|DELETE|CREATE|TABLE|echo|fi|then)\\b").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeKeyword, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                    }
                    Regex("\"[^\"]*\"|'[^']*'").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeString), it.range.first, it.range.last + 1)
                    }
                    Regex("\\b\\d+(\\.\\d+)?\\b").findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeNumber), it.range.first, it.range.last + 1)
                    }
                    Regex("(//.*|#.*)", RegexOption.MULTILINE).findAll(code).forEach {
                        addStyle(SpanStyle(color = colors.codeComment), it.range.first, it.range.last + 1)
                    }
                }
            }
        }
    }

    // --- Batch Rename Name Generator ---
    fun previewBatchRename(
        originalName: String,
        index: Int,
        findText: String,
        replaceText: String,
        prefix: String,
        suffix: String,
        caseMode: Int, // 0=keep, 1=lower, 2=upper, 3=title
        appendIndex: Boolean,
        startIndex: Int
    ): String {
        val dot = originalName.lastIndexOf('.')
        var base = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""

        if (findText.isNotEmpty()) {
            base = base.replace(findText, replaceText)
        }
        base = "$prefix$base$suffix"
        if (appendIndex) {
            base = "${base}_${(startIndex + index).toString().padStart(3, '0')}"
        }
        base = when (caseMode) {
            1 -> base.lowercase()
            2 -> base.uppercase()
            3 -> base.split(" ", "_", "-").joinToString(" ") { w ->
                w.replaceFirstChar { it.uppercase() }
            }
            else -> base
        }
        return "$base$ext"
    }

    // --- Color Helpers ---
    fun parseHexColor(hex: String): Color? {
        val clean = hex.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
        return runCatching {
            when (clean.length) {
                6 -> Color(("FF$clean").toLong(16))
                8 -> Color(clean.toLong(16))
                else -> null
            }
        }.getOrNull()
    }
}
