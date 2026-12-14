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
class Phase3OfflineEngineTest {

    @Test
    fun modelManager_rejectsCorruptFileWithSha256Mismatch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_sha256_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { true },
            )
            val goodSpec = OfflineModelSpec(
                id = "sha_test",
                displayName = "SHA Test Model",
                kind = OfflineModelKind.VAD,
                languages = listOf("en"),
                license = "MIT",
                officialSourceUrl = "https://example.com/model.onnx",
                requiredFiles = listOf("model.onnx"),
                minBytesPerFile = 4L,
                estimatedSizeMb = 1L,
                expectedSha256 = mapOf("model.onnx" to "0000000000000000000000000000000000000000000000000000000000000000"),
                notes = "Test",
            )
            val modelDir = manager.modelDirectory(goodSpec).apply { mkdirs() }
            val modelFile = File(modelDir, "model.onnx").apply { writeBytes("corrupt_data".toByteArray()) }

            val statusMismatch = manager.checkModelStatus(goodSpec)
            assertTrue("Expected CorruptFile on SHA-256 mismatch", statusMismatch is OfflineModelAvailability.CorruptFile)

            val realSha = manager.computeSha256(modelFile)
            val matchingSpec = goodSpec.copy(expectedSha256 = mapOf("model.onnx" to realSha))
            val statusMatch = manager.checkModelStatus(matchingSpec)
            assertTrue("Expected Ready when SHA-256 matches and runtime present", statusMatch is OfflineModelAvailability.Ready)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun modelManager_blocksLargeDownloadWithoutUserConsent() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_consent_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(context = context, baseDir = tempDir)
            val result = manager.downloadModelFile(
                spec = OfflineVoiceModelCatalog.WhisperSmallStt,
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/tokens.txt",
                targetFileName = "tokens.txt",
                userConsentGranted = false,
            )
            assertTrue("Large model download must require user consent", result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("consent", ignoreCase = true))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sherpaEngine_neverFakesInitOrInferenceWhenModelsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_sherpa_missing_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { true },
            )
            val engine = SherpaOnnxOfflineEngine(manager)
            assertTrue(engine.initializeStt() is EngineInitResult.Blocked)
            assertTrue(engine.initializeTts(OfflineVoiceModelCatalog.PiperHindiTts) is EngineInitResult.Blocked)
            assertTrue(engine.initializeVad() is EngineInitResult.Blocked)
            assertTrue(engine.initializeWakeWord() is EngineInitResult.Blocked)

            assertTrue(engine.transcribePcm16k(FloatArray(1600)).isFailure)
            assertTrue(engine.synthesizeToWav("namaste", File(tempDir, "out.wav")).isFailure)
            assertTrue(engine.acceptVadFrame(FloatArray(512)).isFailure)
            engine.release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun adaptiveRouter_surfacesCorruptFileReasonOffline() {
        val corrupt = OfflineModelAvailability.CorruptFile("sherpa_tts_hindi_piper", "model.onnx", "SHA-256 mismatch")
        val missing = OfflineModelAvailability.MissingFiles("x", listOf("y"))
        val decision = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = false,
            sttStatus = missing,
            ttsStatus = corrupt,
            vadStatus = missing,
            wakeStatus = missing,
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_CACHE_ONLY, decision.ttsRoute)
        assertTrue(decision.reason.contains("corrupt", ignoreCase = true))
    }
}
