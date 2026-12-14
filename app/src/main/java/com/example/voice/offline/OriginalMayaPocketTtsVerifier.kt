package com.example.voice.offline

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Strict, honest integrity verifier for the original Maya v5.2.71 PocketTTS recovery bundle.
 *
 * Uses exact SHA-256 checksums supplied by the user in `SHA256SUMS_9eb71dba.txt`.
 * Never substitutes a different voice, never creates fake/empty files, and never
 * treats `maya_*.ogg` preview clips as inference models.
 */
enum class RecoveryCheckStatus {
    PASS,
    FAIL,
    BLOCKED,
    NOT_TESTED,
}

data class ExpectedRecoveryAsset(
    val relativePath: String,
    val expectedSizeBytes: Long,
    val expectedSha256: String,
    val isPreviewOnly: Boolean = false,
)

data class AssetVerificationResult(
    val asset: ExpectedRecoveryAsset,
    val status: RecoveryCheckStatus,
    val detail: String,
)

data class OriginalMayaRecoveryReport(
    val defaultVoiceIdProven: Boolean = false,
    val defaultVoiceIdNote: String = "NOT PROVEN — obfuscated defpackage.* orchestrator and runtime voice selection were not present in the extracted Java bridge.",
    val nativeLibraryChecks: List<AssetVerificationResult>,
    val previewOggChecks: List<AssetVerificationResult>,
    val missingInferenceArtifacts: List<String>,
    val overallPocketTtsStatus: RecoveryCheckStatus,
    val hindiInferenceStatus: RecoveryCheckStatus = RecoveryCheckStatus.BLOCKED,
    val offlinePlaybackStatus: RecoveryCheckStatus = RecoveryCheckStatus.BLOCKED,
) {
    val isReadyForRealPocketTtsInference: Boolean
        get() = overallPocketTtsStatus == RecoveryCheckStatus.PASS &&
            missingInferenceArtifacts.isEmpty()
}

object OriginalMayaPocketTtsVerifier {

    /**
     * Native libraries listed in `SHA256SUMS_9eb71dba.txt` (Maya v5.2.71).
     */
    val ExpectedNativeLibraries: List<ExpectedRecoveryAsset> = listOf(
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libpockettts_jni.so",
            expectedSizeBytes = 1_037_088L,
            expectedSha256 = "1b02c1e5e3f103a38f585fc25e818ea12f0a4a2f04328eebb56bb2e1e4202910",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libonnxruntime.so",
            expectedSizeBytes = 17_571_152L,
            expectedSha256 = "e3233d399e6eec5ec3e15c724fad7ecb826e7a95dc2bb08952ecaffea5e7d952",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libhunterstt_jni.so",
            expectedSizeBytes = 335_824L,
            expectedSha256 = "b1b1c0931f30b4573ba6e96cb61ee2628466bbd6b270460c6371bdc2838d895c",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libmaya_aec3.so",
            expectedSizeBytes = 444_104L,
            expectedSha256 = "8282967d98189794db1714692431a0add14156cff07041bab0631f146334019a",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libmemembed_jni.so",
            expectedSizeBytes = 385_824L,
            expectedSha256 = "698bf29ef3ecd3b0d653feae1e9c3d96a8a0bdf800371010bd866007cda3626d",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libtensorflowlite_jni.so",
            expectedSizeBytes = 3_401_664L,
            expectedSha256 = "ac03d4398fef782eb004438bdf56f3e2cc240d99f00c17e0f6d6910f01e4ab63",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/arm64-v8a/libturndetector_jni.so",
            expectedSizeBytes = 329_224L,
            expectedSha256 = "816bebe717fecaa4923a61c5d174413dbfa8126463498d245cf1ac1be32bfa68",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/armeabi-v7a/libmaya_aec3.so",
            expectedSizeBytes = 273_016L,
            expectedSha256 = "97279360b2e9ff2008643bf8489035343e93e8885028a228a8c52690b63293da",
        ),
        ExpectedRecoveryAsset(
            relativePath = "jniLibs/armeabi-v7a/libtensorflowlite_jni.so",
            expectedSizeBytes = 2_247_576L,
            expectedSha256 = "71683718b0f60246d612b33d174ee18fa923cc29fc56b2e6c8bd02cd81b20d6f",
        ),
    )

    /**
     * All 13 Maya voice preview clips from `SHA256SUMS_9eb71dba.txt`.
     * IMPORTANT: These are preview audio assets ONLY — NOT PocketTTS synthesis models.
     */
    val ExpectedMayaPreviewOggs: List<ExpectedRecoveryAsset> = listOf(
        ExpectedRecoveryAsset("assets/voices/maya_Aoede.ogg", 15_444L, "9cf92f9cfdd023187d0cd46e456b431cc3226f9afd46529801d5ac204e99e68c", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Autonoe.ogg", 17_282L, "0494f870f89ebad539263e0c6347f73ea8f7b724adc43aa960a56956599a4e86", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Callirrhoe.ogg", 14_608L, "83e0eecd9d02cbc8dff460fd2dece7b709826ea55e7ce037fbc954073045ba50", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Despina.ogg", 14_682L, "56ccebfd4bb546a4783937a78875dc22babdcf38d7de03b21694fe748db08658", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Erinome.ogg", 14_633L, "91afbdd2baa084b409413d670dc5b0e38b4d63d9efabcd9a65cd91b14ff6a913", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Gacrux.ogg", 18_444L, "0f33711a222413cb85fadd940b3c8d140461b9df671899ce009e9ea3c35751b7", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Kore.ogg", 14_128L, "7522193270cdb5a09ac0fd594065d22b65f737ce0bbe89a62488db3bc4ab3137", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Laomedeia.ogg", 14_764L, "7ba3afe9128cadeaeb942c021966803d70a20c08ffbbe7d5d37e706c9c6af4fd", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Leda.ogg", 14_295L, "e6a16dcc442c44b607298b54b5baa537bb6a4e15b52422e7df47294e237a0995", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Pulcherrima.ogg", 15_958L, "3071ee202e5876ab4d2590e710480665e7e4177da494a6e24c66d86ed49a75a3", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Sulafat.ogg", 16_094L, "da8664585a3fb6d71cfe1c71da8d1ceff6c1dad96cb4d984e96db754aa6c94aa", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Vindemiatrix.ogg", 14_536L, "ce456d424a15a9cd947756540ca2cecddd64d5a1dad0995c0d6c7b27e1d1674e", isPreviewOnly = true),
        ExpectedRecoveryAsset("assets/voices/maya_Zephyr.ogg", 15_809L, "abe2aafe9f9b2c65c83374424f404939eb09d660e253a1af30b608456315c47f", isPreviewOnly = true),
    )

    /**
     * Exact PocketTTS inference artifacts required by `PocketTtsNative.java`
     * (`nativeGraphFromFile`, `nativeTokenizerFromFile`, `nativeVoiceFromFile`).
     * Absent from the original `maya-v5.2.71-decompiled-source.zip` archive.
     */
    val RequiredPocketTtsInferenceArtifacts: List<String> = listOf(
        "PocketTTS GRAPH_TEXT ONNX graph",
        "PocketTTS GRAPH_MAIN ONNX graph",
        "PocketTTS GRAPH_FLOW ONNX graph",
        "PocketTTS GRAPH_DECODER ONNX graph",
        "PocketTTS tokenizer model file (SentencePiece)",
        "PocketTTS voice-state / speaker embedding file",
    )

    fun verifyAsset(rootDir: File, asset: ExpectedRecoveryAsset): AssetVerificationResult {
        val file = File(rootDir, asset.relativePath)
        if (!file.exists() || !file.isFile) {
            return AssetVerificationResult(
                asset = asset,
                status = RecoveryCheckStatus.BLOCKED,
                detail = "Missing file at ${asset.relativePath}",
            )
        }
        val actualSize = file.length()
        if (actualSize != asset.expectedSizeBytes) {
            return AssetVerificationResult(
                asset = asset,
                status = RecoveryCheckStatus.FAIL,
                detail = "Size mismatch for ${asset.relativePath}: expected ${asset.expectedSizeBytes}, got $actualSize",
            )
        }
        val actualSha = runCatching { computeSha256(file) }.getOrNull()
        if (actualSha == null || !actualSha.equals(asset.expectedSha256, ignoreCase = true)) {
            return AssetVerificationResult(
                asset = asset,
                status = RecoveryCheckStatus.FAIL,
                detail = "SHA-256 mismatch for ${asset.relativePath}",
            )
        }
        return AssetVerificationResult(
            asset = asset,
            status = RecoveryCheckStatus.PASS,
            detail = if (asset.isPreviewOnly) {
                "Verified preview-only OGG (${asset.expectedSizeBytes} bytes); NOT a synthesis model."
            } else {
                "Verified SHA-256 and exact byte size (${asset.expectedSizeBytes} bytes)."
            },
        )
    }

    /**
     * Audits a project `app/src/main` directory (or extracted recovery bundle root)
     * plus an optional directory containing PocketTTS inference model files.
     */
    fun audit(
        appMainOrBundleDir: File,
        pocketTtsModelDir: File? = null,
    ): OriginalMayaRecoveryReport {
        val nativeChecks = ExpectedNativeLibraries.map { verifyAsset(appMainOrBundleDir, it) }
        val previewChecks = ExpectedMayaPreviewOggs.map { verifyAsset(appMainOrBundleDir, it) }

        val missingModels = if (pocketTtsModelDir == null || !pocketTtsModelDir.isDirectory) {
            RequiredPocketTtsInferenceArtifacts
        } else {
            val files = pocketTtsModelDir.listFiles().orEmpty().filter { it.isFile && it.length() > 1_024L }
            val hasOnnxCount = files.count { it.name.endsWith(".onnx", ignoreCase = true) }
            val missing = mutableListOf<String>()
            if (hasOnnxCount < 4) {
                missing.addAll(
                    listOf(
                        "PocketTTS GRAPH_TEXT ONNX graph",
                        "PocketTTS GRAPH_MAIN ONNX graph",
                        "PocketTTS GRAPH_FLOW ONNX graph",
                        "PocketTTS GRAPH_DECODER ONNX graph",
                    ),
                )
            }
            if (files.none { it.name.contains("token", ignoreCase = true) || it.name.endsWith(".model", ignoreCase = true) }) {
                missing.add("PocketTTS tokenizer model file (SentencePiece)")
            }
            if (files.none { it.name.contains("voice", ignoreCase = true) || it.name.endsWith(".safetensors", ignoreCase = true) || it.name.endsWith(".bin", ignoreCase = true) }) {
                missing.add("PocketTTS voice-state / speaker embedding file")
            }
            missing
        }

        val nativeAllPass = nativeChecks.filter { it.asset.relativePath.contains("arm64-v8a/libpockettts_jni.so") || it.asset.relativePath.contains("arm64-v8a/libonnxruntime.so") }
            .all { it.status == RecoveryCheckStatus.PASS }
        val anyFail = (nativeChecks + previewChecks).any { it.status == RecoveryCheckStatus.FAIL }

        val overall = when {
            anyFail -> RecoveryCheckStatus.FAIL
            !nativeAllPass || missingModels.isNotEmpty() -> RecoveryCheckStatus.BLOCKED
            else -> RecoveryCheckStatus.PASS
        }

        return OriginalMayaRecoveryReport(
            nativeLibraryChecks = nativeChecks,
            previewOggChecks = previewChecks,
            missingInferenceArtifacts = missingModels,
            overallPocketTtsStatus = overall,
            hindiInferenceStatus = if (overall == RecoveryCheckStatus.PASS) RecoveryCheckStatus.NOT_TESTED else RecoveryCheckStatus.BLOCKED,
            offlinePlaybackStatus = if (overall == RecoveryCheckStatus.PASS) RecoveryCheckStatus.NOT_TESTED else RecoveryCheckStatus.BLOCKED,
        )
    }

    /**
     * Validates real PCM16 output to ensure an inference test never treats silence as PASS.
     */
    fun hasNonZeroPcmAudio(samples: FloatArray, minNonZeroSamples: Int = 100): Boolean {
        if (samples.isEmpty()) return false
        var nonZero = 0
        for (s in samples) {
            if (kotlin.math.abs(s) > 1e-4f) {
                nonZero++
                if (nonZero >= minNonZeroSamples) return true
            }
        }
        return false
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16_384)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
