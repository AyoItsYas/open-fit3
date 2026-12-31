package com.openfit3.band.watchface

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

private var storeAppContext: Context? = null
private var storeInstance: AndroidWatchFacePhoneStore? = null
private val storeLock = Any()

fun initWatchFacePhoneStore(context: Context) {
    storeAppContext = context.applicationContext
}

actual fun getWatchFacePhoneStore(): WatchFacePhoneStore {
    val context = storeAppContext
        ?: error("initWatchFacePhoneStore(context) must be called first")
    return storeInstance ?: synchronized(storeLock) {
        storeInstance ?: AndroidWatchFacePhoneStore(context).also { storeInstance = it }
    }
}

/** Streams the complete phone-side catalogue/library and stored files into a ZIP archive. */
suspend fun exportWatchFaceCatalog(
    context: Context,
    output: OutputStream,
): WatchFaceArchiveInfo {
    initWatchFacePhoneStore(context)
    return (getWatchFacePhoneStore() as AndroidWatchFacePhoneStore).exportArchive(output)
}

/** Replaces the phone-side catalogue/library from a previously exported ZIP archive. */
suspend fun importWatchFaceCatalog(
    context: Context,
    input: InputStream,
): WatchFaceArchiveInfo {
    initWatchFacePhoneStore(context)
    return (getWatchFacePhoneStore() as AndroidWatchFacePhoneStore).importArchive(input)
}

private class AndroidWatchFacePhoneStore(private val context: Context) : WatchFacePhoneStore {
    private val rootDir = File(context.filesDir, "watchface")
    private val catalogFile = File(rootDir, "catalog.json")
    private val libraryFile = File(rootDir, "library.json")
    private val facesDir = File(rootDir, "faces")
    private val previewsDir = File(rootDir, "previews")
    private val mutex = Mutex()

    init {
        rootDir.mkdirs()
        facesDir.mkdirs()
        previewsDir.mkdirs()
    }

    override suspend fun load(): WatchFacePhoneSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock { snapshotFromDisk() }
    }

    override suspend fun refreshCatalog(): WatchFacePhoneSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cached = readCatalog()
            try {
                val fetched = fetchCatalog()
                if (fetched.isNotEmpty()) writeCatalog(fetched)
                val catalog = if (fetched.isNotEmpty()) fetched else cached
                snapshotWith(catalog = catalog, library = readLibrary())
            } catch (error: Exception) {
                snapshotWith(
                    catalog = cached,
                    library = readLibrary(),
                    error = error.message ?: "Catalog unavailable",
                )
            }
        }
    }

    override suspend fun downloadFace(faceId: Int): StoredWatchFace = withContext(Dispatchers.IO) {
        mutex.withLock {
            val catalog = catalogForDownload()
            val face = catalog.firstOrNull { it.faceId == faceId }
                ?: error("Watch face $faceId is not in the catalog")
            downloadFaceLocked(face)
        }
    }

    override suspend fun downloadAllFaces(
        onProgress: (completed: Int, total: Int, faceId: Int) -> Unit,
    ): WatchFacePhoneSnapshot = withContext(Dispatchers.IO) {
        val catalog = mutex.withLock { catalogForDownload() }
        val existing = mutex.withLock {
            readLibrary().mapTo(mutableSetOf()) { it.faceId }
        }
        val targets = catalog.filterNot { it.faceId in existing }
        var failures = 0
        var firstError: String? = null
        targets.forEachIndexed { index, face ->
            ensureActive()
            try {
                mutex.withLock { downloadFaceLocked(face) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failures++
                if (firstError == null) firstError = error.message ?: "unknown error"
            }
            onProgress(index + 1, targets.size, face.faceId)
        }
        mutex.withLock {
            snapshotWith(
                catalog = readCatalog().ifEmpty { catalog },
                library = readLibrary(),
                error = if (failures > 0) {
                    "$failures watch face${if (failures == 1) "" else "s"} failed to download" +
                        (firstError?.let { ": $it" } ?: "")
                } else {
                    null
                },
            )
        }
    }

    private fun catalogForDownload(): List<WatchFaceCatalogFace> {
        val cached = readCatalog()
        if (cached.isNotEmpty()) return cached
        val fetched = fetchCatalog()
        if (fetched.isNotEmpty()) writeCatalog(fetched)
        return fetched
    }

    private fun downloadFaceLocked(face: WatchFaceCatalogFace): StoredWatchFace {
        val faceId = face.faceId
        val appId = face.appId?.takeIf { it.isNotBlank() }
            ?: error("Watch face $faceId is missing a store appId")
        val downloadUrl = resolveDownloadUrl(appId, face.versionCode)
        val faceDir = File(facesDir, faceId.toString()).apply { mkdirs() }
        val packageFile = File(faceDir, "package.apk")
        val apkBytes = readUrl(downloadUrl, MAX_PACKAGE_BYTES)
        packageFile.writeBytes(apkBytes)
        val binaryName = StoredWatchFace.binaryFileName(faceId)
        val binaryFile = File(faceDir, binaryName)
        val previews = extractPackage(packageFile, binaryFile, faceDir, face)
        val stored = StoredWatchFace(
            faceId = faceId,
            name = face.name,
            appId = appId,
            versionCode = face.versionCode,
            binaryFileName = binaryName,
            packageFileName = packageFile.name,
            styleIds = face.styles.map { it.id },
            previewFileNames = previews,
            addedAtMillis = System.currentTimeMillis(),
        )
        writeLibrary(mergeStoredWatchFace(readLibrary(), stored))
        return stored
    }

    override suspend fun importBinary(
        sourcePath: String,
        faceId: Int,
        name: String,
    ): StoredWatchFace = withContext(Dispatchers.IO) {
        mutex.withLock {
            val source = File(sourcePath).takeIf { it.isFile }
                ?: File(File(rootDir, "watchface"), sourcePath).takeIf { it.isFile }
                ?: File(rootDir, sourcePath).takeIf { it.isFile }
                ?: error("Watch face binary not found: $sourcePath")
            val faceDir = File(facesDir, faceId.toString()).apply { mkdirs() }
            val binaryName = StoredWatchFace.binaryFileName(faceId)
            val target = File(faceDir, binaryName)
            source.copyTo(target, overwrite = true)
            val existing = readLibrary().firstOrNull { it.faceId == faceId }
            val stored = StoredWatchFace(
                faceId = faceId,
                name = name,
                appId = existing?.appId,
                versionCode = existing?.versionCode ?: 0L,
                binaryFileName = binaryName,
                packageFileName = existing?.packageFileName,
                styleIds = existing?.styleIds ?: emptyList(),
                previewFileNames = existing?.previewFileNames ?: emptyMap(),
                addedAtMillis = existing?.addedAtMillis ?: System.currentTimeMillis(),
            )
            writeLibrary(mergeStoredWatchFace(readLibrary(), stored))
            stored
        }
    }

    override suspend fun deleteFace(faceId: Int) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                writeLibrary(readLibrary().filterNot { it.faceId == faceId })
                File(facesDir, faceId.toString()).deleteRecursively()
            }
        }
    }

    override suspend fun reorderFaces(orderedFaceIds: List<Int>) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val reordered = reorderStoredWatchFaces(readLibrary(), orderedFaceIds)
                writeLibrary(reordered)
            }
        }
    }

    override fun binaryPath(faceId: Int): String? {
        val face = readLibrary().firstOrNull { it.faceId == faceId } ?: return null
        val file = File(File(facesDir, faceId.toString()), face.binaryFileName)
        return file.takeIf { it.isFile }?.absolutePath
    }

    override fun previewPath(faceId: Int, styleId: Int): String? {
        val face = readLibrary().firstOrNull { it.faceId == faceId } ?: return null
        val fileName = face.previewFileNames[styleId]
            ?: face.previewFileNames.values.firstOrNull()
            ?: return null
        val file = File(File(facesDir, faceId.toString()), fileName)
        return file.takeIf { it.isFile }?.absolutePath
    }

    override suspend fun previewBytes(faceId: Int, styleId: Int): ByteArray? = withContext(Dispatchers.IO) {
        val storedPath = previewPath(faceId, styleId)
        if (storedPath != null) return@withContext runCatching { File(storedPath).readBytes() }.getOrNull()
        val face = readCatalog().firstOrNull { it.faceId == faceId }
            ?: runCatching {
                val fetched = fetchCatalog()
                if (fetched.isNotEmpty()) writeCatalog(fetched)
                fetched.firstOrNull { it.faceId == faceId }
            }.getOrNull()
            ?: return@withContext null
        val style = face.styles.firstOrNull { it.id == styleId }
            ?: face.styles.firstOrNull()
            ?: return@withContext null
        if (!allowedPreview(style.previewUrl)) return@withContext null
        val name = sha256(style.previewUrl) + ".png"
        val file = File(previewsDir, name)
        if (file.isFile) return@withContext runCatching { file.readBytes() }.getOrNull()
        val bytes = runCatching { readUrl(style.previewUrl, MAX_PREVIEW_BYTES) }.getOrNull()
            ?: return@withContext null
        runCatching { file.writeBytes(bytes) }
        bytes
    }

    internal suspend fun exportArchive(output: OutputStream): WatchFaceArchiveInfo =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val catalog = readCatalog()
                val library = readLibrary()
                val zip = ZipOutputStream(BufferedOutputStream(output))
                try {
                    val manifest = JSONObject()
                        .put("format", ARCHIVE_FORMAT_VERSION)
                        .put("exportedAtMillis", System.currentTimeMillis())
                        .put("catalogCount", catalog.size)
                        .put("libraryCount", library.size)
                    zip.writeEntry("manifest.json", manifest.toString().toByteArray())
                    val catalogJson = if (catalogFile.isFile) {
                        catalogFile.readBytes()
                    } else {
                        "[]".encodeToByteArray()
                    }
                    zip.writeEntry("catalog.json", catalogJson)
                    val libraryJson = if (libraryFile.isFile) {
                        libraryFile.readBytes()
                    } else {
                        "[]".encodeToByteArray()
                    }
                    zip.writeEntry("library.json", libraryJson)
                    addDirectoryToZip(zip, facesDir, "faces")
                    addDirectoryToZip(zip, previewsDir, "previews")
                    zip.finish()
                    zip.flush()
                } finally {
                    runCatching { zip.close() }
                }
                WatchFaceArchiveInfo(catalog.size, library.size)
            }
        }

    internal suspend fun importArchive(input: InputStream): WatchFaceArchiveInfo =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val tempDir = File(rootDir, ".import_${System.currentTimeMillis()}")
                val backupDir = File(rootDir, ".import_backup_${System.currentTimeMillis()}")
                try {
                    tempDir.deleteRecursively()
                    tempDir.mkdirs()
                    extractImportArchive(input, tempDir)
                    val catalogFileTemp = File(tempDir, "catalog.json")
                    require(catalogFileTemp.isFile) { "Archive is missing catalog.json" }
                    val catalogText = catalogFileTemp.readText()
                    val catalog = parseCatalogText(catalogText)
                    require(catalog.isNotEmpty() || catalogText.trim() == "[]") {
                        "Archive catalog.json is invalid"
                    }
                    val libraryFileTemp = File(tempDir, "library.json")
                    val libraryText = if (libraryFileTemp.isFile) libraryFileTemp.readText() else "[]"
                    val library = parseLibraryText(libraryText)
                    require(library.isNotEmpty() || libraryText.trim() == "[]") {
                        "Archive library.json is invalid"
                    }

                    backupDir.deleteRecursively()
                    backupDir.mkdirs()
                    if (catalogFile.isFile) catalogFile.copyTo(File(backupDir, "catalog.json"), true)
                    if (libraryFile.isFile) libraryFile.copyTo(File(backupDir, "library.json"), true)
                    if (facesDir.isDirectory) facesDir.copyRecursively(File(backupDir, "faces"), true)
                    if (previewsDir.isDirectory) previewsDir.copyRecursively(File(backupDir, "previews"), true)
                    try {
                        catalogFile.delete()
                        libraryFile.delete()
                        facesDir.deleteRecursively()
                        previewsDir.deleteRecursively()
                        facesDir.mkdirs()
                        previewsDir.mkdirs()
                        catalogFileTemp.copyTo(catalogFile, overwrite = true)
                        val importedLibrary = File(tempDir, "library.json")
                        if (importedLibrary.isFile) {
                            importedLibrary.copyTo(libraryFile, overwrite = true)
                        } else {
                            libraryFile.writeText("[]")
                        }
                        val importedFaces = File(tempDir, "faces")
                        if (importedFaces.isDirectory) {
                            importedFaces.copyRecursively(facesDir, overwrite = true)
                        }
                        val importedPreviews = File(tempDir, "previews")
                        if (importedPreviews.isDirectory) {
                            importedPreviews.copyRecursively(previewsDir, overwrite = true)
                        }
                    } catch (error: Exception) {
                        catalogFile.delete()
                        libraryFile.delete()
                        facesDir.deleteRecursively()
                        previewsDir.deleteRecursively()
                        if (File(backupDir, "catalog.json").isFile) {
                            File(backupDir, "catalog.json").copyTo(catalogFile, true)
                        }
                        if (File(backupDir, "library.json").isFile) {
                            File(backupDir, "library.json").copyTo(libraryFile, true)
                        }
                        val backupFaces = File(backupDir, "faces")
                        if (backupFaces.isDirectory) backupFaces.copyRecursively(facesDir, true)
                        val backupPreviews = File(backupDir, "previews")
                        if (backupPreviews.isDirectory) backupPreviews.copyRecursively(previewsDir, true)
                        throw error
                    }
                    val importedLibrary = parseLibraryText(
                        if (libraryFile.isFile) libraryFile.readText() else "[]",
                    )
                    val missingBinaries = importedLibrary.filter { face ->
                        !File(File(facesDir, face.faceId.toString()), face.binaryFileName).isFile
                    }.map { it.faceId }
                    WatchFaceArchiveInfo(
                        catalogCount = parseCatalogText(catalogFile.readText()).size,
                        libraryCount = importedLibrary.size,
                        missingBinaryFaceIds = missingBinaries,
                    )
                } finally {
                    tempDir.deleteRecursively()
                    backupDir.deleteRecursively()
                }
            }
        }

    private fun ZipOutputStream.writeEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private fun addDirectoryToZip(zip: ZipOutputStream, directory: File, prefix: String) {
        if (!directory.isDirectory) return
        directory.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(directory).invariantSeparatorsPath
            zip.putNextEntry(ZipEntry("$prefix/$relative"))
            file.inputStream().buffered().use { input -> input.copyTo(zip) }
            zip.closeEntry()
        }
    }

    private fun extractImportArchive(input: InputStream, destination: File) {
        var entries = 0
        var totalBytes = 0L
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                entries++
                if (entries > MAX_ARCHIVE_ENTRIES) error("Archive has too many entries")
                val name = entry.name
                if (!validImportEntryName(name)) error("Invalid archive entry: $name")
                val target = File(destination, name)
                val canonicalRoot = destination.canonicalPath + File.separator
                if (!target.canonicalPath.startsWith(canonicalRoot)) {
                    error("Archive entry escapes destination: $name")
                }
                target.parentFile?.mkdirs()
                var entryBytes = 0L
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        entryBytes += read
                        if (entryBytes > MAX_ARCHIVE_ENTRY_BYTES) {
                            error("Archive entry is too large: $name")
                        }
                        output.write(buffer, 0, read)
                    }
                }
                totalBytes += entryBytes
                if (totalBytes > MAX_ARCHIVE_TOTAL_BYTES) error("Archive is too large")
            }
        }
        val manifestFile = File(destination, "manifest.json")
        require(manifestFile.isFile) { "Archive is missing manifest.json" }
        val manifest = JSONObject(manifestFile.readText())
        require(manifest.optInt("format", 0) == ARCHIVE_FORMAT_VERSION) {
            "Unsupported watch face archive format"
        }
    }

    private fun validImportEntryName(name: String): Boolean {
        if (name.isBlank() || name.startsWith('/') || '\\' in name) return false
        val segments = name.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        if (name == "manifest.json" || name == "catalog.json" || name == "library.json") return true
        return name.startsWith("faces/") || name.startsWith("previews/")
    }

    private fun snapshotFromDisk(): WatchFacePhoneSnapshot =
        snapshotWith(catalog = readCatalog(), library = readLibrary())

    private fun snapshotWith(
        catalog: List<WatchFaceCatalogFace>,
        library: List<StoredWatchFace>,
        error: String? = null,
    ): WatchFacePhoneSnapshot {
        val downloadedIds = library.mapTo(mutableSetOf()) { it.faceId }
        return WatchFacePhoneSnapshot(
            catalog = catalog.map { it.copy(downloaded = it.faceId in downloadedIds) },
            library = library,
            error = error,
        )
    }

    private fun fetchCatalog(): List<WatchFaceCatalogFace> {
        val faces = linkedMapOf<Int, WatchFaceCatalogFace>()
        for (page in 0..4) {
            val start = page * 100 + 1
            val endpoint = "https://vas.samsungapps.com/product/getContentCategoryProductList.as" +
                "?imgWidth=216&imgHeight=432&startNum=$start&endNum=${start + 99}&status=1" +
                "&cc=KOR&extraInfo=screenshot&callerId=com.samsung.wearable.fit3plugin" +
                "&locale=en_US&alignOrder=recent&contentCategoryID=0000004252" +
                "&mcc=450&mnc=10&csc=NONE&deviceId=SM-R390&sdkVer=35&pd=0"
            val factory = DocumentBuilderFactory.newInstance().apply {
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                isExpandEntityReferences = false
            }
            val xml = readUrl(endpoint, 5_000_000)
            val xmlText = xml.toString(Charsets.UTF_8)
            require(!xmlText.contains("<!DOCTYPE", ignoreCase = true) &&
                !xmlText.contains("<!ENTITY", ignoreCase = true)) {
                "Store returned unsupported XML"
            }
            val document = factory.newDocumentBuilder().parse(xml.inputStream())
            val root = document.documentElement
            val resultCode = root.childText("resultCode").toIntOrNull()
            if (resultCode == 1007 && page > 0) break
            if (resultCode != 0) error("Catalog unavailable (code ${resultCode ?: "?"})")
            val entries = root.getElementsByTagName("appInfo")
            for (i in 0 until entries.length) {
                val entry = entries.item(i) as? Element ?: continue
                val appId = entry.childText("appId")
                val id = Regex("sm_r390_(\\d{4,5})$", RegexOption.IGNORE_CASE)
                    .find(appId)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val versionCode = entry.childText("versionCode").toLongOrNull() ?: 0L
                val base = entry.childText("screenShotImgURL").removeSuffix(".png")
                val resolutions = entry.childText("screenShotResolution").split('|')
                val indices = entry.childText("screenShotIndex").split('|')
                val styles = resolutions.withIndex().filter { it.value.equals("256x402", true) }
                    .mapIndexedNotNull { styleId, shot ->
                        val index = indices.getOrNull(shot.index)?.trim()?.toIntOrNull()
                            ?: shot.index + 1
                        val url = "${base}_256_402_$index.png"
                        if (allowedPreview(url)) WatchFaceCatalogStyle(styleId, url) else null
                    }
                if (styles.isNotEmpty()) {
                    faces[id] = WatchFaceCatalogFace(
                        faceId = id,
                        name = entry.childText("productName"),
                        styles = styles,
                        appId = appId,
                        versionCode = versionCode,
                    )
                }
            }
            if (entries.length < 100) break
        }
        return faces.values.toList()
    }

    private fun resolveDownloadUrl(appId: String, versionCode: Long): String {
        val hash = base64Sha1(appId + "GALAXYAPPSAPI")
        val params = linkedMapOf(
            "csc" to "NONE",
            "sdkVer" to android.os.Build.VERSION.SDK_INT.toString(),
            "callerId" to "com.samsung.wearable.fit3plugin",
            "versionCode" to versionCode.toString(),
            "mcc" to "450",
            "mnc" to "10",
            "systemId" to "0",
            "extuk" to android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            ).orEmpty(),
            "abiType" to "64",
            "deviceId" to "SM-R390",
            "loginType" to "N",
            "oneUiVersion" to "6",
            "cc" to "KOR",
            "pd" to "0",
            "appInfo" to appId,
            "hashValue" to hash,
        )
        val query = params.entries.joinToString("&") {
            val encoded = URLEncoder.encode(it.value, "UTF-8")
            "${it.key}=$encoded"
        }
        val xml = readUrl(
            "https://vas.samsungapps.com/stub/gearAppDownload.as?$query",
            1_000_000,
        ).toString(Charsets.UTF_8)
        require(!xml.contains("<!DOCTYPE", ignoreCase = true) &&
            !xml.contains("<!ENTITY", ignoreCase = true)
        ) { "Store returned unsupported XML" }
        val document = DocumentBuilderFactory.newInstance().apply {
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            isExpandEntityReferences = false
        }.newDocumentBuilder().parse(xml.byteInputStream())
        val root = document.documentElement
        val resultCode = root.getElementsByTagName("resultCode").item(0)?.textContent?.trim()?.toIntOrNull()
        // Samsung's gearAppDownload endpoint reports success with resultCode 1
        // ("Download URI Available"), unlike the catalogue list endpoint which uses 0.
        require(resultCode == 1) { "Watch face download unavailable (code ${resultCode ?: "?"})" }
        val appInfo = root.getElementsByTagName("appInfo").item(0) as? Element
            ?: error("Watch face download response missing appInfo")
        val uri = appInfo.getElementsByTagName("downloadURI").item(0)?.textContent?.trim().orEmpty()
        require(allowedDownload(uri)) { "Watch face download URL is not trusted" }
        return uri
    }

    private fun extractPackage(
        packageFile: File,
        binaryFile: File,
        faceDir: File,
        face: WatchFaceCatalogFace,
    ): Map<Int, String> {
        val binaryName = binaryFile.name
        val idString = face.faceId.toString().padStart(5, '0')
        val previewFiles = linkedMapOf<Int, String>()
        val previewRegex = Regex("^SM-R390_${idString}_.*_(\\d+)\\.png$", RegexOption.IGNORE_CASE)
        var extractedBinary = false
        ZipInputStream(packageFile.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val baseName = entry.name.substringAfterLast('/')
                if (baseName == binaryName) {
                    var total = 0L
                    binaryFile.outputStream().buffered().use { out ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_BINARY_BYTES) { "Watch face binary too large" }
                            out.write(buffer, 0, read)
                        }
                    }
                    require(total > 0) { "Watch face binary is empty" }
                    extractedBinary = true
                } else if (entry.name.startsWith("assets/") && entry.name.count { it == '/' } == 1) {
                    val match = previewRegex.matchEntire(baseName) ?: continue
                    val index = match.groupValues[1].toIntOrNull() ?: continue
                    val styleId = face.styles.getOrNull(index)?.id ?: index
                    val previewFile = File(faceDir, "preview_$styleId.png")
                    previewFile.outputStream().buffered().use { out ->
                        zip.copyTo(out, 8192)
                    }
                    previewFiles[styleId] = previewFile.name
                }
            }
        }
        require(extractedBinary) { "Watch face package missing $binaryName" }
        return previewFiles
    }

    private fun readCatalog(): List<WatchFaceCatalogFace> =
        runCatching { parseCatalogText(catalogFile.readText()) }.getOrDefault(emptyList())

    private fun parseCatalogText(text: String): List<WatchFaceCatalogFace> = runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val stylesArray = item.optJSONArray("styles") ?: return@mapNotNull null
            val faceId = item.optInt("faceId", item.optInt("id", 0))
            if (faceId <= 0) return@mapNotNull null
            val styles = (0 until stylesArray.length()).mapNotNull { j ->
                stylesArray.optJSONObject(j)?.let {
                    WatchFaceCatalogStyle(it.optInt("id"), it.optString("url"))
                }
            }.filter { it.previewUrl.isNotBlank() }
            if (styles.isEmpty()) return@mapNotNull null
            WatchFaceCatalogFace(
                faceId = faceId,
                name = item.optString("name"),
                styles = styles,
                appId = item.optString("appId").takeIf { it.isNotBlank() },
                versionCode = item.optLong("versionCode", 0L),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeCatalog(faces: List<WatchFaceCatalogFace>) {
        rootDir.mkdirs()
        val json = JSONArray().apply {
            faces.forEach { face ->
                put(
                    JSONObject()
                        .put("faceId", face.faceId)
                        .put("name", face.name)
                        .put("appId", face.appId ?: "")
                        .put("versionCode", face.versionCode)
                        .put("styles", JSONArray().apply {
                            face.styles.forEach { style ->
                                put(JSONObject().put("id", style.id).put("url", style.previewUrl))
                            }
                        }),
                )
            }
        }.toString()
        catalogFile.writeText(json)
    }

    private fun readLibrary(): List<StoredWatchFace> =
        runCatching { parseLibraryText(libraryFile.readText()) }.getOrDefault(emptyList())

    private fun parseLibraryText(text: String): List<StoredWatchFace> = runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val faceId = item.optInt("faceId", 0)
            if (faceId <= 0) return@mapNotNull null
            val previews = linkedMapOf<Int, String>()
            item.optJSONObject("previews")?.let { previewObj ->
                previewObj.keys().forEach { key ->
                    val value = previewObj.optString(key)
                    val styleId = key.toIntOrNull()
                    if (styleId != null && value.isNotBlank()) previews[styleId] = value
                }
            }
            val styleIdsArray = item.optJSONArray("styleIds")
            val styleIds = if (styleIdsArray != null) {
                (0 until styleIdsArray.length()).mapNotNull { styleIdsArray.optInt(it).takeIf { id -> id >= 0 } }
            } else previews.keys.toList()
            StoredWatchFace(
                faceId = faceId,
                name = item.optString("name"),
                appId = item.optString("appId").takeIf { it.isNotBlank() },
                versionCode = item.optLong("versionCode", 0L),
                binaryFileName = item.optString("binaryFileName")
                    .takeIf { it.isNotBlank() }
                    ?: StoredWatchFace.binaryFileName(faceId),
                packageFileName = item.optString("packageFileName").takeIf { it.isNotBlank() },
                styleIds = styleIds,
                previewFileNames = previews,
                addedAtMillis = item.optLong("addedAtMillis", 0L),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeLibrary(library: List<StoredWatchFace>) {
        rootDir.mkdirs()
        val json = JSONArray().apply {
            library.forEach { face ->
                put(
                    JSONObject()
                        .put("faceId", face.faceId)
                        .put("name", face.name)
                        .put("appId", face.appId ?: "")
                        .put("versionCode", face.versionCode)
                        .put("binaryFileName", face.binaryFileName)
                        .put("packageFileName", face.packageFileName ?: "")
                        .put("styleIds", JSONArray().apply { face.styleIds.forEach { put(it) } })
                        .put("previews", JSONObject().apply {
                            face.previewFileNames.forEach { (styleId, fileName) ->
                                put(styleId.toString(), fileName)
                            }
                        })
                        .put("addedAtMillis", face.addedAtMillis),
                )
            }
        }.toString()
        libraryFile.writeText(json)
    }

    private fun readUrl(url: String, maxBytes: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        try {
            if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
            connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (output.size() + n > maxBytes) error("Response too large")
                    output.write(buffer, 0, n)
                }
                return output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun base64Sha1(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(text.toByteArray(Charsets.ISO_8859_1))
        return android.util.Base64.encodeToString(
            digest,
            android.util.Base64.NO_WRAP,
        )
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun allowedPreview(url: String): Boolean {
        val parsed = runCatching { URL(url) }.getOrNull() ?: return false
        return parsed.protocol == "https" && (parsed.host == "img.samsungapps.com" ||
            parsed.host.endsWith(".samsungapps.com"))
    }

    private fun allowedDownload(url: String): Boolean {
        val parsed = runCatching { URL(url) }.getOrNull() ?: return false
        return parsed.protocol == "https" &&
            (parsed.host == "img.samsungapps.com" ||
                parsed.host.endsWith(".samsungapps.com") ||
                parsed.host == "samsungapps.com")
    }
}

private const val MAX_PACKAGE_BYTES = 30 * 1024 * 1024
private const val MAX_BINARY_BYTES = 20 * 1024 * 1024
private const val MAX_PREVIEW_BYTES = 700 * 1024
private const val ARCHIVE_FORMAT_VERSION = 1
private const val MAX_ARCHIVE_ENTRIES = 20_000
private const val MAX_ARCHIVE_ENTRY_BYTES = 64 * 1024 * 1024L
private const val MAX_ARCHIVE_TOTAL_BYTES = 2_000L * 1024 * 1024

private fun Element.childText(name: String): String {
    val children = childNodes
    for (i in 0 until children.length) {
        val child = children.item(i)
        if (child.nodeName == name) return child.textContent?.trim().orEmpty()
    }
    return ""
}
