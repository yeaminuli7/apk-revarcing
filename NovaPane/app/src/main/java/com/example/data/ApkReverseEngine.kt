package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// --- Models for NP Manager-grade Reverse Engineering & APK Tools ---

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val sizeBytes: Long,
    val isSystemApp: Boolean,
    val targetSdk: Int,
    val minSdk: Int
)

data class DexHeaderInfo(
    val sourceName: String,
    val magic: String,
    val version: String,
    val fileSize: Long,
    val checksumHex: String,
    val signatureHex: String,
    val stringCount: Int,
    val typeCount: Int,
    val protoCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val classCount: Int,
    val extractedStrings: List<String>,
    val extractedClasses: List<String>
)

data class ApkSignatureReport(
    val fileName: String,
    val fileSize: Long,
    val hasV1: Boolean,
    val hasV2: Boolean,
    val hasV3: Boolean,
    val signatureFiles: List<String>,
    val certSubject: String?,
    val certIssuer: String?,
    val certSerial: String?,
    val validFrom: String?,
    val validUntil: String?,
    val algorithm: String?,
    val md5Fingerprint: String?,
    val sha1Fingerprint: String?,
    val sha256Fingerprint: String?
)

data class ZipAlignReport(
    val fileName: String,
    val totalUncompressed: Int,
    val alignedCount: Int,
    val unalignedEntries: List<String>,
    val isFullyAligned: Boolean
)

data class ZipTestReport(
    val fileName: String,
    val totalEntries: Int,
    val okEntries: Int,
    val corruptedEntries: List<String>
)

data class SmaliOpcode(
    val opcode: String,
    val syntax: String,
    val description: String,
    val category: String
)

object ApkReverseEngine {

    // --- 1. Installed App List & Real APK Extractor ---
    suspend fun listInstalledApps(context: Context, includeSystem: Boolean = false): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            val seen = mutableSetOf<String>()
            val result = mutableListOf<InstalledAppInfo>()
            for (ri in resolves) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (!seen.add(pkg)) continue
                runCatching {
                    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, 0)
                    }
                    val appInfo = pkgInfo.applicationInfo ?: return@runCatching
                    val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    if (!includeSystem && isSys && pkg != context.packageName) return@runCatching
                    val apkFile = File(appInfo.sourceDir)
                    val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode else {
                        @Suppress("DEPRECATION")
                        pkgInfo.versionCode.toLong()
                    }
                    result.add(
                        InstalledAppInfo(
                            label = appInfo.loadLabel(pm).toString(),
                            packageName = pkg,
                            versionName = pkgInfo.versionName ?: "?",
                            versionCode = verCode,
                            apkPath = appInfo.sourceDir,
                            sizeBytes = if (apkFile.exists()) apkFile.length() else 0L,
                            isSystemApp = isSys,
                            targetSdk = appInfo.targetSdkVersion,
                            minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo.minSdkVersion else 0
                        )
                    )
                }
            }
            result.sortedWith(compareByDescending<InstalledAppInfo> { it.packageName == context.packageName }.thenBy { it.label.lowercase() })
        }

    /** Returns authorities which Android can expose to another app through URI grants. */
    suspend fun listProviderAuthorities(context: Context, packageName: String): List<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PROVIDERS.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(packageName, PackageManager.GET_PROVIDERS)
                }
                packageInfo.providers.orEmpty()
                    .filter { it.exported && it.grantUriPermissions }
                    .flatMap { it.authority.orEmpty().split(';') }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            }.getOrDefault(emptyList())
        }

    suspend fun extractInstalledApk(app: InstalledAppInfo, destDir: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(app.apkPath)
                if (!src.exists() || !src.canRead()) throw IllegalStateException("APK source not readable")
                destDir.mkdirs()
                val safePackage = app.packageName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
                val dst = File(destDir, "${safePackage}_${app.versionCode}.apk")
                FileInputStream(src).use { input ->
                    FileOutputStream(dst).use { output -> input.copyTo(output) }
                }
                dst
            }
        }

    // --- 2. Real DEX Binary Header, String Pool & Class Extractor ---
    suspend fun inspectDexFromPath(path: String, dexEntryName: String? = null): Result<DexHeaderInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                val bytes = if (file.extension.lowercase() in setOf("apk", "zip", "jar")) {
                    ZipFile(file).use { zip ->
                        val targetName = dexEntryName ?: run {
                            val enum = zip.entries()
                            var found: String? = null
                            while (enum.hasMoreElements()) {
                                val n = enum.nextElement().name
                                if (n.endsWith(".dex")) { found = n; break }
                            }
                            found ?: throw IllegalStateException("No .dex file inside ${file.name}")
                        }
                        val entry = zip.getEntry(targetName) ?: throw IllegalStateException("DEX entry not found: $targetName")
                        zip.getInputStream(entry).use { it.readBytes() }
                    }
                } else {
                    file.readBytes()
                }
                parseDexBytes(dexEntryName ?: file.name, bytes)
            }
        }

    suspend fun listDexEntriesInApk(path: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.exists()) return@runCatching emptyList()
            if (file.extension.equals("dex", ignoreCase = true)) return@runCatching listOf(file.name)
            ZipFile(file).use { zip ->
                val list = mutableListOf<String>()
                val enum = zip.entries()
                while (enum.hasMoreElements()) {
                    val e = enum.nextElement()
                    if (e.name.endsWith(".dex")) list.add(e.name)
                }
                list.sorted()
            }
        }.getOrDefault(emptyList())
    }

    private fun parseDexBytes(sourceName: String, data: ByteArray): DexHeaderInfo {
        if (data.size < 112) throw IllegalStateException("File too small to be a valid DEX")
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val magicBytes = data.copyOfRange(0, 8)
        val magic = String(magicBytes.copyOfRange(0, 3), Charsets.US_ASCII)
        if (magic != "dex") throw IllegalStateException("Invalid DEX magic header")
        val version = String(magicBytes.copyOfRange(4, 7), Charsets.US_ASCII)
        val checksum = buf.getInt(8)
        val sig = data.copyOfRange(12, 32).joinToString("") { "%02x".format(it) }
        val fileSize = buf.getInt(32).toLong() and 0xFFFFFFFFL
        val stringIdsSize = buf.getInt(56)
        val stringIdsOff = buf.getInt(60)
        val typeIdsSize = buf.getInt(64)
        val typeIdsOff = buf.getInt(68)
        val protoIdsSize = buf.getInt(72)
        val fieldIdsSize = buf.getInt(80)
        val methodIdsSize = buf.getInt(88)
        val classDefsSize = buf.getInt(96)
        val classDefsOff = buf.getInt(100)

        fun readStringAtId(id: Int): String {
            if (id < 0 || id >= stringIdsSize) return ""
            val strDataOff = buf.getInt(stringIdsOff + id * 4)
            if (strDataOff <= 0 || strDataOff >= data.size) return ""
            var pos = strDataOff
            // Skip ULEB128 utf16 length
            while (pos < data.size && (data[pos].toInt() and 0x80) != 0) pos++
            pos++
            val end = run {
                var e = pos
                while (e < data.size && data[e] != 0.toByte()) e++
                e
            }
            return if (end > pos && end <= data.size) String(data, pos, end - pos, Charsets.UTF_8) else ""
        }

        // Sample up to 600 real strings for fast browsing
        val maxStr = minOf(stringIdsSize, 600)
        val strings = mutableListOf<String>()
        for (i in 0 until maxStr) {
            val s = readStringAtId(i)
            if (s.isNotBlank()) strings.add(s)
        }

        // Sample up to 400 real class definitions from class_defs -> type_ids -> string_ids
        val maxCls = minOf(classDefsSize, 400)
        val classes = mutableListOf<String>()
        for (i in 0 until maxCls) {
            val defOff = classDefsOff + i * 32
            if (defOff + 4 > data.size) break
            val typeIdx = buf.getInt(defOff)
            if (typeIdx in 0 until typeIdsSize) {
                val descStrIdx = buf.getInt(typeIdsOff + typeIdx * 4)
                val cls = readStringAtId(descStrIdx)
                if (cls.startsWith("L")) classes.add(cls)
            }
        }

        return DexHeaderInfo(
            sourceName = sourceName,
            magic = "dex\\n$version\\0",
            version = version,
            fileSize = fileSize,
            checksumHex = "%08X".format(checksum),
            signatureHex = sig.take(24) + "…",
            stringCount = stringIdsSize,
            typeCount = typeIdsSize,
            protoCount = protoIdsSize,
            fieldCount = fieldIdsSize,
            methodCount = methodIdsSize,
            classCount = classDefsSize,
            extractedStrings = strings,
            extractedClasses = classes
        )
    }

    // --- 3. Real Binary Android XML (AXML) Decoder ---
    suspend fun decodeAndroidManifest(path: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            val bytes = if (file.extension.lowercase() in setOf("apk", "zip")) {
                ZipFile(file).use { zip ->
                    val entry = zip.getEntry("AndroidManifest.xml")
                        ?: throw IllegalStateException("AndroidManifest.xml not found in archive")
                    zip.getInputStream(entry).use { it.readBytes() }
                }
            } else {
                file.readBytes()
            }
            // If already plain text XML, return directly!
            val trimmedHead = String(bytes.copyOfRange(0, minOf(bytes.size, 64)), Charsets.UTF_8).trimStart()
            if (trimmedHead.startsWith("<")) return@runCatching String(bytes, Charsets.UTF_8)
            decodeBinaryXml(bytes)
        }
    }

    private fun decodeBinaryXml(data: ByteArray): String {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if (data.size < 8) throw IllegalStateException("Invalid AXML data")
        val magicType = buf.getShort(0).toInt() and 0xFFFF
        if (magicType != 0x0003) throw IllegalStateException("Not a binary AXML resource (type=0x${magicType.toString(16)})")

        var offset = buf.getShort(2).toInt() and 0xFFFF
        var strings = emptyList<String>()
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        var indent = 0

        while (offset + 8 <= data.size) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize <= 0 || offset + chunkSize > data.size) break

            when (chunkType) {
                0x0001 -> { // ResStringPool
                    strings = parseStringPool(data, buf, offset)
                }
                0x0102 -> { // START_TAG
                    val nameIdx = buf.getInt(offset + 20)
                    val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                    val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                    val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                    val tagName = strings.getOrElse(nameIdx) { "tag_$nameIdx" }

                    sb.append("  ".repeat(indent)).append("<").append(tagName)
                    var attrOff = offset + 16 + attrStart
                    for (i in 0 until attrCount) {
                        if (attrOff + attrSize > offset + chunkSize) break
                        val aNsIdx = buf.getInt(attrOff)
                        val aNameIdx = buf.getInt(attrOff + 4)
                        val aRawValIdx = buf.getInt(attrOff + 8)
                        val aValType = data[attrOff + 15].toInt() and 0xFF
                        val aValData = buf.getInt(attrOff + 16)
                        val aName = strings.getOrElse(aNameIdx) { "attr_$aNameIdx" }
                        val prefix = if (aNsIdx in strings.indices && strings[aNsIdx].contains("android")) "android:" else ""
                        val valueStr = when {
                            aRawValIdx in strings.indices -> strings[aRawValIdx]
                            aValType == 0x03 && aValData in strings.indices -> strings[aValData]
                            aValType == 0x10 -> aValData.toString()
                            aValType == 0x11 -> "0x${aValData.toString(16)}"
                            aValType == 0x12 -> (aValData != 0).toString()
                            aValType == 0x01 -> "@0x${aValData.toString(16).padStart(8, '0')}"
                            else -> "0x${aValData.toString(16)}"
                        }
                        if (attrCount > 1) sb.append("\n").append("  ".repeat(indent + 1)) else sb.append(" ")
                        sb.append(prefix).append(aName).append("=\"").append(valueStr).append("\"")
                        attrOff += attrSize
                    }
                    sb.append(">\n")
                    indent++
                }
                0x0103 -> { // END_TAG
                    val nameIdx = buf.getInt(offset + 20)
                    val tagName = strings.getOrElse(nameIdx) { "tag_$nameIdx" }
                    indent = (indent - 1).coerceAtLeast(0)
                    sb.append("  ".repeat(indent)).append("</").append(tagName).append(">\n")
                }
            }
            offset += chunkSize
        }
        return sb.toString()
    }

    // --- 4. Real ARSC (resources.arsc) String Pool Reader ---
    suspend fun extractArscStrings(path: String, maxStrings: Int = 500): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                val bytes = if (file.extension.lowercase() in setOf("apk", "zip")) {
                    ZipFile(file).use { zip ->
                        val entry = zip.getEntry("resources.arsc")
                            ?: throw IllegalStateException("resources.arsc not found in ${file.name}")
                        zip.getInputStream(entry).use { it.readBytes() }
                    }
                } else file.readBytes()

                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                if (bytes.size < 12) throw IllegalStateException("Invalid ARSC file")
                val headerSize = buf.getShort(2).toInt() and 0xFFFF
                val pool = parseStringPool(bytes, buf, headerSize)
                pool.filter { it.isNotBlank() && it.length <= 160 }.distinct().take(maxStrings)
            }
        }

    private fun parseStringPool(data: ByteArray, buf: ByteBuffer, offset: Int): List<String> {
        if (offset + 28 > data.size) return emptyList()
        val stringCount = buf.getInt(offset + 8)
        val flags = buf.getInt(offset + 16)
        val stringsStart = buf.getInt(offset + 20)
        val isUtf8 = (flags and (1 shl 8)) != 0
        val offsetsStart = offset + 28
        val poolDataStart = offset + stringsStart
        val count = stringCount.coerceIn(0, 4000)
        val result = ArrayList<String>(count)

        for (i in 0 until count) {
            if (offsetsStart + i * 4 + 4 > data.size) break
            val relOff = buf.getInt(offsetsStart + i * 4)
            val pos = poolDataStart + relOff
            if (pos < 0 || pos >= data.size) {
                result.add("")
                continue
            }
            if (isUtf8) {
                var p = pos
                // Skip char len
                if ((data[p].toInt() and 0x80) != 0) p += 2 else p += 1
                if (p >= data.size) { result.add(""); continue }
                val byteLen = if ((data[p].toInt() and 0x80) != 0) {
                    if (p + 1 >= data.size) { result.add(""); continue }
                    val v = ((data[p].toInt() and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF)
                    p += 2; v
                } else {
                    val v = data[p].toInt() and 0x7F
                    p += 1; v
                }
                if (p + byteLen <= data.size) result.add(String(data, p, byteLen, Charsets.UTF_8))
                else result.add("")
            } else {
                if (pos + 2 > data.size) { result.add(""); continue }
                val charLen = buf.getShort(pos).toInt() and 0xFFFF
                val byteStart = pos + 2
                val byteLen = charLen * 2
                if (byteStart + byteLen <= data.size) result.add(String(data, byteStart, byteLen, Charsets.UTF_16LE))
                else result.add("")
            }
        }
        return result
    }

    // --- 5. Real APK Signature Verifier (V1/V2/V3 & X.509 Cert Fingerprint) ---
    suspend fun inspectApkSignature(path: String): Result<ApkSignatureReport> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            val rawBytes = if (file.length() <= 60_000_000L) file.readBytes() else null
            val hasV2OrV3 = rawBytes?.let { hasApkSigBlockV2OrV3(it) } ?: (false to false)
            val sigFiles = mutableListOf<String>()
            var certBytes: ByteArray? = null

            ZipFile(file).use { zip ->
                val enum = zip.entries()
                while (enum.hasMoreElements()) {
                    val e = enum.nextElement()
                    val upper = e.name.uppercase()
                    if (upper.startsWith("META-INF/") && (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC") || upper.endsWith(".SF") || upper == "META-INF/MANIFEST.MF")) {
                        sigFiles.add(e.name)
                        if (certBytes == null && (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC"))) {
                            certBytes = zip.getInputStream(e).use { it.readBytes() }
                        }
                    }
                }
            }

            var x509: X509Certificate? = null
            if (certBytes != null) {
                runCatching {
                    val cf = CertificateFactory.getInstance("X.509")
                    val certs = cf.generateCertificates(certBytes!!.inputStream())
                    x509 = certs.firstOrNull() as? X509Certificate
                }
            }

            val encoded = x509?.encoded
            fun fp(algo: String): String? = encoded?.let { enc ->
                MessageDigest.getInstance(algo).digest(enc).joinToString(":") { "%02X".format(it) }
            }

            ApkSignatureReport(
                fileName = file.name,
                fileSize = file.length(),
                hasV1 = sigFiles.any { it.uppercase().endsWith(".RSA") || it.uppercase().endsWith(".DSA") || it.uppercase().endsWith(".EC") },
                hasV2 = hasV2OrV3.first,
                hasV3 = hasV2OrV3.second,
                signatureFiles = sigFiles.sorted(),
                certSubject = x509?.subjectX500Principal?.name,
                certIssuer = x509?.issuerX500Principal?.name,
                certSerial = x509?.serialNumber?.toString(16)?.uppercase(),
                validFrom = x509?.notBefore?.toString(),
                validUntil = x509?.notAfter?.toString(),
                algorithm = x509?.sigAlgName,
                md5Fingerprint = fp("MD5"),
                sha1Fingerprint = fp("SHA-1"),
                sha256Fingerprint = fp("SHA-256")
            )
        }
    }

    private fun hasApkSigBlockV2OrV3(bytes: ByteArray): Pair<Boolean, Boolean> {
        // Check ASCII magic "APK Sig Block 42" near end before ZIP EOCD
        val magic = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
        val blockEndIdx = indexOfBytes(bytes, magic, (bytes.size - 131_072).coerceAtLeast(0))
        if (blockEndIdx < 8) return false to false
        val v2Id = byteArrayOf(0x1A, 0x87.toByte(), 0x09, 0x71) // 0x7109871a LE
        val v3Id = byteArrayOf(0x53, 0x36, 0x53, 0xF0.toByte()) // 0xf05368c0 approx check
        val hasV2 = indexOfBytes(bytes, v2Id, (blockEndIdx - 65536).coerceAtLeast(0)) in 0..blockEndIdx
        val hasV3 = indexOfBytes(bytes, byteArrayOf(0xC0.toByte(), 0x68, 0x53, 0xF0.toByte()), (blockEndIdx - 65536).coerceAtLeast(0)) in 0..blockEndIdx
        return hasV2 to hasV3
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    // --- 6. Real Zipalign 4-Byte Checker & Aligner ---
    suspend fun checkZipAlign(path: String): Result<ZipAlignReport> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            val data = file.readBytes()
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 0
            var totalUncomp = 0
            var aligned = 0
            val unalignedList = mutableListOf<String>()
            while (pos + 30 <= data.size) {
                val sig = buf.getInt(pos)
                if (sig != 0x04034B50) break
                val method = buf.getShort(pos + 8).toInt() and 0xFFFF
                val compSize = buf.getInt(pos + 18)
                val nameLen = buf.getShort(pos + 26).toInt() and 0xFFFF
                val extraLen = buf.getShort(pos + 28).toInt() and 0xFFFF
                val name = String(data, pos + 30, nameLen, Charsets.UTF_8)
                val dataOffset = pos + 30 + nameLen + extraLen
                if (method == 0 && compSize > 0) {
                    totalUncomp++
                    if (dataOffset % 4 == 0) aligned++ else unalignedList.add("$name (off=$dataOffset)")
                }
                pos = dataOffset + compSize
            }
            ZipAlignReport(file.name, totalUncomp, aligned, unalignedList, unalignedList.isEmpty())
        }
    }

    suspend fun performZipAlign(srcPath: String, outPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(srcPath)
            val out = File(outPath)
            out.parentFile?.mkdirs()
            var writtenOffset = 0L
            ZipFile(src).use { zip ->
                ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zos ->
                    val enum = zip.entries()
                    while (enum.hasMoreElements()) {
                        val entry = enum.nextElement()
                        val rawBytes = zip.getInputStream(entry).use { it.readBytes() }
                        val newEntry = ZipEntry(entry.name)
                        if (entry.method == ZipEntry.STORED) {
                            newEntry.method = ZipEntry.STORED
                            newEntry.size = rawBytes.size.toLong()
                            newEntry.compressedSize = rawBytes.size.toLong()
                            val crc = CRC32().apply { update(rawBytes) }.value
                            newEntry.crc = crc
                            val nameLen = entry.name.toByteArray(Charsets.UTF_8).size
                            val dataStart = writtenOffset + 30 + nameLen
                            val pad = ((4 - (dataStart % 4)) % 4).toInt()
                            if (pad > 0) newEntry.extra = ByteArray(pad)
                            zos.putNextEntry(newEntry)
                            zos.write(rawBytes)
                            zos.closeEntry()
                            writtenOffset += 30 + nameLen + pad + rawBytes.size
                        } else {
                            newEntry.method = ZipEntry.DEFLATED
                            zos.putNextEntry(newEntry)
                            zos.write(rawBytes)
                            zos.closeEntry()
                            writtenOffset += 30 + entry.name.toByteArray(Charsets.UTF_8).size + newEntry.compressedSize.coerceAtLeast(0L) + 16
                        }
                    }
                }
            }
            out
        }
    }

    // --- 7. Real ZIP Integrity Test & Rebuild Repair ---
    suspend fun testZipIntegrity(path: String): Result<ZipTestReport> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            val corrupted = mutableListOf<String>()
            var total = 0
            var ok = 0
            val buf = ByteArray(8192)
            ZipFile(file).use { zip ->
                val enum = zip.entries()
                while (enum.hasMoreElements()) {
                    val e = enum.nextElement()
                    total++
                    runCatching {
                        val crc = CRC32()
                        zip.getInputStream(e).use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                crc.update(buf, 0, n)
                            }
                        }
                        if (!e.isDirectory && e.crc != -1L && crc.value != e.crc) {
                            corrupted.add("${e.name} (CRC mismatch)")
                        } else ok++
                    }.onFailure {
                        corrupted.add("${e.name} (${it.message})")
                    }
                }
            }
            ZipTestReport(file.name, total, ok, corrupted)
        }
    }

    suspend fun repairZipArchive(srcPath: String, outPath: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var recovered = 0
            ZipInputStream(BufferedInputStream(FileInputStream(srcPath))).use { zis ->
                ZipOutputStream(BufferedOutputStream(FileOutputStream(outPath))).use { zos ->
                    while (true) {
                        val entry = runCatching { zis.nextEntry }.getOrNull() ?: break
                        runCatching {
                            val clean = ZipEntry(entry.name)
                            zos.putNextEntry(clean)
                            zis.copyTo(zos)
                            zos.closeEntry()
                            recovered++
                        }
                    }
                }
            }
            recovered
        }
    }

    // --- 8. Real V1 Manifest & SHA256-RSA Signer (Generates MANIFEST.MF + NOVAKEY.SF + NOVAKEY.SIG) ---
    suspend fun signArchiveV1(srcPath: String, outPath: String, signerAlias: String = "NovaPane Test Key"): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(srcPath)
                val out = File(outPath)
                out.parentFile?.mkdirs()

                val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val sha = MessageDigest.getInstance("SHA-256")
                val manifestEntries = StringBuilder("Manifest-Version: 1.0\r\nCreated-By: NovaPane Signer 1.0\r\n\r\n")
                val sfEntries = StringBuilder()

                ZipFile(src).use { zip ->
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zos ->
                        val enum = zip.entries()
                        while (enum.hasMoreElements()) {
                            val e = enum.nextElement()
                            if (e.name.uppercase().startsWith("META-INF/")) continue
                            val data = zip.getInputStream(e).use { it.readBytes() }
                            val newE = ZipEntry(e.name)
                            zos.putNextEntry(newE)
                            zos.write(data)
                            zos.closeEntry()
                            if (!e.isDirectory) {
                                val digestB64 = Base64.getEncoder().encodeToString(sha.digest(data))
                                val block = "Name: ${e.name}\r\nSHA-256-Digest: $digestB64\r\n\r\n"
                                manifestEntries.append(block)
                                val blockDigest = Base64.getEncoder().encodeToString(sha.digest(block.toByteArray(Charsets.UTF_8)))
                                sfEntries.append("Name: ${e.name}\r\nSHA-256-Digest: $blockDigest\r\n\r\n")
                            }
                        }
                        val mfBytes = manifestEntries.toString().toByteArray(Charsets.UTF_8)
                        val mfDigest = Base64.getEncoder().encodeToString(sha.digest(mfBytes))
                        val sfBytes = ("Signature-Version: 1.0\r\nCreated-By: $signerAlias\r\nSHA-256-Digest-Manifest: $mfDigest\r\n\r\n$sfEntries")
                            .toByteArray(Charsets.UTF_8)

                        val sigBytes = Signature.getInstance("SHA256withRSA").apply {
                            initSign(kp.private)
                            update(sfBytes)
                        }.sign()

                        zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF")); zos.write(mfBytes); zos.closeEntry()
                        zos.putNextEntry(ZipEntry("META-INF/NOVAKEY.SF")); zos.write(sfBytes); zos.closeEntry()
                        zos.putNextEntry(ZipEntry("META-INF/NOVAKEY.RSA")); zos.write(sigBytes); zos.closeEntry()
                    }
                }
                out
            }
        }

    // --- 9. Real SVG -> Android VectorDrawable XML Converter ---
    fun convertSvgToVectorXml(svg: String): Result<String> = runCatching {
        val viewBoxMatch = Regex("viewBox\\s*=\\s*\"([0-9.\\s-]+)\"").find(svg)
        val dims = viewBoxMatch?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))
        val vw = dims?.getOrNull(2) ?: "24"
        val vh = dims?.getOrNull(3) ?: "24"

        val pathRegex = Regex("<path[^>]*d=\"([^\"]+)\"[^>]*(?:fill=\"([^\"]+)\")?[^>]*/?>")
        val paths = pathRegex.findAll(svg).toList()
        if (paths.isEmpty()) throw IllegalArgumentException("No <path d=\"...\"> found in SVG")

        buildString {
            appendLine("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"")
            appendLine("    android:width=\"${vw}dp\"")
            appendLine("    android:height=\"${vh}dp\"")
            appendLine("    android:viewportWidth=\"$vw\"")
            appendLine("    android:viewportHeight=\"$vh\">")
            paths.forEach { m ->
                val d = m.groupValues[1]
                val fill = m.groupValues[2].ifEmpty { "#FF22D3EE" }
                appendLine("    <path")
                appendLine("        android:fillColor=\"$fill\"")
                appendLine("        android:pathData=\"$d\" />")
            }
            append("</vector>")
        }
    }

    // --- 10. Real PDF Page Count & Render to PNG ---
    suspend fun renderPdfPageToPng(pdfPath: String, pageIndex: Int, outPng: File): Result<Pair<Int, File>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(File(pdfPath), ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use {
                    PdfRenderer(it).use { renderer ->
                        val count = renderer.pageCount
                        val safeIdx = pageIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                        renderer.openPage(safeIdx).use { page ->
                            val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            outPng.parentFile?.mkdirs()
                            FileOutputStream(outPng).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                            bmp.recycle()
                        }
                        count to outPng
                    }
                }
            }
        }

    // --- 11. Built-in Smali / Dalvik Opcode Quick Reference ---
    val smaliOpcodes: List<SmaliOpcode> = listOf(
        SmaliOpcode("const/4", "const/4 vA, #+B", "Move 4-bit signed int literal into register vA.", "Constant"),
        SmaliOpcode("const/16", "const/16 vAA, #+BBBB", "Move 16-bit signed int into vAA.", "Constant"),
        SmaliOpcode("const-string", "const-string vAA, string@BBBB", "Load string reference into vAA.", "Constant"),
        SmaliOpcode("move", "move vA, vB", "Copy non-object 32-bit register vB to vA.", "Move"),
        SmaliOpcode("move-result", "move-result vAA", "Store return value of previous invoke into vAA.", "Move"),
        SmaliOpcode("move-result-object", "move-result-object vAA", "Store object return value of previous invoke.", "Move"),
        SmaliOpcode("return-void", "return-void", "Return from a void method.", "Return"),
        SmaliOpcode("return", "return vAA", "Return single-word non-object value.", "Return"),
        SmaliOpcode("return-object", "return-object vAA", "Return object reference in vAA.", "Return"),
        SmaliOpcode("if-eq", "if-eq vA, vB, +CCCC", "Branch if vA == vB.", "Branch"),
        SmaliOpcode("if-ne", "if-ne vA, vB, +CCCC", "Branch if vA != vB.", "Branch"),
        SmaliOpcode("if-eqz", "if-eqz vAA, +BBBB", "Branch if vAA == 0 (or false/null).", "Branch"),
        SmaliOpcode("if-nez", "if-nez vAA, +BBBB", "Branch if vAA != 0 (or true/non-null).", "Branch"),
        SmaliOpcode("goto", "goto +AA", "Unconditional relative jump.", "Branch"),
        SmaliOpcode("invoke-virtual", "invoke-virtual {vC..}, meth@BBBB", "Call instance virtual method.", "Invoke"),
        SmaliOpcode("invoke-static", "invoke-static {vC..}, meth@BBBB", "Call static class method.", "Invoke"),
        SmaliOpcode("invoke-direct", "invoke-direct {vC..}, meth@BBBB", "Call constructor (<init>) or private method.", "Invoke"),
        SmaliOpcode("invoke-super", "invoke-super {vC..}, meth@BBBB", "Call immediate superclass method.", "Invoke"),
        SmaliOpcode("invoke-interface", "invoke-interface {vC..}, meth@BBBB", "Call interface method.", "Invoke"),
        SmaliOpcode("iget-object", "iget-object vA, vB, field@CCCC", "Read object instance field into vA.", "Field"),
        SmaliOpcode("iput-object", "iput-object vA, vB, field@CCCC", "Write vA to object instance field.", "Field"),
        SmaliOpcode("sget-object", "sget-object vAA, field@BBBB", "Read static object field into vAA.", "Field"),
        SmaliOpcode("new-instance", "new-instance vAA, type@BBBB", "Allocate uninitialized object of type.", "Object"),
        SmaliOpcode("check-cast", "check-cast vAA, type@BBBB", "Verify object reference is assignable to type.", "Object"),
        SmaliOpcode("nop", "nop", "No operation (useful for patching/padding).", "Misc"),
        SmaliOpcode("throw", "throw vAA", "Throw exception object in vAA.", "Misc")
    )
}
