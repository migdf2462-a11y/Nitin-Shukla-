package com.example.voice.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2OfflineVoiceTest {

    @Test
    fun modelCatalog_hasOfficialHttpsSourcesAndLicenses() {
        assertTrue(OfflineVoiceModelCatalog.All.size >= 5)
        for (spec in OfflineVoiceModelCatalog.All) {
            assertTrue("URL must be HTTPS for ${spec.id}", spec.officialSourceUrl.startsWith("https://"))
            assertTrue("License missing for ${spec.id}", spec.license.isNotBlank())
            assertTrue("Required files empty for ${spec.id}", spec.requiredFiles.isNotEmpty())
            assertTrue("Supported ABIs empty for ${spec.id}", spec.supportedAbis.contains("arm64-v8a"))
            assertTrue("Supported ABIs must include ARM32 for ${spec.id}", spec.supportedAbis.contains("armeabi-v7a"))
        }
        assertEquals("MIT", OfflineVoiceModelCatalog.SileroVad.license)
        assertEquals("Apache-2.0", OfflineVoiceModelCatalog.SHERPA_ONNX_LICENSE)
    }

    @Test
    fun modelManager_reportsMissingFilesHonestlyAndNeverFakesReady() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_offline_models_missing_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { false },
            )
            val status = manager.checkModelStatus(OfflineVoiceModelCatalog.SileroVad)
            assertTrue("Expected MissingFiles when model not present", status is OfflineModelAvailability.MissingFiles)
            val missing = (status as OfflineModelAvailability.MissingFiles).missingFiles
            assertTrue(missing.contains("silero_vad.onnx"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun modelManager_reportsUnsupportedRuntimeWhenFilesExistWithoutNativeJni() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_offline_models_nojni_${System.nanoTime()}")
        try {
            val managerNoJni = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { false },
            )
            val vadDir = managerNoJni.modelDirectory(OfflineVoiceModelCatalog.SileroVad).apply { mkdirs() }
            File(vadDir, "silero_vad.onnx").writeBytes(ByteArray(120_000))

            val statusNoJni = managerNoJni.checkModelStatus(OfflineVoiceModelCatalog.SileroVad)
            assertTrue(
                "Must report UnsupportedRuntime when native JNI absent",
                statusNoJni is OfflineModelAvailability.UnsupportedRuntime,
            )

            val managerWithJni = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { true },
            )
            val statusReady = managerWithJni.checkModelStatus(OfflineVoiceModelCatalog.SileroVad)
            assertTrue(
                "Must report Ready only when files AND native runtime are both present",
                statusReady is OfflineModelAvailability.Ready,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun modelManager_rejectsNonHttpsDownloadAndReportsExplicitFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_offline_models_dl_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(context = context, baseDir = tempDir)
            val result = manager.downloadModelFile(
                spec = OfflineVoiceModelCatalog.SileroVad,
                url = "http://insecure.example.com/silero_vad.onnx",
                targetFileName = "silero_vad.onnx",
            )
            assertTrue("Non-HTTPS URL must fail explicitly", result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("HTTPS", ignoreCase = true))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun adaptiveVoiceRouter_switchesCleanlyBetweenOnlineCacheAndOffline() {
        val missingVad = OfflineModelAvailability.MissingFiles("silero_vad_v5", listOf("silero_vad.onnx"))
        val missingStt = OfflineModelAvailability.MissingFiles("sherpa_stt_multilingual", listOf("encoder.int8.onnx"))
        val missingTts = OfflineModelAvailability.MissingFiles("sherpa_tts_hindi_piper", listOf("model.onnx"))
        val missingWake = OfflineModelAvailability.MissingFiles("sherpa_kws_zipformer", listOf("keywords.txt"))
        val readyTts = OfflineModelAvailability.Ready("sherpa_tts_hindi_piper", "/models/tts")

        // Online -> ElevenLabs
        val online = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = true,
            sttStatus = missingStt,
            ttsStatus = missingTts,
            vadStatus = missingVad,
            wakeStatus = missingWake,
        )
        assertEquals(ActiveVoiceRoute.ONLINE_ELEVENLABS, online.ttsRoute)
        assertFalse(online.sttAvailableOffline)
        assertFalse(online.vadAvailableOffline)
        assertFalse(online.wakeWordAvailableOffline)

        // Offline + missing model -> Cache-only (never fakes offline TTS!)
        val offlineMissing = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = false,
            sttStatus = missingStt,
            ttsStatus = missingTts,
            vadStatus = missingVad,
            wakeStatus = missingWake,
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_CACHE_ONLY, offlineMissing.ttsRoute)
        assertTrue(offlineMissing.reason.contains("model.onnx"))

        // Offline + verified model + runtime -> Offline Sherpa-ONNX
        val offlineReady = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = false,
            sttStatus = missingStt,
            ttsStatus = readyTts,
            vadStatus = missingVad,
            wakeStatus = missingWake,
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_SHERPA_ONNX, offlineReady.ttsRoute)

        // Prefer offline even when online -> uses verified Sherpa-ONNX
        val preferOffline = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.PREFER_OFFLINE_IF_READY,
            isNetworkAvailable = true,
            sttStatus = missingStt,
            ttsStatus = readyTts,
            vadStatus = missingVad,
            wakeStatus = missingWake,
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_SHERPA_ONNX, preferOffline.ttsRoute)
    }
}
