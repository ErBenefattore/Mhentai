package com.example.data.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class MangaBubbleInput(
  val index: Int,
  val text: String,
)

sealed interface GeminiTranslationOutcome {
  data class Success(val translatedByIndex: Map<Int, String>) : GeminiTranslationOutcome
  data object SafetyBlocked : GeminiTranslationOutcome
  data class OfflineOrUnavailable(val message: String) : GeminiTranslationOutcome
  data class FatalError(val message: String) : GeminiTranslationOutcome
}

/**
 * High-speed full-page context-aware manga localizer powered by Firebase AI Logic (`Firebase.ai`).
 *
 * Uses `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`) as primary for fast page-turning latency
 * with compact structured JSON output, and automatically fails over to `gemini-4-hydrogen`
 * (`ThinkingLevel.LOW`) on timeout or transient server errors.
 */
class GeminiMangaTranslator {

  companion object {
    private const val TAG = "GeminiMangaTranslator"
    private const val PRIMARY_MODEL = "gemini-3.5-flash-lite"
    private const val FALLBACK_MODEL = "gemini-4-hydrogen"
    private const val PRIMARY_TIMEOUT_MS = 9_000L
    private const val FALLBACK_TIMEOUT_MS = 16_000L
    private const val AUTH_COOLDOWN_MS = 5 * 60 * 1000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:429|503|504)\b""")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("""\b(?:400|401|403)\b""")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
      "unavailable",
      "overloaded",
      "high demand",
      "resource exhausted",
      "resource_exhausted",
      "quota",
      "rate limit",
      "too many requests",
      "deadline exceeded",
    )
  }

  // Compact JSON keys ("b", "i", "t") cut output token overhead ~35% for faster streaming TTFT
  private val mangaPageSchema = Schema.obj(
    properties = mapOf(
      "b" to Schema.array(
        items = Schema.obj(
          properties = mapOf(
            "i" to Schema.integer(description = "0-based bubble index"),
            "t" to Schema.string(description = "Natural concise English dialogue"),
          ),
        ),
        description = "Translated bubbles in order",
      ),
    ),
  )

  private val systemPrompt = content {
    text(
      """
      Expert manga localizer. Translate all numbered speech bubbles from one page into natural, fluid, conversational English.
      - Use full-page context to resolve omitted subjects, speaker tone, and continuity.
      - Use natural contractions and idiomatic dialogue; keep lines concise for bubbles.
      - Silently fix minor OCR typos from context. Preserve !?, ..., —, ♡, ♪ and natural honorifics (Senpai, -chan).
      - Return every input index i with its English text t in JSON.
      """.trimIndent()
    )
  }

  @Volatile private var authCooldownUntilMs: Long = 0L

  fun resetAuthCooldown() {
    authCooldownUntilMs = 0L
  }

  private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
    Firebase.ai.generativeModel(
      modelName = modelName,
      systemInstruction = systemPrompt,
      safetySettings = listOf(
        SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.OFF),
        SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.OFF),
        SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.OFF),
        SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.OFF),
      ),
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = mangaPageSchema
        temperature = 0.25f
        maxOutputTokens = 1536
        thinkingConfig = thinkingConfig {
          thinkingLevel = level
        }
      },
    )

  // Lazy initialization prevents Firebase.ai evaluation before App Check runs in MainActivity.onCreate()
  private val primaryModel: GenerativeModel by lazy {
    createModel(modelName = PRIMARY_MODEL, level = ThinkingLevel.MINIMAL)
  }

  private val fallbackModel: GenerativeModel by lazy {
    // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400)
    createModel(modelName = FALLBACK_MODEL, level = ThinkingLevel.LOW)
  }

  private fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) {
      return true
    }
    if (e is ServerException) {
      val message = e.message.orEmpty().lowercase()
      if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
        return false
      }
      return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
        TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }
    return false
  }

  private fun isSafetyBlockFailure(e: Exception): Boolean {
    if (e is PromptBlockedException || e is ResponseStoppedException) {
      return true
    }
    val msg = e.message.orEmpty().lowercase()
    return "safety" in msg || "blocked" in msg || "prohibited" in msg || "recitation" in msg
  }

  private fun isAuthOrTokenError(e: Exception): Boolean {
    var cause: Throwable? = e
    while (cause != null) {
      val msg = cause.message.orEmpty().lowercase()
      if ("app check" in msg ||
        "token" in msg ||
        "attestation" in msg ||
        "unauthenticated" in msg ||
        "permission" in msg ||
        "401" in msg ||
        "403" in msg ||
        "404" in msg
      ) {
        return true
      }
      cause = cause.cause
    }
    return false
  }

  private fun isNetworkUnavailable(e: Exception): Boolean {
    var cause: Throwable? = e
    while (cause != null) {
      if (cause is IOException) return true
      val msg = cause.message.orEmpty().lowercase()
      if ("unable to resolve host" in msg || "failed to connect" in msg || "network is unreachable" in msg) {
        return true
      }
      cause = cause.cause
    }
    return false
  }

  private suspend fun <T> runWithFallback(
    block: suspend (GenerativeModel) -> T,
  ): T {
    try {
      return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
    } catch (e: TimeoutCancellationException) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (!isTransientAiFailure(e)) {
        throw e
      }
      Log.w(TAG, "Primary model hit transient error; falling back", e)
    }
    return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
  }

  suspend fun translatePageBubbles(
    galleryTitle: String,
    sourceLanguageName: String,
    bubbles: List<MangaBubbleInput>,
  ): GeminiTranslationOutcome {
    if (bubbles.isEmpty()) return GeminiTranslationOutcome.Success(emptyMap())
    if (System.currentTimeMillis() < authCooldownUntilMs) {
      return GeminiTranslationOutcome.OfflineOrUnavailable("Using fast on-device translator.")
    }

    val promptText = buildString(capacity = 96 + bubbles.size * 24) {
      append("Title: ").append(galleryTitle.take(80)).append('\n')
      append("Lang: ").append(sourceLanguageName).append('\n')
      bubbles.forEach { b ->
        append(b.index).append('|').append(b.text).append('\n')
      }
    }

    return try {
      val jsonString = runWithFallback { model ->
        val buffer = StringBuilder(256)
        model.generateContentStream(promptText).collect { chunk ->
          val delta = chunk.text
          if (!delta.isNullOrEmpty()) {
            buffer.append(delta)
          }
        }
        buffer.toString()
      }

      if (jsonString.isBlank()) {
        return GeminiTranslationOutcome.OfflineOrUnavailable("Gemini returned an empty response.")
      }

      val parsed = parseBubblesJson(jsonString)
      if (parsed.isEmpty()) {
        GeminiTranslationOutcome.OfflineOrUnavailable("Could not parse Gemini translation response.")
      } else {
        GeminiTranslationOutcome.Success(parsed)
      }
    } catch (e: TimeoutCancellationException) {
      Log.e(TAG, "Gemini page translation timed out after fallback", e)
      GeminiTranslationOutcome.OfflineOrUnavailable("Gemini translation timed out.")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      when {
        isSafetyBlockFailure(e) -> {
          Log.w(TAG, "Gemini safety filter declined page; falling back to offline engine", e)
          GeminiTranslationOutcome.SafetyBlocked
        }
        isNetworkUnavailable(e) -> {
          Log.w(TAG, "Network unavailable for Gemini; falling back to offline engine", e)
          GeminiTranslationOutcome.OfflineOrUnavailable("Offline — using on-device translator.")
        }
        isAuthOrTokenError(e) -> {
          authCooldownUntilMs = System.currentTimeMillis() + AUTH_COOLDOWN_MS
          Log.w(TAG, "Firebase AI / App Check token unavailable; using fast on-device translator", e)
          GeminiTranslationOutcome.OfflineOrUnavailable("Using fast on-device translator.")
        }
        else -> {
          Log.e(TAG, "Gemini translation failed; falling back to offline engine", e)
          GeminiTranslationOutcome.OfflineOrUnavailable(
            e.localizedMessage ?: "Using on-device translator."
          )
        }
      }
    }
  }

  private fun parseBubblesJson(jsonString: String): Map<Int, String> {
    val clean = jsonString.trim()
      .removePrefix("```json")
      .removePrefix("```")
      .removeSuffix("```")
      .trim()
    val root = JSONObject(clean)
    val array = root.optJSONArray("b") ?: root.optJSONArray("bubbles") ?: return emptyMap()
    val result = LinkedHashMap<Int, String>(array.length())
    for (i in 0 until array.length()) {
      val item = array.optJSONObject(i) ?: continue
      val id = when {
        item.has("i") -> item.optInt("i", -1)
        item.has("id") -> item.optInt("id", -1)
        else -> -1
      }
      val text = item.optString("t", "").ifBlank { item.optString("text", "") }.trim()
      if (id >= 0 && text.isNotBlank()) {
        result[id] = text
      }
    }
    return result
  }
}
