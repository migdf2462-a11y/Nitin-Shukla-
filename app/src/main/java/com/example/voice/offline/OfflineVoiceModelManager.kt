package com.example.voice.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val modelId: String,
        val fileName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progressPercent: Int,
        val attempt: Int,
    ) : ModelDownloadState
    data class Completed(val modelId: String, val fileName: String, val path: String) : ModelDownloadState
    data class Cancelled(val modelId: String, val fileName: String) : ModelDownloadState
    data class Failed(val modelId: String, val fileName: String, val error: String) : ModelDownloadState
}

/**
 * Manages real on-device verification, ABI compatibility checks, storage validation,
 * and HTTPS model downloads with progress state, cancellation cleanup, retry backoff,
 * explicit user consent gating, and SHA-256 integrity checks.
 *
 * Guarantees:
 * - NEVER reports a missing or corrupt model as Ready.
 * - NEVER fakes native Sherpa-ONNX JNI availability.
 */
class OfflineVoiceModelManager(
    context: Context,
    private val baseDir: File = File(context.applicationContext.filesDir, "maya_offline_models"),
    private val runtimeAvailableProvider: () -> Boolean = { isSherpaNativeRuntimePresent() },
    private val pocketTtsRuntimeAvailableProvider: () -> Boolean = { PocketTtsHindiNative.isLibraryLoaded() },
) {
    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    init {
        baseDir.mkdirs()
    }

    fun modelDirectory(spec: OfflineModelSpec): File = File(baseDir, spec.id)

    fun deviceAbis(): List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    fun isAbiSupported(spec: OfflineModelSpec): Boolean {
        val abis = deviceAbis()
        if (abis.isEmpty()) return true
        return abis.any { it in spec.supportedAbis }
    }

    fun isNativeRuntimeReady(): Boolean = runtimeAvailableProvider()

    fun isNativeRuntimeReadyFor(spec: OfflineModelSpec): Boolean =
        if (spec.id == OfflineVoiceModelCatalog.PocketTtsHindiInt8.id) {
            pocketTtsRuntimeAvailableProvider()
        } else {
            runtimeAvailableProvider()
        }

    fun availableStorageMb(): Long = runCatching {
        val stat = StatFs(baseDir.absolutePath)
        (stat.availableBytes / (1024L * 1024L)).coerceAtLeast(0L)
    }.getOrElse {
        (baseDir.usableSpace / (1024L * 1024L)).coerceAtLeast(0L)
    }

    fun hasEnoughStorage(spec: OfflineModelSpec, bufferMb: Long = 20L): Boolean =
        availableStorageMb() >= (spec.estimatedSizeMb + bufferMb)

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

    fun checkModelStatus(spec: OfflineModelSpec): OfflineModelAvailability {
        val dir = modelDirectory(spec)
        val missing = spec.requiredFiles.filter { relName ->
            val f = File(dir, relName)
            !f.exists() || !f.isFile || f.length() < spec.minBytesPerFile
        }
        if (missing.isNotEmpty()) {
            return OfflineModelAvailability.MissingFiles(spec.id, missing)
        }
        for ((relName, expectedHex) in spec.expectedSha256) {
            if (expectedHex.isBlank()) continue
            val f = File(dir, relName)
            if (!f.exists()) continue
            val actualHex = runCatching { computeSha256(f) }.getOrNull()
            if (actualHex == null || !actualHex.equals(expectedHex.trim(), ignoreCase = true)) {
                return OfflineModelAvailability.CorruptFile(
                    modelId = spec.id,
                    fileName = relName,
                    reason = "SHA-256 mismatch (expected ${expectedHex.take(12)}…, got ${actualHex?.take(12) ?: "error"}…)",
                )
            }
        }
        if (!isAbiSupported(spec)) {
            return OfflineModelAvailability.UnsupportedRuntime(
                modelId = spec.id,
                reason = "Device ABI (${deviceAbis().joinToString()}) not supported; required: ${spec.supportedAbis.joinToString()}",
            )
        }
        if (!isNativeRuntimeReadyFor(spec)) {
            val runtimeHint = if (spec.id == OfflineVoiceModelCatalog.PocketTtsHindiInt8.id) {
                "libpocket_tts_hindi_jni.so (${OfflineVoiceModelCatalog.PocketTtsHindiInt8.officialSourceUrl})"
            } else {
                "native Sherpa-ONNX runtime (${OfflineVoiceModelCatalog.SHERPA_ONNX_MAVEN_COORDINATE})"
            }
            return OfflineModelAvailability.UnsupportedRuntime(
                modelId = spec.id,
                reason = "Files present, but $runtimeHint is not bundled in this build.",
            )
        }
        return OfflineModelAvailability.Ready(spec.id, dir.absolutePath)
    }

    fun auditAllModels(): List<OfflineAuditEntry> =
        OfflineVoiceModelCatalog.All.map { spec ->
            OfflineAuditEntry(spec = spec, availability = checkModelStatus(spec))
        }

    /**
     * Downloads a single official HTTPS model file into app private storage with:
     * - User consent gate for models >= 10 MB
     * - Cooperative coroutine cancellation (cleans up .part file)
     * - Automatic retry with backoff on transient network failures
     * - Progress updates via callback and [downloadState]
     * - SHA-256 & minimum-size verification
     */
    suspend fun downloadModelFile(
        spec: OfflineModelSpec,
        url: String,
        targetFileName: String,
        userConsentGranted: Boolean = false,
        maxRetries: Int = 2,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!userConsentGranted && spec.estimatedSizeMb >= 10L) {
            val err = "User consent required before downloading ~${spec.estimatedSizeMb} MB model '${spec.displayName}'."
            _downloadState.value = ModelDownloadState.Failed(spec.id, targetFileName, err)
            return@withContext Result.failure(IllegalStateException(err))
        }
        val parsedUrl = runCatching { URL(url) }.getOrNull()
        if (parsedUrl == null || parsedUrl.protocol != "https") {
            val err = "Only HTTPS official model sources are allowed: $url"
            _downloadState.value = ModelDownloadState.Failed(spec.id, targetFileName, err)
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        if (!hasEnoughStorage(spec, bufferMb = 16L)) {
            val freeMb = availableStorageMb()
            val err = "Insufficient storage (${freeMb} MB free; need ~${spec.estimatedSizeMb} MB) for '${spec.displayName}'."
            _downloadState.value = ModelDownloadState.Failed(spec.id, targetFileName, err)
            return@withContext Result.failure(IllegalStateException(err))
        }

        val dir = modelDirectory(spec).apply { mkdirs() }
        val target = File(dir, targetFileName).apply { parentFile?.mkdirs() }
        val tmp = File(dir, "$targetFileName.part").apply { parentFile?.mkdirs() }
        val attempts = (maxRetries.coerceIn(0, 4)) + 1
        var lastError = "Unknown download error"

        for (attempt in 1..attempts) {
            currentCoroutineContext().ensureActive()
            var conn: HttpURLConnection? = null
            try {
                _downloadState.value = ModelDownloadState.Downloading(spec.id, targetFileName, 0L, -1L, 0, attempt)
                conn = openHttpsWithRedirects(parsedUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    lastError = "Model download failed (HTTP $code) from $url"
                    if (code in 400..499) break // Do not retry client errors
                    if (attempt < attempts) delay(600L * attempt)
                    continue
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                var lastEmitMs = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16_384)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                            val now = System.currentTimeMillis()
                            if (pct != lastPct || now - lastEmitMs >= 180L) {
                                lastPct = pct
                                lastEmitMs = now
                                _downloadState.value = ModelDownloadState.Downloading(spec.id, targetFileName, downloaded, total, pct, attempt)
                                onProgress?.invoke(downloaded, total)
                            }
                        }
                    }
                }
                if (total > 0L) {
                    _downloadState.value = ModelDownloadState.Downloading(spec.id, targetFileName, downloaded, total, 100, attempt)
                    onProgress?.invoke(downloaded, total)
                }
                if (downloaded < spec.minBytesPerFile) {
                    tmp.delete()
                    lastError = "Downloaded file '$targetFileName' is incomplete ($downloaded bytes)."
                    if (attempt < attempts) delay(600L * attempt)
                    continue
                }
                val expectedSha = spec.expectedSha256[targetFileName]
                if (!expectedSha.isNullOrBlank()) {
                    val actualSha = computeSha256(tmp)
                    if (!actualSha.equals(expectedSha.trim(), ignoreCase = true)) {
                        tmp.delete()
                        val err = "SHA-256 verification failed for '$targetFileName'."
                        _downloadState.value = ModelDownloadState.Failed(spec.id, targetFileName, err)
                        return@withContext Result.failure(IllegalStateException(err))
                    }
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                _downloadState.value = ModelDownloadState.Completed(spec.id, targetFileName, target.absolutePath)
                return@withContext Result.success(target)
            } catch (e: CancellationException) {
                runCatching { tmp.delete() }
                _downloadState.value = ModelDownloadState.Cancelled(spec.id, targetFileName)
                throw e
            } catch (e: Exception) {
                runCatching { tmp.delete() }
                lastError = "Model download failed for '$targetFileName': ${e.localizedMessage ?: e.javaClass.simpleName}"
                Log.w(TAG, "Attempt $attempt/$attempts failed: $lastError")
                if (attempt < attempts) delay(600L * attempt)
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        _downloadState.value = ModelDownloadState.Failed(spec.id, targetFileName, lastError)
        Result.failure(IllegalStateException(lastError))
    }

    /**
     * Downloads only missing or checksum-invalid required files for [spec] using [OfflineModelSpec.remoteFileUrls].
     */
    suspend fun downloadMissingModelFiles(
        spec: OfflineModelSpec,
        userConsentGranted: Boolean = false,
        maxRetries: Int = 2,
        onFileProgress: ((fileName: String, fileIndex: Int, totalFiles: Int, downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = modelDirectory(spec).apply { mkdirs() }
        val filesToDownload = spec.requiredFiles.filter { relName ->
            val f = File(dir, relName)
            if (!f.exists() || !f.isFile || f.length() < spec.minBytesPerFile) {
                true
            } else {
                val expected = spec.expectedSha256[relName]
                !expected.isNullOrBlank() && runCatching { computeSha256(f) }.getOrNull()?.equals(expected, ignoreCase = true) != true
            }
        }
        if (filesToDownload.isEmpty()) {
            val availability = checkModelStatus(spec)
            return@withContext if (availability is OfflineModelAvailability.Ready) {
                Result.success(dir)
            } else {
                val reason = (availability as? OfflineModelAvailability.UnsupportedRuntime)?.reason
                    ?: "Offline runtime unavailable for ${spec.displayName}"
                Result.failure(IllegalStateException(reason))
            }
        }
        if (!userConsentGranted && spec.estimatedSizeMb >= 10L) {
            val err = "User consent required before downloading missing files (${filesToDownload.joinToString()}) for '${spec.displayName}'."
            _downloadState.value = ModelDownloadState.Failed(spec.id, filesToDownload.first(), err)
            return@withContext Result.failure(IllegalStateException(err))
        }
        for ((idx, relPath) in filesToDownload.withIndex()) {
            val url = spec.remoteFileUrls[relPath]
                ?: return@withContext Result.failure(
                    IllegalStateException("No official remote URL configured for '$relPath' in ${spec.id}"),
                )
            Log.i(TAG, "[POCKET_ONNX_DOWNLOAD] (${idx + 1}/${filesToDownload.size}) Downloading $relPath from $url")
            val dlRes = downloadModelFile(
                spec = spec,
                url = url,
                targetFileName = relPath,
                userConsentGranted = userConsentGranted,
                maxRetries = maxRetries,
                onProgress = { dl, total ->
                    onFileProgress?.invoke(relPath, idx + 1, filesToDownload.size, dl, total)
                },
            )
            if (dlRes.isFailure) {
                return@withContext Result.failure(dlRes.exceptionOrNull()!!)
            }
        }
        when (val finalStatus = checkModelStatus(spec)) {
            is OfflineModelAvailability.Ready -> Result.success(dir)
            is OfflineModelAvailability.MissingFiles ->
                Result.failure(IllegalStateException("Still missing after download: ${finalStatus.missingFiles.joinToString()}"))
            is OfflineModelAvailability.CorruptFile ->
                Result.failure(IllegalStateException("Corrupt after download (${finalStatus.fileName}): ${finalStatus.reason}"))
            is OfflineModelAvailability.UnsupportedRuntime ->
                Result.failure(IllegalStateException(finalStatus.reason))
        }
    }

    fun deleteModel(spec: OfflineModelSpec): Boolean = runCatching {
        modelDirectory(spec).deleteRecursively()
    }.getOrDefault(false)

    private fun openHttpsWithRedirects(initialUrl: URL, maxRedirects: Int = 8): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (true) {
            if (currentUrl.protocol != "https") {
                throw IllegalArgumentException("Only HTTPS model URLs allowed: $currentUrl")
            }
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "MayaAndroid/1.1")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                runCatching { conn.disconnect() }
                if (loc.isNullOrBlank() || redirects >= maxRedirects) {
                    throw IllegalStateException("Too many or empty HTTP redirects ($code) for $currentUrl")
                }
                currentUrl = URL(currentUrl, loc)
                redirects++
                continue
            }
            return conn
        }
    }

    companion object {
        private const val TAG = "OfflineVoiceModelMgr"

        fun isUnmeteredNetworkAvailable(context: Context): Boolean = runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (!cm.isActiveNetworkMetered || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        }.getOrDefault(false)

        /**
         * Returns true ONLY if the real Sherpa-ONNX native JNI library is actually present and loadable.
         */
        fun isSherpaNativeRuntimePresent(): Boolean = runCatching {
            System.loadLibrary("sherpa-onnx-jni")
            true
        }.getOrDefault(false)
    }
}
