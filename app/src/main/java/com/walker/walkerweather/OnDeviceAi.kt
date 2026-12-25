package com.walker.walkerweather

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** On-device Gemini Nano via ML Kit GenAI (Sameera-Overcast-style): no API
 *  key, prompts never leave the phone. Availability depends on the device
 *  (AICore-capable Pixels); the model may download on first use. */
object OnDeviceAi {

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
                    null
                } finally {
                    client.close()
                }
                if (status != null) {
                    val ok = status == FeatureStatus.AVAILABLE || status == FeatureStatus.DOWNLOADABLE ||
                        status == FeatureStatus.DOWNLOADING
                    supported = ok
                    return@withContext ok
                }
                if (attempt < 2) delay(600L)
            }
            false
        }
    }

    suspend fun generate(prompt: String): String? = withContext(Dispatchers.IO) {
        val client = Generation.getClient()
        try {
            when (client.checkStatus()) {
                FeatureStatus.UNAVAILABLE -> {
                    supported = false
                    return@withContext null
                }
                FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                    supported = true
                    var failure: String? = null
                    client.download().collect { status ->
                        if (status is DownloadStatus.DownloadFailed) failure = status.e.message.orEmpty()
                    }
                    if (failure != null) return@withContext null
                }
                else -> supported = true
            }
            val request = generateContentRequest(TextPart(prompt)) {
                temperature = 0.6f
                maxOutputTokens = 260
            }
            val response = client.generateContent(request)
            response.candidates.firstOrNull()?.text?.trim()?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            client.close()
        }
    }
}
