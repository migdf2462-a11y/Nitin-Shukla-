package com.example.voice.offline

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OriginalMayaPocketTtsVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun missingRecoveryBundleReportsBlockedAndNeverClaimsReady() {
        val emptyRoot = tempFolder.newFolder("empty_app_main")
        val report = OriginalMayaPocketTtsVerifier.audit(emptyRoot, pocketTtsModelDir = null)

        assertEquals(RecoveryCheckStatus.BLOCKED, report.overallPocketTtsStatus)
        assertEquals(RecoveryCheckStatus.BLOCKED, report.hindiInferenceStatus)
        assertEquals(RecoveryCheckStatus.BLOCKED, report.offlinePlaybackStatus)
        assertFalse(report.isReadyForRealPocketTtsInference)
        assertFalse(report.defaultVoiceIdProven)
        assertEquals(6, report.missingInferenceArtifacts.size)
        assertTrue(report.nativeLibraryChecks.all { it.status == RecoveryCheckStatus.BLOCKED })
        assertTrue(report.previewOggChecks.all { it.status == RecoveryCheckStatus.BLOCKED })
    }

    @Test
    fun previewOggFilesAreExplicitlyMarkedPreviewOnlyAndCannotEnableInference() {
        assertEquals(13, OriginalMayaPocketTtsVerifier.ExpectedMayaPreviewOggs.size)
        assertTrue(OriginalMayaPocketTtsVerifier.ExpectedMayaPreviewOggs.all { it.isPreviewOnly })
    }

    @Test
    fun corruptedFileFailsSizeAndIntegrityVerification() {
        val root = tempFolder.newFolder("corrupt_root")
        val soFile = File(root, "jniLibs/arm64-v8a/libpockettts_jni.so").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(32) { 1 })
        }
        val expected = OriginalMayaPocketTtsVerifier.ExpectedNativeLibraries
            .first { it.relativePath.endsWith("libpockettts_jni.so") }
        val result = OriginalMayaPocketTtsVerifier.verifyAsset(root, expected)
        assertEquals(RecoveryCheckStatus.FAIL, result.status)
        assertTrue(soFile.exists())
    }

    @Test
    fun emptyOrSilentPcmBufferIsRejectedByInferenceCheck() {
        assertFalse(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(FloatArray(0)))
        assertFalse(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(FloatArray(1_000) { 0f }))
        assertTrue(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(FloatArray(500) { 0.2f }))
    }

    @Test
    fun onlineElevenLabsFallbackRemainsActiveWhenOriginalOfflineModelMissing() {
        val missingTts = OfflineModelAvailability.MissingFiles(
            OfflineVoiceModelCatalog.PiperHindiTts.id,
            OfflineVoiceModelCatalog.PiperHindiTts.requiredFiles,
        )
        val decision = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.AUTO_PREFER_ONLINE,
            isNetworkAvailable = true,
            sttStatus = OfflineModelAvailability.MissingFiles("stt", listOf("tiny-encoder.int8.onnx")),
            ttsStatus = missingTts,
            vadStatus = OfflineModelAvailability.MissingFiles("vad", listOf("silero_vad.onnx")),
            wakeStatus = OfflineModelAvailability.MissingFiles("kws", listOf("keywords.txt")),
        )
        assertEquals(ActiveVoiceRoute.ONLINE_ELEVENLABS, decision.ttsRoute)
    }
}
