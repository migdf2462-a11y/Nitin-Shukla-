package com.example.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AppCheckInit"

// App Check contract keys defined by Firebase SDK and runtime harness.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val TOKEN_STORE_PREFIX = "com.google.firebase.appcheck.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val APPCHECK_META_PREFS = "maya_appcheck_meta"
private const val KEY_HARNESS_TOKEN_INJECTED = "harness_debug_token_injected"
private const val KEY_HARNESS_DEVICE_ID = "harness_device_id"
private const val KEY_HARNESS_PROJECT_ID = "harness_project_id"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private const val TOKEN_FRESHNESS_MARGIN_MS = 60_000L

@Volatile
var hasConfiguredAppCheckProvider: Boolean = false
    private set

@Volatile
var hasInjectedDebugToken: Boolean = false
    private set

@Volatile
private var hasFreshLaunchDebugToken: Boolean = false

@Volatile
private var usingRecaptchaProvider: Boolean = false

@Volatile
private var cachedSiteKey: String? = null

@Volatile
private var appContextRef: Context? = null

@Volatile
private var cachedTokenExpireTimeMs: Long = 0L

@Volatile
private var inFlightPrewarm: CompletableDeferred<Boolean>? = null

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val appContext = context.applicationContext
        appContextRef = appContext
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }

        val firebaseApp = FirebaseApp.getInstance()
        val siteKey = resolveRecaptchaSiteKey(appContext)
        cachedSiteKey = siteKey

        val persistenceKey = firebaseApp.persistenceKey
        val currentProjectId = firebaseApp.options.projectId.orEmpty()
        val currentDeviceId = resolveDeviceInstallId(appContext)

        val debugPrefs = appContext.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val tokenCachePrefs = appContext.getSharedPreferences(
            "$TOKEN_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val metaPrefs = appContext.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
        val storedDeviceId = metaPrefs.getString(KEY_HARNESS_DEVICE_ID, null).orEmpty()
        val storedProjectId = metaPrefs.getString(KEY_HARNESS_PROJECT_ID, null).orEmpty()
        val sameDevice = storedDeviceId.isNotEmpty() &&
            currentDeviceId.isNotEmpty() &&
            storedDeviceId == currentDeviceId
        val sameProject = storedProjectId.isNotEmpty() &&
            currentProjectId.isNotEmpty() &&
            storedProjectId == currentProjectId

        val appCheck = FirebaseAppCheck.getInstance()
        appCheck.setTokenAutoRefreshEnabled(true)

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()

            if (!debugToken.isNullOrEmpty()) {
                val previousToken = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
                val tokenChanged = previousToken != debugToken || !sameProject
                // CRITICAL: synchronous commit() so DebugAppCheckProviderFactory sees the secret immediately
                debugPrefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                metaPrefs.edit()
                    .putBoolean(KEY_HARNESS_TOKEN_INJECTED, true)
                    .putString(KEY_HARNESS_DEVICE_ID, currentDeviceId)
                    .putString(KEY_HARNESS_PROJECT_ID, currentProjectId)
                    .commit()
                if (tokenChanged) {
                    cachedTokenExpireTimeMs = 0L
                }
                hasInjectedDebugToken = true
                hasFreshLaunchDebugToken = true
                usingRecaptchaProvider = false
                appCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                hasConfiguredAppCheckProvider = true
                prewarmAppCheckToken(forceRefresh = tokenChanged)
                Log.d(TAG, "App Check debug secret configured and DebugAppCheckProviderFactory installed.")
            } else {
                val persistedSecret = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.trim().orEmpty()
                val hadHarnessToken = sameDevice &&
                    sameProject &&
                    metaPrefs.getBoolean(KEY_HARNESS_TOKEN_INJECTED, false) &&
                    persistedSecret.isNotEmpty()
                hasInjectedDebugToken = hadHarnessToken

                if (hadHarnessToken) {
                    if (!hasConfiguredAppCheckProvider) {
                        usingRecaptchaProvider = false
                        appCheck.installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance()
                        )
                        hasConfiguredAppCheckProvider = true
                        prewarmAppCheckToken(forceRefresh = false)
                        Log.d(TAG, "Reusing verified harness debug token with DebugAppCheckProviderFactory.")
                    }
                } else {
                    // Shared / sideloaded Debug APK installed on another phone, or updated over a different project:
                    // scrub any leftover/backed-up debug secret or stale cached token so attestation never fails with 403.
                    val deviceOrProjectChanged =
                        (storedDeviceId.isNotEmpty() && !sameDevice) ||
                            (storedProjectId.isNotEmpty() && !sameProject)
                    if (persistedSecret.isNotEmpty() || deviceOrProjectChanged || metaPrefs.getBoolean(KEY_HARNESS_TOKEN_INJECTED, false)) {
                        debugPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                        if (deviceOrProjectChanged) {
                            tokenCachePrefs.edit().clear().commit()
                            cachedTokenExpireTimeMs = 0L
                        }
                        metaPrefs.edit()
                            .putBoolean(KEY_HARNESS_TOKEN_INJECTED, false)
                            .putString(KEY_HARNESS_DEVICE_ID, currentDeviceId)
                            .putString(KEY_HARNESS_PROJECT_ID, currentProjectId)
                            .commit()
                    }

                    if (!siteKey.isNullOrBlank()) {
                        // Shared / sideloaded Debug APK (no harness debug token):
                        // use reCAPTCHA Enterprise configured for this package & Firebase project.
                        if (!hasConfiguredAppCheckProvider || !usingRecaptchaProvider) {
                            appCheck.installAppCheckProviderFactory(
                                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                            )
                            usingRecaptchaProvider = true
                            hasConfiguredAppCheckProvider = true
                            prewarmAppCheckToken(forceRefresh = deviceOrProjectChanged)
                            Log.d(TAG, "No harness debug token; installed RecaptchaAppCheckProviderFactory for sideloaded/shared APK.")
                        }
                    } else if (!hasConfiguredAppCheckProvider) {
                        usingRecaptchaProvider = false
                        appCheck.installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance()
                        )
                        hasConfiguredAppCheckProvider = true
                        prewarmAppCheckToken(forceRefresh = false)
                        Log.w(TAG, "No debug token or recaptcha_site_key found; falling back to DebugAppCheckProviderFactory.")
                    }
                }
            }
        } else {
            // Release APK (shared / sideloaded or Play Store): always use reCAPTCHA Enterprise.
            val deviceOrProjectChanged =
                (storedDeviceId.isNotEmpty() && !sameDevice) ||
                    (storedProjectId.isNotEmpty() && !sameProject)
            if (deviceOrProjectChanged || storedDeviceId.isEmpty() || storedProjectId.isEmpty()) {
                if (deviceOrProjectChanged) {
                    tokenCachePrefs.edit().clear().commit()
                    cachedTokenExpireTimeMs = 0L
                }
                metaPrefs.edit()
                    .putBoolean(KEY_HARNESS_TOKEN_INJECTED, false)
                    .putString(KEY_HARNESS_DEVICE_ID, currentDeviceId)
                    .putString(KEY_HARNESS_PROJECT_ID, currentProjectId)
                    .commit()
            }

            if (!siteKey.isNullOrBlank()) {
                if (!hasConfiguredAppCheckProvider) {
                    appCheck.installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    usingRecaptchaProvider = true
                    hasConfiguredAppCheckProvider = true
                    prewarmAppCheckToken(forceRefresh = deviceOrProjectChanged)
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for release build.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource missing or blank.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

/**
 * Safety net for when MayaBackgroundService starts on device boot or OS restart
 * before MainActivity has launched in the current process.
 */
fun ensureAppCheckForBackgroundService(context: Context) {
    if (!hasConfiguredAppCheckProvider) {
        configureAppCheck(context.applicationContext, null)
    }
}

/**
 * Ensures a valid App Check token is ready before firing the first Gemini request
 * (especially important on cold start after installing a shared APK on a new phone,
 * where reCAPTCHA Enterprise client initialization can take a few seconds).
 * Returns immediately in 0ms once a valid token is cached or when offline.
 */
suspend fun ensureAppCheckTokenReady(timeoutMs: Long = 10_000L): Boolean {
    if (cachedTokenExpireTimeMs > System.currentTimeMillis() + TOKEN_FRESHNESS_MARGIN_MS) {
        return true
    }
    val ctx = appContextRef
    if (ctx != null && !isNetworkOnline(ctx)) {
        return false
    }
    if (!hasConfiguredAppCheckProvider && ctx != null) {
        configureAppCheck(ctx, null)
    }

    // Await an in-flight startup prewarm if one is already running.
    val prewarm = inFlightPrewarm
    if (prewarm != null) {
        val prewarmOk = withTimeoutOrNull(timeoutMs) { prewarm.await() } ?: false
        if (prewarmOk) return true
    }

    // Try fetching (using cache if already populated by Firebase SDK).
    if (fetchAppCheckToken(forceRefresh = false, timeoutMs = timeoutMs)) {
        return true
    }

    // If a reused (non-fresh-launch) debug provider failed on a shared/updated device,
    // seamlessly fall over to reCAPTCHA Enterprise and fetch a fresh token.
    if (switchStaleDebugToRecaptchaIfPossible()) {
        return fetchAppCheckToken(forceRefresh = true, timeoutMs = timeoutMs)
    }
    return false
}

/**
 * Attempts a forced App Check token refresh with backoff (handles cold-start reCAPTCHA
 * Enterprise warmup or expired/stale cached tokens on real phones).
 */
suspend fun tryForceRefreshAppCheckToken(timeoutMs: Long = 10_000L): Boolean {
    val ctx = appContextRef
    if (ctx != null && !isNetworkOnline(ctx)) {
        return false
    }
    if (!hasConfiguredAppCheckProvider && ctx != null) {
        configureAppCheck(ctx, null)
    }

    // If we aren't running under an active harness debug token, ensure reCAPTCHA is active.
    switchStaleDebugToRecaptchaIfPossible()

    repeat(2) { attempt ->
        if (fetchAppCheckToken(forceRefresh = true, timeoutMs = timeoutMs)) {
            return true
        }
        if (attempt == 0) {
            delay(700L)
        }
    }
    return false
}

private fun switchStaleDebugToRecaptchaIfPossible(): Boolean {
    if (usingRecaptchaProvider || hasFreshLaunchDebugToken) return false
    val siteKey = cachedSiteKey?.takeIf { it.isNotBlank() } ?: return false
    return runCatching {
        val ctx = appContextRef
        if (ctx != null && FirebaseApp.getApps(ctx).isNotEmpty()) {
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            ctx.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
                .edit().remove(DEBUG_SECRET_KEY).commit()
            ctx.getSharedPreferences(APPCHECK_META_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_HARNESS_TOKEN_INJECTED, false).commit()
        }
        hasInjectedDebugToken = false
        cachedTokenExpireTimeMs = 0L
        val appCheck = FirebaseAppCheck.getInstance()
        appCheck.setTokenAutoRefreshEnabled(true)
        appCheck.installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(siteKey)
        )
        usingRecaptchaProvider = true
        hasConfiguredAppCheckProvider = true
        Log.w(TAG, "Switched stale debug App Check provider to RecaptchaAppCheckProviderFactory.")
        true
    }.getOrDefault(false)
}

private suspend fun fetchAppCheckToken(forceRefresh: Boolean, timeoutMs: Long): Boolean {
    return withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh)
                    .addOnSuccessListener { token ->
                        val ok = token.token.isNotBlank()
                        if (ok) {
                            cachedTokenExpireTimeMs = token.expireTimeMillis
                            Log.d(TAG, "App Check token fetched (force=$forceRefresh, expires=${token.expireTimeMillis}).")
                        }
                        if (cont.isActive) cont.resume(ok)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "App Check token fetch failed (force=$forceRefresh): ${e.message}")
                        if (cont.isActive) cont.resume(false)
                    }
            }.onFailure { e ->
                Log.w(TAG, "App Check token fetch threw (force=$forceRefresh): ${e.message}")
                if (cont.isActive) cont.resume(false)
            }
        }
    } ?: false
}

private fun prewarmAppCheckToken(forceRefresh: Boolean) {
    val deferred = CompletableDeferred<Boolean>()
    inFlightPrewarm = deferred
    runCatching {
        FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh)
            .addOnSuccessListener { token ->
                val ok = token.token.isNotBlank()
                if (ok) {
                    cachedTokenExpireTimeMs = token.expireTimeMillis
                    Log.d(TAG, "App Check token ready (expires=${token.expireTimeMillis}).")
                }
                deferred.complete(ok)
                if (inFlightPrewarm === deferred) {
                    inFlightPrewarm = null
                }
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "App Check token prewarm failed (will retry on request): ${e.message}")
                deferred.complete(false)
                if (inFlightPrewarm === deferred) {
                    inFlightPrewarm = null
                }
            }
    }.onFailure { e ->
        Log.w(TAG, "App Check token prewarm threw: ${e.message}")
        deferred.complete(false)
        if (inFlightPrewarm === deferred) {
            inFlightPrewarm = null
        }
    }
}

private fun isNetworkOnline(context: Context): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val notSuspended = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        } else {
            true
        }
        hasInternet && notSuspended
    }.getOrDefault(true)
}

@SuppressLint("HardwareIds")
private fun resolveDeviceInstallId(context: Context): String {
    return runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
    }.getOrDefault("")
}

private fun resolveRecaptchaSiteKey(context: Context): String? {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    if (resId == 0) return null
    return context.getString(resId).trim().takeIf { it.isNotBlank() }
}
