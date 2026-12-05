package com.example.data.repository

import com.example.data.download.OfflineDownloadManager
import com.example.data.local.GalleryDao
import com.example.data.local.GalleryEntityMapper
import com.example.data.local.SearchHistoryDao
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.SiteTagIndexStore
import com.example.data.local.TagDictionary
import com.example.data.remote.source.SourceProvider
import com.example.model.CategoryFilter
import com.example.model.DownloadProgress
import com.example.model.Gallery
import com.example.model.GalleryPageResult
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.SiteTagIndexStats
import com.example.model.SortOrder
import com.example.model.TagTaxonomyBucket
import com.example.model.UserPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class GalleryRepository(
  private val providerFor: (GallerySource) -> SourceProvider,
  private val galleryDao: GalleryDao,
  private val searchHistoryDao: SearchHistoryDao,
  private val mapper: GalleryEntityMapper,
  private val downloadManager: OfflineDownloadManager,
  private val tagIndexStore: SiteTagIndexStore,
) {
  companion object {
    private const val TAG_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val FAILED_COUNT_COOLDOWN_MS = 45_000L
  }

  // In-memory token & metadata cache so E-Hentai tokens survive navigation from feed to detail without extra DB writes
  private val ephemeralCache = ConcurrentHashMap<String, Gallery>()

  // Strictly isolated per-website complete tag indexes (nhentai, E-Hentai/ExHentai, Hitomi.la)
  private val tagFrequencyByBucket: Map<TagTaxonomyBucket, ConcurrentHashMap<String, GalleryTag>> =
    TagTaxonomyBucket.entries.associateWith { ConcurrentHashMap<String, GalleryTag>() }
  private val catalogOrderByBucket: Map<TagTaxonomyBucket, ConcurrentHashMap<String, Int>> =
    TagTaxonomyBucket.entries.associateWith { ConcurrentHashMap<String, Int>() }
  private val globalTotalByBucket = ConcurrentHashMap<TagTaxonomyBucket, Int>()
  private val lastSyncedAtByBucket = ConcurrentHashMap<TagTaxonomyBucket, Long>()
  private val syncingBuckets = ConcurrentHashMap.newKeySet<TagTaxonomyBucket>()
  private val searchingRemoteBuckets = ConcurrentHashMap.newKeySet<TagTaxonomyBucket>()
  private val bootRefreshedBuckets = ConcurrentHashMap.newKeySet<TagTaxonomyBucket>()

  // Dedicated non-cancelling scope + per-site concurrency limiters so self-updates to observedTags
  // NEVER cancel in-flight global count HTTP requests or permanently drop tag counts!
  private val countResolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val inFlightCountKeys = ConcurrentHashMap.newKeySet<String>()
  private val failedCountCooldownByKey = ConcurrentHashMap<String, Long>()
  private val countSemaphoresByBucket: Map<TagTaxonomyBucket, Semaphore> = mapOf(
    TagTaxonomyBucket.HITOMI to Semaphore(permits = 6),
    TagTaxonomyBucket.NHENTAI to Semaphore(permits = 4),
    TagTaxonomyBucket.EHENTAI to Semaphore(permits = 2),
  )
  private val pendingPersistCounters: Map<TagTaxonomyBucket, AtomicInteger> =
    TagTaxonomyBucket.entries.associateWith { AtomicInteger(0) }
  private val pendingPublishBuckets = ConcurrentHashMap.newKeySet<TagTaxonomyBucket>()
  private val publishTrigger = MutableSharedFlow<Unit>(
    extraBufferCapacity = 1,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  init {
    @OptIn(FlowPreview::class)
    countResolverScope.launch {
      publishTrigger
        .debounce(200L)
        .collect {
          val dirty = pendingPublishBuckets.toSet()
          if (dirty.isNotEmpty()) {
            pendingPublishBuckets.removeAll(dirty)
            publishBuckets(dirty)
          }
        }
    }
  }

  private fun schedulePublish(bucket: TagTaxonomyBucket) {
    pendingPublishBuckets.add(bucket)
    publishTrigger.tryEmit(Unit)
  }

  private val _observedTagsByBucket = MutableStateFlow<Map<TagTaxonomyBucket, List<GalleryTag>>>(emptyMap())
  val observedTagsByBucket: StateFlow<Map<TagTaxonomyBucket, List<GalleryTag>>> = _observedTagsByBucket.asStateFlow()

  private val _siteTagStatsByBucket = MutableStateFlow(
    TagTaxonomyBucket.entries.associateWith { SiteTagIndexStats(bucket = it) }
  )
  val siteTagStatsByBucket: StateFlow<Map<TagTaxonomyBucket, SiteTagIndexStats>> = _siteTagStatsByBucket.asStateFlow()

  val activeDownloads: StateFlow<Map<String, DownloadProgress>> = downloadManager.downloads

  val favorites: Flow<List<Gallery>> =
    galleryDao.observeFavorites().map { list -> list.map(mapper::toDomain) }

  val downloads: Flow<List<Gallery>> =
    galleryDao.observeDownloads().map { list -> list.map(mapper::toDomain) }

  val history: Flow<List<Gallery>> =
    galleryDao.observeHistory().map { list -> list.map(mapper::toDomain) }

  val mostRecentlyRead: Flow<Gallery?> =
    galleryDao.observeMostRecentlyRead().map { entity -> entity?.let(mapper::toDomain) }

  val favoriteKeys: Flow<Set<String>> =
    galleryDao.observeFavoriteKeys().map { it.toSet() }

  val downloadedKeys: Flow<Set<String>> =
    galleryDao.observeDownloadedKeys().map { it.toSet() }

  val totalDownloadBytes: Flow<Long> = galleryDao.observeTotalDownloadBytes()

  fun observeRecentSearches(source: GallerySource): Flow<List<SearchHistoryEntity>> =
    searchHistoryDao.observeRecentSearches(source.key)

  fun observeSavedPresets(source: GallerySource): Flow<List<SearchHistoryEntity>> =
    searchHistoryDao.observeSavedPresets(source.key)

  fun observeGallery(storageKey: String): Flow<Gallery?> =
    galleryDao.observeByStorageKey(storageKey).map { it?.let(mapper::toDomain) }

  suspend fun hydrateTagIndexFromLocalDb() = withContext(Dispatchers.IO) {
    tagIndexStore.purgeLegacyCaches()

    // 1. Decompress bundled descriptions + all 3 per-site catalogs + persisted v3 caches in parallel
    val (descriptions, perBucketData) = coroutineScope {
      val descDeferred = async { tagIndexStore.loadBundledDescriptions() }
      val bucketDeferreds = TagTaxonomyBucket.entries.map { bucket ->
        async {
          val bundled = tagIndexStore.loadBundledAsset(bucket)
          val cached = tagIndexStore.load(bucket)
          Triple(bucket, bundled, cached)
        }
      }
      descDeferred.await() to bucketDeferreds.awaitAll()
    }

    if (descriptions.isNotEmpty()) {
      TagDictionary.installDescriptions(descriptions)
    }

    val dirtyBuckets = mutableSetOf<TagTaxonomyBucket>()
    for ((bucket, bundled, cached) in perBucketData) {
      val map = tagFrequencyByBucket[bucket] ?: continue
      val orderMap = catalogOrderByBucket[bucket]

      if (bundled != null) {
        if (orderMap != null) {
          bundled.tags.forEachIndexed { idx, tag ->
            val key = "${tag.type.apiType}:${tag.name.trim().lowercase()}"
            orderMap.putIfAbsent(key, idx)
          }
        }
        if (mergeTagsIntoMap(map, bundled.tags)) {
          dirtyBuckets.add(bucket)
        }
        if (bundled.globalTotalTagCount > 0) {
          globalTotalByBucket.merge(bucket, bundled.globalTotalTagCount, ::maxOf)
        }
      }

      if (cached != null) {
        if (mergeTagsIntoMap(map, cached.tags, allowCountOverwrite = true)) {
          dirtyBuckets.add(bucket)
        }
        if (cached.globalTotalTagCount > 0) {
          globalTotalByBucket.merge(bucket, cached.globalTotalTagCount, ::maxOf)
        }
        lastSyncedAtByBucket[bucket] = cached.syncedAtMs
      }
    }
    if (dirtyBuckets.isNotEmpty()) {
      publishBuckets(dirtyBuckets)
    }

    // 2. Also harvest any tags from Room-cached galleries strictly into their source bucket
    runCatching {
      val stored = galleryDao.getRecentGalleriesForTagIndex().map(mapper::toDomain)
      harvestTags(stored)
    }
  }

  /**
   * Syncs the complete remote tag catalog for [source] with exact global counts and persists to disk.
   * Safe to call repeatedly; skips if already synced recently unless [force] is true.
   */
  suspend fun warmUpSiteTags(source: GallerySource, force: Boolean = false) = withContext(Dispatchers.IO) {
    val bucket = TagTaxonomyBucket.forSource(source)
    val map = tagFrequencyByBucket[bucket]
    val existingCount = map?.size ?: 0
    if (force) {
      val prefix = "${bucket.key}:"
      failedCountCooldownByKey.keys.removeAll { it.startsWith(prefix) }
      bootRefreshedBuckets.remove(bucket)
    }
    if (!force && bootRefreshedBuckets.contains(bucket) && existingCount >= 500) {
      publishStats(bucket)
      return@withContext
    }
    if (!syncingBuckets.add(bucket)) return@withContext
    publishStats(bucket)

    var batchCounter = 0
    var receivedAny = false
    try {
      providerFor(source).syncFullTagCatalog(source) { batch ->
        val targetMap = tagFrequencyByBucket[bucket] ?: return@syncFullTagCatalog
        if (batch.estimatedSiteTotalTags > 0) {
          globalTotalByBucket.merge(bucket, batch.estimatedSiteTotalTags, ::maxOf)
        }
        val changed = mergeTagsIntoMap(targetMap, batch.tags, allowCountOverwrite = true)
        if (batch.tags.isNotEmpty()) receivedAny = true
        batchCounter++
        if (changed || batch.estimatedSiteTotalTags > 0) {
          schedulePublish(bucket)
        }
        if (batchCounter % 3 == 0) {
          persistBucket(bucket)
        }
      }
      if (receivedAny) {
        bootRefreshedBuckets.add(bucket)
        lastSyncedAtByBucket[bucket] = System.currentTimeMillis()
        persistBucket(bucket)
        if (bucket == TagTaxonomyBucket.EHENTAI) {
          val topCounted = tagFrequencyByBucket[bucket]?.values
            ?.filter { it.count > 0 }
            ?.sortedByDescending { it.count }
            ?.take(40)
            .orEmpty()
          if (topCounted.isNotEmpty()) {
            enqueueMissingGlobalCounts(source, topCounted, forceRefresh = true)
          }
        }
      }
    } finally {
      syncingBuckets.remove(bucket)
      publishStats(bucket)
    }
  }

  /**
   * Performs live remote tag lookup against [source] on user typing so EVERY tag on the site
   * (even obscure artists, characters, or newly added tags) is immediately available with its global count.
   */
  suspend fun searchRemoteTags(
    source: GallerySource,
    query: String,
    namespaceFilterKey: String? = null,
  ) = withContext(Dispatchers.IO) {
    val bucket = TagTaxonomyBucket.forSource(source)
    searchingRemoteBuckets.add(bucket)
    publishStats(bucket)
    try {
      val fetched = runCatching {
        providerFor(source).searchRemoteTags(source, query, namespaceFilterKey)
      }.getOrDefault(emptyList())
      if (fetched.isNotEmpty()) {
        val map = tagFrequencyByBucket[bucket] ?: return@withContext
        if (mergeTagsIntoMap(map, fetched, allowCountOverwrite = true)) {
          publishBuckets(setOf(bucket))
          persistBucket(bucket)
        }
        // Immediately queue global count lookup for any remote hits that arrived with count == 0 (e.g. E-Hentai tagsuggest)
        val uncounted = fetched.filter { it.count == 0 }
        if (uncounted.isNotEmpty()) {
          enqueueMissingGlobalCounts(source, uncounted)
        }
      }
    } finally {
      searchingRemoteBuckets.remove(bucket)
      publishStats(bucket)
    }
  }

  /**
   * Non-cancelling concurrent global count resolver for visible suggestions, discovery cards,
   * and gallery detail tags. Deduplicates in-flight lookups, respects per-site concurrency/pacing,
   * updates the live index as counts arrive, and persists resolved counts to disk.
   */
  fun enqueueMissingGlobalCounts(
    source: GallerySource,
    tags: List<GalleryTag>,
    forceRefresh: Boolean = false,
  ) {
    if (tags.isEmpty()) return
    val bucket = TagTaxonomyBucket.forSource(source)
    val map = tagFrequencyByBucket[bucket] ?: return
    val provider = providerFor(source)
    val semaphore = countSemaphoresByBucket[bucket] ?: Semaphore(permits = 3)
    val spacingMs = when (bucket) {
      TagTaxonomyBucket.EHENTAI -> 240L
      TagTaxonomyBucket.NHENTAI -> 40L
      TagTaxonomyBucket.HITOMI -> 0L
    }
    val now = System.currentTimeMillis()
    val persistCounter = pendingPersistCounters[bucket]

    for (tag in tags) {
      val cleanName = tag.name.trim()
      if (cleanName.isBlank()) continue
      val key = "${tag.type.apiType}:${cleanName.lowercase()}"
      val existing = map[key]
      if (!forceRefresh && (existing?.count ?: 0) > 0) continue

      val attemptKey = "${bucket.key}:$key"
      val failedUntil = failedCountCooldownByKey[attemptKey]
      if (failedUntil != null && now < failedUntil) continue
      if (!inFlightCountKeys.add(attemptKey)) continue

      countResolverScope.launch {
        try {
          semaphore.withPermit {
            // Re-check in case another sync/search populated the count while queued
            if (!forceRefresh && (map[key]?.count ?: 0) > 0) return@withPermit
            val liveCount = try {
              provider.fetchTagGlobalCount(source, tag)
            } catch (ce: CancellationException) {
              throw ce
            } catch (_: Exception) {
              0
            }
            if (liveCount > 0) {
              failedCountCooldownByKey.remove(attemptKey)
              val prev = map[key]
              val nextCount = if (forceRefresh) liveCount else maxOf(prev?.count ?: 0, liveCount)
              map[key] = (prev ?: tag).copy(name = cleanName, count = nextCount)
              schedulePublish(bucket)
              val updates = persistCounter?.incrementAndGet() ?: 1
              if (updates % 4 == 0 || inFlightCountKeys.size <= 1) {
                persistBucket(bucket)
              }
            } else {
              failedCountCooldownByKey[attemptKey] = System.currentTimeMillis() + FAILED_COUNT_COOLDOWN_MS
            }
            if (spacingMs > 0L) delay(spacingMs)
          }
        } finally {
          inFlightCountKeys.remove(attemptKey)
          if (inFlightCountKeys.none { it.startsWith("${bucket.key}:") } && (persistCounter?.getAndSet(0) ?: 0) > 0) {
            runCatching { persistBucket(bucket) }
          }
        }
      }
    }
  }

  suspend fun resolveMissingGlobalCounts(
    source: GallerySource,
    tags: List<GalleryTag>,
  ) {
    enqueueMissingGlobalCounts(source, tags)
  }

  fun clearFailedCountCooldowns(source: GallerySource) {
    val prefix = "${TagTaxonomyBucket.forSource(source).key}:"
    failedCountCooldownByKey.keys.removeAll { it.startsWith(prefix) }
  }

  private suspend fun persistBucket(bucket: TagTaxonomyBucket) {
    val map = tagFrequencyByBucket[bucket] ?: return
    val total = maxOf(globalTotalByBucket[bucket] ?: 0, map.size)
    tagIndexStore.save(
      bucket = bucket,
      globalTotalTagCount = total,
      syncedAtMs = lastSyncedAtByBucket[bucket] ?: System.currentTimeMillis(),
      tags = map.values,
    )
  }

  private fun harvestTags(galleries: List<Gallery>) {
    if (galleries.isEmpty()) return
    val grouped = galleries.groupBy { TagTaxonomyBucket.forSource(it.source) }
    val dirtyBuckets = mutableSetOf<TagTaxonomyBucket>()
    for ((bucket, items) in grouped) {
      val map = tagFrequencyByBucket[bucket] ?: continue
      for (gallery in items) {
        if (mergeTagsIntoMap(map, gallery.tags)) {
          dirtyBuckets.add(bucket)
        }
      }
    }
    if (dirtyBuckets.isNotEmpty()) {
      publishBuckets(dirtyBuckets)
    }
  }

  private fun mergeTagsIntoMap(
    map: ConcurrentHashMap<String, GalleryTag>,
    tags: List<GalleryTag>,
    allowCountOverwrite: Boolean = false,
  ): Boolean {
    var changed = false
    for (tag in tags) {
      val cleanName = tag.name.trim()
      if (cleanName.isBlank()) continue
      val key = "${tag.type.apiType}:${cleanName.lowercase()}"
      val existing = map[key]
      val nextCount = when {
        allowCountOverwrite && tag.count > 0 -> tag.count
        else -> maxOf(existing?.count ?: 0, tag.count.coerceAtLeast(0))
      }
      if (existing == null || existing.count != nextCount) {
        map[key] = tag.copy(name = cleanName, count = nextCount)
        changed = true
      }
    }
    return changed
  }

  private fun publishBuckets(dirtyBuckets: Set<TagTaxonomyBucket>) {
    val nextTags = _observedTagsByBucket.value.toMutableMap()
    val nextStats = _siteTagStatsByBucket.value.toMutableMap()
    for (bucket in dirtyBuckets) {
      val map = tagFrequencyByBucket[bucket] ?: continue
      val orderMap = catalogOrderByBucket[bucket]
      nextTags[bucket] = map.values
        .sortedWith(
          compareByDescending<GalleryTag> { it.count }
            .thenBy { orderMap?.get("${it.type.apiType}:${it.name.lowercase()}") ?: Int.MAX_VALUE }
            .thenBy { it.name }
        )
      nextStats[bucket] = buildStats(bucket, map.size)
    }
    _observedTagsByBucket.value = nextTags
    _siteTagStatsByBucket.value = nextStats
  }

  private fun publishStats(bucket: TagTaxonomyBucket) {
    val mapSize = tagFrequencyByBucket[bucket]?.size ?: 0
    val nextStats = _siteTagStatsByBucket.value.toMutableMap()
    nextStats[bucket] = buildStats(bucket, mapSize)
    _siteTagStatsByBucket.value = nextStats
  }

  private fun buildStats(bucket: TagTaxonomyBucket, indexedSize: Int): SiteTagIndexStats =
    SiteTagIndexStats(
      bucket = bucket,
      indexedTagCount = indexedSize,
      globalTotalTagCount = maxOf(globalTotalByBucket[bucket] ?: 0, indexedSize),
      isSyncing = syncingBuckets.contains(bucket),
      isSearchingRemote = searchingRemoteBuckets.contains(bucket),
    )

  suspend fun getExploreGalleries(
    source: GallerySource,
    page: Int,
    sortOrder: SortOrder,
    languageFilter: String,
    categoryFilters: Set<CategoryFilter> = emptySet(),
    blacklistedTags: List<String>,
  ): GalleryPageResult {
    val result = providerFor(source).getExplore(
      source = source,
      page = page,
      sortOrder = sortOrder,
      languageFilter = languageFilter,
      categoryFilters = categoryFilters,
      blacklistedTags = blacklistedTags,
    )
    val enriched = enrichWithLocalState(result.galleries)
    enriched.forEach { ephemeralCache[it.storageKey] = it }
    harvestTags(enriched)
    if (source == GallerySource.NHENTAI &&
      !bootRefreshedBuckets.contains(TagTaxonomyBucket.NHENTAI) &&
      !syncingBuckets.contains(TagTaxonomyBucket.NHENTAI)
    ) {
      countResolverScope.launch { warmUpSiteTags(GallerySource.NHENTAI) }
    }
    return result.copy(galleries = enriched)
  }

  suspend fun searchGalleries(
    source: GallerySource,
    rawQuery: String,
    page: Int,
    sortOrder: SortOrder,
    blacklistedTags: List<String>,
  ): GalleryPageResult {
    val result = providerFor(source).search(
      source = source,
      rawQuery = rawQuery,
      page = page,
      sortOrder = sortOrder,
      blacklistedTags = blacklistedTags,
    )
    val enriched = enrichWithLocalState(result.galleries)
    enriched.forEach { ephemeralCache[it.storageKey] = it }
    harvestTags(enriched)
    if (source == GallerySource.NHENTAI &&
      !bootRefreshedBuckets.contains(TagTaxonomyBucket.NHENTAI) &&
      !syncingBuckets.contains(TagTaxonomyBucket.NHENTAI)
    ) {
      countResolverScope.launch { warmUpSiteTags(GallerySource.NHENTAI) }
    }
    return result.copy(galleries = enriched)
  }

  suspend fun getGalleryDetail(storageKey: String): Gallery {
    val (source, id) = Gallery.parseStorageKey(storageKey)
    val local = galleryDao.getByStorageKey(storageKey)
    val cachedToken = local?.sourceToken?.ifBlank { null }
      ?: ephemeralCache[storageKey]?.sourceToken.orEmpty()

    return try {
      val remote = providerFor(source).getDetail(source, id, cachedToken)
      val merged = mapper.toEntity(remote, local)
      galleryDao.upsert(merged)
      val domain = mapper.toDomain(merged)
      ephemeralCache[storageKey] = domain
      harvestTags(listOf(domain))
      domain
    } catch (e: Exception) {
      if (local != null) {
        mapper.toDomain(local)
      } else {
        ephemeralCache[storageKey] ?: throw e
      }
    }
  }

  suspend fun getLocalGallery(storageKey: String): Gallery? =
    galleryDao.getByStorageKey(storageKey)?.let(mapper::toDomain) ?: ephemeralCache[storageKey]

  suspend fun getRelatedGalleries(storageKey: String): List<Gallery> {
    val (source, id) = Gallery.parseStorageKey(storageKey)
    return runCatching {
      val remote = providerFor(source).getRelated(source, id)
      val enriched = enrichWithLocalState(remote)
      enriched.forEach { ephemeralCache[it.storageKey] = it }
      harvestTags(enriched)
      enriched
    }.getOrDefault(emptyList())
  }

  suspend fun resolvePageModelAsync(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): Any {
    downloadManager.getLocalPageFile(gallery, pageIndexZeroBased)?.let { return it }
    return providerFor(gallery.source).resolvePageImageUrl(gallery, pageIndexZeroBased, imageHost)
  }

  fun resolveQuickPageModel(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): Any? {
    downloadManager.getLocalPageFile(gallery, pageIndexZeroBased)?.let { return it }
    val spec = gallery.pages.getOrNull(pageIndexZeroBased)
    if (gallery.source == GallerySource.NHENTAI) {
      return gallery.pageUrl(pageIndexZeroBased, imageHost)
    }
    if (spec != null && spec.directUrl.isNotBlank()) {
      return spec.directUrl
    }
    return null
  }

  suspend fun toggleFavorite(gallery: Gallery): Boolean {
    val existing = galleryDao.getByStorageKey(gallery.storageKey)
    val nextFavorite = !(existing?.isFavorite ?: gallery.isFavorite)
    val entity = mapper.toEntity(gallery, existing).copy(
      isFavorite = nextFavorite,
      favoritedAt = if (nextFavorite) System.currentTimeMillis() else 0L,
    )
    galleryDao.upsert(entity)
    return nextFavorite
  }

  suspend fun setFavorite(gallery: Gallery, favorite: Boolean) {
    val existing = galleryDao.getByStorageKey(gallery.storageKey)
    val entity = mapper.toEntity(gallery, existing).copy(
      isFavorite = favorite,
      favoritedAt = if (favorite) (existing?.favoritedAt?.takeIf { it > 0L } ?: System.currentTimeMillis()) else 0L,
    )
    galleryDao.upsert(entity)
  }

  suspend fun recordReadingProgress(gallery: Gallery, pageOneBased: Int) {
    val existing = galleryDao.getByStorageKey(gallery.storageKey)
    val now = System.currentTimeMillis()
    if (existing == null) {
      galleryDao.upsert(
        mapper.toEntity(gallery, null).copy(
          lastReadPage = pageOneBased,
          lastReadAt = now,
        )
      )
    } else {
      galleryDao.updateReadingProgress(gallery.storageKey, pageOneBased, now)
    }
  }

  fun startDownload(gallery: Gallery, prefs: UserPreferences) {
    downloadManager.enqueueDownload(
      gallery = gallery,
      imageHost = prefs.imageCdnHost,
      thumbHost = prefs.thumbCdnHost,
    )
  }

  fun cancelDownload(storageKey: String) {
    downloadManager.cancelDownload(storageKey)
  }

  suspend fun deleteDownload(storageKey: String) {
    downloadManager.deleteDownload(storageKey)
  }

  suspend fun deleteAllDownloads() {
    downloadManager.deleteAllDownloads()
  }

  suspend fun clearHistory() {
    galleryDao.clearAllHistory()
  }

  fun resolveCoverModel(gallery: Gallery, thumbHost: String): Any =
    downloadManager.getLocalCoverFile(gallery) ?: gallery.coverUrl(thumbHost)

  fun isPageAvailableOffline(gallery: Gallery, pageIndexZeroBased: Int): Boolean =
    downloadManager.getLocalPageFile(gallery, pageIndexZeroBased) != null

  fun getLocalPageFile(gallery: Gallery, pageIndexZeroBased: Int): File? =
    downloadManager.getLocalPageFile(gallery, pageIndexZeroBased)

  suspend fun recordSearch(source: GallerySource, query: String, sortOrder: SortOrder) {
    val clean = query.trim()
    if (clean.isEmpty()) return
    searchHistoryDao.upsert(
      SearchHistoryEntity(
        entryKey = SearchHistoryEntity.makeKey(source, clean),
        sourceKey = source.key,
        query = clean,
        label = clean,
        sortApiValue = sortOrder.apiValue,
        isSavedPreset = false,
        updatedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun saveSearchPreset(
    source: GallerySource,
    label: String,
    query: String,
    sortOrder: SortOrder,
  ) {
    val clean = query.trim()
    if (clean.isEmpty()) return
    searchHistoryDao.upsert(
      SearchHistoryEntity(
        entryKey = SearchHistoryEntity.makeKey(source, clean),
        sourceKey = source.key,
        query = clean,
        label = label.trim().ifEmpty { clean },
        sortApiValue = sortOrder.apiValue,
        isSavedPreset = true,
        updatedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteSearchEntry(entryKey: String) {
    searchHistoryDao.deleteByEntryKey(entryKey)
  }

  suspend fun clearRecentSearches(source: GallerySource) {
    searchHistoryDao.clearRecentSearches(source.key)
  }

  private suspend fun enrichWithLocalState(galleries: List<Gallery>): List<Gallery> {
    if (galleries.isEmpty()) return emptyList()
    val locals = galleryDao.getByStorageKeys(galleries.map { it.storageKey })
      .associateBy { it.storageKey }
    return galleries.map { item ->
      val local = locals[item.storageKey]
      if (local != null) {
        item.copy(
          isFavorite = local.isFavorite,
          isDownloaded = local.isDownloaded,
          downloadedPages = local.downloadedPages,
          downloadSizeBytes = local.downloadSizeBytes,
          lastReadPage = local.lastReadPage,
          lastReadAt = local.lastReadAt,
        )
      } else {
        item
      }
    }
  }
}
