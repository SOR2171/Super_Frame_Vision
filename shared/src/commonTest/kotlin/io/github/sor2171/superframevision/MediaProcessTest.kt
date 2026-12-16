package io.github.sor2171.superframevision

import io.github.sor2171.superframevision.core.entity.Models
import io.github.sor2171.superframevision.core.entity.VideoFormat
import io.github.sor2171.superframevision.core.service.MediaProcessor
import io.github.sor2171.superframevision.core.utils.SettingsRepository
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.Test

class MediaProcessTest {
    private val inputPath by lazy {
        TestParams.string(
            "sfv.media.input",
            "SFV_MEDIA_INPUT",
            "D:\\Media\\DaVinci\\星のカケラ_Miku_origin.mp4"
        ).toPath()
    }

    private val workingDir by lazy {
        TestParams.stringOrNull("sfv.media.workingDir", "SFV_MEDIA_WORKING_DIR")?.toPath()
            ?: SettingsRepository.OverallSettings.default.workingDir.getPath()
    }

    private val videoFormat by lazy {
        TestParams.videoFormat("sfv.media.format", "SFV_MEDIA_FORMAT", VideoFormat.MP4)
    }

    private val videoOutputDir by lazy {
        TestParams.stringOrNull("sfv.media.outputDir", "SFV_MEDIA_OUTPUT_DIR")?.toPath()
    }

    private val sceneThreshold by lazy {
        TestParams.double("sfv.media.sceneThreshold", "SFV_MEDIA_SCENE_THRESHOLD", 0.3)
    }

    private val rifeModel by lazy {
        TestParams.model("sfv.media.rifeModel", "SFV_MEDIA_RIFE_MODEL", Models.RIFE4_26)
    }

    private val srModel by lazy {
        TestParams.model("sfv.media.srModel", "SFV_MEDIA_SR_MODEL", Models.REAL_A3_2)
    }

    private val deviceIndex by lazy {
        TestParams.int("sfv.media.deviceIndex", "SFV_MEDIA_DEVICE_INDEX", 1)
    }

    private val thread by lazy {
        TestParams.int("sfv.media.thread", "SFV_MEDIA_THREAD", 2)
    }

    private val fpsMultiplier by lazy {
        TestParams.double("sfv.media.fpsMultiplier", "SFV_MEDIA_FPS_MULTIPLIER", 2.0)
    }

    val mediaProcessor by lazy {
        runBlocking {
            MediaProcessor.createSession(
                inputPath = inputPath,
                tmpDir = workingDir,
                format = videoFormat,
                videoOutputDir = videoOutputDir
            )
        }
    }

    @Test
    fun detectFPS() {
        println(mediaProcessor.detectInputFrameRate())
    }

    @Test
    fun detectDimensions() {
        println(mediaProcessor.detectDimensions())
    }

    @Test
    fun detectSceneTransitions() {
        val transitions = mediaProcessor.detectSceneTransitions(sceneThreshold)
        println("Detected scene transitions: $transitions")
    }

    @Test
    fun inferFramesForVideo(): Unit = runBlocking {
        val originalFrameRate = mediaProcessor.detectInputFrameRate()!!
        check(mediaProcessor.extractFrames()) { "extractFrames" }
        check(mediaProcessor.renumberToOdd(MediaProcessor::originFrameDir)) { "renumberToOdd" }
        mediaProcessor.inferLeftFrames(
            model = rifeModel,
            deviceIndex = deviceIndex,
            thread = thread,
            threshold = sceneThreshold
        )
        mediaProcessor.encodeToMp4(originalFrameRate * fpsMultiplier) { this.inferredFrameDir }
    }

    @Test
    fun superResolutionForVideo(): Unit = runBlocking {
        check(mediaProcessor.extractFrames()) { "extractFrames" }
        mediaProcessor.processSuperResolution(
            model = srModel,
            deviceIndex = deviceIndex,
            thread = thread
        )
        mediaProcessor.encodeToMp4 { this.upscaledFrameDir }
    }
}