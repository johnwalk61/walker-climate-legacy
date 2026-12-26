package com.walker.walkerweather

import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** On-device Gemini Nano via ML Kit GenAI (Sameera-Overcast-style): no API
 *  key, prompts never leave the phone. Availability depends on the device
 *  (AICore-capable Pixels); the model downloads on first use, which can
 *  take minutes and may need Wi-Fi — failures are reported with the stage
 *  that failed instead of silently returning nothing. */
object OnDeviceAi {
    private const val TAG = "OnDeviceAi"

    data class Result(val text: String?, val error: String?)

    @Volatile private var supported: Boolean? = null

    fun isSupportedCached(): Boolean? = supported

    suspend fun isSupported(): Boolean {
        supported?.let { return it }
        return withContext(Dispatchers.IO) {
            repeat(3) { attempt ->
                val client = Generation.getClient()
                val status = try {
                    client.checkStatus()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "checkStatus attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}")
                    null
                } finally {
                    client.close()
                }
                if (status != null) {
                    val ok = status == FeatureStatus.AVAILABLE || status == FeatureStatus.DOWNLOADABLE ||
                        status == FeatureStatus.DOWNLOADING
                    supported = ok
                    Log.d(TAG, "checkStatus -> $status (supported=$ok)")
                    return@withContext ok
                }
                if (attempt < 2) delay(600L)
            }
            false
        }
    }

    private const val UNAVAILABLE_MSG =
        "Gemini Nano isn't available on this phone. Update Android System / AICore from the Play Store, then try again — or choose Gemini/OpenRouter in Settings → AI."

    private suspend fun downloadWithTimeout(client: GenerativeModel, timeoutMs: Long = 300_000L): String? {
        Log.d(TAG, "starting model download (timeout ${timeoutMs}ms)")
        var failure: String? = null
        var events = 0
        val completed = withTimeoutOrNull(timeoutMs) {
            client.download().collect { status ->
                events++
                if (status is DownloadStatus.DownloadFailed) {
                    failure = status.e.message ?: status.e.javaClass.simpleName
                }
                if (events % 50 == 0) {
                    Log.d(TAG, "download progress events=$events last=${status.javaClass.simpleName}")
                }
            }
            true
        } ?: false
        if (!completed) {
            Log.w(TAG, "model download timed out after ${timeoutMs}ms (events=$events)")
            return "The on-device model is still downloading (it can take several minutes and needs Wi-Fi). Leave the phone plugged in / on Wi-Fi and try again shortly."
        }
        if (failure != null) {
            Log.w(TAG, "model download failed: $failure")
            return "The on-device model download failed ($failure). It needs Wi-Fi and a few minutes — reopen Settings → AI to restart it, then try again."
        }
        Log.d(TAG, "model download completed (events=$events)")
        return null
    }

    /** Downloads the Nano model if needed (call when the user selects
     *  On-device in Settings, so it's ready before they ask). Returns a
     *  user-facing error message, or null on success/unnecessary. */
    suspend fun ensureDownloaded(): String? = withContext(Dispatchers.IO) {
        val client = Generation.getClient()
        try {
            when (val status = client.checkStatus()) {
                FeatureStatus.UNAVAILABLE -> {
                    supported = false
                    Log.w(TAG, "ensureDownloaded: UNAVAILABLE")
                    UNAVAILABLE_MSG
                }
                FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                    supported = true
                    Log.d(TAG, "ensureDownloaded: status=$status, downloading")
                    downloadWithTimeout(client)
                }
                else -> {
                    supported = true
                    Log.d(TAG, "ensureDownloaded: already available ($status)")
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ensureDownloaded failed: ${e.javaClass.simpleName}: ${e.message}")
            "Couldn't start the on-device model download (${e.javaClass.simpleName}). Try again when on Wi-Fi."
        } finally {
            client.close()
        }
    }

    suspend fun generateDetailed(prompt: String): Result = withContext(Dispatchers.IO) {
        val client = Generation.getClient()
        try {
            when (val status = client.checkStatus()) {
                FeatureStatus.UNAVAILABLE -> {
                    supported = false
                    Log.w(TAG, "generate: UNAVAILABLE")
                    return@withContext Result(null, UNAVAILABLE_MSG)
                }
                FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                    supported = true
                    Log.d(TAG, "generate: status=$status, downloading first")
                    val dlError = downloadWithTimeout(client)
                    if (dlError != null) return@withContext Result(null, dlError)
                }
                else -> {
                    supported = true
                    Log.d(TAG, "generate: status=$status")
                }
            }
            var lastError: Exception? = null
            repeat(2) { attempt ->
                try {
                    val request = generateContentRequest(TextPart(prompt)) {
                        temperature = 0.6f
                        // ML Kit GenAI caps maxOutputTokens at 256 — asking
                        // for 260 threw IllegalArgumentException on every
                        // single on-device generation (the original bug).
                        maxOutputTokens = 256
                    }
                    val response = withTimeoutOrNull(120_000L) { client.generateContent(request) }
                        ?: return@withContext Result(
                            null,
                            "The on-device model took too long to answer. Try again in a moment."
                        )
                    val text = response.candidates.firstOrNull()?.text?.trim()?.takeIf { it.isNotBlank() }
                    if (text != null) {
                        Log.d(TAG, "generate: success on attempt $attempt (${text.length} chars)")
                        return@withContext Result(text, null)
                    }
                    lastError = IllegalStateException(
                        "empty response finish=${response.candidates.firstOrNull()?.finishReason}"
                    )
                    Log.w(TAG, "generate: empty response attempt $attempt")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "generate attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}")
                    delay(1_500L)
                }
            }
            Result(
                null,
                "The on-device model couldn't answer (${lastError?.javaClass?.simpleName}: ${lastError?.message}). " +
                    "If this keeps happening, update Android System/AICore, or use Gemini/OpenRouter in Settings → AI."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "generate failed: ${e.javaClass.simpleName}: ${e.message}")
            Result(
                null,
                "On-device AI failed (${e.javaClass.simpleName}: ${e.message}). " +
                    "Try updating Android System/AICore, or use Gemini/OpenRouter in Settings → AI."
            )
        } finally {
            client.close()
        }
    }

    suspend fun generate(prompt: String): String? = generateDetailed(prompt).text
}
