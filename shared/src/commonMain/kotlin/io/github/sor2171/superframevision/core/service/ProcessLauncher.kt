package io.github.sor2171.superframevision.core.service

import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.sor2171.superframevision.core.entity.Models
import io.github.sor2171.superframevision.core.entity.ProcessType
import io.github.sor2171.superframevision.core.entity.QueueFile
import io.github.sor2171.superframevision.core.utils.FileUtils
import io.github.sor2171.superframevision.core.utils.SettingsRepository
import io.github.sor2171.superframevision.core.utils.getDirectoryContentHash
import io.github.sor2171.superframevision.core.utils.getFileHeadTailHash
import io.github.sor2171.superframevision.core.utils.isFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.TimeMark

class ProcessLauncher(
    private val scope: CoroutineScope,
    private val queueFileList: SnapshotStateList<QueueFile>,
    private val getSettings: () -> SettingsRepository.OverallSettings,
    private val onProcessingStateChange: (Boolean) -> Unit,
    private val onTaskProgressChange: (total: Int, completed: Int, startTime: TimeMark?, remainingTime: Duration?) -> Unit = { _, _, _, _ -> }
) {
    @Serializable
    private data class TaskInfo(
        val sourcePath: String,
        val processType: String,
        val sourceHash: String,
    )

    private val taskJson = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    var processJob: Job? = null
        private set

    var ncnnTaskTotal: Int = 0
        private set
    var ncnnTaskCompleted: Int = 0
        private set
    var queueStartTime: TimeMark? = null
        private set
    var remainingTime: Duration? = null
        private set

    private fun updateTaskProgress(total: Int, completed: Int, startTime: TimeMark? = null) {
        ncnnTaskTotal = total
        ncnnTaskCompleted = completed
        queueStartTime = startTime
        val remaining = if (startTime != null && completed > 0 && total > completed) {
            val elapsed = startTime.elapsedNow()
            elapsed * (total - completed) / completed
        } else if (total in 1..completed) {
            Duration.ZERO
        } else {
            null
        }
        remainingTime = remaining
        onTaskProgressChange(total, completed, startTime, remaining)
    }

    fun cancel() {
        println("已发送终止信号")
        processJob?.cancel()
        updateTaskProgress(0, 0, null)
    }

    fun start() {
        processJob = scope.launch(Dispatchers.Default) {
            onProcessingStateChange(true)
            updateTaskProgress(0, 0, null)
            try {
                while (queueFileList.isNotEmpty()) {
                    ensureActive()
                    updateTaskProgress(0, 0, null)

                    val queueFile = queueFileList.first()
                    queueFile.isProcessing.value = true

                    try {
                        val settings = getSettings()
                        val tmpDir = settings.workingDir.getPath()
                        val taskProcessType = queueFile.processType
                        val currentHash = if (queueFile.isFrameSequence) {
                            getDirectoryContentHash(queueFile.path)
                        } else {
                            getFileHeadTailHash(queueFile.path)
                        }
                        check(currentHash != null) { "Failed to get source hash for ${queueFile.path}" }
                        val taskInfoFile = tmpDir / "task_info.json"

                        val existingVideoInfo = FileUtils.list(tmpDir).firstOrNull {
                            it.name.startsWith("task_info.json") && it.isFile()
                        }

                        var isSameTask = false
                        if (existingVideoInfo != null) {
                            val content = FileUtils.read(existingVideoInfo)?.decodeToString()
                            val cached = content?.let {
                                runCatching { taskJson.decodeFromString<TaskInfo>(it) }.getOrNull()
                            }
                            if (cached != null &&
                                cached.sourcePath == queueFile.path.toString() &&
                                cached.processType == taskProcessType.name &&
                                cached.sourceHash == currentHash
                            ) {
                                println("检测到缓存中的文件与当前任务一致，继续使用原数据")
                                isSameTask = true
                            } else {
                                println("检测到缓存中的文件与当前任务不一致，清空 tmp 目录")
                                FileUtils.clearTmp(tmpDir)
                            }
                        } else {
                            FileUtils.clearTmp(tmpDir)
                        }

                        if (!isSameTask) {
                            val taskInfo = TaskInfo(
                                sourcePath = queueFile.path.toString(),
                                processType = taskProcessType.name,
                                sourceHash = currentHash
                            )
                            FileUtils.write(taskJson.encodeToString(taskInfo), taskInfoFile)
                        }

                        val encodingOptions =
                            settings.videoQuality.buildEncodingOptions(settings.videoCodec)

                        val customOutputDir =
                            settings.videoOutputDir?.takeIf { it.isNotBlank() }?.toPath()

                        MediaProcessor.createSession(
                            queueFile.path,
                            tmpDir,
                            settings.videoFormat,
                            customOutputDir,
                            onTaskProgress = ::updateTaskProgress
                        ).use { mediaProcessor ->
                            println("开始处理：$taskProcessType ${queueFile.path}")

                            if (queueFile.isFrameSequence) {
                                runFrameSequenceTask(mediaProcessor, taskProcessType, settings)
                            } else {
                                runFileTask(
                                    mediaProcessor,
                                    queueFile,
                                    taskProcessType,
                                    settings,
                                    encodingOptions
                                )
                            }

                            mediaProcessor.isSuccessful = true
                        }
                        // finish process
                        queueFileList.removeFirstOrNull()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        println("Error processing file ${queueFile.path}:${e.message}")
                        e.printStackTrace()
                        // 发生异常时中断处理循环，保留当前文件在队列首位以便用户重试/恢复运行
                        break
                    } finally {
                        queueFile.isProcessing.value = false
                    }
                }
            } finally {
                updateTaskProgress(0, 0)
                onProcessingStateChange(false)
            }
        }
    }

    private suspend fun runFileTask(
        mediaProcessor: MediaProcessor,
        queueFile: QueueFile,
        processType: ProcessType,
        settings: SettingsRepository.OverallSettings,
        encodingOptions: Map<String, String>
    ) {
        when (processType) {
            ProcessType.ImageSR -> {
                mediaProcessor.processSuperResolution(
                    Models.REAL_A3_2,
                    settings.vulkanDevice,
                    1,
                    queueFile.path,
                    queueFile.path.parent!!
                )
            }

            ProcessType.VideoSR -> {
                check(mediaProcessor.extractFrames()) { "Failed to extract frames" }
                mediaProcessor.processSuperResolution(
                    Models.REAL_A3_2,
                    settings.vulkanDevice,
                    settings.upscaleThread
                )
                check(
                    mediaProcessor.encodeToVideo(
                        options = encodingOptions
                    ) { this.upscaledFrameDir }
                ) { "Failed to encode video" }
            }

            ProcessType.VideoFI -> {
                val originalFrameRate = mediaProcessor.detectInputFrameRate()
                    ?: error("Failed to detect input frame rate")
                check(mediaProcessor.extractFrames()) { "Failed to extract frames" }
                runInterpolationPipeline(mediaProcessor, settings)
                check(
                    mediaProcessor.encodeToVideo(
                        originalFrameRate * 2,
                        options = encodingOptions
                    ) { this.inferredFrameDir }
                ) { "Failed to encode video" }
            }

            ProcessType.VideoSRFI -> {
                val originalFrameRate = mediaProcessor.detectInputFrameRate()
                    ?: error("Failed to detect input frame rate")
                check(mediaProcessor.extractFrames()) { "Failed to extract frames" }
                runInterpolationAndSuperResolutionPipeline(mediaProcessor, settings)
                check(
                    mediaProcessor.encodeToVideo(
                        originalFrameRate * 2,
                        options = encodingOptions
                    ) { this.upscaledFrameDir }
                ) { "Failed to encode video" }
            }
        }
    }

    private suspend fun runFrameSequenceTask(
        mediaProcessor: MediaProcessor,
        processType: ProcessType,
        settings: SettingsRepository.OverallSettings
    ) {
        check(mediaProcessor.prepareFramesFromDirectory()) {
            "Failed to prepare frame sequence from ${mediaProcessor.sourcePath}"
        }

        val finishDir: MediaProcessor.() -> okio.Path = when (processType) {
            ProcessType.ImageSR,
            ProcessType.VideoSR -> {
                mediaProcessor.processSuperResolution(
                    Models.REAL_A3_2,
                    settings.vulkanDevice,
                    settings.upscaleThread
                )
                MediaProcessor::upscaledFrameDir
            }

            ProcessType.VideoFI -> {
                runInterpolationPipeline(mediaProcessor, settings)
                MediaProcessor::inferredFrameDir
            }

            ProcessType.VideoSRFI -> {
                runInterpolationAndSuperResolutionPipeline(mediaProcessor, settings)
                MediaProcessor::upscaledFrameDir
            }
        }

        check(mediaProcessor.exportFramesToDirectory(finishDir) != null) {
            "Failed to export frame sequence output"
        }
    }

    private suspend fun runInterpolationPipeline(
        mediaProcessor: MediaProcessor,
        settings: SettingsRepository.OverallSettings
    ) {
        check(mediaProcessor.renumberToOdd(MediaProcessor::originFrameDir)) {
            "Failed to renumber frames"
        }
        mediaProcessor.inferLeftFrames(
            Models.RIFE4_26,
            settings.vulkanDevice,
            settings.inferThread
        )
    }

    private suspend fun runInterpolationAndSuperResolutionPipeline(
        mediaProcessor: MediaProcessor,
        settings: SettingsRepository.OverallSettings
    ) {
        runInterpolationPipeline(mediaProcessor, settings)
        mediaProcessor.processSuperResolution(
            Models.REAL_A3_2,
            settings.vulkanDevice,
            settings.upscaleThread,
            originFrameDir = mediaProcessor.inferredFrameDir,
            upscaledFrameDir = mediaProcessor.upscaledFrameDir
        )
    }
}