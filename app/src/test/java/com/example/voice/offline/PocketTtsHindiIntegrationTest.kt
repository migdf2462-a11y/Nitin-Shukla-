package com.example.voice.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
class PocketTtsHindiIntegrationTest {

    @Test
    fun bundledAssets_extractAndVerifyAllOfficialSha256Checksums() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_pocket_extract_${System.nanoTime()}")
        try {
            val manager = OfflineVoiceModelManager(
                context = context,
                baseDir = tempDir,
                runtimeAvailableProvider = { false },
                pocketTtsRuntimeAvailableProvider = { true },
            )
            val engine = PocketTtsHindiOfflineEngine(context, manager)

            val extractResult = engine.ensureBundledAssetsExtracted()
            assertTrue(
                "Bundled Pocket TTS Hindi assets must extract and pass SHA-256: ${extractResult.exceptionOrNull()}",
                extractResult.isSuccess,
            )

            val status = manager.checkModelStatus(OfflineVoiceModelCatalog.PocketTtsHindiInt8)
            assertTrue("Expected PocketTtsHindiInt8 status Ready, got $status", status is OfflineModelAvailability.Ready)

            val modelDir = manager.modelDirectory(OfflineVoiceModelCatalog.PocketTtsHindiInt8)
            val bundleJson = File(modelDir, "bundle.json")
            assertTrue("bundle.json missing after extraction", bundleJson.exists())
            assertEquals(
                "ee541c84f01044103b1688cbe6ebc99d48050ca2e3cea6817cd1eab334d4904b",
                manager.computeSha256(bundleJson),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun compiledJniLibraries_presentForArm64Armv7AndX86_64() {
        val projectAppDir = listOf(File("src/main/jniLibs"), File("app/src/main/jniLibs"))
            .firstOrNull { it.exists() && it.isDirectory }
        requireNotNull(projectAppDir) { "Could not locate src/main/jniLibs directory from ${File(".").absolutePath}" }

        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86_64")) {
            val soFile = File(projectAppDir, "$abi/libpocket_tts_hindi_jni.so")
            assertTrue("Missing compiled $abi native library at ${soFile.absolutePath}", soFile.exists())
            assertTrue("Native library too small for $abi", soFile.length() > 500_000L)
            val header = soFile.inputStream().use { ins -> ByteArray(4).also { ins.read(it) } }
            assertEquals(0x7F.toByte(), header[0])
            assertEquals('E'.code.toByte(), header[1])
            assertEquals('L'.code.toByte(), header[2])
            assertEquals('F'.code.toByte(), header[3])
        }
    }

    @Test
    fun hindiTextNormalizer_producesCleanPunctuationFreeHindiClauses() {
        val clauses = PocketTtsHindiTextNormalizer.splitClauses(
            rawText = "Arre suno na! Main Maya hoon... aaj weather kaisa hai?",
            languageKey = "hinglish",
        )
        assertEquals(3, clauses.size)
        assertTrue(clauses.any { it.contains("माया") })
        assertFalse(clauses.any { it.contains("!") || it.contains("?") || it.contains("...") })
    }

    @Test
    fun adaptiveRouter_routesHindiOfflineToPocketTtsAndOnlineToElevenLabs() {
        val missingVad = OfflineModelAvailability.MissingFiles("silero_vad_v5", listOf("silero_vad.onnx"))
        val missingStt = OfflineModelAvailability.MissingFiles("sherpa_stt_multilingual", listOf("tiny-encoder.int8.onnx"))
        val missingPiper = OfflineModelAvailability.MissingFiles("sherpa_tts_hindi_piper", listOf("hi_IN-priyamvada-medium.onnx"))
        val missingWake = OfflineModelAvailability.MissingFiles("sherpa_kws_zipformer", listOf("keywords.txt"))
        val readyPocketHindi = OfflineModelAvailability.Ready("pocket_tts_hindi", "/models/pocket_tts_hindi")

        val onlineHindi = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = true,
            sttStatus = missingStt,
            ttsStatus = missingPiper,
            vadStatus = missingVad,
            wakeStatus = missingWake,
            pocketTtsHindiStatus = readyPocketHindi,
            languageKey = "hinglish",
        )
        assertEquals(ActiveVoiceRoute.ONLINE_ELEVENLABS, onlineHindi.ttsRoute)

        val offlineHindi = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = false,
            sttStatus = missingStt,
            ttsStatus = missingPiper,
            vadStatus = missingVad,
            wakeStatus = missingWake,
            pocketTtsHindiStatus = readyPocketHindi,
            languageKey = "hindi",
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_POCKET_TTS_HINDI, offlineHindi.ttsRoute)

        val preferOfflineHindi = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.PREFER_OFFLINE_IF_READY,
            isNetworkAvailable = true,
            sttStatus = missingStt,
            ttsStatus = missingPiper,
            vadStatus = missingVad,
            wakeStatus = missingWake,
            pocketTtsHindiStatus = readyPocketHindi,
            languageKey = "hinglish",
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_POCKET_TTS_HINDI, preferOfflineHindi.ttsRoute)

        val offlineEnglishMissing = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = false,
            sttStatus = missingStt,
            ttsStatus = missingPiper,
            vadStatus = missingVad,
            wakeStatus = missingWake,
            pocketTtsHindiStatus = readyPocketHindi,
            languageKey = "english",
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_CACHE_ONLY, offlineEnglishMissing.ttsRoute)
    }
}
