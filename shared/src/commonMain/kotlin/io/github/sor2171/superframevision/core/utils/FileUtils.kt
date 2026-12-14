package io.github.sor2171.superframevision.core.utils

import io.github.sor2171.superframevision.core.utils.FileUtils.appDataPath
import okio.Buffer
import okio.BufferedSink
import okio.FileSystem
import okio.Path

/**
 * 平台无关的通用文本文件读写服务。
 *
 * 只负责单个文本文件的读 / 写 / 删，不包含任何设置、序列化等业务逻辑，
 * 可复用于设置、模型配置、缓存等任意需要落盘的文件。
 *
 * 各平台负责把文件放到"对应目录"，目前仅桌面端（JVM）实现，
 * 遵循各操作系统（Windows / Linux / macOS）的惯例解析配置目录。
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object FileUtils {
    val appDataPath: Path
    val basicTmpDir: Path

    /** only for Windows and AppImage */
    val installDir: Path
    val installTmpDir: Path

    suspend fun read(targetPath: Path): ByteArray?
    suspend fun write(content: String, targetPath: Path)
    suspend fun copy(sourcePath: Path, targetPath: Path)
    suspend fun convertImageToJpg(sourcePath: Path, targetPath: Path, quality: Float = 0.95f): Boolean
    fun delete(targetPath: Path)
    fun createDirectories(targetPath: Path)
    fun list(targetPath: Path): List<Path>
    fun move(sourcePath: Path, targetPath: Path)
    fun getOutputStream(targetPath: Path, toUse: (BufferedSink) -> Unit)

    suspend fun read(vararg folders: String): ByteArray?
    suspend fun write(content: String, vararg folders: String)
    fun delete(vararg folders: String)
    fun createDirectories(vararg folders: String)
    fun list(vararg folders: String): List<Path>
    fun move(sourcePath: Path, vararg folders: String)
    fun getOutputStream(vararg folders: String, toUse: (BufferedSink) -> Unit)

    fun clearTmp(targetDir: Path = basicTmpDir)
}

fun resolveTargetPath(vararg folders: String): Path =
    folders.fold(appDataPath) { path, folder -> path / folder }

fun Path.isFile(fileSystem: FileSystem = FileSystem.SYSTEM): Boolean {
    val metadata = fileSystem.metadataOrNull(this)
    return metadata?.isRegularFile == true
}

fun Path.isDirectory(fileSystem: FileSystem = FileSystem.SYSTEM): Boolean {
    val metadata = fileSystem.metadataOrNull(this)
    return metadata?.isDirectory == true
}

fun Path.extensionLower(): String = name.substringAfterLast('.', "").lowercase()

fun Path.isSupportedImageFile(fileSystem: FileSystem = FileSystem.SYSTEM): Boolean =
    isFile(fileSystem) && !name.startsWith(".") && extensionLower() in Const.SUPPORTED_IMAGE_EXTENSIONS

fun Path.isSupportedVideoFile(fileSystem: FileSystem = FileSystem.SYSTEM): Boolean =
    isFile(fileSystem) && !name.startsWith(".") && extensionLower() in Const.SUPPORTED_VIDEO_EXTENSIONS

/**
 * Compares two strings using natural numeric ordering (e.g., "frame2.png" < "frame10.png").
 */
fun naturalCompare(a: String, b: String): Int {
    var ia = 0
    var ib = 0
    while (ia < a.length && ib < b.length) {
        val ca = a[ia]
        val cb = b[ib]
        if (ca.isDigit() && cb.isDigit()) {
            var za = ia
            while (za < a.length && a[za] == '0') za++
            var zb = ib
            while (zb < b.length && b[zb] == '0') zb++

            var ea = za
            while (ea < a.length && a[ea].isDigit()) ea++
            var eb = zb
            while (eb < b.length && b[eb].isDigit()) eb++

            val lenDiff = (ea - za) - (eb - zb)
            if (lenDiff != 0) return lenDiff

            for (k in 0 until (ea - za)) {
                val digitDiff = a[za + k] - b[zb + k]
                if (digitDiff != 0) return digitDiff
            }

            // Tie-breaker: more leading zeros comes first (e.g., "01" before "1")
            val zeroDiff = (zb - ib) - (za - ia)
            if (zeroDiff != 0) return zeroDiff

            ia = ea
            ib = eb
        } else {
            val charDiff = ca.lowercaseChar() - cb.lowercaseChar()
            if (charDiff != 0) return charDiff
            val exactDiff = ca - cb
            if (exactDiff != 0) return exactDiff
            ia++
            ib++
        }
    }
    return a.length - b.length
}

/**
 * Lists supported image files directly inside [dirPath], sorted naturally by file name.
 */
fun listSortedImageFiles(
    dirPath: Path,
    fileSystem: FileSystem = FileSystem.SYSTEM
): List<Path> {
    if (!dirPath.isDirectory(fileSystem)) return emptyList()
    return fileSystem.list(dirPath)
        .filter { it.isSupportedImageFile(fileSystem) }
        .sortedWith { p1, p2 -> naturalCompare(p1.name, p2.name) }
}

/**
 * Lists supported video files directly inside [dirPath], sorted naturally by file name.
 */
fun listSortedVideoFiles(
    dirPath: Path,
    fileSystem: FileSystem = FileSystem.SYSTEM
): List<Path> {
    if (!dirPath.isDirectory(fileSystem)) return emptyList()
    return fileSystem.list(dirPath)
        .filter { it.isSupportedVideoFile(fileSystem) }
        .sortedWith { p1, p2 -> naturalCompare(p1.name, p2.name) }
}

/**
 * Resolves a non-colliding directory path inside [parentDir] named [baseName]
 * (falling back to `${baseName}_1`, `${baseName}_2`, ... when needed).
 */
fun resolveUniqueDirectory(
    parentDir: Path,
    baseName: String = Const.OUTPUT_DIR,
    fileSystem: FileSystem = FileSystem.SYSTEM
): Path {
    var candidate = parentDir / baseName
    var index = 1
    while (fileSystem.exists(candidate)) {
        candidate = parentDir / "${baseName}_$index"
        index++
    }
    return candidate
}

/**
 * Computes a deterministic content fingerprint for a frame-sequence directory based on
 * sorted image file names, sizes, and modification timestamps.
 */
fun getDirectoryContentHash(
    dirPath: Path,
    fileSystem: FileSystem = FileSystem.SYSTEM
): String? {
    if (!dirPath.isDirectory(fileSystem)) return null
    return try {
        val images = listSortedImageFiles(dirPath, fileSystem)
        val buffer = Buffer()
        for (image in images) {
            val meta = fileSystem.metadataOrNull(image)
            buffer.writeUtf8(image.name)
            buffer.writeByte(0)
            buffer.writeLong(meta?.size ?: -1L)
            buffer.writeLong(meta?.lastModifiedAtMillis ?: -1L)
        }
        buffer.readByteString().sha256().hex()
    } catch (e: Exception) {
        println("Error computing directory hash for $dirPath: ${e.message}")
        null
    }
}

fun getFileHeadTailHash(
    path: Path,
    chunkSize: Long = 64 * 1024L,
    fileSystem: FileSystem = FileSystem.SYSTEM
): String? {
    if (!path.isFile(fileSystem)) return null
    return try {
        fileSystem.openReadOnly(path).use { handle ->
            val size = handle.size()
            val buffer = Buffer()
            if (size <= chunkSize * 2) {
                handle.read(0L, buffer, size)
            } else {
                handle.read(0L, buffer, chunkSize)
                handle.read(size - chunkSize, buffer, chunkSize)
            }
            buffer.readByteString().sha256().hex()
        }
    } catch (e: Exception) {
        println("Error computing hash for $path: ${e.message}")
        null
    }
}

fun isSameFile(
    file1: Path,
    file2: Path,
    chunkSize: Long = 64 * 1024L,
    fileSystem: FileSystem = FileSystem.SYSTEM
): Boolean {
    val meta1 = fileSystem.metadataOrNull(file1) ?: return false
    val meta2 = fileSystem.metadataOrNull(file2) ?: return false
    if (!meta1.isRegularFile || !meta2.isRegularFile) return false
    if (meta1.size != meta2.size) return false
    val hash1 = getFileHeadTailHash(file1, chunkSize, fileSystem) ?: return false
    val hash2 = getFileHeadTailHash(file2, chunkSize, fileSystem) ?: return false
    return hash1 == hash2
}