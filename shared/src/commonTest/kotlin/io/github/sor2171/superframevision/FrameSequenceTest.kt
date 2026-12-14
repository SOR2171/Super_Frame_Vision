package io.github.sor2171.superframevision

import io.github.sor2171.superframevision.core.service.MediaProcessor
import io.github.sor2171.superframevision.core.utils.FileUtils
import io.github.sor2171.superframevision.core.utils.getDirectoryContentHash
import io.github.sor2171.superframevision.core.utils.listSortedImageFiles
import io.github.sor2171.superframevision.core.utils.listSortedVideoFiles
import io.github.sor2171.superframevision.core.utils.naturalCompare
import io.github.sor2171.superframevision.core.utils.resolveUniqueDirectory
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FrameSequenceTest {

    private val fs = FileSystem.SYSTEM
    private val testRoot = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "sfv_seq_test_${Random.nextLong()}"

    // 1x1 valid PNG bytes
    private val tinyPngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53,
        0xDE.toByte(), 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41,
        0x54, 0x08, 0xD7.toByte(), 0x63, 0xF8.toByte(), 0xCF.toByte(), 0xC0.toByte(), 0x00,
        0x00, 0x03, 0x01, 0x01, 0x00, 0x18, 0xDD.toByte(), 0x8D.toByte(),
        0xB0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E,
        0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
    )

    @Test
    fun testNaturalSortingAndMediaFiltering() {
        fs.createDirectories(testRoot)
        try {
            val names = listOf("frame10.png", "frame2.png", "frame1.jpg", "ignore.txt", ".hidden.png")
            names.forEach { name ->
                fs.write(testRoot / name) { writeUtf8("dummy") }
            }
            fs.createDirectories(testRoot / "output")
            fs.write(testRoot / "ep10.mp4") { writeUtf8("v") }
            fs.write(testRoot / "ep2.mkv") { writeUtf8("v") }

            val images = listSortedImageFiles(testRoot, fs).map { it.name }
            assertEquals(listOf("frame1.jpg", "frame2.png", "frame10.png"), images)

            val videos = listSortedVideoFiles(testRoot, fs).map { it.name }
            assertEquals(listOf("ep2.mkv", "ep10.mp4"), videos)

            assertTrue(naturalCompare("2.png", "10.png") < 0)
        } finally {
            fs.deleteRecursively(testRoot)
        }
    }

    @Test
    fun testResolveUniqueDirectoryHandlesCollisions() {
        fs.createDirectories(testRoot)
        try {
            val first = resolveUniqueDirectory(testRoot, "output", fs)
            assertEquals(testRoot / "output", first)

            fs.createDirectories(first)
            val second = resolveUniqueDirectory(testRoot, "output", fs)
            assertEquals(testRoot / "output_1", second)

            fs.createDirectories(second)
            val third = resolveUniqueDirectory(testRoot, "output", fs)
            assertEquals(testRoot / "output_2", third)
        } finally {
            fs.deleteRecursively(testRoot)
        }
    }

    @Test
    fun testDirectoryHashIgnoresOutputSubfolderAndDetectsChanges() {
        fs.createDirectories(testRoot)
        try {
            fs.write(testRoot / "01.png") { write(tinyPngBytes) }
            val hashBefore = getDirectoryContentHash(testRoot, fs)
            assertNotNull(hashBefore)

            fs.createDirectories(testRoot / "output")
            fs.write(testRoot / "output" / "000001.jpg") { writeUtf8("out") }
            val hashWithOutput = getDirectoryContentHash(testRoot, fs)
            assertEquals(hashBefore, hashWithOutput)

            fs.write(testRoot / "02.png") { write(tinyPngBytes) }
            val hashAfterAdd = getDirectoryContentHash(testRoot, fs)
            assertNotEquals(hashBefore, hashAfterAdd)
        } finally {
            fs.deleteRecursively(testRoot)
        }
    }

    @Test
    fun testPrepareAndExportFrameSequenceToUniqueOutputFolder(): Unit = runBlocking {
        val seqDir = testRoot / "frames"
        val tmpDir = testRoot / "tmp"
        fs.createDirectories(seqDir)
        fs.createDirectories(tmpDir)
        try {
            fs.write(seqDir / "frame10.png") { write(tinyPngBytes) }
            fs.write(seqDir / "frame2.png") { write(tinyPngBytes) }

            MediaProcessor.createSession(seqDir, tmpDir).use { processor ->
                assertTrue(processor.prepareFramesFromDirectory())

                val staged = FileUtils.list(processor.originFrameDir)
                    .filter { it.name.endsWith(".jpg") }
                    .map { it.name }
                    .sorted()
                assertEquals(listOf("000001.jpg", "000002.jpg"), staged)

                val out1 = processor.exportFramesToDirectory { originFrameDir }
                assertEquals(seqDir / "output", out1)
                assertEquals(
                    listOf("000001.jpg", "000002.jpg"),
                    FileUtils.list(out1!!).map { it.name }.sorted()
                )
            }

            // Second run with existing "output" folder must create "output_1"
            MediaProcessor.createSession(seqDir, tmpDir).use { processor ->
                assertTrue(processor.prepareFramesFromDirectory())
                val out2 = processor.exportFramesToDirectory { originFrameDir }
                assertEquals(seqDir / "output_1", out2)
                assertEquals(
                    listOf("000001.jpg", "000002.jpg"),
                    FileUtils.list(out2!!).map { it.name }.sorted()
                )
            }
        } finally {
            fs.deleteRecursively(testRoot)
        }
    }
}
