package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PreferencesRepository
import com.example.data.local.TagDictionary
import com.example.data.local.TagSuggestion
import com.example.data.remote.CloudflareChallengeException
import com.example.data.remote.ExHentaiAuthRequiredException
import com.example.data.repository.GalleryRepository
import com.example.model.DownloadProgress
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.SiteTagIndexStats
import com.example.model.SortOrder
import com.example.model.TagFilterChip
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import com.example.model.UserPreferences
import com.example.model.parseSearchQueryToChips
import com.example.ui.components.SearchNamespaceTab
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

/**
 * Per-backstack-entry ViewModel powering nested tag searches launched from a gallery detail screen.
 * Each nested search level maintains its own independent chips, query, sort order, scroll results,
 * and pagination so navigating Back cleanly returns to the exact gallery and prior search state.
 */
class NestedSearchViewModel(
  val source: GallerySource,
  initialQuery: String,
  val repository: GalleryRepository,
  preferencesRepository: PreferencesRepository,
) : ViewModel() {

  val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = UserPreferences(),
  )

  val favoriteKeys: StateFlow<Set<String>> = repository.favoriteKeys.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptySet(),
  )

  val downloadedKeys: StateFlow<Set<String>> = repository.downloadedKeys.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptySet(),
  )

  val activeDownloads: StateFlow<Map<String, DownloadProgress>> = repository.activeDownloads

  private val bucket = TagTaxonomyBucket.forSource(source)

  val observedTags: StateFlow<List<GalleryTag>> = repository.observedTagsByBucket
    .map { it[bucket].orEmpty() }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  val siteTagStats: StateFlow<SiteTagIndexStats> = repository.siteTagStatsByBucket
    .map { it[bucket] ?: SiteTagIndexStats(bucket = bucket) }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = SiteTagIndexStats(bucket = bucket),
    )

  private val parsedInitial = parseSearchQueryToChips(initialQuery)

  private val _searchState = MutableStateFlow(
    SearchUiState(
      textQuery = parsedInitial.remainingText,
      tagChips = parsedInitial.chips,
      minPages = parsedInitial.minPages,
      maxPages = parsedInitial.maxPages,
    )
  )
  val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

  private val _selectedNamespace = MutableStateFlow(SearchNamespaceTab.ALL)
  val selectedNamespace: StateFlow<SearchNamespaceTab> = _selectedNamespace.asStateFlow()

  private val _needsWebViewAuth = MutableStateFlow<GallerySource?>(null)
  val needsWebViewAuth: StateFlow<GallerySource?> = _needsWebViewAuth.asStateFlow()

  @OptIn(ExperimentalCoroutinesApi::class)
  val liveTagSuggestions: StateFlow<List<TagSuggestion>> = combine(
    _searchState.map { it.textQuery }.distinctUntilChanged(),
    observedTags,
    _selectedNamespace,
  ) { query, indexedTags, selectedTab ->
    Triple(query, indexedTags, selectedTab)
  }.mapLatest { (query, indexedTags, selectedTab) ->
    val availableTabs = SearchNamespaceTab.forSource(source)
    val effectiveTab = if (selectedTab in availableTabs) selectedTab else SearchNamespaceTab.ALL
    TagDictionary.suggest(
      rawInput = query,
      activeSource = source,
      indexedTags = indexedTags,
      namespaceFilterKey = effectiveTab.namespaceKey,
      operatorsOnly = effectiveTab.operatorsOnly,
      limit = 80,
    )
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  init {
    viewModelScope.launch(Dispatchers.IO) {
      repository.warmUpSiteTags(source)
    }

    // Automatically run the nested tag search immediately upon opening
    if (_searchState.value.buildCompositeQuery(source).isNotBlank()) {
      executeSearch(reset = true)
    }

    // Live debounced remote tag search while refining nested query
    @OptIn(FlowPreview::class)
    viewModelScope.launch(Dispatchers.IO) {
      combine(
        _searchState.map { it.textQuery }.distinctUntilChanged(),
        _selectedNamespace,
      ) { text, tab -> text to tab }
        .debounce(220L)
        .collectLatest { (text, tab) ->
          val activeToken = TagDictionary.extractActiveToken(text)
          val body = activeToken.removePrefix("-").trim()
          if (body.isBlank()) return@collectLatest
          val strippedId = body.removePrefix("#")
          if (strippedId.isNotEmpty() && strippedId.all { it.isDigit() }) return@collectLatest

          val colonIdx = body.indexOf(':')
          val (typedNs, cleanTerm) = if (colonIdx > 0) {
            body.substring(0, colonIdx).lowercase() to
              body.substring(colonIdx + 1).trim().removePrefix("\"")
          } else {
            null to body.removePrefix("\"")
          }
          val minLen = if (source == GallerySource.HITOMI) 1 else 2
          if (cleanTerm.length < minLen || tab.operatorsOnly) return@collectLatest

          val effectiveNs = typedNs?.let {
            TagDictionary.normalizeTypedNamespace(it, bucket)
          } ?: tab.namespaceKey
          repository.searchRemoteTags(source, cleanTerm, effectiveNs)
        }
    }

    // Non-cancelling real global count resolver for ALL visible nested search suggestions still at 0
    @OptIn(FlowPreview::class)
    viewModelScope.launch(Dispatchers.IO) {
      liveTagSuggestions
        .map { suggestions ->
          suggestions
            .filter { !it.isOperator && it.count == 0 }
            .distinctBy { "${it.type.apiType}:${it.name.lowercase()}" }
            .map { GalleryTag(id = 0, type = it.type, name = it.name, count = 0) }
        }
        .distinctUntilChanged()
        .debounce(180L)
        .collect { missing ->
          if (missing.isNotEmpty()) {
            repository.enqueueMissingGlobalCounts(source, missing)
          }
        }
    }
  }

  fun consumeWebViewAuth() {
    _needsWebViewAuth.value = null
  }

  fun setNamespaceTab(tab: SearchNamespaceTab) {
    _selectedNamespace.value = tab
  }

  fun updateSearchText(text: String) {
    _searchState.update { it.copy(textQuery = text) }
  }

  fun acceptTagSuggestion(suggestion: TagSuggestion, excluded: Boolean) {
    if (suggestion.isOperator && suggestion.insertTemplate != null) {
      _searchState.update { state ->
        state.copy(
          textQuery = TagDictionary.replaceActiveTokenWithTemplate(
            state.textQuery,
            suggestion.insertTemplate,
          )
        )
      }
      return
    }
    val clean = suggestion.name.trim().lowercase()
    if (clean.isEmpty()) return
    _searchState.update { state ->
      val remainingText = TagDictionary.stripActiveToken(state.textQuery)
      val withoutExisting = state.tagChips.filterNot {
        it.type == suggestion.type && it.name.equals(clean, ignoreCase = true)
      }
      state.copy(
        textQuery = remainingText,
        tagChips = withoutExisting + TagFilterChip(suggestion.type, clean, excluded),
      )
    }
    executeSearch(reset = true)
  }

  fun addTagChip(type: TagType, name: String, excluded: Boolean = false) {
    val clean = name.trim().lowercase()
    if (clean.isEmpty()) return
    _searchState.update { state ->
      val withoutExisting = state.tagChips.filterNot {
        it.type == type && it.name.equals(clean, ignoreCase = true)
      }
      state.copy(tagChips = withoutExisting + TagFilterChip(type, clean, excluded))
    }
    executeSearch(reset = true)
  }

  fun toggleTagChipExclusion(chip: TagFilterChip) {
    _searchState.update { state ->
      state.copy(
        tagChips = state.tagChips.map {
          if (it.type == chip.type && it.name == chip.name) it.copy(excluded = !it.excluded) else it
        }
      )
    }
    executeSearch(reset = true)
  }

  fun removeTagChip(chip: TagFilterChip) {
    _searchState.update { state ->
      state.copy(tagChips = state.tagChips.filterNot { it.type == chip.type && it.name == chip.name })
    }
    if (_searchState.value.buildCompositeQuery(source).isNotBlank()) {
      executeSearch(reset = true)
    }
  }

  fun updatePageRange(min: String, max: String) {
    _searchState.update {
      it.copy(
        minPages = min.filter { ch -> ch.isDigit() },
        maxPages = max.filter { ch -> ch.isDigit() },
      )
    }
  }

  fun setSortOrder(sortOrder: SortOrder) {
    if (_searchState.value.sortOrder == sortOrder) return
    _searchState.update { it.copy(sortOrder = sortOrder) }
    executeSearch(reset = true)
  }

  fun setSearchLanguageFilter(language: String) {
    val clean = language.trim().lowercase()
    val currentActive = _searchState.value.tagChips
      .firstOrNull { it.type == TagType.LANGUAGE && !it.excluded }
      ?.name
      .orEmpty()
    if (currentActive.equals(clean, ignoreCase = true)) return

    _searchState.update { state ->
      val withoutPositiveLang = state.tagChips.filterNot { it.type == TagType.LANGUAGE && !it.excluded }
      val nextChips = if (clean.isEmpty()) {
        withoutPositiveLang
      } else {
        withoutPositiveLang + TagFilterChip(TagType.LANGUAGE, clean, excluded = false)
      }
      state.copy(tagChips = nextChips)
    }

    if (_searchState.value.buildCompositeQuery(source).isNotBlank()) {
      executeSearch(reset = true)
    }
  }

  fun clearSearchBuilder() {
    _selectedNamespace.value = SearchNamespaceTab.ALL
    _searchState.update { SearchUiState(sortOrder = it.sortOrder) }
  }

  fun saveAsPreset(label: String) {
    val composite = _searchState.value.buildCompositeQuery(source)
    if (composite.isBlank()) return
    viewModelScope.launch {
      repository.saveSearchPreset(source, label, composite, _searchState.value.sortOrder)
    }
  }

  fun toggleFavorite(gallery: Gallery) {
    viewModelScope.launch {
      repository.toggleFavorite(gallery)
    }
  }

  fun executeSearch(reset: Boolean = true) {
    // Auto-promote exact multi-word tag typed directly without tapping autocomplete
    if (reset) {
      promoteExactTypedMultiWordTagIfApplicable()
    }
    val state = _searchState.value
    val composite = state.buildCompositeQuery(source)
    if (composite.isBlank()) return
    if (!reset && (state.isLoading || state.isLoadingMore || !state.hasMore)) return

    viewModelScope.launch {
      val targetPage = if (reset) 1 else state.currentPage + 1
      _searchState.update {
        it.copy(
          isLoading = reset,
          isLoadingMore = !reset,
          hasSearched = true,
          errorMessage = if (reset) null else it.errorMessage,
        )
      }
      if (reset) {
        repository.recordSearch(source, composite, state.sortOrder)
      }
      try {
        val result = repository.searchGalleries(
          source = source,
          rawQuery = composite,
          page = targetPage,
          sortOrder = state.sortOrder,
          blacklistedTags = preferences.value.blacklistedTags,
        )
        _searchState.update { current ->
          val merged = if (reset) {
            result.galleries
          } else {
            (current.results + result.galleries).distinctBy { it.storageKey }
          }
          current.copy(
            results = merged,
            currentPage = targetPage,
            totalPages = result.numPages,
            hasMore = result.hasMore,
            isLoading = false,
            isLoadingMore = false,
            errorMessage = null,
            isCloudflareOrNetworkBlock = false,
          )
        }
      } catch (e: Exception) {
        val isBlock = e is CloudflareChallengeException ||
          e is ExHentaiAuthRequiredException ||
          (e is HttpException && (e.code() == 403 || e.code() == 503 || e.code() == 429)) ||
          e is IOException
        _searchState.update {
          it.copy(
            isLoading = false,
            isLoadingMore = false,
            errorMessage = e.localizedMessage ?: "Search failed.",
            isCloudflareOrNetworkBlock = isBlock,
          )
        }
        if (e is CloudflareChallengeException || e is ExHentaiAuthRequiredException) {
          _needsWebViewAuth.value = source
        }
      }
    }
  }

  private fun promoteExactTypedMultiWordTagIfApplicable() {
    val raw = _searchState.value.textQuery.trim()
    if (raw.isBlank() || raw.contains('"') || raw.contains(':')) return
    val isNegated = raw.startsWith("-")
    val bare = raw.removePrefix("-").replace('_', ' ').replace(Regex("""\s+"""), " ").trim()
    if (!bare.contains(' ')) return
    val exact = liveTagSuggestions.value.firstOrNull {
      !it.isOperator && it.displayLabel.equals(bare, ignoreCase = true)
    } ?: return
    _searchState.update { state ->
      val clean = exact.name.trim().lowercase()
      val withoutExisting = state.tagChips.filterNot {
        it.type == exact.type && it.name.equals(clean, ignoreCase = true)
      }
      state.copy(
        textQuery = "",
        tagChips = withoutExisting + TagFilterChip(exact.type, clean, excluded = isNegated),
      )
    }
  }

  class Factory(
    private val source: GallerySource,
    private val initialQuery: String,
    private val repository: GalleryRepository,
    private val preferencesRepository: PreferencesRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      NestedSearchViewModel(
        source = source,
        initialQuery = initialQuery,
        repository = repository,
        preferencesRepository = preferencesRepository,
      ) as T
  }
}
