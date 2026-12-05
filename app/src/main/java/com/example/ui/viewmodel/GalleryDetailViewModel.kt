package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.CloudflareChallengeException
import com.example.data.remote.ExHentaiAuthRequiredException
import com.example.data.repository.GalleryRepository
import com.example.model.DownloadProgress
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.TagTaxonomyBucket
import com.example.model.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GalleryDetailUiState(
  val gallery: Gallery? = null,
  val related: List<Gallery> = emptyList(),
  val isLoading: Boolean = true,
  val errorMessage: String? = null,
  val isOfflineSnapshot: Boolean = false,
  val needsCloudflareVerification: GallerySource? = null,
)

class GalleryDetailViewModel(
  private val storageKey: String,
  val repository: GalleryRepository,
) : ViewModel() {

  private val source: GallerySource = Gallery.parseStorageKey(storageKey).first
  private val bucket: TagTaxonomyBucket = TagTaxonomyBucket.forSource(source)

  private val _uiState = MutableStateFlow(GalleryDetailUiState())
  val uiState: StateFlow<GalleryDetailUiState> = _uiState.asStateFlow()

  val activeDownloads: StateFlow<Map<String, DownloadProgress>> = repository.activeDownloads

  val globalTagCounts: StateFlow<Map<String, Int>> = repository.observedTagsByBucket
    .map { byBucket ->
      val list = byBucket[bucket].orEmpty()
      val map = HashMap<String, Int>(list.size.coerceAtMost(8192))
      for (tag in list) {
        if (tag.count <= 0) continue
        val key = "${tag.type.apiType}:${tag.name.lowercase()}"
        val prev = map[key] ?: 0
        if (tag.count > prev) map[key] = tag.count
      }
      map
    }
    .flowOn(Dispatchers.Default)
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyMap(),
    )

  init {
    observeLocalChanges()
    loadGallery()
  }

  private fun enqueueDetailTagCounts(gallery: Gallery) {
    val uncounted = gallery.tags.filter { it.count == 0 }
    if (uncounted.isNotEmpty()) {
      repository.enqueueMissingGlobalCounts(gallery.source, uncounted)
    }
  }

  private fun observeLocalChanges() {
    viewModelScope.launch {
      repository.observeGallery(storageKey).collectLatest { local ->
        if (local != null) {
          _uiState.update { state ->
            state.copy(
              gallery = state.gallery?.copy(
                isFavorite = local.isFavorite,
                isDownloaded = local.isDownloaded,
                downloadedPages = local.downloadedPages,
                downloadSizeBytes = local.downloadSizeBytes,
                lastReadPage = local.lastReadPage,
                lastReadAt = local.lastReadAt,
              ) ?: local,
            )
          }
          enqueueDetailTagCounts(local)
        }
      }
    }
  }

  fun loadGallery() {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = it.gallery == null,
          errorMessage = null,
          needsCloudflareVerification = null,
        )
      }
      val localBefore = repository.getLocalGallery(storageKey)
      if (localBefore != null) {
        _uiState.update { it.copy(gallery = localBefore, isLoading = false) }
        enqueueDetailTagCounts(localBefore)
      }
      try {
        val loaded = repository.getGalleryDetail(storageKey)
        _uiState.update {
          it.copy(
            gallery = loaded,
            isLoading = false,
            errorMessage = null,
            isOfflineSnapshot = false,
          )
        }
        enqueueDetailTagCounts(loaded)
        val related = repository.getRelatedGalleries(storageKey)
        _uiState.update { it.copy(related = related) }
      } catch (e: Exception) {
        val cfSource = when (e) {
          is CloudflareChallengeException -> e.source
          is ExHentaiAuthRequiredException -> GallerySource.EXHENTAI
          else -> null
        }
        if (localBefore != null) {
          _uiState.update {
            it.copy(
              gallery = localBefore,
              isLoading = false,
              isOfflineSnapshot = true,
              needsCloudflareVerification = cfSource,
            )
          }
        } else {
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = e.localizedMessage ?: "Failed to load gallery",
              needsCloudflareVerification = cfSource,
            )
          }
        }
      }
    }
  }

  fun consumeCloudflareVerification() {
    _uiState.update { it.copy(needsCloudflareVerification = null) }
  }

  fun toggleFavorite() {
    val current = _uiState.value.gallery ?: return
    viewModelScope.launch { repository.toggleFavorite(current) }
  }

  fun startDownload(prefs: UserPreferences) {
    val current = _uiState.value.gallery ?: return
    repository.startDownload(current, prefs)
  }

  fun cancelDownload() {
    repository.cancelDownload(storageKey)
  }

  fun deleteDownload() {
    viewModelScope.launch { repository.deleteDownload(storageKey) }
  }

  class Factory(
    private val storageKey: String,
    private val repository: GalleryRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      GalleryDetailViewModel(storageKey, repository) as T
  }
}
