package io.github.ztfang.eye.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionConfigTest {
    @Test
    fun `presets keep processing and display layers independent`() {
        assertTrue(SessionConfig.FULL.hasAnyProcessing)
        assertTrue(SessionConfig.FULL.showOriginal)
        assertTrue(SessionConfig.FULL.showTranslation)

        assertTrue(SessionConfig.ANSWERS_ONLY.hasAnyProcessing)
        assertFalse(SessionConfig.ANSWERS_ONLY.showOriginal)
        assertFalse(SessionConfig.ANSWERS_ONLY.showTranslation)
        assertTrue(SessionConfig.ANSWERS_ONLY.showAnswer)

        assertTrue(SessionConfig.QUIET_RECORDING.hasAnyProcessing)
        assertFalse(SessionConfig.QUIET_RECORDING.showOriginal)
        assertFalse(SessionConfig.QUIET_RECORDING.showAnswer)
    }

    @Test
    fun `recorder only turns off every processing path except audio`() {
        val config = SessionConfig.RECORDER_ONLY
        assertTrue(config.recordAudio)
        assertFalse(config.transcribe)
        assertFalse(config.liveTranslation)
        assertFalse(config.liveQa)
        assertTrue(config.hasAnyProcessing)
    }

    @Test
    fun `display switches never count as processing`() {
        val config =
            SessionConfig(
                recordAudio = false,
                transcribe = false,
                liveTranslation = false,
                liveQa = false,
                showOriginal = true,
                showTranslation = true,
                showAnswer = true,
            )
        assertFalse(config.hasAnyProcessing)
    }
}
