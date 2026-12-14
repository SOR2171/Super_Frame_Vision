@file:OptIn(ExperimentalAtomicApi::class)

package io.github.sor2171.superframevision.core.service

import io.github.sor2171.ffmpegkitkmp.FFmpegRunner
import io.github.sor2171.superframevision.core.entity.Models
import io.github.sor2171.superframevision.core.entity.VideoFormat
import io.github.sor2171.superframevision.core.utils.Const
import io.github.sor2171.superframevision.core.utils.FileUtils
import io.github.sor2171.superframevision.core.utils.extensionLower
import io.github.sor2171.superframevision.core.utils.isDirectory
import io.github.sor2171.superframevision.core.utils.isFile
import io.github.sor2171.superframevision.core.utils.listSortedImageFiles
import io.github.sor2171.superframevision.core.utils.resolveUniqueDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import okio.FileSystem
import okio.Path
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.reflect.KProperty1
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class MediaProcessor private constructor(
    val sourcePath: Path,
    val outputPath: Path,
    val tmpDir: Path,
    val format: VideoFormat = VideoFormat.MP4,
    var onTaskProgress: ((total: Int, completed: Int, startTime: TimeMark?) -> Unit)? = null
) : AutoCloseable {
    var isSuccessful: Boolean = false
    var inputFrameRate: Double? = null
    private val processOutputPath: Path = tmpDir / "processed.${format.extension}"
    val originFrameDir: Path = tmpDir / Const.ORIGIN_FRAME_DIR
    val upscaledFrameDir: Path = tmpDir / Const.UPSCALED_FRAME_DIR
    val inferredFrameDir: Path = tmpDir / Const.INFERRED_FRAME_DIR

    sealed interface NcnnTask {
        data class SuperResolution(
            val inputPath: Path,
            val outputPath: Path
        ) : NcnnTask

        data class FrameInterpolation(
            val img0Path: Path,
            val img1Path: Path,
            val savePath: Path,
            val timestep: Float = 0.5f
        ) : NcnnTask
    }

    val ncnnTaskList: MutableList<NcnnTask> = mutableListOf()
    private val taskIndex = AtomicInt(0)
    var ncnnTaskTotal: Int = 0
        private set
    private val _ncnnTaskCompleted = AtomicInt(0)
    val ncnnTaskCompleted: Int
        get() = _ncnnTaskCompleted.load()
    var queueStartTime: TimeMark? = null
        private set

    companion object {
        /** 默认编码参数（高质量、兼容性好） */
        val defaultEncodingOptions = mapOf(
            "-c:v" to "libx265",
            "-crf" to "14",
            "-pix_fmt" to "yuv420p",
            "-preset" to "medium"
        )

        /**
         * @param inputPath  输入视频路径
         * @param tmpDir     工作的缓存目录
         */
        fun createSession(
            inputPath: Path,
            tmpDir: Path,
            format: VideoFormat = VideoFormat.MP4,
            videoOutputDir: Path? = null,
            onTaskProgress: ((total: Int, completed: Int, startTime: TimeMark?) -> Unit)? = null
        ): MediaProcessor {
            val baseName = inputPath.name.substringBeforeLast(".")
            val outputFileName = if (inputPath.name == "$baseName.${format.extension}") {
                "${baseName}_processed.${format.extension}"
            } else {
                "$baseName.${format.extension}"
            }
            val outputDirectory = videoOutputDir ?: inputPath.parent ?: inputPath
            return MediaProcessor(
                inputPath,
                outputDirectory / outputFileName,
                tmpDir,
                format,
                onTaskProgress
            )
        }
    }

    override fun close() {
        if (!isSuccessful) {
            println("任务被取消或未完成，保留缓存目录: $tmpDir")
            return
        }
        try {
            if (processOutputPath.isFile()) {
                FileUtils.move(processOutputPath, outputPath)
            }
            FileUtils.clearTmp(tmpDir)
        } catch (e: Exception) {
            println("Error occurred while cleaning directories: ${e.message}")
        }
    }

    fun detectInputFrameRate(): Double? {
        if (inputFrameRate != null) return inputFrameRate
        try {
            val result = FFmpegRunner.ffprobe(
                "-v error",
                "-select_streams",
                "v:0",
                "-show_entries",
                "stream=r_frame_rate",
                "-of",
                "default=noprint_wrappers=1",
                quotePath(sourcePath)
            )

            if (result.isNullOrBlank())
                throw Exception("ffprobe returned empty result")

            val line = result.lines().firstOrNull { it.contains("r_frame_rate=") }
                ?: result.lines().firstOrNull { it.contains("=") }
                ?: result
            val frameRateStr = line.substringAfter("=").trim()
            val parts = frameRateStr.split('/')
            val fps = if (parts.size == 2) {
                parts[0].toDouble() / parts[1].toDouble()
            } else {
                frameRateStr.toDouble()
            }
            inputFrameRate = fps
            return fps
        } catch (e: Exception) {
            println("cannot get frame rate: ${e.message}")
            return null
        }
    }

    fun detectDimensions(path: Path = sourcePath): Pair<Int, Int>? {
        val targetPath = if (path.isDirectory()) {
            listSortedImageFiles(path).firstOrNull() ?: return null
        } else {
            path
        }
        try {
            val result = FFmpegRunner.ffprobe(
                "-v error",
                "-select_streams",
                "v:0",
                "-show_entries",
                "stream=width,height",
                "-of",
                "default=noprint_wrappers=1",
                quotePath(targetPath)
            )
            if (result.isNullOrBlank()) return null
            val lines = result.lines().filter { it.isNotBlank() }
            var width: Int? = null
            var height: Int? = null
            for (line in lines) {
                when {
                    line.startsWith("width=") -> width =
                        line.substringAfter("=").trim().toIntOrNull()

                    line.startsWith("height=") -> height =
                        line.substringAfter("=").trim().toIntOrNull()
                }
            }
            return if (width != null && height != null) width to height else null
        } catch (e: Exception) {
            println("cannot get dimensions: ${e.message}")
            return null
        }
    }

    fun detectSceneTransitions(threshold: Double): List<Int> {
        if (sourcePath.isDirectory()) return emptyList()
        try {
            val fps = detectInputFrameRate() ?: return emptyList()
            val result = FFmpegRunner.execute(
                "-i",
                quotePath(sourcePath),
                "-filter:v",
                "\"select='gt(scene,$threshold)',showinfo\"",
                "-f",
                "null",
                "-"
            )
            if (result.isNullOrBlank()) return emptyList()

            val ptsRegex = Regex("""pts_time:\s*([0-9.]+)""")
            return ptsRegex.findAll(result).mapNotNull { match ->
                val ptsTime = match.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
                (ptsTime * fps).toInt() - 2
            }.filter { it >= 0 }.toList()
        } catch (e: Exception) {
            println("cannot detect scene transitions: ${e.message}")
            return emptyList()
        }
    }

    fun extractFrames(
        outputDirP: KProperty1<MediaProcessor, Path> = MediaProcessor::originFrameDir,
    ): Boolean {
        val outputDir = solveWorkFolder(outputDirP)
        FileUtils.createDirectories(outputDir)
        val extractedMarker = tmpDir / ".extracted"
        val existingFrames = FileUtils.list(outputDir).filter { it.name.endsWith(".jpg") }
        if (extractedMarker.isFile() && existingFrames.isNotEmpty()) {
            println("帧序列已存在，跳过提取: $outputDir (${existingFrames.size} 帧)")
            return true
        }

        if (checkOddContinuity()) {
            println("帧序列已就绪于 $inferredFrameDir，跳过提取")
            return true
        }

        println("提取帧序列至 $outputDir")
        clearDirectory(outputDir)

        val success = !FFmpegRunner.execute(
            "-hwaccel auto",
            "-i",
            quotePath(sourcePath),
            "-f image2",
            "-fps_mode passthrough",
            "-q:v 2",
            quotePath(outputDir / "%06d.jpg"),
            "-y"
        ).isNullOrBlank()

        if (success) {
            FileUtils.getOutputStream(extractedMarker) { }
        }
        return success
    }

    /**
     * Stages a frame-sequence directory into [outputDirP] as sequentially numbered `%06d.jpg` files.
     * Supports common image formats (png, jpg, jpeg, webp, bmp, tiff) sorted naturally by name.
     */
    suspend fun prepareFramesFromDirectory(
        outputDirP: KProperty1<MediaProcessor, Path> = MediaProcessor::originFrameDir,
    ): Boolean {
        val outputDir = solveWorkFolder(outputDirP)
        FileUtils.createDirectories(outputDir)
        val extractedMarker = tmpDir / ".extracted"
        val existingFrames = FileUtils.list(outputDir).filter { it.name.endsWith(".jpg") }
        if (extractedMarker.isFile() && existingFrames.isNotEmpty()) {
            println("帧序列已存在，跳过导入: $outputDir (${existingFrames.size} 帧)")
            return true
        }

        if (checkOddContinuity()) {
            println("帧序列已就绪于 $inferredFrameDir，跳过导入")
            return true
        }

        val imageFiles = listSortedImageFiles(sourcePath)
        if (imageFiles.isEmpty()) {
            println("帧序列目录中未找到支持的图片文件: $sourcePath")
            return false
        }

        println("正在导入帧序列至 $outputDir (共 ${imageFiles.size} 帧)")
        clearDirectory(outputDir)

        for ((index, srcPath) in imageFiles.withIndex()) {
            currentCoroutineContext().ensureActive()
            val destPath = outputDir / String.format("%06d.jpg", index + 1)
            val ext = srcPath.extensionLower()
            if (ext == "jpg" || ext == "jpeg") {
                FileUtils.copy(srcPath, destPath)
            } else {
                val converted = FileUtils.convertImageToJpg(srcPath, destPath)
                if (!converted) {
                    FFmpegRunner.execute(
                        "-y",
                        "-i",
                        quotePath(srcPath),
                        "-q:v 2",
                        quotePath(destPath)
                    )
                }
            }

            val size = FileSystem.SYSTEM.metadataOrNull(destPath)?.size ?: 0L
            if (!destPath.isFile() || size <= 0L) {
                println("导入帧失败: $srcPath -> $destPath")
                return false
            }
        }

        FileUtils.getOutputStream(extractedMarker) { }
        return true
    }

    /**
     * Exports processed `.jpg` frames from [finishDirLambda] into a unique `output` subdirectory
     * inside [sourcePath], avoiding collisions with existing folders (`output`, `output_1`, ...).
     */
    fun exportFramesToDirectory(
        finishDirLambda: MediaProcessor.() -> Path
    ): Path? {
        val finishDir = finishDirLambda(this)
        val sortedFrames = FileUtils.list(finishDir)
            .filter { it.name.endsWith(".jpg", ignoreCase = true) }
            .sortedBy { it.name.substringBeforeLast(".").toIntOrNull() ?: 0 }

        if (sortedFrames.isEmpty()) {
            println("未找到可导出的输出帧: $finishDir")
            return null
        }

        val outputDir = resolveUniqueDirectory(sourcePath, Const.OUTPUT_DIR)
        FileUtils.createDirectories(outputDir)

        sortedFrames.forEachIndexed { index, frameFile ->
            val targetFile = outputDir / String.format("%06d.jpg", index + 1)
            FileUtils.move(frameFile, targetFile)
        }

        println("帧序列输出已保存至: $outputDir (共 ${sortedFrames.size} 帧)")
        return outputDir
    }

    fun renumberToOdd(
        sourceDirP: KProperty1<MediaProcessor, Path>,
    ): Boolean {
        val sourceDir = solveWorkFolder(sourceDirP)
        FileUtils.createDirectories(inferredFrameDir)
        val allPictures = FileUtils.list(sourceDir).filter { it.name.endsWith(".jpg") }
        if (allPictures.isEmpty()) {
            if (checkOddContinuity()) {
                println("奇数帧已存在于 $inferredFrameDir 且连续，跳过重新编号")
                return true
            }
            return false
        }

        println("重新编号奇数帧至 $inferredFrameDir")

        val sorted = allPictures.mapNotNull {
            it.name.removeSuffix(".jpg").toIntOrNull()?.let { num -> num to it }
        }.sortedBy { it.first }

        for ((num, file) in sorted) {
            val newNum = 2 * num - 1
            val newName = String.format("%06d.jpg", newNum)
            val dest = inferredFrameDir / newName
            if (!dest.isFile()) {
                FileUtils.move(file, dest)
            } else {
                FileUtils.delete(file)
            }
        }

        return checkOddContinuity()
    }

    fun checkOddContinuity(): Boolean {
        println("检查奇数帧连续性")
        val files = FileUtils.list(inferredFrameDir).filter { it.name.endsWith(".jpg") }
        if (files.isEmpty()) return false

        val numbers = files.mapNotNull {
            it.name.removeSuffix(".jpg").toIntOrNull()
        }.filter { it % 2 != 0 }.sorted()

        if (numbers.isEmpty()) return false

        for (i in numbers.indices) {
            val expected = 2 * (i + 1) - 1
            if (numbers[i] != expected) {
                println("Frame sequence broken: expected $expected, got ${numbers[i]}")
                return false
            }
        }
        return true
    }

    suspend fun processSuperResolution(
        model: Models,
        deviceIndex: Int,
        thread: Int = 4,
        originFrameDir: Path = this.originFrameDir,
        upscaledFrameDir: Path = this.upscaledFrameDir
    ) {
        println("开始处理超分辨率，输出于$upscaledFrameDir")
        require(thread > 0) { "thread must be greater than 0" }

        FileUtils.createDirectories(upscaledFrameDir)

        val inputs =
            if (originFrameDir.isFile()) listOf(originFrameDir)
            else FileUtils.list(originFrameDir)
                .filter { it.name.endsWith(".jpg", ignoreCase = true) }
                .sortedBy { it.name.substringBeforeLast(".").toIntOrNull() ?: 0 }

        // 若输入帧已达目标超分分辨率（如历史旧任务留下的已超分缓存），直接复用避免重复超分
        val videoDim = detectDimensions()
        if (videoDim != null && inputs.isNotEmpty()) {
            val firstImgDim = detectDimensions(inputs.first())
            if (firstImgDim != null && firstImgDim.first >= videoDim.first * 2) {
                println("检测到待处理帧已达到超分辨率尺寸 (${firstImgDim.first}x${firstImgDim.second})，跳过二次超分直接同步至 $upscaledFrameDir")
                inputs.forEach { path ->
                    val savePath = upscaledFrameDir / path.name
                    if (!savePath.isFile() || (FileSystem.SYSTEM.metadataOrNull(savePath)?.size ?: 0L) == 0L) {
                        FileUtils.copy(path, savePath)
                    }
                }
                return
            }
        }

        ncnnTaskList.clear()
        inputs.forEach { path ->
            val savePath =
                if (originFrameDir.isFile())
                    upscaledFrameDir / "${path.name.substringBeforeLast(".")}_SR.jpg"
                else upscaledFrameDir / "${path.name.substringBeforeLast(".")}.jpg"

            val isAlreadyDone = savePath.isFile() &&
                (FileSystem.SYSTEM.metadataOrNull(savePath)?.size ?: 0L) > 0L

            if (!isAlreadyDone) {
                ncnnTaskList.add(NcnnTask.SuperResolution(path, savePath))
            }
        }
        val startTime = TimeSource.Monotonic.markNow()
        queueStartTime = startTime
        ncnnTaskTotal = ncnnTaskList.size
        _ncnnTaskCompleted.store(0)
        onTaskProgress?.invoke(ncnnTaskTotal, 0, startTime)
        println("超分辨率待处理任务数：${ncnnTaskList.size} / ${inputs.size}")
        if (ncnnTaskList.isEmpty()) return
        taskIndex.store(0)

        val size = detectDimensions() ?: (1920 to 1080)
        val workerCount = minOf(thread, ncnnTaskList.size)

        try {
            val runners = Array(workerCount) {
                NcnnRunner.createSession(
                    size,
                    model,
                    times = 2,
                    deviceIndex,
                )
            }
            try {
                coroutineScope {
                    repeat(workerCount) { workerId ->
                        val runner = runners[workerId]
                        launch(Dispatchers.Default) {
                            while (isActive) {
                                ensureActive()
                                val index = taskIndex.fetchAndAdd(1)
                                if (index >= ncnnTaskList.size) break
                                val task = ncnnTaskList[index] as NcnnTask.SuperResolution
                                runner.upscale(task.inputPath, task.outputPath)
                                val completed = _ncnnTaskCompleted.fetchAndAdd(1) + 1
                                onTaskProgress?.invoke(ncnnTaskTotal, completed, startTime)
                                yield()
                            }
                        }
                    }
                }
            } finally {
                runners.forEach { it.close() }
            }
        } finally {
            ncnnTaskList.clear()
        }
    }

    suspend fun inferLeftFrames(
        model: Models,
        deviceIndex: Int,
        thread: Int = 4,
        threshold: Double? = 0.3
    ) {
        println("准备执行插帧，线程数：$thread")
        require(thread > 0) { "thread must be greater than 0" }

        val allJpgList = FileUtils.list(inferredFrameDir).filter { it.name.endsWith(".jpg") }
        val oddJpgList = allJpgList.filter {
            val num = it.name.substringBeforeLast(".jpg").toIntOrNull()
            num != null && num % 2 != 0
        }.sortedBy {
            it.name.substringBeforeLast(".jpg").toInt()
        }

        val inputFrameList = if (threshold != null && oddJpgList.isNotEmpty()) {
            val cutIndices = detectSceneTransitions(threshold)
                .filter { it in 1 until oddJpgList.size }
                .distinct()
                .sorted()

            println("检测到转场断开点索引：$cutIndices (共 ${cutIndices.size} 处)")

            val cutPoints = listOf(0) + cutIndices + listOf(oddJpgList.size)
            val segments = cutPoints.zipWithNext { start, end ->
                oddJpgList.subList(start, end)
            }

            segments.flatMap { segment ->
                List(segment.size) { i ->
                    segment[i] to (segment.getOrNull(i + 1) ?: segment.last())
                }
            }
        } else {
            List(oddJpgList.size) { i ->
                oddJpgList[i] to (oddJpgList.getOrNull(i + 1) ?: oddJpgList.last())
            }
        }

        FileUtils.createDirectories(inferredFrameDir)

        ncnnTaskList.clear()
        inputFrameList.forEach { (img0, img1) ->
            val idx = img0.name
                .substringBefore(".")
                .toInt()

            val savePath =
                inferredFrameDir / "${String.format("%06d", idx + 1)}.jpg"

            if (!savePath.isFile() || (FileSystem.SYSTEM.metadataOrNull(savePath)?.size
                    ?: 0L) == 0L
            ) {
                ncnnTaskList.add(NcnnTask.FrameInterpolation(img0, img1, savePath))
            }
        }
        val startTime = TimeSource.Monotonic.markNow()
        queueStartTime = startTime
        ncnnTaskTotal = ncnnTaskList.size
        _ncnnTaskCompleted.store(0)
        onTaskProgress?.invoke(ncnnTaskTotal, 0, startTime)
        println("插帧待处理任务数：${ncnnTaskList.size} / ${inputFrameList.size}")
        if (ncnnTaskList.isEmpty()) return
        taskIndex.store(0)

        val size = detectDimensions() ?: (1920 to 1080)
        val workerCount = minOf(thread, ncnnTaskList.size)

        try {
            val runners = Array(workerCount) {
                NcnnRunner.createSession(
                    size,
                    model,
                    times = 2,
                    deviceIndex,
                )
            }
            try {
                coroutineScope {
                    repeat(workerCount) { workerId ->
                        val runner = runners[workerId]
                        launch(Dispatchers.Default) {
                            while (isActive) {
                                ensureActive()
                                val index = taskIndex.fetchAndAdd(1)
                                if (index >= ncnnTaskList.size) break
                                val task = ncnnTaskList[index] as NcnnTask.FrameInterpolation
                                val tStart = TimeSource.Monotonic.markNow()
                                runner.inferFrame(
                                    task.img0Path,
                                    task.img1Path,
                                    task.savePath,
                                    task.timestep
                                )
                                val tEnd = tStart.elapsedNow()
                                val completed = _ncnnTaskCompleted.fetchAndAdd(1) + 1
                                onTaskProgress?.invoke(ncnnTaskTotal, completed, startTime)
                                yield()
                            }
                        }
                    }
                }
            } finally {
                runners.forEach { it.close() }
            }
        } finally {
            ncnnTaskList.clear()
        }
    }

    fun encodeToVideo(
        frameRate: Double = detectInputFrameRate() ?: 30.0,
        options: Map<String, String> = defaultEncodingOptions,
        finishDirLambda: MediaProcessor.() -> Path
    ): Boolean {
        require(frameRate.isFinite() && frameRate > 0.0) {
            "frameRate must be finite and greater than 0"
        }

        println("开始编码为 ${format.name}，并复制原视频音轨及字幕：$processOutputPath")

        val finishDir = finishDirLambda(this)
        val optStr = options.entries.joinToString(" ") { "${it.key} ${it.value}" }

        val result = FFmpegRunner.execute(
            "-y",
            "-framerate $frameRate",
            "-start_number 1",
            "-i",
            quotePath(finishDir / "%06d.jpg"),
            "-i",
            quotePath(sourcePath),
            "-map 0:v:0",
            "-map 1:a?",
            "-map 1:s?",
            optStr,
            "-c:a copy",
            "-c:s copy",
            quotePath(processOutputPath)
        )

        return !result.isNullOrBlank()
    }

    fun encodeToMp4(
        frameRate: Double = detectInputFrameRate() ?: 30.0,
        options: Map<String, String> = defaultEncodingOptions,
        finishDirLambda: MediaProcessor.() -> Path
    ): Boolean = encodeToVideo(frameRate, options, finishDirLambda)

    private fun quotePath(path: Path): String = "\"$path\""

    private fun clearDirectory(dir: Path) {
        FileUtils.list(dir).forEach { FileUtils.delete(it) }
    }

    fun solveWorkFolder(property: KProperty1<MediaProcessor, Path>): Path {
        return property.get(this)
    }
}
