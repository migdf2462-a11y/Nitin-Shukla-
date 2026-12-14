package com.example.voice.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4ModelInstallerTest {

    @Test
    fun verifiedCatalog_pointsToExactOfficialReleaseArchives() {
        assertTrue(OfflineVoiceModelCatalog.WhisperSmallStt.officialSourceUrl.endsWith("sherpa-onnx-whisper-tiny.tar.bz2"))
        assertTrue(OfflineVoiceModelCatalog.PiperHindiTts.officialSourceUrl.endsWith("vits-piper-hi_IN-priyamvada-medium.tar.bz2"))
        assertTrue(OfflineVoiceModelCatalog.PiperEnglishTts.officialSourceUrl.endsWith("vits-piper-en_US-amy-medium.tar.bz2"))
        assertTrue(OfflineVoiceModelCatalog.SileroVad.officialSourceUrl.endsWith("silero_vad.onnx"))
        assertTrue(OfflineVoiceModelCatalog.WakeWordKws.officialSourceUrl.endsWith("sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2"))

        // Whisper Tiny filenames match official extracted archive layout
        assertTrue(OfflineVoiceModelCatalog.WhisperSmallStt.requiredFiles.contains("tiny-encoder.int8.onnx"))
        assertTrue(OfflineVoiceModelCatalog.WhisperSmallStt.requiredFiles.contains("tiny-decoder.int8.onnx"))
        assertTrue(OfflineVoiceModelCatalog.WhisperSmallStt.requiredFiles.contains("tiny-tokens.txt"))
    }

    @Test
    fun downloadState_reportsFailedStateOnInvalidUrlOrMissingConsent() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_p4_dl_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(context = context, baseDir = tempDir)
            assertEquals(ModelDownloadState.Idle, manager.downloadState.value)

            val noConsent = manager.downloadModelFile(
                spec = OfflineVoiceModelCatalog.PiperHindiTts,
                url = OfflineVoiceModelCatalog.PiperHindiTts.officialSourceUrl,
                targetFileName = "vits-piper-hi_IN-priyamvada-medium.tar.bz2",
                userConsentGranted = false,
            )
            assertTrue(noConsent.isFailure)
            assertTrue(manager.downloadState.value is ModelDownloadState.Failed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun storageCheck_returnsNonNegativeMbInPrivateDirectory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_p4_storage_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(context = context, baseDir = tempDir)
            assertTrue(manager.availableStorageMb() >= 0L)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
