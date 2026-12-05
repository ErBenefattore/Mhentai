package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.request.ImageRequest
import com.example.data.ai.MangaPageTranslator
import com.example.data.ai.MangaSourceLanguage
import com.example.data.ai.PageTranslationResult
import com.example.data.ai.TranslationEngineMode
import com.example.data.repository.GalleryRepository
import com.example.model.Gallery
import com.example.model.ReadingMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class ReaderUiState(
  val gallery: Gallery? = null,
  val currentPageZeroBased: Int = 0,
  val readingMode: ReadingMode = ReadingMode.RTL,
  val isLoading: Boolean = true,
  val errorMessage: String? = null,
  val resolvedPageModels: Map<Int, Any> = emptyMap(),
  // Hybrid AI manga page translation state (Gemini AI + On-Device ML Kit)
  val translationEnabled: Boolean = false,
  val showOriginalText: Boolean = false,
  val sourceLanguage: MangaSourceLanguage = MangaSourceLanguage.AUTO,
  val translationEngineMode: TranslationEngineMode = TranslationEngineMode.GEMINI_NATURAL,
  val translatedPages: Map<Int, PageTranslationResult> = emptyMap(),
  val translatingPages: Set<Int> = emptySet(),
  val translationStatusMessage: String? = null,
  val translationError: String? = null,
)

class ReaderViewModel(
  private val storageKey: String,
  private val initialPageZeroBased: Int,
  defaultReadingMode: ReadingMode,
  private val autoTranslateNonEnglish: Boolean,
  defaultTranslationEngine: TranslationEngineMode,
  val repository: GalleryRepository,
  private val imageLoader: ImageLoader,
  private val mangaPageTranslator: MangaPageTranslator,
) : ViewModel() {

  private val _uiState = MutableStateFlow(
    ReaderUiState(
      currentPageZeroBased = initialPageZeroBased.coerceAtLeast(0),
      readingMode = defaultReadingMode,
      translationEngineMode = defaultTranslationEngine,
    )
  )
  val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

  private var lastImageHost: String = Gallery.DEFAULT_IMAGE_HOST
  private var activePageTranslationJob: Job? = null
  private var prefetchTranslationJob: Job? = null

  init {
    loadGallery()
  }

  override fun onCleared() {
    super.onCleared()
    activePageTranslationJob?.cancel()
    activePageTranslationJob = null
    prefetchTranslationJob?.cancel()
    prefetchTranslationJob = null
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
      mangaPageTranslator.releaseResources()
    }
  }

  fun loadGallery() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      try {
        val gallery = repository.getGalleryDetail(storageKey)
        val total = gallery.numPages.coerceAtLeast(gallery.pages.size).coerceAtLeast(1)
        val clampedStart = when {
          initialPageZeroBased > 0 -> initialPageZeroBased
          gallery.lastReadPage > 1 -> gallery.lastReadPage - 1
          else -> 0
        }.coerceIn(0, total - 1)

        val shouldAutoEnable = autoTranslateNonEnglish && gallery.isNonEnglish

        _uiState.update {
          it.copy(
            gallery = gallery,
            currentPageZeroBased = clampedStart,
            isLoading = false,
            translationEnabled = it.translationEnabled || shouldAutoEnable,
          )
        }
        repository.recordReadingProgress(gallery, clampedStart + 1)
        if (_uiState.value.translationEnabled) {
          mangaPageTranslator.warmUpOfflineModelAsync(gallery, _uiState.value.sourceLanguage)
          requestTranslationForPageAndNext(clampedStart, lastImageHost)
        }
      } catch (e: Exception) {
        _uiState.update {
          it.copy(
            isLoading = false,
            errorMessage = e.localizedMessage ?: "Unable to load gallery pages.",
          )
        }
      }
    }
  }

  fun onPageChanged(pageZeroBased: Int, context: Context, imageHost: String) {
    lastImageHost = imageHost
    val gallery = _uiState.value.gallery ?: return
    val total = gallery.numPages.coerceAtLeast(gallery.pages.size).coerceAtLeast(1)
    val clamped = pageZeroBased.coerceIn(0, total - 1)
    if (_uiState.value.currentPageZeroBased != clamped) {
      _uiState.update { it.copy(currentPageZeroBased = clamped, translationError = null) }
    }
    viewModelScope.launch {
      repository.recordReadingProgress(gallery, clamped + 1)
    }
    ensurePageAndPrefetch(gallery, clamped, context, imageHost)
    if (_uiState.value.translationEnabled) {
      requestTranslationForPageAndNext(clamped, imageHost)
    }
  }

  fun setReadingMode(mode: ReadingMode) {
    _uiState.update { it.copy(readingMode = mode) }
  }

  fun toggleTranslation(imageHost: String) {
    lastImageHost = imageHost
    val nextEnabled = !_uiState.value.translationEnabled
    _uiState.update {
      it.copy(
        translationEnabled = nextEnabled,
        showOriginalText = false,
        translationError = null,
        translationStatusMessage = if (!nextEnabled) null else it.translationStatusMessage,
      )
    }
    if (nextEnabled) {
      _uiState.value.gallery?.let { g ->
        mangaPageTranslator.warmUpOfflineModelAsync(g, _uiState.value.sourceLanguage)
      }
      requestTranslationForPageAndNext(_uiState.value.currentPageZeroBased, imageHost)
    } else {
      cancelPendingTranslations()
    }
  }

  fun toggleShowOriginalText() {
    _uiState.update { it.copy(showOriginalText = !it.showOriginalText) }
  }

  fun setSourceLanguage(language: MangaSourceLanguage, imageHost: String) {
    lastImageHost = imageHost
    if (_uiState.value.sourceLanguage == language) return
    cancelPendingTranslations()
    _uiState.update {
      it.copy(
        sourceLanguage = language,
        translatedPages = emptyMap(),
        translatingPages = emptySet(),
        translationError = null,
        translationStatusMessage = null,
      )
    }
    if (_uiState.value.translationEnabled) {
      requestTranslationForPageAndNext(_uiState.value.currentPageZeroBased, imageHost)
    }
  }

  fun setTranslationEngineMode(mode: TranslationEngineMode, imageHost: String) {
    lastImageHost = imageHost
    if (_uiState.value.translationEngineMode == mode) return
    mangaPageTranslator.resetCloudCooldown()
    cancelPendingTranslations()
    _uiState.update {
      it.copy(
        translationEngineMode = mode,
        translatedPages = emptyMap(),
        translatingPages = emptySet(),
        translationError = null,
        translationStatusMessage = null,
      )
    }
    if (_uiState.value.translationEnabled) {
      requestTranslationForPageAndNext(_uiState.value.currentPageZeroBased, imageHost)
    }
  }

  fun retryCurrentPageTranslation(imageHost: String) {
    lastImageHost = imageHost
    mangaPageTranslator.resetCloudCooldown()
    val page = _uiState.value.currentPageZeroBased
    _uiState.update {
      it.copy(
        translatedPages = it.translatedPages - page,
        translationError = null,
      )
    }
    requestTranslationForPageAndNext(page, imageHost)
  }

  private fun cancelPendingTranslations() {
    activePageTranslationJob?.cancel()
    activePageTranslationJob = null
    prefetchTranslationJob?.cancel()
    prefetchTranslationJob = null
    _uiState.update { it.copy(translatingPages = emptySet(), translationStatusMessage = null) }
  }

  private fun requestTranslationForPageAndNext(pageIndex: Int, imageHost: String) {
    val gallery = _uiState.value.gallery ?: return
    val total = gallery.numPages.coerceAtLeast(gallery.pages.size)
    if (pageIndex !in 0 until total) return

    // Cancel only UI observer coroutines; MangaPageTranslator keeps in-flight prefetches alive
    // so advancing onto pageIndex + 1 joins the running job instead of restarting from scratch.
    activePageTranslationJob?.cancel()
    activePageTranslationJob = viewModelScope.launch {
      translateSinglePage(pageIndex, imageHost, isPrimaryPage = true)
    }

    prefetchTranslationJob?.cancel()
    prefetchTranslationJob = viewModelScope.launch {
      val lookaheadPages = listOf(pageIndex + 1, pageIndex + 2, pageIndex + 3).filter { it in 0 until total }
      val sem = Semaphore(permits = 2)
      coroutineScope {
        lookaheadPages.map { nextPage ->
          async {
            sem.withPermit {
              if (_uiState.value.translationEnabled) {
                translateSinglePage(nextPage, imageHost, isPrimaryPage = false)
              }
            }
          }
        }.awaitAll()
      }
    }
  }

  private suspend fun translateSinglePage(
    pageIndex: Int,
    imageHost: String,
    isPrimaryPage: Boolean,
  ) {
    val state = _uiState.value
    val gallery = state.gallery ?: return
    if (!state.translationEnabled) return
    val preferredLang = state.sourceLanguage
    val engineMode = state.translationEngineMode

    if (state.translatedPages.containsKey(pageIndex)) return
    mangaPageTranslator.getDiskCachedIfAvailable(gallery.storageKey, pageIndex, preferredLang, engineMode)?.let { cached ->
      _uiState.update {
        it.copy(
          translatedPages = it.translatedPages + (pageIndex to cached),
          translatingPages = it.translatingPages - pageIndex,
          translationStatusMessage = if (isPrimaryPage && it.currentPageZeroBased == pageIndex) null else it.translationStatusMessage,
          translationError = if (isPrimaryPage && it.currentPageZeroBased == pageIndex) null else it.translationError,
        )
      }
      return
    }

    if (isPrimaryPage) {
      val alreadyRunning = mangaPageTranslator.isInFlight(gallery.storageKey, pageIndex, preferredLang, engineMode)
      _uiState.update {
        it.copy(
          translatingPages = it.translatingPages + pageIndex,
          translationStatusMessage = if (alreadyRunning) {
            "Finishing page ${pageIndex + 1}…"
          } else {
            "Scanning page ${pageIndex + 1}…"
          },
          translationError = null,
        )
      }
    }
    try {
      val pageModel = _uiState.value.resolvedPageModels[pageIndex]
        ?: repository.resolvePageModelAsync(gallery, pageIndex, imageHost).also { resolved ->
          _uiState.update { s ->
            s.copy(resolvedPageModels = s.resolvedPageModels + (pageIndex to resolved))
          }
        }

      val result = mangaPageTranslator.translatePage(
        gallery = gallery,
        pageIndex = pageIndex,
        pageModel = pageModel,
        preferredLanguage = preferredLang,
        engineMode = engineMode,
        onStatusUpdate = { status ->
          if (isPrimaryPage && _uiState.value.currentPageZeroBased == pageIndex) {
            _uiState.update { it.copy(translationStatusMessage = status) }
          }
        },
      )

      // Guard against stale result if user switched language or engine while in-flight
      val latest = _uiState.value
      if (latest.sourceLanguage != preferredLang || latest.translationEngineMode != engineMode) {
        return
      }

      _uiState.update { s ->
        s.copy(
          translatedPages = s.translatedPages + (pageIndex to result),
          translatingPages = s.translatingPages - pageIndex,
          translationStatusMessage = if (s.currentPageZeroBased == pageIndex) null else s.translationStatusMessage,
        )
      }
    } catch (e: kotlinx.coroutines.CancellationException) {
      _uiState.update { s ->
        s.copy(
          translatingPages = s.translatingPages - pageIndex,
          translationStatusMessage = if (s.currentPageZeroBased == pageIndex) null else s.translationStatusMessage,
        )
      }
      throw e
    } catch (e: Exception) {
      _uiState.update { s ->
        s.copy(
          translatingPages = s.translatingPages - pageIndex,
          translationStatusMessage = if (s.currentPageZeroBased == pageIndex) null else s.translationStatusMessage,
          translationError = if (isPrimaryPage && s.currentPageZeroBased == pageIndex) {
            e.localizedMessage ?: "Translation failed on page ${pageIndex + 1}."
          } else {
            s.translationError
          },
        )
      }
    }
  }

  fun getPageModel(pageIndexZeroBased: Int, imageHost: String): Any? {
    _uiState.value.resolvedPageModels[pageIndexZeroBased]?.let { return it }
    val gallery = _uiState.value.gallery ?: return null
    val quick = repository.resolveQuickPageModel(gallery, pageIndexZeroBased, imageHost)
    if (quick != null) return quick

    // Trigger lazy async resolution (e.g. for E-Hentai viewer links)
    viewModelScope.launch {
      runCatching {
        val resolved = repository.resolvePageModelAsync(gallery, pageIndexZeroBased, imageHost)
        _uiState.update { state ->
          state.copy(resolvedPageModels = state.resolvedPageModels + (pageIndexZeroBased to resolved))
        }
      }
    }
    return null
  }

  fun isPageOffline(pageIndexZeroBased: Int): Boolean {
    val gallery = _uiState.value.gallery ?: return false
    return repository.isPageAvailableOffline(gallery, pageIndexZeroBased)
  }

  private fun ensurePageAndPrefetch(
    gallery: Gallery,
    currentZeroBased: Int,
    context: Context,
    imageHost: String,
  ) {
    val total = gallery.numPages.coerceAtLeast(gallery.pages.size)
    viewModelScope.launch {
      for (offset in 0..2) {
        val idx = currentZeroBased + offset
        if (idx >= total) break
        val model = _uiState.value.resolvedPageModels[idx]
          ?: runCatching { repository.resolvePageModelAsync(gallery, idx, imageHost) }.getOrNull()
          ?: continue
        if (!_uiState.value.resolvedPageModels.containsKey(idx)) {
          _uiState.update { state ->
            state.copy(resolvedPageModels = state.resolvedPageModels + (idx to model))
          }
        }
        if (offset > 0 && !repository.isPageAvailableOffline(gallery, idx)) {
          val request = ImageRequest.Builder(context).data(model).build()
          imageLoader.enqueue(request)
        }
      }
    }
  }

  class Factory(
    private val storageKey: String,
    private val initialPageZeroBased: Int,
    private val defaultReadingMode: ReadingMode,
    private val autoTranslateNonEnglish: Boolean,
    private val defaultTranslationEngine: TranslationEngineMode,
    private val repository: GalleryRepository,
    private val imageLoader: ImageLoader,
    private val mangaPageTranslator: MangaPageTranslator,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      ReaderViewModel(
        storageKey = storageKey,
        initialPageZeroBased = initialPageZeroBased,
        defaultReadingMode = defaultReadingMode,
        autoTranslateNonEnglish = autoTranslateNonEnglish,
        defaultTranslationEngine = defaultTranslationEngine,
        repository = repository,
        imageLoader = imageLoader,
        mangaPageTranslator = mangaPageTranslator,
      ) as T
  }
}
