package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.example.data.ai.MangaPageTranslator
import com.example.data.local.PreferencesRepository
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.TagDictionary
import com.example.data.local.TagSuggestion
import com.example.data.remote.CloudflareChallengeException
import com.example.data.remote.ExHentaiAuthRequiredException
import com.example.data.remote.NetworkClientFactory
import com.example.data.remote.RuntimeNetworkConfig
import com.example.data.repository.GalleryRepository
import com.example.model.CategoryFilter
import com.example.model.DownloadProgress
import com.example.model.DownloadStatus
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.GridDensity
import com.example.model.ReadingMode
import com.example.model.SiteTagIndexStats
import com.example.model.SortOrder
import com.example.model.TagFilterChip
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.model.WebViewAuthMode
import com.example.model.WebViewAuthRequest
import com.example.model.parseSearchQueryToChips
import com.example.ui.components.SearchNamespaceTab
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

data class ExploreUiState(
  val galleries: List<Gallery> = emptyList(),
  val sortOrder: SortOrder = SortOrder.RECENT,
  val languageFilter: String = "",
  val selectedCategories: Set<CategoryFilter> = emptySet(),
  val currentPage: Int = 1,
  val totalPages: Int = 1,
  val hasMore: Boolean = true,
  val isLoading: Boolean = true,
  val isRefreshing: Boolean = false,
  val isLoadingMore: Boolean = false,
  val errorMessage: String? = null,
  val isCloudflareOrNetworkBlock: Boolean = false,
)

data class SearchUiState(
  val textQuery: String = "",
  val tagChips: List<TagFilterChip> = emptyList(),
  val minPages: String = "",
  val maxPages: String = "",
  val sortOrder: SortOrder = SortOrder.RECENT,
  val results: List<Gallery> = emptyList(),
  val currentPage: Int = 1,
  val totalPages: Int = 1,
  val hasMore: Boolean = false,
  val isLoading: Boolean = false,
  val isLoadingMore: Boolean = false,
  val hasSearched: Boolean = false,
  val errorMessage: String? = null,
  val isCloudflareOrNetworkBlock: Boolean = false,
) {
  fun buildCompositeQuery(source: GallerySource = GallerySource.NHENTAI): String {
    val parts = mutableListOf<String>()
    if (textQuery.isNotBlank()) parts.add(textQuery.trim())
    tagChips.forEach { parts.add(it.toQueryToken(source)) }
    if (source == GallerySource.NHENTAI) {
      minPages.toIntOrNull()?.takeIf { it > 0 }?.let { parts.add("pages:>=$it") }
      maxPages.toIntOrNull()?.takeIf { it > 0 }?.let { parts.add("pages:<=$it") }
    }
    return parts.joinToString(" ")
  }
}

class MainViewModel(
  val repository: GalleryRepository,
  private val preferencesRepository: PreferencesRepository,
  private val networkClientFactory: NetworkClientFactory,
  private val imageLoader: ImageLoader,
  private val mangaPageTranslator: MangaPageTranslator,
) : ViewModel() {

  val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = UserPreferences(),
  )

  val favorites: StateFlow<List<Gallery>> = repository.favorites.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  val downloads: StateFlow<List<Gallery>> = repository.downloads.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  val history: StateFlow<List<Gallery>> = repository.history.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  val mostRecentlyRead: StateFlow<Gallery?> = repository.mostRecentlyRead.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = null,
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

  val totalDownloadBytes: StateFlow<Long> = repository.totalDownloadBytes.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = 0L,
  )

  @OptIn(ExperimentalCoroutinesApi::class)
  val recentSearches: StateFlow<List<SearchHistoryEntity>> = preferences
    .map { it.activeSource }
    .distinctUntilChanged()
    .flatMapLatest { source -> repository.observeRecentSearches(source) }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  @OptIn(ExperimentalCoroutinesApi::class)
  val savedPresets: StateFlow<List<SearchHistoryEntity>> = preferences
    .map { it.activeSource }
    .distinctUntilChanged()
    .flatMapLatest { source -> repository.observeSavedPresets(source) }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  private val _downloadedTranslationModels = MutableStateFlow<Set<String>>(emptySet())
  val downloadedTranslationModels: StateFlow<Set<String>> = _downloadedTranslationModels.asStateFlow()

  private val _downloadingTranslationModels = MutableStateFlow<Set<String>>(emptySet())
  val downloadingTranslationModels: StateFlow<Set<String>> = _downloadingTranslationModels.asStateFlow()

  val observedTags: StateFlow<List<GalleryTag>> = combine(
    repository.observedTagsByBucket,
    preferences,
  ) { byBucket, prefs ->
    byBucket[TagTaxonomyBucket.forSource(prefs.activeSource)].orEmpty()
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  val allSiteTagStats: StateFlow<Map<TagTaxonomyBucket, SiteTagIndexStats>> =
    repository.siteTagStatsByBucket

  val activeSiteTagStats: StateFlow<SiteTagIndexStats> = combine(
    repository.siteTagStatsByBucket,
    preferences,
  ) { statsByBucket, prefs ->
    val bucket = TagTaxonomyBucket.forSource(prefs.activeSource)
    statsByBucket[bucket] ?: SiteTagIndexStats(bucket = bucket)
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = SiteTagIndexStats(bucket = TagTaxonomyBucket.NHENTAI),
  )

  private val _exploreState = MutableStateFlow(ExploreUiState())
  val exploreState: StateFlow<ExploreUiState> = _exploreState.asStateFlow()

  private val _searchState = MutableStateFlow(SearchUiState())
  val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

  private val _selectedSearchNamespace = MutableStateFlow(SearchNamespaceTab.ALL)
  val selectedSearchNamespace: StateFlow<SearchNamespaceTab> = _selectedSearchNamespace.asStateFlow()

  @OptIn(ExperimentalCoroutinesApi::class)
  val liveTagSuggestions: StateFlow<List<TagSuggestion>> = combine(
    _searchState.map { it.textQuery }.distinctUntilChanged(),
    preferences.map { it.activeSource }.distinctUntilChanged(),
    observedTags,
    _selectedSearchNamespace,
  ) { query, activeSource, indexedTags, selectedTab ->
    (query to activeSource) to (indexedTags to selectedTab)
  }.mapLatest { (qSrc, tagsTab) ->
    val (query, activeSource) = qSrc
    val (indexedTags, selectedTab) = tagsTab
    val availableTabs = SearchNamespaceTab.forSource(activeSource)
    val effectiveTab = if (selectedTab in availableTabs) selectedTab else SearchNamespaceTab.ALL
    TagDictionary.suggest(
      rawInput = query,
      activeSource = activeSource,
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

  val popularDiscoveryTags: StateFlow<List<TagSuggestion>> = combine(
    preferences.map { it.activeSource }.distinctUntilChanged(),
    observedTags,
  ) { activeSource, indexedTags ->
    TagDictionary.popularDiscoveryTags(activeSource, indexedTags)
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = emptyList(),
  )

  private val _miniBarDismissedKey = MutableStateFlow<String?>(null)
  val miniBarDismissedKey: StateFlow<String?> = _miniBarDismissedKey.asStateFlow()

  private val _activeWebViewAuth = MutableStateFlow<WebViewAuthRequest?>(null)
  val activeWebViewAuth: StateFlow<WebViewAuthRequest?> = _activeWebViewAuth.asStateFlow()

  private val _sessionToastMessage = MutableStateFlow<String?>(null)
  val sessionToastMessage: StateFlow<String?> = _sessionToastMessage.asStateFlow()

  private var autoOpenedSourcesThisCycle = mutableSetOf<GallerySource>()
  private var pendingRetryAction: (() -> Unit)? = null

  init {
    viewModelScope.launch {
      val initialPrefs = preferencesRepository.preferences.first()
      syncRuntimeConfig(initialPrefs)
      val effectiveSource = if (initialPrefs.exHentaiEligible && initialPrefs.activeSource == GallerySource.EHENTAI) {
        preferencesRepository.setActiveSource(GallerySource.EXHENTAI)
        GallerySource.EXHENTAI
      } else {
        initialPrefs.activeSource
      }
      _exploreState.update { it.copy(languageFilter = initialPrefs.preferredLanguage) }
      loadExplore(reset = true, refreshing = false, overrideSource = effectiveSource)

      // Hydrate persisted tag catalogs from disk, then sync ALL 3 sites gently in background
      // (active source first) so global tag counts & every site's full catalog are always ready.
      launch(Dispatchers.IO) {
        repository.hydrateTagIndexFromLocalDb()
        val ehSource = if (initialPrefs.exHentaiEligible) GallerySource.EXHENTAI else GallerySource.EHENTAI
        val warmupOrder = listOf(effectiveSource, GallerySource.HITOMI, ehSource, GallerySource.NHENTAI)
          .distinctBy { TagTaxonomyBucket.forSource(it) }
        for (src in warmupOrder) {
          repository.warmUpSiteTags(src)
        }
      }
    }

    // Live debounced remote tag search as the user types (catches every obscure artist/tag immediately)
    @OptIn(FlowPreview::class)
    viewModelScope.launch(Dispatchers.IO) {
      combine(
        _searchState.map { it.textQuery }.distinctUntilChanged(),
        preferences.map { it.activeSource }.distinctUntilChanged(),
        _selectedSearchNamespace,
      ) { text, source, tab ->
        Triple(text, source, tab)
      }
        .debounce(220L)
        .collectLatest { (text, source, tab) ->
          val activeToken = TagDictionary.extractActiveToken(text)
          val body = activeToken.removePrefix("-").trim()
          if (body.isBlank()) return@collectLatest
          // Skip direct numeric gallery IDs
          val strippedId = body.removePrefix("#")
          if (strippedId.isNotEmpty() && strippedId.all { it.isDigit() }) return@collectLatest

          val colonIdx = body.indexOf(':')
          val (typedNs, cleanTerm) = if (colonIdx > 0) {
            val ns = body.substring(0, colonIdx).lowercase()
            val term = body.substring(colonIdx + 1).trim().removePrefix("\"")
            ns to term
          } else {
            null to body.removePrefix("\"")
          }
          val minLen = if (source == GallerySource.HITOMI) 1 else 2
          if (cleanTerm.length < minLen || tab.operatorsOnly) return@collectLatest

          val effectiveNs = typedNs?.let {
            TagDictionary.normalizeTypedNamespace(it, TagTaxonomyBucket.forSource(source))
          } ?: tab.namespaceKey
          repository.searchRemoteTags(source, cleanTerm, effectiveNs)
        }
    }

    // Non-cancelling real global count resolver for ALL visible suggestions & discovery cards still at count == 0
    @OptIn(FlowPreview::class)
    viewModelScope.launch(Dispatchers.IO) {
      combine(
        liveTagSuggestions,
        popularDiscoveryTags,
        preferences.map { it.activeSource }.distinctUntilChanged(),
      ) { suggestions, popular, source ->
        val missing = (suggestions + popular)
          .filter { !it.isOperator && it.count == 0 }
          .distinctBy { "${it.type.apiType}:${it.name.lowercase()}" }
          .map { GalleryTag(id = 0, type = it.type, name = it.name, count = 0) }
        source to missing
      }
        .distinctUntilChanged()
        .debounce(180L)
        .collect { (source, missing) ->
          if (missing.isNotEmpty()) {
            repository.enqueueMissingGlobalCounts(source, missing)
          }
        }
    }
  }

  private fun syncRuntimeConfig(prefs: UserPreferences) {
    networkClientFactory.updateConfig(
      RuntimeNetworkConfig(
        apiBaseUrl = prefs.apiBaseUrl,
        userAgent = prefs.customUserAgent,
        nhentaiCookie = prefs.nhentaiCookie,
        ehentaiCookie = prefs.ehentaiCookie,
        hitomiCookie = prefs.hitomiCookie,
      )
    )
  }

  fun consumeSessionToast() {
    _sessionToastMessage.value = null
  }

  // --- Source Selection & Automatic WebView Session Solver ---

  fun selectSource(source: GallerySource) {
    val currentPrefs = preferences.value
    if (source == GallerySource.EXHENTAI && !currentPrefs.exHentaiEligible) {
      openExHentaiLogin()
      return
    }
    val resolvedSource = if (source == GallerySource.EHENTAI && currentPrefs.exHentaiEligible) {
      GallerySource.EXHENTAI
    } else {
      source
    }
    val switchedTaxonomy = TagTaxonomyBucket.forSource(currentPrefs.activeSource) !=
      TagTaxonomyBucket.forSource(resolvedSource)
    autoOpenedSourcesThisCycle.remove(resolvedSource)
    viewModelScope.launch {
      preferencesRepository.setActiveSource(resolvedSource)
      _exploreState.update {
        it.copy(
          galleries = emptyList(),
          selectedCategories = emptySet(),
          currentPage = 1,
          errorMessage = null,
          isCloudflareOrNetworkBlock = false,
        )
      }
      _searchState.update { state ->
        if (switchedTaxonomy) {
          SearchUiState(sortOrder = state.sortOrder)
        } else {
          state.copy(
            results = emptyList(),
            hasSearched = false,
            errorMessage = null,
          )
        }
      }
      _selectedSearchNamespace.value = SearchNamespaceTab.ALL
      loadExplore(reset = true, refreshing = false, overrideSource = resolvedSource)
      launch(Dispatchers.IO) { repository.warmUpSiteTags(resolvedSource) }
    }
  }

  fun setSearchNamespaceTab(tab: SearchNamespaceTab) {
    _selectedSearchNamespace.value = tab
  }

  fun refreshActiveSiteTagIndex() {
    val activeSource = preferences.value.activeSource
    viewModelScope.launch(Dispatchers.IO) {
      repository.warmUpSiteTags(activeSource, force = true)
    }
  }

  fun openCloudflareSolver(source: GallerySource, onSolvedRetry: (() -> Unit)? = null) {
    val url = when (source) {
      GallerySource.NHENTAI -> "${preferences.value.apiBaseUrl.trimEnd('/')}/"
      GallerySource.EHENTAI -> "https://e-hentai.org/"
      GallerySource.EXHENTAI -> "https://exhentai.org/"
      GallerySource.HITOMI -> "https://hitomi.la/"
    }
    pendingRetryAction = onSolvedRetry ?: { refreshExplore() }
    _activeWebViewAuth.value = WebViewAuthRequest(
      source = source,
      targetUrl = url,
      mode = WebViewAuthMode.CLOUDFLARE_CHALLENGE,
      reason = "Verify session for ${source.displayName}",
    )
  }

  fun openExHentaiLogin() {
    pendingRetryAction = { refreshExplore() }
    _activeWebViewAuth.value = WebViewAuthRequest(
      source = GallerySource.EXHENTAI,
      targetUrl = "https://forums.e-hentai.org/index.php?act=Login",
      mode = WebViewAuthMode.EXHENTAI_LOGIN,
      reason = "Sign in to verify ExHentai account eligibility",
    )
  }

  fun onWebViewCloudflareSolved(cookie: String, userAgent: String) {
    val req = _activeWebViewAuth.value ?: return
    _activeWebViewAuth.value = null
    autoOpenedSourcesThisCycle.remove(req.source)

    val current = preferences.value
    val updatedPrefs = when (req.source) {
      GallerySource.NHENTAI -> current.copy(nhentaiCookie = cookie, customUserAgent = userAgent.ifBlank { current.customUserAgent })
      GallerySource.EHENTAI, GallerySource.EXHENTAI -> current.copy(ehentaiCookie = cookie, customUserAgent = userAgent.ifBlank { current.customUserAgent })
      GallerySource.HITOMI -> current.copy(hitomiCookie = cookie, customUserAgent = userAgent.ifBlank { current.customUserAgent })
    }
    // Synchronously update OkHttp before retrying!
    syncRuntimeConfig(updatedPrefs)

    viewModelScope.launch {
      preferencesRepository.saveCloudflareSession(req.source, cookie, userAgent)
      _sessionToastMessage.value = "${req.source.displayName} cookie captured — refreshing feed"
      val retry = pendingRetryAction
      pendingRetryAction = null
      retry?.invoke() ?: loadExplore(reset = true, refreshing = false, overrideSource = req.source)
      repository.clearFailedCountCooldowns(req.source)
      launch(Dispatchers.IO) { repository.warmUpSiteTags(req.source, force = true) }
    }
  }

  fun onWebViewEHentaiVerified(cookie: String, userAgent: String, exHentaiEligible: Boolean) {
    _activeWebViewAuth.value = null
    val current = preferences.value
    val nextSource = if (exHentaiEligible) GallerySource.EXHENTAI else GallerySource.EHENTAI
    val updatedPrefs = current.copy(
      activeSource = nextSource,
      ehentaiCookie = cookie,
      exHentaiEligible = exHentaiEligible,
      customUserAgent = userAgent.ifBlank { current.customUserAgent },
    )
    syncRuntimeConfig(updatedPrefs)

    viewModelScope.launch {
      preferencesRepository.saveEHentaiSession(cookie, userAgent, exHentaiEligible)
      preferencesRepository.setActiveSource(nextSource)
      _sessionToastMessage.value = if (exHentaiEligible) {
        "ExHentai unlocked! Replaced E-Hentai with exhentai.org"
      } else {
        "Signed in to E-Hentai (account not eligible for ExHentai)"
      }
      pendingRetryAction = null
      loadExplore(reset = true, refreshing = false, overrideSource = nextSource)
      repository.clearFailedCountCooldowns(nextSource)
      launch(Dispatchers.IO) { repository.warmUpSiteTags(nextSource, force = true) }
    }
  }

  fun dismissWebViewAuth() {
    _activeWebViewAuth.value = null
    pendingRetryAction = null
  }

  fun clearEHentaiSession() {
    viewModelScope.launch {
      preferencesRepository.clearEHentaiSession()
      _sessionToastMessage.value = "Signed out of E-Hentai / ExHentai"
    }
  }

  fun dismissMiniBar(storageKey: String) {
    _miniBarDismissedKey.value = storageKey
  }

  fun resetMiniBarDismissal() {
    _miniBarDismissedKey.value = null
  }

  // --- Explore Feed ---

  fun setExploreSort(sortOrder: SortOrder) {
    if (_exploreState.value.sortOrder == sortOrder) return
    _exploreState.update { it.copy(sortOrder = sortOrder) }
    loadExplore(reset = true, refreshing = false)
  }

  fun setExploreLanguage(language: String) {
    if (_exploreState.value.languageFilter == language) return
    _exploreState.update { it.copy(languageFilter = language) }
    loadExplore(reset = true, refreshing = false)
  }

  fun toggleExploreCategory(category: CategoryFilter) {
    _exploreState.update { state ->
      val updated = if (category in state.selectedCategories) {
        state.selectedCategories - category
      } else {
        state.selectedCategories + category
      }
      state.copy(selectedCategories = updated)
    }
    loadExplore(reset = true, refreshing = false)
  }

  fun clearExploreCategories() {
    if (_exploreState.value.selectedCategories.isEmpty()) return
    _exploreState.update { it.copy(selectedCategories = emptySet()) }
    loadExplore(reset = true, refreshing = false)
  }

  fun refreshExplore() {
    autoOpenedSourcesThisCycle.clear()
    loadExplore(reset = true, refreshing = true)
  }

  fun loadMoreExplore() {
    val state = _exploreState.value
    if (state.isLoading || state.isLoadingMore || !state.hasMore) return
    loadExplore(reset = false, refreshing = false)
  }

  private fun loadExplore(
    reset: Boolean,
    refreshing: Boolean,
    overrideSource: GallerySource? = null,
  ) {
    viewModelScope.launch {
      val state = _exploreState.value
      val targetPage = if (reset) 1 else state.currentPage + 1
      val activeSource = overrideSource ?: preferences.value.activeSource

      _exploreState.update {
        it.copy(
          isLoading = reset && !refreshing && it.galleries.isEmpty(),
          isRefreshing = refreshing,
          isLoadingMore = !reset,
          errorMessage = if (reset) null else it.errorMessage,
        )
      }
      try {
        val prefs = preferences.value
        val result = repository.getExploreGalleries(
          source = activeSource,
          page = targetPage,
          sortOrder = state.sortOrder,
          languageFilter = state.languageFilter,
          categoryFilters = state.selectedCategories,
          blacklistedTags = prefs.blacklistedTags,
        )
        _exploreState.update { current ->
          val merged = if (reset) {
            result.galleries
          } else {
            (current.galleries + result.galleries).distinctBy { it.storageKey }
          }
          current.copy(
            galleries = merged,
            currentPage = targetPage,
            totalPages = result.numPages,
            hasMore = result.hasMore,
            isLoading = false,
            isRefreshing = false,
            isLoadingMore = false,
            errorMessage = null,
            isCloudflareOrNetworkBlock = false,
          )
        }
      } catch (e: Exception) {
        val isBlock = isCloudflareOrNetworkError(e)
        _exploreState.update {
          it.copy(
            isLoading = false,
            isRefreshing = false,
            isLoadingMore = false,
            errorMessage = friendlyError(e),
            isCloudflareOrNetworkBlock = isBlock,
          )
        }
        maybeAutoLaunchWebView(e, activeSource) {
          loadExplore(reset = reset, refreshing = false, overrideSource = activeSource)
        }
      }
    }
  }

  private fun maybeAutoLaunchWebView(
    e: Exception,
    source: GallerySource,
    retryAction: () -> Unit,
  ) {
    when (e) {
      is CloudflareChallengeException -> {
        if (autoOpenedSourcesThisCycle.add(e.source)) {
          openCloudflareSolver(e.source, onSolvedRetry = retryAction)
        }
      }
      is ExHentaiAuthRequiredException -> {
        if (autoOpenedSourcesThisCycle.add(GallerySource.EXHENTAI)) {
          openExHentaiLogin()
        }
      }
      is HttpException -> {
        if ((e.code() == 403 || e.code() == 503) && autoOpenedSourcesThisCycle.add(source)) {
          openCloudflareSolver(source, onSolvedRetry = retryAction)
        }
      }
    }
  }

  // --- Advanced Tag Search ---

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
  }

  fun toggleTagChipExclusion(chip: TagFilterChip) {
    _searchState.update { state ->
      state.copy(
        tagChips = state.tagChips.map {
          if (it.type == chip.type && it.name == chip.name) it.copy(excluded = !it.excluded) else it
        }
      )
    }
  }

  fun removeTagChip(chip: TagFilterChip) {
    _searchState.update { state ->
      state.copy(tagChips = state.tagChips.filterNot { it.type == chip.type && it.name == chip.name })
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

  fun setSearchSort(sortOrder: SortOrder) {
    _searchState.update { it.copy(sortOrder = sortOrder) }
    if (_searchState.value.hasSearched) {
      executeSearch(reset = true)
    }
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

    val updated = _searchState.value
    val activeSource = preferences.value.activeSource
    if (updated.hasSearched && updated.buildCompositeQuery(activeSource).isNotBlank()) {
      executeSearch(reset = true)
    }
  }

  fun clearSearchBuilder() {
    _selectedSearchNamespace.value = SearchNamespaceTab.ALL
    _searchState.update { SearchUiState(sortOrder = it.sortOrder) }
  }

  fun applyRawQueryAndSearch(query: String, sortOrder: SortOrder = _searchState.value.sortOrder) {
    val parsed = parseSearchQueryToChips(query)
    _searchState.update {
      it.copy(
        textQuery = parsed.remainingText,
        tagChips = parsed.chips,
        minPages = parsed.minPages,
        maxPages = parsed.maxPages,
        sortOrder = sortOrder,
      )
    }
    executeSearch(reset = true)
  }

  fun searchForTag(tag: GalleryTag, source: GallerySource? = null, excluded: Boolean = false) {
    if (source != null && source != preferences.value.activeSource) {
      viewModelScope.launch { preferencesRepository.setActiveSource(source) }
    }
    _searchState.update {
      SearchUiState(
        tagChips = listOf(TagFilterChip(tag.type, tag.name.trim().lowercase(), excluded)),
        sortOrder = it.sortOrder,
      )
    }
    executeSearch(reset = true, overrideSource = source)
  }

  fun addTagToCurrentSearch(tag: GalleryTag, source: GallerySource? = null, excluded: Boolean = false) {
    val currentSource = preferences.value.activeSource
    val targetSource = source ?: currentSource
    val switchedTaxonomy = TagTaxonomyBucket.forSource(currentSource) !=
      TagTaxonomyBucket.forSource(targetSource)
    if (source != null && source != currentSource) {
      viewModelScope.launch { preferencesRepository.setActiveSource(source) }
    }
    val clean = tag.name.trim().lowercase()
    if (clean.isEmpty()) return
    var shouldReRun = false
    _searchState.update { state ->
      val baseChips = if (switchedTaxonomy) emptyList() else state.tagChips
      val baseText = if (switchedTaxonomy) "" else state.textQuery
      val withoutExisting = baseChips.filterNot {
        it.type == tag.type && it.name.equals(clean, ignoreCase = true)
      }
      shouldReRun = state.hasSearched && !switchedTaxonomy
      state.copy(
        textQuery = baseText,
        tagChips = withoutExisting + TagFilterChip(tag.type, clean, excluded = excluded),
      )
    }
    if (shouldReRun) {
      executeSearch(reset = true, overrideSource = targetSource)
    }
  }

  fun executeSearch(reset: Boolean = true, overrideSource: GallerySource? = null) {
    if (reset) {
      promoteExactTypedMultiWordTagIfApplicable()
    }
    val state = _searchState.value
    val activeSource = overrideSource ?: preferences.value.activeSource
    val composite = state.buildCompositeQuery(activeSource)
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
        repository.recordSearch(activeSource, composite, state.sortOrder)
      }
      try {
        val result = repository.searchGalleries(
          source = activeSource,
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
        _searchState.update {
          it.copy(
            isLoading = false,
            isLoadingMore = false,
            errorMessage = friendlyError(e),
            isCloudflareOrNetworkBlock = isCloudflareOrNetworkError(e),
          )
        }
        maybeAutoLaunchWebView(e, activeSource) {
          executeSearch(reset = reset, overrideSource = activeSource)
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

  fun saveCurrentSearchAsPreset(label: String) {
    val activeSource = preferences.value.activeSource
    val composite = _searchState.value.buildCompositeQuery(activeSource)
    if (composite.isBlank()) return
    viewModelScope.launch {
      repository.saveSearchPreset(activeSource, label, composite, _searchState.value.sortOrder)
    }
  }

  fun deleteSearchHistoryItem(entryKey: String) {
    viewModelScope.launch { repository.deleteSearchEntry(entryKey) }
  }

  fun clearRecentSearches() {
    val activeSource = preferences.value.activeSource
    viewModelScope.launch { repository.clearRecentSearches(activeSource) }
  }

  // --- Gallery Actions ---

  fun toggleFavorite(gallery: Gallery, showFeedback: Boolean = false) {
    viewModelScope.launch {
      val nowFavorite = repository.toggleFavorite(gallery)
      if (showFeedback) {
        _sessionToastMessage.value = if (nowFavorite) {
          "Added to Favorites"
        } else {
          "Removed from Favorites"
        }
      }
    }
  }

  fun downloadGallery(gallery: Gallery, showFeedback: Boolean = false) {
    val existing = activeDownloads.value[gallery.storageKey]
    if (existing != null &&
      (existing.status == DownloadStatus.QUEUED || existing.status == DownloadStatus.DOWNLOADING)
    ) {
      if (showFeedback) {
        _sessionToastMessage.value = "Download already in progress"
      }
      return
    }
    if (downloadedKeys.value.contains(gallery.storageKey) || gallery.isDownloaded) {
      if (showFeedback) {
        _sessionToastMessage.value = "Already downloaded offline"
      }
      return
    }
    if (showFeedback) {
      _sessionToastMessage.value = "Downloading \"${gallery.displayTitle.take(36)}\"…"
    }
    viewModelScope.launch {
      val fullGallery = if (gallery.pages.isEmpty()) {
        runCatching { repository.getGalleryDetail(gallery.storageKey) }.getOrDefault(gallery)
      } else {
        gallery
      }
      repository.startDownload(fullGallery, preferences.value)
    }
  }

  fun downloadGalleriesBatch(galleries: List<Gallery>) {
    if (galleries.isEmpty()) return
    val alreadyDownloaded = downloadedKeys.value
    val active = activeDownloads.value
    val pending = galleries.filter { g ->
      val progress = active[g.storageKey]
      val inFlight = progress != null &&
        (progress.status == DownloadStatus.QUEUED || progress.status == DownloadStatus.DOWNLOADING)
      !alreadyDownloaded.contains(g.storageKey) && !g.isDownloaded && !inFlight
    }
    if (pending.isEmpty()) {
      _sessionToastMessage.value = if (galleries.size == 1) {
        "Selected gallery is already downloaded"
      } else {
        "All selected galleries are already downloaded"
      }
      return
    }
    _sessionToastMessage.value = if (pending.size == 1) {
      "Downloading 1 gallery for offline reading…"
    } else {
      "Queued ${pending.size} galleries for offline download…"
    }
    val currentPrefs = preferences.value
    viewModelScope.launch {
      pending.forEach { gallery ->
        val fullGallery = if (gallery.pages.isEmpty()) {
          runCatching { repository.getGalleryDetail(gallery.storageKey) }.getOrDefault(gallery)
        } else {
          gallery
        }
        repository.startDownload(fullGallery, currentPrefs)
      }
    }
  }

  fun unfavoriteGalleriesBatch(galleries: List<Gallery>) {
    if (galleries.isEmpty()) return
    viewModelScope.launch {
      galleries.forEach { gallery ->
        repository.setFavorite(gallery, favorite = false)
      }
      _sessionToastMessage.value = if (galleries.size == 1) {
        "Removed 1 gallery from Favorites"
      } else {
        "Removed ${galleries.size} galleries from Favorites"
      }
    }
  }

  fun cancelDownload(storageKey: String) {
    repository.cancelDownload(storageKey)
  }

  fun deleteDownload(storageKey: String) {
    viewModelScope.launch { repository.deleteDownload(storageKey) }
  }

  fun deleteAllDownloads() {
    viewModelScope.launch { repository.deleteAllDownloads() }
  }

  fun clearHistory() {
    viewModelScope.launch { repository.clearHistory() }
  }

  // --- Settings Actions ---

  fun setThemeMode(mode: ThemeMode) = viewModelScope.launch {
    preferencesRepository.setThemeMode(mode)
  }

  fun setPureBlack(enabled: Boolean) = viewModelScope.launch {
    preferencesRepository.setPureBlack(enabled)
  }

  fun setDynamicColor(enabled: Boolean) = viewModelScope.launch {
    preferencesRepository.setDynamicColor(enabled)
  }

  fun setGridDensity(density: GridDensity) = viewModelScope.launch {
    preferencesRepository.setGridDensity(density)
  }

  fun setPrivacyBlur(enabled: Boolean) = viewModelScope.launch {
    preferencesRepository.setPrivacyBlur(enabled)
  }

  fun setDefaultReadingMode(mode: ReadingMode) = viewModelScope.launch {
    preferencesRepository.setDefaultReadingMode(mode)
  }

  fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch {
    preferencesRepository.setKeepScreenOn(enabled)
  }

  fun setPreferredLanguage(language: String) = viewModelScope.launch {
    preferencesRepository.setPreferredLanguage(language)
    _exploreState.update { it.copy(languageFilter = language) }
    loadExplore(reset = true, refreshing = false)
  }

  fun setHapticStrength(strength: Int) = viewModelScope.launch {
    preferencesRepository.setHapticStrength(strength)
  }

  fun setAutoTranslateNonEnglish(enabled: Boolean) = viewModelScope.launch {
    preferencesRepository.setAutoTranslateNonEnglish(enabled)
  }

  fun setTranslationEngineMode(mode: com.example.data.ai.TranslationEngineMode) = viewModelScope.launch {
    preferencesRepository.setTranslationEngineMode(mode)
  }

  fun refreshDownloadedTranslationModels() = viewModelScope.launch(Dispatchers.IO) {
    _downloadedTranslationModels.value = mangaPageTranslator.getDownloadedLanguageCodes()
  }

  fun downloadTranslationModel(languageCode: String) = viewModelScope.launch(Dispatchers.IO) {
    if (languageCode in _downloadingTranslationModels.value) return@launch
    _downloadingTranslationModels.update { it + languageCode }
    val ok = mangaPageTranslator.downloadLanguageModel(languageCode)
    _downloadedTranslationModels.value = mangaPageTranslator.getDownloadedLanguageCodes()
    _downloadingTranslationModels.update { it - languageCode }
    _sessionToastMessage.value = if (ok) {
      "Downloaded ${MangaPageTranslator.displayNameForCode(languageCode)} offline translation model"
    } else {
      "Failed to download ${MangaPageTranslator.displayNameForCode(languageCode)} model"
    }
  }

  fun deleteTranslationModel(languageCode: String) = viewModelScope.launch(Dispatchers.IO) {
    val ok = mangaPageTranslator.deleteLanguageModel(languageCode)
    _downloadedTranslationModels.value = mangaPageTranslator.getDownloadedLanguageCodes()
    if (ok) {
      _sessionToastMessage.value =
        "Removed ${MangaPageTranslator.displayNameForCode(languageCode)} offline model"
    }
  }

  fun addBlacklistedTag(tag: String) = viewModelScope.launch {
    preferencesRepository.addBlacklistedTag(tag)
    refreshAfterBlacklistChange()
  }

  fun removeBlacklistedTag(tag: String) = viewModelScope.launch {
    preferencesRepository.removeBlacklistedTag(tag)
    refreshAfterBlacklistChange()
  }

  fun clearBlacklistedTags() = viewModelScope.launch {
    preferencesRepository.clearBlacklistedTags()
    refreshAfterBlacklistChange()
  }

  private fun refreshAfterBlacklistChange() {
    loadExplore(reset = true, refreshing = false)
    if (_searchState.value.hasSearched) {
      executeSearch(reset = true)
    }
  }

  fun updateNetworkConfig(
    apiBaseUrl: String,
    imageCdnHost: String,
    thumbCdnHost: String,
    userAgent: String,
    nhentaiCookie: String,
    ehentaiCookie: String,
  ) = viewModelScope.launch {
    preferencesRepository.updateNetworkConfig(
      apiBaseUrl = apiBaseUrl,
      imageCdnHost = imageCdnHost,
      thumbCdnHost = thumbCdnHost,
      userAgent = userAgent,
      nhentaiCookie = nhentaiCookie,
      ehentaiCookie = ehentaiCookie,
    )
    loadExplore(reset = true, refreshing = false)
  }

  fun clearImageCache(onDone: () -> Unit = {}) {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
      }
      onDone()
    }
  }

  private fun isCloudflareOrNetworkError(e: Exception): Boolean =
    when (e) {
      is CloudflareChallengeException, is ExHentaiAuthRequiredException -> true
      is HttpException -> e.code() == 403 || e.code() == 503 || e.code() == 429
      is IOException -> true
      else -> false
    }

  private fun friendlyError(e: Exception): String =
    when (e) {
      is CloudflareChallengeException -> e.message ?: "Cloudflare verification required."
      is ExHentaiAuthRequiredException -> e.message ?: "ExHentai requires an eligible E-Hentai account."
      is HttpException -> when (e.code()) {
        403 -> "HTTP 403 — Cloudflare challenge detected. Tap Verify in WebView to capture the clearance cookie automatically."
        404 -> "Gallery or endpoint not found (HTTP 404)."
        429 -> "Rate limited (HTTP 429). Please wait a moment and retry."
        503 -> "Service unavailable (HTTP 503). Site may be under Cloudflare protection."
        else -> "Server returned HTTP ${e.code()}."
      }
      is IOException -> "Network unavailable (${e.localizedMessage ?: "offline"}). Downloaded galleries remain available offline."
      else -> e.localizedMessage ?: "Unexpected error loading galleries."
    }

  class Factory(
    private val repository: GalleryRepository,
    private val preferencesRepository: PreferencesRepository,
    private val networkClientFactory: NetworkClientFactory,
    private val imageLoader: ImageLoader,
    private val mangaPageTranslator: MangaPageTranslator,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      MainViewModel(
        repository = repository,
        preferencesRepository = preferencesRepository,
        networkClientFactory = networkClientFactory,
        imageLoader = imageLoader,
        mangaPageTranslator = mangaPageTranslator,
      ) as T
  }
}
