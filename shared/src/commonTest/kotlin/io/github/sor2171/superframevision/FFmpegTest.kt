package io.github.sor2171.superframevision

import io.github.sor2171.ffmpegkitkmp.FFmpegRunner
import kotlin.test.Test

class FFmpegTest {

    private val ffmpegArgs by lazy {
        TestParams.splitArgs(
            TestParams.string("sfv.ffmpeg.args", "SFV_FFMPEG_ARGS", "-encoders")
        )
    }

    @Test
    fun FFmpegVersion() {
        println(FFmpegRunner.execute(*ffmpegArgs))
    }
}