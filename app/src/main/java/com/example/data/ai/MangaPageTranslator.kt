package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.example.model.Gallery
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class MangaSourceLanguage(
  val label: String,
  val shortLabel: String,
  val mlKitCode: String?,
) {
  AUTO("Auto", "Auto", null),
  JAPANESE("Japanese", "JA", TranslateLanguage.JAPANESE),
  CHINESE("Chinese", "ZH", TranslateLanguage.CHINESE),
  KOREAN("Korean", "KO", TranslateLanguage.KOREAN),
  LATIN("Latin / EU", "EU", null),
}

enum class TranslationEngineMode(
  val label: String,
  val shortLabel: String,
) {
  GEMINI_NATURAL("Natural AI (Gemini)", "Gemini"),
  OFFLINE_ONLY("Offline Only", "Offline"),
}

enum class TranslationEngineUsed(
  val badgeLabel: String,
) {
  GEMINI("Gemini AI"),
  OFFLINE("Offline"),
  OFFLINE_SAFETY_FALLBACK("Offline (filter)"),
  OFFLINE_NETWORK_FALLBACK("Offline (fallback)"),
}

data class NormalizedRect(
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
) {
  val width: Float get() = (right - left).coerceAtLeast(0.01f)
  val height: Float get() = (bottom - top).coerceAtLeast(0.01f)
}

data class TranslatedBubble(
  val id: String,
  val rect: NormalizedRect,
  val originalText: String,
  val translatedText: String,
)

data class PageTranslationResult(
  val pageIndex: Int,
  val sourceLanguageCode: String,
  val imageWidth: Int,
  val imageHeight: Int,
  val bubbles: List<TranslatedBubble>,
  val engineUsed: TranslationEngineUsed = TranslationEngineUsed.OFFLINE,
)

data class OfflineLanguageModelInfo(
  val languageCode: String,
  val displayName: String,
  val nativeName: String,
)

/**
 * Hybrid Manga Page Translator:
 * 1. On-device ML Kit Vision OCR (with vertical RTL column ordering, furigana ruby filtering,
 *    and character-size-aware speech bubble clustering) detects exact bubble coordinates.
 * 2. In [TranslationEngineMode.GEMINI_NATURAL], translates the full page's dialogue in one
 *    context-aware Gemini AI call via Firebase AI Logic for natural, fluid localization, with
 *    automatic fallback to the enhanced offline ML Kit engine if offline or filtered.
 * 3. In [TranslationEngineMode.OFFLINE_ONLY], runs 100% on-device via ML Kit NMT + manga
 *    dialogue pre/post refinement.
 */
class MangaPageTranslator(
  private val appContext: Context,
  private val imageLoader: ImageLoader,
  private val geminiTranslator: GeminiMangaTranslator = GeminiMangaTranslator(),
  private val dialogueRefiner: NaturalDialogueRefiner = OnDeviceMangaDialogueRefiner(),
) {
  companion object {
    private const val TAG = "MangaPageTranslator"
    private const val MAX_CACHE_ENTRIES = 120
    private const val MAX_DISK_CACHE_FILES = 240
    private const val MAX_DECODE_DIMENSION = 1440
    private const val DISK_CACHE_DIR_NAME = "mhentai_page_translations_v2"

    val supportedOfflineModels: List<OfflineLanguageModelInfo> = listOf(
      OfflineLanguageModelInfo(TranslateLanguage.JAPANESE, "Japanese", "日本語"),
      OfflineLanguageModelInfo(TranslateLanguage.CHINESE, "Chinese", "中文"),
      OfflineLanguageModelInfo(TranslateLanguage.KOREAN, "Korean", "한국어"),
      OfflineLanguageModelInfo(TranslateLanguage.SPANISH, "Spanish", "Español"),
      OfflineLanguageModelInfo(TranslateLanguage.FRENCH, "French", "Français"),
      OfflineLanguageModelInfo(TranslateLanguage.RUSSIAN, "Russian", "Русский"),
    )

    fun displayNameForCode(code: String): String =
      supportedOfflineModels.firstOrNull { it.languageCode == code }?.displayName
        ?: code.uppercase()
  }

  private enum class ScriptRecognizerKey {
    JAPANESE,
    CHINESE,
    KOREAN,
    LATIN,
  }

  // Keep at most ONE native TextRecognizer loaded at a time to avoid native memory/mlock pressure
  private var activeRecognizerKey: ScriptRecognizerKey? = null
  private var activeRecognizer: TextRecognizer? = null
  private var languageIdentifier: LanguageIdentifier? = null

  private val translators = ConcurrentHashMap<String, Translator>()
  private val modelDownloadMutex = Mutex()
  private val pipelineMutex = Mutex()
  @Volatile private var cachedDownloadedCodes: Set<String>? = null

  // Shared scope + deduplication map so swiping onto a page currently being prefetched
  // joins the running OCR/Gemini job instead of cancelling and restarting it from scratch.
  private val translatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val inFlightJobs = ConcurrentHashMap<String, Deferred<PageTranslationResult>>()

  private val diskCacheDir: File by lazy {
    File(appContext.cacheDir, DISK_CACHE_DIR_NAME).apply { mkdirs() }
  }

  private val pageCache: MutableMap<String, PageTranslationResult> =
    Collections.synchronizedMap(
      object : LinkedHashMap<String, PageTranslationResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PageTranslationResult>?): Boolean {
          return size > MAX_CACHE_ENTRIES
        }
      }
    )

  fun getCached(
    storageKey: String,
    pageIndex: Int,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode = TranslationEngineMode.GEMINI_NATURAL,
  ): PageTranslationResult? {
    val key = buildCacheKey(storageKey, pageIndex, preferredLanguage, engineMode)
    return pageCache[key]
  }

  suspend fun getDiskCachedIfAvailable(
    storageKey: String,
    pageIndex: Int,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode = TranslationEngineMode.GEMINI_NATURAL,
  ): PageTranslationResult? {
    val key = buildCacheKey(storageKey, pageIndex, preferredLanguage, engineMode)
    pageCache[key]?.let { return it }
    val diskHit = withContext(Dispatchers.IO) { readDiskCache(key) }
    if (diskHit != null) {
      pageCache[key] = diskHit
    }
    return diskHit
  }

  fun resetCloudCooldown() {
    geminiTranslator.resetAuthCooldown()
  }

  fun warmUpOfflineModelAsync(gallery: Gallery, preferredLanguage: MangaSourceLanguage) {
    val targetCode = preferredLanguage.mlKitCode ?: run {
      val langTags = gallery.languageTags.map { it.lowercase() }
      when {
        langTags.any { it.contains("chinese") } -> TranslateLanguage.CHINESE
        langTags.any { it.contains("korean") } -> TranslateLanguage.KOREAN
        else -> TranslateLanguage.JAPANESE
      }
    }
    translatorScope.launch(Dispatchers.IO) {
      runCatching {
        val downloaded = cachedDownloadedCodes ?: getDownloadedLanguageCodes()
        if (targetCode !in downloaded) {
          downloadLanguageModel(targetCode)
        }
      }
    }
  }

  fun isInFlight(
    storageKey: String,
    pageIndex: Int,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode = TranslationEngineMode.GEMINI_NATURAL,
  ): Boolean {
    val key = buildCacheKey(storageKey, pageIndex, preferredLanguage, engineMode)
    return inFlightJobs[key]?.isActive == true
  }

  private fun buildCacheKey(
    storageKey: String,
    pageIndex: Int,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode,
  ): String = "$storageKey|$pageIndex|${preferredLanguage.name}|${engineMode.name}"

  /**
   * Releases active native ML Kit recognizers and translator pipelines when exiting the reader.
   */
  suspend fun releaseResources() {
    val jobsToCancel = inFlightJobs.values.toList()
    inFlightJobs.clear()
    jobsToCancel.forEach { it.cancel() }

    pipelineMutex.withLock {
      runCatching { activeRecognizer?.close() }
      activeRecognizer = null
      activeRecognizerKey = null

      runCatching { languageIdentifier?.close() }
      languageIdentifier = null

      val iterator = translators.entries.iterator()
      while (iterator.hasNext()) {
        val entry = iterator.next()
        runCatching { entry.value.close() }
        iterator.remove()
      }
    }
  }

  suspend fun getDownloadedLanguageCodes(): Set<String> = withContext(Dispatchers.IO) {
    runCatching {
      RemoteModelManager.getInstance()
        .getDownloadedModels(TranslateRemoteModel::class.java)
        .await()
        .map { it.language }
        .toSet()
        .also { cachedDownloadedCodes = it }
    }.getOrDefault(cachedDownloadedCodes.orEmpty())
  }

  suspend fun downloadLanguageModel(languageCode: String): Boolean = withContext(Dispatchers.IO) {
    modelDownloadMutex.withLock {
      runCatching {
        val model = TranslateRemoteModel.Builder(languageCode).build()
        val conditions = DownloadConditions.Builder().build()
        RemoteModelManager.getInstance().download(model, conditions).await()
        cachedDownloadedCodes = (cachedDownloadedCodes ?: emptySet()) + languageCode
        true
      }.getOrDefault(false)
    }
  }

  suspend fun deleteLanguageModel(languageCode: String): Boolean = withContext(Dispatchers.IO) {
    modelDownloadMutex.withLock {
      runCatching {
        translators.remove(languageCode)?.close()
        val model = TranslateRemoteModel.Builder(languageCode).build()
        RemoteModelManager.getInstance().deleteDownloadedModel(model).await()
        cachedDownloadedCodes = cachedDownloadedCodes?.minus(languageCode)
        true
      }.getOrDefault(false)
    }
  }

  suspend fun translatePage(
    gallery: Gallery,
    pageIndex: Int,
    pageModel: Any,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode = TranslationEngineMode.GEMINI_NATURAL,
    onStatusUpdate: (String) -> Unit = {},
  ): PageTranslationResult {
    val cacheKey = buildCacheKey(gallery.storageKey, pageIndex, preferredLanguage, engineMode)
    // 1. Instant RAM cache hit (0ms)
    pageCache[cacheKey]?.let { return it }

    // 2. Fast persistent disk cache hit (~1-3ms, avoids OCR + Gemini completely on revisit)
    val diskHit = withContext(Dispatchers.IO) { readDiskCache(cacheKey) }
    if (diskHit != null) {
      pageCache[cacheKey] = diskHit
      return diskHit
    }

    // 3. Join an already-running prefetch/translation job if one exists for this exact page
    val existingJob = inFlightJobs[cacheKey]
    if (existingJob != null && existingJob.isActive) {
      onStatusUpdate("Finishing page ${pageIndex + 1}…")
      return existingJob.await()
    }

    // 4. Launch deduplicated work on translatorScope so swiping away/back never wastes work
    val createdJob = translatorScope.async {
      try {
        executeTranslationPipeline(
          cacheKey = cacheKey,
          gallery = gallery,
          pageIndex = pageIndex,
          pageModel = pageModel,
          preferredLanguage = preferredLanguage,
          engineMode = engineMode,
          onStatusUpdate = onStatusUpdate,
        )
      } finally {
        inFlightJobs.remove(cacheKey)
      }
    }

    val raceWinner = inFlightJobs.putIfAbsent(cacheKey, createdJob)
    if (raceWinner != null && raceWinner.isActive) {
      createdJob.cancel()
      onStatusUpdate("Finishing page ${pageIndex + 1}…")
      return raceWinner.await()
    }
    return createdJob.await()
  }

  private suspend fun executeTranslationPipeline(
    cacheKey: String,
    gallery: Gallery,
    pageIndex: Int,
    pageModel: Any,
    preferredLanguage: MangaSourceLanguage,
    engineMode: TranslationEngineMode,
    onStatusUpdate: (String) -> Unit,
  ): PageTranslationResult = withContext(Dispatchers.Default) {
    pageCache[cacheKey]?.let { return@withContext it }

    onStatusUpdate("Scanning page ${pageIndex + 1}…")
    // Decode via Coil OUTSIDE pipelineMutex so page N+1 can fetch/decode concurrently while page N runs OCR/Gemini
    val request = ImageRequest.Builder(appContext)
      .data(pageModel)
      .allowHardware(false)
      .bitmapConfig(Bitmap.Config.ARGB_8888)
      .precision(Precision.INEXACT)
      .size(MAX_DECODE_DIMENSION)
      .build()
    val imageResult = withContext(Dispatchers.IO) { imageLoader.execute(request) }
    val bitmap = (imageResult as? SuccessResult)?.drawable?.toBitmap()
      ?: throw IllegalStateException("Could not decode page image for translation.")

    val imgWidth = bitmap.width.coerceAtLeast(1)
    val imgHeight = bitmap.height.coerceAtLeast(1)
    val inputImage = InputImage.fromBitmap(bitmap, 0)

    // Serialize ONLY the native ML Kit OCR pass so concurrent pages never thrash native recognizers
    val ocrStage = pipelineMutex.withLock {
      val ocrResult = try {
        runBestOcr(inputImage, gallery, preferredLanguage)
      } catch (e: CancellationException) {
        throw e
      } catch (e: MlKitException) {
        Log.e(TAG, "ML Kit OCR failed on page ${pageIndex + 1}", e)
        throw IllegalStateException("On-device OCR could not scan this page. Tap to retry.", e)
      }

      val rawLines = extractCandidateLines(ocrResult, imgWidth, imgHeight)
      val mergedBubbles = clusterIntoSpeechBubbles(rawLines, imgWidth, imgHeight)
      val combinedSample = mergedBubbles.joinToString(" ") { it.text }.take(500)
      val sourceLangCode = if (mergedBubbles.isEmpty()) {
        preferredLanguage.mlKitCode ?: ""
      } else {
        resolveSourceLanguageCode(
          sampleText = combinedSample,
          gallery = gallery,
          preferredLanguage = preferredLanguage,
        )
      }
      OcrStageResult(
        imgWidth = imgWidth,
        imgHeight = imgHeight,
        bubbles = mergedBubbles,
        sourceLangCode = sourceLangCode,
      )
    }

    if (ocrStage.bubbles.isEmpty() || ocrStage.sourceLangCode.isNullOrBlank() || ocrStage.sourceLangCode == TranslateLanguage.ENGLISH) {
      val emptyRes = PageTranslationResult(
        pageIndex = pageIndex,
        sourceLanguageCode = ocrStage.sourceLangCode ?: TranslateLanguage.ENGLISH,
        imageWidth = ocrStage.imgWidth,
        imageHeight = ocrStage.imgHeight,
        bubbles = emptyList(),
        engineUsed = if (engineMode == TranslationEngineMode.GEMINI_NATURAL) {
          TranslationEngineUsed.GEMINI
        } else {
          TranslationEngineUsed.OFFLINE
        },
      )
      storeResult(cacheKey, emptyRes)
      return@withContext emptyRes
    }

    val sourceLangCode = ocrStage.sourceLangCode
    val preparedList = ocrStage.bubbles.map { cluster ->
      cluster to dialogueRefiner.prepareSourceBubble(cluster.text, sourceLangCode)
    }.filter { (_, prepared) -> prepared.normalizedSource.isNotBlank() }

    if (preparedList.isEmpty()) {
      val emptyRes = PageTranslationResult(
        pageIndex = pageIndex,
        sourceLanguageCode = sourceLangCode,
        imageWidth = ocrStage.imgWidth,
        imageHeight = ocrStage.imgHeight,
        bubbles = emptyList(),
        engineUsed = TranslationEngineUsed.OFFLINE,
      )
      storeResult(cacheKey, emptyRes)
      return@withContext emptyRes
    }

    // Primary path: Gemini AI full-page natural manga localization via Firebase AI Logic
    var fallbackReason: TranslationEngineUsed? = null
    if (engineMode == TranslationEngineMode.GEMINI_NATURAL) {
      onStatusUpdate("Localizing ${preparedList.size} bubble${if (preparedList.size == 1) "" else "s"} with Gemini AI…")
      val geminiInputs = preparedList.mapIndexed { idx, (cluster, _) ->
        MangaBubbleInput(index = idx, text = cluster.text)
      }
      when (
        val outcome = geminiTranslator.translatePageBubbles(
          galleryTitle = gallery.displayTitle,
          sourceLanguageName = displayNameForCode(sourceLangCode),
          bubbles = geminiInputs,
        )
      ) {
        is GeminiTranslationOutcome.Success -> {
          val translatedBubbles = buildList {
            preparedList.forEachIndexed { idx, (cluster, prepared) ->
              val localized = outcome.translatedByIndex[idx]?.trim()
              if (localized.isNullOrBlank()) return@forEachIndexed
              if (localized.equals(prepared.normalizedSource, ignoreCase = true) && prepared.normalizedSource.all { it.code < 128 }) {
                return@forEachIndexed
              }
              add(
                TranslatedBubble(
                  id = "${pageIndex}_$idx",
                  rect = NormalizedRect(
                    left = (cluster.rect.left.toFloat() / ocrStage.imgWidth).coerceIn(0f, 1f),
                    top = (cluster.rect.top.toFloat() / ocrStage.imgHeight).coerceIn(0f, 1f),
                    right = (cluster.rect.right.toFloat() / ocrStage.imgWidth).coerceIn(0f, 1f),
                    bottom = (cluster.rect.bottom.toFloat() / ocrStage.imgHeight).coerceIn(0f, 1f),
                  ),
                  originalText = cluster.text,
                  translatedText = localized,
                )
              )
            }
          }
          if (translatedBubbles.isNotEmpty()) {
            val geminiResult = PageTranslationResult(
              pageIndex = pageIndex,
              sourceLanguageCode = sourceLangCode,
              imageWidth = ocrStage.imgWidth,
              imageHeight = ocrStage.imgHeight,
              bubbles = translatedBubbles,
              engineUsed = TranslationEngineUsed.GEMINI,
            )
            storeResult(cacheKey, geminiResult)
            return@withContext geminiResult
          }
          fallbackReason = TranslationEngineUsed.OFFLINE_NETWORK_FALLBACK
        }

        GeminiTranslationOutcome.SafetyBlocked -> {
          fallbackReason = TranslationEngineUsed.OFFLINE_SAFETY_FALLBACK
          onStatusUpdate("Switching to offline engine for this page…")
        }

        is GeminiTranslationOutcome.OfflineOrUnavailable -> {
          fallbackReason = TranslationEngineUsed.OFFLINE_NETWORK_FALLBACK
          onStatusUpdate("Using offline engine…")
        }

        is GeminiTranslationOutcome.FatalError -> {
          // Surface authentic Firebase AI / App Check errors directly to UI
          throw IllegalStateException(outcome.message)
        }
      }
    }

    // Offline path (either explicitly selected or automatic per-page fallback)
    val offlineBubbles = pipelineMutex.withLock {
      val translator = getOrCreateTranslator(sourceLangCode)
      val downloadedCodes = cachedDownloadedCodes ?: getDownloadedLanguageCodes()
      if (sourceLangCode !in downloadedCodes) {
        onStatusUpdate("Downloading ${displayNameForCode(sourceLangCode)} offline AI model…")
        modelDownloadMutex.withLock {
          val conditions = DownloadConditions.Builder().build()
          translator.downloadModelIfNeeded(conditions).await()
          cachedDownloadedCodes = (cachedDownloadedCodes ?: emptySet()) + sourceLangCode
        }
      }

      onStatusUpdate("Translating ${preparedList.size} bubble${if (preparedList.size == 1) "" else "s"} offline…")
      val out = mutableListOf<TranslatedBubble>()
      for ((idx, pair) in preparedList.withIndex()) {
        val (cluster, prepared) = pair
        val shortcut = dialogueRefiner.lookupColloquialShortcut(prepared, sourceLangCode)
        val polished = if (shortcut != null) {
          shortcut
        } else {
          val rawTranslated = try {
            translator.translate(prepared.normalizedSource).await().trim()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "Offline bubble translation skipped on page ${pageIndex + 1}", e)
            null
          }
          if (rawTranslated.isNullOrBlank()) continue
          dialogueRefiner.polishEnglishOutput(rawTranslated, prepared)
        }

        if (polished.isBlank()) continue
        if (polished.equals(prepared.normalizedSource, ignoreCase = true) && prepared.normalizedSource.all { it.code < 128 }) {
          continue
        }

        out.add(
          TranslatedBubble(
            id = "${pageIndex}_$idx",
            rect = NormalizedRect(
              left = (cluster.rect.left.toFloat() / ocrStage.imgWidth).coerceIn(0f, 1f),
              top = (cluster.rect.top.toFloat() / ocrStage.imgHeight).coerceIn(0f, 1f),
              right = (cluster.rect.right.toFloat() / ocrStage.imgWidth).coerceIn(0f, 1f),
              bottom = (cluster.rect.bottom.toFloat() / ocrStage.imgHeight).coerceIn(0f, 1f),
            ),
            originalText = cluster.text,
            translatedText = polished,
          )
        )
      }
      out
    }

    val finalResult = PageTranslationResult(
      pageIndex = pageIndex,
      sourceLanguageCode = sourceLangCode,
      imageWidth = ocrStage.imgWidth,
      imageHeight = ocrStage.imgHeight,
      bubbles = offlineBubbles,
      engineUsed = fallbackReason ?: TranslationEngineUsed.OFFLINE,
    )
    storeResult(cacheKey, finalResult)
    finalResult
  }

  private suspend fun storeResult(cacheKey: String, result: PageTranslationResult) {
    pageCache[cacheKey] = result
    withContext(Dispatchers.IO) {
      writeDiskCache(cacheKey, result)
    }
  }

  private fun cacheFileForKey(cacheKey: String): File {
    val digest = MessageDigest.getInstance("SHA-256").digest(cacheKey.toByteArray(Charsets.UTF_8))
    val hex = buildString(digest.size * 2) {
      for (b in digest) {
        val v = b.toInt() and 0xFF
        append("0123456789abcdef"[v ushr 4])
        append("0123456789abcdef"[v and 0x0F])
      }
    }
    return File(diskCacheDir, "$hex.json")
  }

  private fun readDiskCache(cacheKey: String): PageTranslationResult? = runCatching {
    val file = cacheFileForKey(cacheKey)
    if (!file.exists()) return null
    val root = JSONObject(file.readText(Charsets.UTF_8))
    val bubblesArr = root.optJSONArray("bubbles") ?: JSONArray()
    val bubbles = ArrayList<TranslatedBubble>(bubblesArr.length())
    for (i in 0 until bubblesArr.length()) {
      val b = bubblesArr.optJSONObject(i) ?: continue
      bubbles.add(
        TranslatedBubble(
          id = b.optString("id"),
          rect = NormalizedRect(
            left = b.optDouble("l", 0.0).toFloat(),
            top = b.optDouble("t", 0.0).toFloat(),
            right = b.optDouble("r", 0.0).toFloat(),
            bottom = b.optDouble("b", 0.0).toFloat(),
          ),
          originalText = b.optString("orig"),
          translatedText = b.optString("tr"),
        )
      )
    }
    val engineName = root.optString("engine", TranslationEngineUsed.OFFLINE.name)
    val engineUsed = runCatching { TranslationEngineUsed.valueOf(engineName) }
      .getOrDefault(TranslationEngineUsed.OFFLINE)
    file.setLastModified(System.currentTimeMillis())
    PageTranslationResult(
      pageIndex = root.optInt("pageIndex", 0),
      sourceLanguageCode = root.optString("lang", ""),
      imageWidth = root.optInt("w", 1),
      imageHeight = root.optInt("h", 1),
      bubbles = bubbles,
      engineUsed = engineUsed,
    )
  }.getOrNull()

  private fun writeDiskCache(cacheKey: String, result: PageTranslationResult) {
    runCatching {
      val bubblesArr = JSONArray()
      result.bubbles.forEach { b ->
        bubblesArr.put(
          JSONObject()
            .put("id", b.id)
            .put("l", b.rect.left.toDouble())
            .put("t", b.rect.top.toDouble())
            .put("r", b.rect.right.toDouble())
            .put("b", b.rect.bottom.toDouble())
            .put("orig", b.originalText)
            .put("tr", b.translatedText)
        )
      }
      val payload = JSONObject()
        .put("pageIndex", result.pageIndex)
        .put("lang", result.sourceLanguageCode)
        .put("w", result.imageWidth)
        .put("h", result.imageHeight)
        .put("engine", result.engineUsed.name)
        .put("bubbles", bubblesArr)
        .toString()
      val target = cacheFileForKey(cacheKey)
      target.writeText(payload, Charsets.UTF_8)

      // Prune oldest disk cache entries when exceeding cap
      val files = diskCacheDir.listFiles()
      if (files != null && files.size > MAX_DISK_CACHE_FILES) {
        files.sortedBy { it.lastModified() }
          .take(files.size - MAX_DISK_CACHE_FILES)
          .forEach { it.delete() }
      }
    }
  }

  private data class OcrStageResult(
    val imgWidth: Int,
    val imgHeight: Int,
    val bubbles: List<BubbleCluster>,
    val sourceLangCode: String?,
  )

  private fun getOrSwitchRecognizer(key: ScriptRecognizerKey): TextRecognizer {
    if (activeRecognizerKey == key && activeRecognizer != null) {
      return activeRecognizer!!
    }
    runCatching { activeRecognizer?.close() }
    val next = when (key) {
      ScriptRecognizerKey.JAPANESE ->
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
      ScriptRecognizerKey.CHINESE ->
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
      ScriptRecognizerKey.KOREAN ->
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
      ScriptRecognizerKey.LATIN ->
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    activeRecognizerKey = key
    activeRecognizer = next
    return next
  }

  private fun getOrCreateLanguageIdentifier(): LanguageIdentifier {
    return languageIdentifier ?: LanguageIdentification.getClient().also {
      languageIdentifier = it
    }
  }

  private fun getOrCreateTranslator(sourceLangCode: String): Translator =
    translators.computeIfAbsent(sourceLangCode) { code ->
      val options = TranslatorOptions.Builder()
        .setSourceLanguage(code)
        .setTargetLanguage(TranslateLanguage.ENGLISH)
        .build()
      Translation.getClient(options)
    }

  private suspend fun runBestOcr(
    inputImage: InputImage,
    gallery: Gallery,
    preferredLanguage: MangaSourceLanguage,
  ): Text {
    val langTags = gallery.languageTags.map { it.lowercase() }
    val primaryKey = when (preferredLanguage) {
      MangaSourceLanguage.JAPANESE -> ScriptRecognizerKey.JAPANESE
      MangaSourceLanguage.CHINESE -> ScriptRecognizerKey.CHINESE
      MangaSourceLanguage.KOREAN -> ScriptRecognizerKey.KOREAN
      MangaSourceLanguage.LATIN -> ScriptRecognizerKey.LATIN
      MangaSourceLanguage.AUTO -> when {
        langTags.any { it.contains("chinese") } -> ScriptRecognizerKey.CHINESE
        langTags.any { it.contains("korean") } -> ScriptRecognizerKey.KOREAN
        langTags.any { it.contains("japanese") } -> ScriptRecognizerKey.JAPANESE
        langTags.any { it in setOf("spanish", "french", "german", "russian", "italian", "portuguese") } ->
          ScriptRecognizerKey.LATIN
        else -> ScriptRecognizerKey.JAPANESE
      }
    }

    val primaryResult = getOrSwitchRecognizer(primaryKey).process(inputImage).await()
    if (primaryResult.textBlocks.isNotEmpty() || preferredLanguage != MangaSourceLanguage.AUTO) {
      return primaryResult
    }
    return if (primaryKey != ScriptRecognizerKey.LATIN) {
      getOrSwitchRecognizer(ScriptRecognizerKey.LATIN).process(inputImage).await()
    } else {
      primaryResult
    }
  }

  private data class OcrLineItem(
    val rect: Rect,
    val text: String,
    val charSize: Float,
    val isVertical: Boolean,
    val isPureKana: Boolean,
  )

  private data class BubbleCluster(
    val rect: Rect,
    val text: String,
  )

  private fun extractCandidateLines(
    ocrResult: Text,
    imgWidth: Int,
    imgHeight: Int,
  ): List<OcrLineItem> {
    val items = mutableListOf<OcrLineItem>()
    for (block in ocrResult.textBlocks) {
      val lines = block.lines
      if (lines.isEmpty()) {
        val box = block.boundingBox ?: continue
        val cleaned = block.text.trim()
        if (shouldKeepOcrText(cleaned, box, imgWidth, imgHeight)) {
          items.add(buildLineItem(box, cleaned))
        }
        continue
      }

      for (line in lines) {
        val box = line.boundingBox ?: continue
        val cleaned = line.text.trim()
        if (shouldKeepOcrText(cleaned, box, imgWidth, imgHeight)) {
          items.add(buildLineItem(box, cleaned))
        }
      }
    }
    return items
  }

  private fun buildLineItem(box: Rect, text: String): OcrLineItem {
    val w = box.width().toFloat().coerceAtLeast(1f)
    val h = box.height().toFloat().coerceAtLeast(1f)
    val hasCjk = text.any { isCjkOrKanaOrHangul(it) }
    val isVertical = hasCjk && h > w * 1.32f && text.length >= 2
    val charSize = if (isVertical) {
      w.coerceAtLeast(10f)
    } else {
      min(h, w).coerceAtLeast(10f)
    }
    val nonPunctChars = text.filter { !it.isWhitespace() && it !in ".,!?-–—~〜…・·•/\\()[]{}<>\"'|:;。「」『』！？" }
    val isPureKana = nonPunctChars.isNotEmpty() && nonPunctChars.all { isKana(it) }
    return OcrLineItem(
      rect = Rect(box),
      text = text,
      charSize = charSize,
      isVertical = isVertical,
      isPureKana = isPureKana,
    )
  }

  private fun shouldKeepOcrText(
    text: String,
    box: Rect,
    imgWidth: Int,
    imgHeight: Int,
  ): Boolean {
    if (text.isBlank()) return false
    if (text.all { it.isDigit() || it.isWhitespace() || it in ".,!?-–—~〜…·•/\\()[]{}<>\"'|:;。「」『』！？" }) {
      return false
    }
    if (box.width() < imgWidth * 0.012f && box.height() < imgHeight * 0.01f) return false
    if (box.top > imgHeight * 0.965f && text.length <= 4) return false
    return true
  }

  private fun clusterIntoSpeechBubbles(
    lines: List<OcrLineItem>,
    imgWidth: Int,
    imgHeight: Int,
  ): List<BubbleCluster> {
    if (lines.isEmpty()) return emptyList()
    if (lines.size == 1) {
      return listOf(BubbleCluster(rect = lines[0].rect, text = lines[0].text))
    }

    val visited = BooleanArray(lines.size)
    val clusters = mutableListOf<BubbleCluster>()

    for (i in lines.indices) {
      if (visited[i]) continue
      visited[i] = true
      val group = mutableListOf(lines[i])
      val queue = ArrayDeque<Int>()
      queue.add(i)

      while (queue.isNotEmpty()) {
        val current = lines[queue.removeFirst()]
        for (j in lines.indices) {
          if (visited[j]) continue
          val candidate = lines[j]
          if (shouldMergeLines(current, candidate, imgWidth, imgHeight)) {
            visited[j] = true
            group.add(candidate)
            queue.add(j)
          }
        }
      }

      val filteredGroup = filterFuriganaRubyLines(group)
      if (filteredGroup.isEmpty()) continue

      val union = Rect(filteredGroup[0].rect)
      filteredGroup.forEach { union.union(it.rect) }

      val joinedText = reconstructBubbleText(filteredGroup)
      if (joinedText.isNotBlank()) {
        clusters.add(BubbleCluster(rect = union, text = joinedText))
      }
    }

    // Manga page reading order: top-to-bottom, right-to-left
    return clusters.sortedWith(compareBy<BubbleCluster> { it.rect.top / 120 }.thenByDescending { it.rect.centerX() })
  }

  private fun filterFuriganaRubyLines(group: List<OcrLineItem>): List<OcrLineItem> {
    if (group.size < 2) return group
    val verticalLines = group.filter { it.isVertical }
    if (verticalLines.size < 2) return group

    val sortedSizes = verticalLines.map { it.charSize }.sorted()
    val refCharSize = sortedSizes[(sortedSizes.size * 2) / 3]
    if (refCharSize < 16f) return group

    val kept = group.filter { item ->
      val looksLikeFurigana = item.isVertical &&
        item.isPureKana &&
        item.charSize < refCharSize * 0.58f &&
        verticalLines.any { main ->
          main !== item &&
            main.charSize >= refCharSize * 0.85f &&
            overlapsVertically(item.rect, main.rect) &&
            abs(item.rect.centerX() - main.rect.right) <= refCharSize * 1.15f
        }
      !looksLikeFurigana
    }
    return kept.ifEmpty { group }
  }

  private fun overlapsVertically(a: Rect, b: Rect): Boolean {
    val overlap = min(a.bottom, b.bottom) - maxOf(a.top, b.top)
    val minHeight = min(a.height(), b.height()).coerceAtLeast(1)
    return overlap > minHeight * 0.35f
  }

  private fun reconstructBubbleText(group: List<OcrLineItem>): String {
    if (group.size == 1) return group[0].text

    val verticalCount = group.count { it.isVertical }
    val hasCjk = group.any { item -> item.text.any { isCjkOrKanaOrHangul(it) } }
    val isVerticalBubble = verticalCount * 2 >= group.size && hasCjk

    if (!isVerticalBubble) {
      val avgChar = group.map { it.charSize }.average().toFloat().coerceAtLeast(12f)
      val sorted = group.sortedWith(
        compareBy<OcrLineItem> { (it.rect.centerY() / (avgChar * 0.85f)).toInt() }
          .thenBy { it.rect.left }
      )
      return sorted.joinToString(if (hasCjk) "" else " ") { it.text }
        .replace(Regex("""\s+"""), " ")
        .trim()
    }

    val avgColWidth = group.map { it.charSize }.average().toFloat().coerceAtLeast(14f)
    val rightToLeft = group.sortedByDescending { it.rect.centerX() }
    val columns = mutableListOf<MutableList<OcrLineItem>>()

    for (item in rightToLeft) {
      val matchingCol = columns.firstOrNull { col ->
        val colCenterX = col.map { it.rect.centerX() }.average().toFloat()
        abs(item.rect.centerX() - colCenterX) <= avgColWidth * 0.7f
      }
      if (matchingCol != null) {
        matchingCol.add(item)
      } else {
        columns.add(mutableListOf(item))
      }
    }

    columns.sortByDescending { col -> col.map { it.rect.centerX() }.average() }

    val sb = StringBuilder()
    for (col in columns) {
      col.sortBy { it.rect.top }
      val colText = col.joinToString("") { it.text.trim() }
      if (colText.isBlank()) continue
      if (sb.isNotEmpty()) {
        val lastChar = sb.last()
        if (lastChar in "。！？!?…" && colText.firstOrNull()?.let { isCjkOrKanaOrHangul(it) } == true) {
          sb.append(' ')
        }
      }
      sb.append(colText)
    }

    return sb.toString().replace(Regex("""\s+"""), " ").trim()
  }

  private fun shouldMergeLines(
    a: OcrLineItem,
    b: OcrLineItem,
    imgWidth: Int,
    imgHeight: Int,
  ): Boolean {
    val largerChar = maxOf(a.charSize, b.charSize)
    val smallerChar = min(a.charSize, b.charSize).coerceAtLeast(1f)
    if (largerChar / smallerChar > 2.35f) return false

    val refChar = (a.charSize + b.charSize) / 2f
    val bothVertical = a.isVertical && b.isVertical

    val padX = if (bothVertical) {
      (refChar * 1.15f).coerceIn(imgWidth * 0.012f, imgWidth * 0.048f)
    } else {
      (refChar * 0.95f).coerceIn(imgWidth * 0.01f, imgWidth * 0.04f)
    }
    val padY = if (bothVertical) {
      (refChar * 0.95f).coerceIn(imgHeight * 0.008f, imgHeight * 0.032f)
    } else {
      (refChar * 1.15f).coerceIn(imgHeight * 0.01f, imgHeight * 0.04f)
    }

    val expandedA = Rect(
      (a.rect.left - padX).toInt(),
      (a.rect.top - padY).toInt(),
      (a.rect.right + padX).toInt(),
      (a.rect.bottom + padY).toInt(),
    )
    if (!Rect.intersects(expandedA, b.rect)) return false

    val testUnion = Rect(a.rect).apply { union(b.rect) }
    return testUnion.width() <= imgWidth * 0.48f && testUnion.height() <= imgHeight * 0.42f
  }

  private suspend fun resolveSourceLanguageCode(
    sampleText: String,
    gallery: Gallery,
    preferredLanguage: MangaSourceLanguage,
  ): String? {
    preferredLanguage.mlKitCode?.let { return it }

    var kanaCount = 0
    var hangulCount = 0
    var cjkCount = 0
    for (ch in sampleText) {
      val code = ch.code
      when {
        code in 0x3040..0x30FF -> kanaCount++
        code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hangulCount++
        code in 0x4E00..0x9FFF -> cjkCount++
      }
    }
    if (kanaCount >= 2) return TranslateLanguage.JAPANESE
    if (hangulCount >= 2) return TranslateLanguage.KOREAN

    val langTags = gallery.languageTags.map { it.lowercase() }
    if (cjkCount >= 2) {
      return when {
        langTags.any { it.contains("chinese") } -> TranslateLanguage.CHINESE
        langTags.any { it.contains("japanese") } -> TranslateLanguage.JAPANESE
        else -> TranslateLanguage.CHINESE
      }
    }

    val identifiedTag = runCatching {
      getOrCreateLanguageIdentifier().identifyLanguage(sampleText).await()
    }.getOrNull()

    if (!identifiedTag.isNullOrBlank() && identifiedTag != "und") {
      val mlKitLang = TranslateLanguage.fromLanguageTag(identifiedTag)
      if (mlKitLang != null) return mlKitLang
    }

    return when {
      langTags.any { it.contains("japanese") } -> TranslateLanguage.JAPANESE
      langTags.any { it.contains("chinese") } -> TranslateLanguage.CHINESE
      langTags.any { it.contains("korean") } -> TranslateLanguage.KOREAN
      else -> null
    }
  }

  private fun isKana(ch: Char): Boolean {
    val code = ch.code
    return code in 0x3040..0x30FF
  }

  private fun isCjkOrKanaOrHangul(ch: Char): Boolean {
    val code = ch.code
    return code in 0x3040..0x30FF ||
      code in 0x4E00..0x9FFF ||
      code in 0xAC00..0xD7AF ||
      code in 0x1100..0x11FF
  }
}
