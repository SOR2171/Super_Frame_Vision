package io.github.sor2171.superframevision

import io.github.sor2171.superframevision.core.entity.Models
import io.github.sor2171.superframevision.core.utils.FileUtils
import io.github.sor2171.superframevision.core.service.NcnnRunner
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.Test

class NcnnTest {
    private val inputFolder by lazy {
        TestParams.string(
            "sfv.ncnn.inputDir",
            "SFV_NCNN_INPUT_DIR",
            "D:/Code/Python/ModelTest/data/input_frames"
        ).toPath()
    }
    private val inputPNGList by lazy { FileUtils.list(inputFolder) }
    private val outputFolder by lazy {
        TestParams.string(
            "sfv.ncnn.outputDir",
            "SFV_NCNN_OUTPUT_DIR",
            "D:/Code/Python/ModelTest/data/output_frames"
        ).toPath()
    }
    private val sourceSize by lazy {
        TestParams.int("sfv.ncnn.width", "SFV_NCNN_WIDTH", 1920) to
            TestParams.int("sfv.ncnn.height", "SFV_NCNN_HEIGHT", 1080)
    }
    private val rifeModel by lazy {
        TestParams.model("sfv.ncnn.rifeModel", "SFV_NCNN_RIFE_MODEL", Models.RIFE4_26)
    }
    private val realModel by lazy {
        TestParams.model("sfv.ncnn.realModel", "SFV_NCNN_REAL_MODEL", Models.REAL_A3_2)
    }
    private val times by lazy {
        TestParams.int("sfv.ncnn.times", "SFV_NCNN_TIMES", 2)
    }
    private val deviceIndex by lazy {
        TestParams.int("sfv.ncnn.deviceIndex", "SFV_NCNN_DEVICE_INDEX", 1)
    }
    private val cpuDeviceIndex by lazy {
        TestParams.int("sfv.ncnn.cpuDeviceIndex", "SFV_NCNN_CPU_DEVICE_INDEX", -1)
    }
    private val timestep by lazy {
        TestParams.float("sfv.ncnn.timestep", "SFV_NCNN_TIMESTEP", 0.5f)
    }
    private val rifeOutputName by lazy {
        TestParams.string("sfv.ncnn.rifeOutput", "SFV_NCNN_RIFE_OUTPUT", "RIFE_ncnn.jpg")
    }
    private val realOutputName by lazy {
        TestParams.string("sfv.ncnn.realOutput", "SFV_NCNN_REAL_OUTPUT", "REAL_ncnn.jpg")
    }
    private val frame0Path by lazy {
        TestParams.stringOrNull("sfv.ncnn.frame0", "SFV_NCNN_FRAME0")?.toPath()
            ?: inputPNGList[0]
    }
    private val frame1Path by lazy {
        TestParams.stringOrNull("sfv.ncnn.frame1", "SFV_NCNN_FRAME1")?.toPath()
            ?: inputPNGList[1]
    }

    @Test
    fun listVulkanDevice() {
        val output = StringBuilder()
        NcnnRunner.listVulkanDevices().forEach { output.append(it).append("\n") }
        println(output.toString())
    }

    @Test
    fun runRIFE() = runBlocking {
        NcnnRunner.createSession(
            sourceSize = sourceSize,
            model = rifeModel,
            times = times,
            deviceIndex = deviceIndex,
        ).use {
            it.inferFrame(
                img0Path = frame0Path,
                img1Path = frame1Path,
                savePath = outputFolder / rifeOutputName,
                timestep = timestep
            )
        }
    }

    @Test
    fun runREAL() = runBlocking {
        NcnnRunner.createSession(
            sourceSize = sourceSize,
            model = realModel,
            times = times,
            deviceIndex = deviceIndex,
        ).use { it.upscale(frame0Path, outputFolder / realOutputName) }
    }

    @Test
    fun runCPU() = runBlocking {
        NcnnRunner.createSession(
            sourceSize = sourceSize,
            model = realModel,
            times = times,
            deviceIndex = cpuDeviceIndex
        ).use { it.upscale(frame0Path, outputFolder / realOutputName) }
    }
}