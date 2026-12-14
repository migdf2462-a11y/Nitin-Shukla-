package com.example.voice.offline

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit & asset integrity tests for Maya's integrated Saryps Pocket TTS Hindi INT8
 * offline voice pipeline (runs directly offline without Robolectric SDK artifact downloads).
 */
class PocketTtsHindiPureUnitTest {

    private fun resolveAppMainDir(): File {
        return listOf(File("src/main"), File("app/src/main"))
            .firstOrNull { it.exists() && it.isDirectory }
            ?: error("Cannot locate app/src/main directory from ${File(".").absolutePath}")
    }

    @Test
    fun bundledAssets_verifyAllPresentFilesAndRemoteUrlsForLargeOnnxGraphs() {
        val assetsRoot = File(resolveAppMainDir(), "assets/pocket_tts_hindi")
        assertTrue("Missing assets/pocket_tts_hindi directory", assetsRoot.isDirectory)

        val bundledAssetHashes = mapOf(
            "flow_lm_flow_int8.onnx" to "a48edf56bafc9874e053700a990395691def264bad0eb6cf152fd520a082545d",
            "mimi_decoder_int8.onnx" to "62f6540215bba4bd1ef6a55423999e2a18fab0d179ead5573edaedf5c8ab5e33",
            "text_conditioner.onnx" to "3f3d7744da63d975ecaf04f131eec28aea1f91dacd9b06a975c863e3391523e2",
            "tokenizer.model" to "27e09a7096f9d4912e0642182d421458baeeddbf8f25018e77417bf260535326",
            "bos_before_voice.npy" to "c8989f34dfe072c9faf96ce9f836873c7d09b27526187b6c58583260bbbb6aa4",
            "voices/voice_02_f.wav" to "597b7c4befced38b704912c8505ce917f67a1c1cbaec6d9ad2cd75ee439bce3e",
            "bundle.json" to "ee541c84f01044103b1688cbe6ebc99d48050ca2e3cea6817cd1eab334d4904b",
        )
        for ((relPath, expectedSha) in bundledAssetHashes) {
            val file = File(assetsRoot, relPath)
            assertTrue("Missing bundled asset: $relPath", file.exists() && file.isFile)
            assertEquals("SHA-256 mismatch for $relPath", expectedSha, OriginalMayaPocketTtsVerifier.computeSha256(file))
        }

        val spec = OfflineVoiceModelCatalog.PocketTtsHindiInt8
        for (req in spec.requiredFiles) {
            val url = spec.remoteFileUrls[req]
            assertFalse("Missing HTTPS remote URL for required file $req", url.isNullOrBlank())
            assertTrue("Remote URL must be HTTPS for $req: $url", url!!.startsWith("https://"))
            assertFalse("Expected SHA-256 missing for $req", spec.expectedSha256[req].isNullOrBlank())
        }
        assertTrue(
            "flow_lm_main_int8.onnx must point to onnx/ subfolder",
            spec.remoteFileUrls["flow_lm_main_int8.onnx"]?.contains("/resolve/main/onnx/flow_lm_main_int8.onnx") == true,
        )
        assertTrue(
            "mimi_encoder.onnx must point to onnx/ subfolder",
            spec.remoteFileUrls["mimi_encoder.onnx"]?.contains("/resolve/main/onnx/mimi_encoder.onnx") == true,
        )
    }

    @Test
    fun compiledNativeJniLibraries_presentForArm64Arm32AndX86_64() {
        val mainDir = resolveAppMainDir()
        val jniRoot = File(mainDir, "jniLibs")
        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86_64")) {
            val soFile = File(jniRoot, "$abi/libpocket_tts_hindi_jni.so")
            assertTrue("Missing $abi JNI .so at ${soFile.absolutePath}", soFile.exists())
            assertTrue("Compiled JNI .so too small for $abi", soFile.length() > 500_000L)
            val magic = soFile.inputStream().use { ins -> ByteArray(4).also { ins.read(it) } }
            assertEquals(0x7F.toByte(), magic[0])
            assertEquals('E'.code.toByte(), magic[1])
            assertEquals('L'.code.toByte(), magic[2])
            assertEquals('F'.code.toByte(), magic[3])
        }
        val appBuildGradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
            .firstOrNull { it.exists() && it.isFile }
            ?.readText()
            ?: error("Cannot locate app/build.gradle.kts from ${File(".").absolutePath}")
        assertTrue(
            "app/build.gradle.kts must include sherpa-onnx AAR providing libonnxruntime.so",
            appBuildGradle.contains("com.github.k2-fsa:sherpa-onnx"),
        )
    }

    @Test
    fun textNormalizer_convertsDynamicHindiHinglishAndPreservesDevanagariMatras() {
        val clauses = PocketTtsHindiTextNormalizer.splitClauses(
            rawText = "Arre suno na! Main Maya hoon... aaj weather kaisa hai?",
            languageKey = "hinglish",
        )
        assertEquals(3, clauses.size)
        assertTrue(clauses.any { it.contains("माया") })
        assertFalse(clauses.any { it.contains("!") || it.contains("?") || it.contains("...") })

        val devanagariClauses = PocketTtsHindiTextNormalizer.splitClauses(
            rawText = "नमस्ते नीतिन! आज मौसम बहुत खूबसूरत है।",
            languageKey = "hindi",
        )
        assertEquals(2, devanagariClauses.size)
        assertTrue(devanagariClauses[0].contains("नमस्ते"))
        assertTrue(devanagariClauses[1].contains("मौसम") && devanagariClauses[1].contains("खूबसूरत"))

        val hiClause = PocketTtsHindiTextNormalizer.splitClauses("Hi Maya", "hinglish")
        assertEquals(1, hiClause.size)
        assertTrue(hiClause.first().contains("हाय") && hiClause.first().contains("माया"))
    }

    @Test
    fun noGreetingWavBypassAndAudioTrackPipelinePresent() {
        val mainJavaDir = File(resolveAppMainDir(), "java")
        val engineText = File(mainJavaDir, "com/example/voice/offline/PocketTtsHindiOfflineEngine.kt").readText()
        assertFalse("PocketTtsHindiOfflineEngine must NOT bypass synthesis with maya_hindi_female.wav", engineText.contains("maya_hindi_female.wav"))
        assertFalse("PocketTtsHindiOfflineEngine must NOT call isMayaGreetingPhrase", engineText.contains("isMayaGreetingPhrase"))
        assertTrue("Engine must synthesize dynamically via nativeSynthesizePcmFloat", engineText.contains("nativeSynthesizePcmFloat"))

        val controllerText = File(mainJavaDir, "com/example/voice/MayaVoiceController.kt").readText()
        assertFalse("Must NOT drop WAV playback when lipTrack == null", controllerText.contains("if (!isWav || lipTrack != null)"))
        assertTrue("Must play PCM via AudioTrack", controllerText.contains("AudioTrack.Builder()") && controllerText.contains("playPcmWithAudioTrack"))
        assertTrue("Must attach real OnAudioFocusChangeListener", controllerText.contains("speechAudioFocusListener"))
        assertTrue(
            "Must queue pending speech and auto-download missing ONNX graphs on unmetered networks",
            controllerText.contains("pendingSpeechAfterDownload") && controllerText.contains("startPocketTtsAutoDownloadIfNeeded"),
        )

        val modelMgrText = File(mainJavaDir, "com/example/voice/offline/OfflineVoiceModelManager.kt").readText()
        assertTrue(
            "OfflineVoiceModelManager must follow multi-hop 301/302/303/307/308 HTTPS redirects",
            modelMgrText.contains("openHttpsWithRedirects"),
        )
    }

    @Test
    fun adaptiveRouter_switchesCleanlyBetweenOnlineElevenLabsAndOfflinePocketTtsHindi() {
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

        val onlineOnlyOffline = AdaptiveVoiceRouter.decide(
            mode = OfflineVoiceMode.ONLINE_ONLY,
            isNetworkAvailable = false,
            sttStatus = missingStt,
            ttsStatus = missingPiper,
            vadStatus = missingVad,
            wakeStatus = missingWake,
            pocketTtsHindiStatus = readyPocketHindi,
            languageKey = "hindi",
        )
        assertEquals(ActiveVoiceRoute.OFFLINE_CACHE_ONLY, onlineOnlyOffline.ttsRoute)
    }

    @Test
    fun nonZeroPcmValidationDetectsRealAudioVsSilence() {
        val silence = FloatArray(1024) { 0f }
        assertFalse(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(silence, 10))
        val tone = FloatArray(1024) { i -> 0.25f * kotlin.math.sin(i * 0.1).toFloat() }
        assertTrue(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(tone, 100))
    }

    @Test
    fun warmFemaleVoicePolish_normalizesSoftlyWithoutClippingOrSilence() {
        val rawTone = FloatArray(2400) { i -> 0.08f * kotlin.math.sin(i * 0.09).toFloat() + 0.02f }
        val faded = PocketTtsHindiOfflineEngine.applyEdgeFade(rawTone, 144)
        assertEquals(0f, faded.first(), 0.0001f)
        val polished = PocketTtsHindiOfflineEngine.polishWarmFemaleVoice(faded)
        assertTrue(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(polished, 200))
        assertTrue(polished.all { it.isFinite() && it in -0.95f..0.95f })

        val silence = FloatArray(480) { 0f }
        val polishedSilence = PocketTtsHindiOfflineEngine.polishWarmFemaleVoice(silence)
        assertFalse(OriginalMayaPocketTtsVerifier.hasNonZeroPcmAudio(polishedSilence, 1))
    }

    @Test
    fun noGenericAndroidTextToSpeechUsedAndElevenLabsServicePreserved() {
        val mainJavaDir = File(resolveAppMainDir(), "java")
        val ktFiles = mainJavaDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty())
        for (file in ktFiles) {
            val nonCommentCode = file.readLines()
                .filter { line ->
                    val t = line.trimStart()
                    !t.startsWith("//") && !t.startsWith("/*") && !t.startsWith("*")
                }
                .joinToString("\n")
            assertFalse(
                "Generic Android TextToSpeech must NOT be used in ${file.name}",
                nonCommentCode.contains("android.speech.tts.TextToSpeech") ||
                    nonCommentCode.contains("TextToSpeech("),
            )
        }

        val elevenLabsFile = File(mainJavaDir, "com/example/data/voice/ElevenLabsDualKeyTtsService.kt")
        assertTrue(elevenLabsFile.exists())
        val elevenText = elevenLabsFile.readText()
        assertTrue(elevenText.contains("ELEVENLABS_API_KEY_1"))
        assertTrue(elevenText.contains("ELEVENLABS_API_KEY_2"))
    }
}
