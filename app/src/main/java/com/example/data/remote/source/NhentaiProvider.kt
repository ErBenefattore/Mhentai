package com.example.data.remote.source

import com.example.data.remote.CloudflareChallengeException
import com.example.data.remote.NetworkClientFactory
import com.example.data.remote.NhentaiApiService
import com.example.data.remote.mapImageExtension
import com.example.model.CategoryFilter
import com.example.model.Gallery
import com.example.model.GalleryImage
import com.example.model.GalleryPageResult
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.SortOrder
import com.example.model.TagCatalogBatch
import com.example.model.TagType
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Multi-tier nhentai.net source provider:
 * 1. Primary: nhentai API v2 (/api/v2/galleries, /api/v2/search, /api/v2/galleries/{id})
 * 2. Fallback: Legacy API v1 (/api/galleries/all, /api/galleries/search, /api/gallery/{id})
 * 3. Fallback: Direct HTML scraping (/?page=, /search/?q=, /g/{id}/ with window._gallery JSON)
 */
class NhentaiProvider(
  @Suppress("unused") private val apiService: NhentaiApiService,
  private val networkFactory: NetworkClientFactory,
) : SourceProvider {

  private fun baseUrl(): String =
    networkFactory.currentConfig().apiBaseUrl.trim().trimEnd('/').ifBlank { Gallery.DEFAULT_API_BASE_URL }

  override suspend fun getExplore(
    source: GallerySource,
    page: Int,
    sortOrder: SortOrder,
    languageFilter: String,
    categoryFilters: Set<CategoryFilter>,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val base = baseUrl()
    val queryTokens = mutableListOf<String>()
    if (languageFilter.isNotBlank()) {
      queryTokens.add("language:${languageFilter.lowercase()}")
    }
    val validNhentai = CategoryFilter.forSource(GallerySource.NHENTAI)
    val selectedValid = categoryFilters.filter { it in validNhentai }
    if (selectedValid.size == 1) {
      selectedValid.first().nhentaiQuery?.let { queryTokens.add(it) }
    } else if (selectedValid.size in 2 until validNhentai.size) {
      // Exclude unselected categories so nhentai returns galleries matching ANY selected category
      validNhentai.filterNot { it in selectedValid }.forEach { excluded ->
        excluded.nhentaiQuery?.let { queryTokens.add("-$it") }
      }
    }
    blacklistedTags.forEach { raw ->
      formatNhentaiBlacklistToken(raw)?.let { queryTokens.add(it) }
    }

    val isPureRecent = sortOrder == SortOrder.RECENT && queryTokens.isEmpty()
    val effectiveQuery = if (queryTokens.isEmpty()) "pages:>0" else queryTokens.joinToString(" ")
    val encodedQuery = URLEncoder.encode(effectiveQuery, "UTF-8")
    val sortParam = sortOrder.apiValue?.let { "&sort=$it" }.orEmpty()

    val v2Url = if (isPureRecent) {
      "$base/api/v2/galleries?page=$page"
    } else {
      "$base/api/v2/search?query=$encodedQuery&page=$page$sortParam"
    }
    val v1Url = if (isPureRecent) {
      "$base/api/galleries/all?page=$page"
    } else {
      "$base/api/galleries/search?query=$encodedQuery&page=$page$sortParam"
    }
    val htmlUrl = if (isPureRecent) {
      "$base/?page=$page"
    } else {
      "$base/search/?q=$encodedQuery&page=$page$sortParam"
    }

    fetchListingWithFallbacks(v2Url, v1Url, htmlUrl, page)
  }

  override suspend fun search(
    source: GallerySource,
    rawQuery: String,
    page: Int,
    sortOrder: SortOrder,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val base = baseUrl()
    val normalized = normalizeNhentaiQuery(rawQuery)
    val tokens = mutableListOf<String>()
    if (normalized.isNotEmpty()) {
      tokens.add(normalized)
    }
    blacklistedTags.forEach { raw ->
      val cleanBare = raw.trim().lowercase().substringAfter(':')
      val exclusionToken = formatNhentaiBlacklistToken(raw) ?: return@forEach
      val explicitlyIncluded = cleanBare.isNotBlank() &&
        Regex("""(?<!-)(?:tag:|artist:|parody:|character:|group:|language:)"?${Regex.escape(cleanBare)}"?""", RegexOption.IGNORE_CASE)
          .containsMatchIn(normalized)
      if (!explicitlyIncluded && !normalized.contains(exclusionToken, ignoreCase = true)) {
        tokens.add(exclusionToken)
      }
    }
    val effectiveQuery = tokens.joinToString(" ").ifBlank { "pages:>0" }
    val encodedQuery = URLEncoder.encode(effectiveQuery, "UTF-8")
    val sortParam = sortOrder.apiValue?.let { "&sort=$it" }.orEmpty()

    val v2Url = "$base/api/v2/search?query=$encodedQuery&page=$page$sortParam"
    val v1Url = "$base/api/galleries/search?query=$encodedQuery&page=$page$sortParam"
    val htmlUrl = "$base/search/?q=$encodedQuery&page=$page$sortParam"
    val directTagHtmlUrl = buildDirectTagListingUrl(base, effectiveQuery, page, sortOrder)

    fetchListingWithFallbacks(v2Url, v1Url, htmlUrl, page, directTagHtmlUrl)
  }

  private fun normalizeNhentaiQuery(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    // Convert cross-site namespaces (female:/male:/mixed:/other:/location:/cosplayer:/reclass:/temp:/series:) into nhentai namespaces
    val nsFixed = trimmed
      .replace(Regex("""(?<=^|\s)(-?)(?:female|male|mixed|other|location|cosplayer|reclass|temp):""", RegexOption.IGNORE_CASE), "$1tag:")
      .replace(Regex("""(?<=^|\s)(-?)series:""", RegexOption.IGNORE_CASE), "$1parody:")

    // Group unquoted multi-word values after an explicit namespace until the next namespace, operator, or -negation
    val nsBoundary = Regex(
      """(?<=^|\s)(-?(?:tag|artist|parody|character|group|language|category):)([^"\r\n]+?)(?=\s+(?:-?(?:tag|artist|parody|character|group|language|category|pages|uploaded):|-\S)|$)""",
      RegexOption.IGNORE_CASE,
    )
    val grouped = nsBoundary.replace(nsFixed) { match ->
      val prefix = match.groupValues[1]
      val rawVal = match.groupValues[2].trim().replace('_', ' ')
      if (rawVal.isEmpty()) {
        match.value
      } else {
        val needsQuotes = rawVal.any { it.isWhitespace() || it == '-' || it == '\'' || it == '/' || it == '+' || it == '&' }
        if (needsQuotes) "$prefix\"$rawVal\"" else "$prefix$rawVal"
      }
    }

    // Quote any remaining single-word tag values containing hyphens/apostrophes so nhentai doesn't parse '-' as negation
    return Regex("""(-?(?:tag|artist|parody|character|group|language|category):)([^"\s]+[-'/+&][^"\s]*)""", RegexOption.IGNORE_CASE)
      .replace(grouped) { m -> "${m.groupValues[1]}\"${m.groupValues[2]}\"" }
  }

  private fun formatNhentaiBlacklistToken(raw: String): String? {
    val clean = raw.trim().lowercase().removePrefix("-")
    if (clean.isEmpty()) return null
    val colon = clean.indexOf(':')
    val (ns, value) = if (colon > 0) {
      val rawNs = clean.substring(0, colon)
      val mappedNs = when (rawNs) {
        "artist", "parody", "character", "group", "language", "category" -> rawNs
        "series" -> "parody"
        else -> "tag"
      }
      mappedNs to clean.substring(colon + 1).trim().replace("\"", "")
    } else {
      "tag" to clean.replace("\"", "")
    }
    if (value.isBlank()) return null
    val needsQuotes = value.any { it.isWhitespace() || it == '-' || it == '\'' || it == '/' || it == '+' }
    val formatted = if (needsQuotes) "\"$value\"" else value
    return "-$ns:$formatted"
  }

  private fun buildDirectTagListingUrl(
    base: String,
    effectiveQuery: String,
    page: Int,
    sortOrder: SortOrder,
  ): String? {
    val singleMatch = Regex(
      """^(tag|artist|parody|character|group|language|category):(?:"([^"]+)"|([^\s"]+))$""",
      RegexOption.IGNORE_CASE,
    ).matchEntire(effectiveQuery.trim()) ?: return null
    val ns = singleMatch.groupValues[1].lowercase()
    val rawVal = singleMatch.groupValues[2].ifBlank { singleMatch.groupValues[3] }.trim().lowercase()
    val slug = rawVal.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
    if (slug.isBlank()) return null
    val suffix = when (sortOrder) {
      SortOrder.POPULAR_TODAY -> "popular-today"
      SortOrder.POPULAR_WEEK -> "popular-week"
      SortOrder.POPULAR_ALL -> "popular"
      SortOrder.RECENT -> ""
    }
    return if (suffix.isEmpty()) "$base/$ns/$slug/?page=$page" else "$base/$ns/$slug/$suffix?page=$page"
  }

  override suspend fun getDetail(
    source: GallerySource,
    galleryId: Long,
    existingToken: String,
  ): Gallery = withContext(Dispatchers.IO) {
    val base = baseUrl()
    var lastCloudflare: CloudflareChallengeException? = null
    var lastError: Exception? = null

    val jsonEndpoints = listOf(
      "$base/api/v2/galleries/$galleryId",
      "$base/api/gallery/$galleryId",
    )

    for (url in jsonEndpoints) {
      try {
        val raw = executeGet(url, expectJson = true)
        val obj = JSONObject(raw)
        if (!obj.has("error")) {
          return@withContext parseGalleryJson(obj)
        }
      } catch (cf: CloudflareChallengeException) {
        lastCloudflare = cf
      } catch (e: Exception) {
        lastError = e
      }
    }

    // Tier 3: HTML page fallback with embedded window._gallery JSON + DOM <section id="tags"> fallback
    try {
      val html = executeGet("$base/g/$galleryId/", expectJson = false)
      val embedded = extractWindowGalleryJson(html)
      val domTags = parseHtmlDetailTags(html)
      if (embedded != null) {
        val parsed = parseGalleryJson(embedded)
        return@withContext if (parsed.tags.size >= domTags.size) parsed else parsed.copy(tags = domTags)
      }
    } catch (cf: CloudflareChallengeException) {
      lastCloudflare = cf
    } catch (e: Exception) {
      lastError = e
    }

    throw lastCloudflare ?: lastError ?: IOException("Unable to load nhentai gallery #$galleryId")
  }

  private fun parseHtmlDetailTags(html: String): List<GalleryTag> {
    val tags = mutableListOf<GalleryTag>()
    val seen = hashSetOf<String>()
    val anchorRegex = Regex(
      """<a\b[^>]*href="/(tag|artist|parody|character|group|language|category)/([^"/]+)/?"[^>]*>([\s\S]*?)</a>""",
      setOf(RegexOption.IGNORE_CASE),
    )
    val nameSpanRegex = Regex(
      """<span\b[^>]*class="[^"]*\bname\b[^"]*"[^>]*>([\s\S]*?)</span>""",
      setOf(RegexOption.IGNORE_CASE),
    )
    val countSpanRegex = Regex(
      """<span\b[^>]*class="[^"]*\bcount\b[^"]*"[^>]*>([\s\S]*?)</span>""",
      setOf(RegexOption.IGNORE_CASE),
    )
    anchorRegex.findAll(html).forEach { match ->
      val ns = match.groupValues[1].lowercase()
      val slug = match.groupValues[2].trim()
      val inner = match.groupValues[3]
      val rawName = nameSpanRegex.find(inner)?.groupValues?.getOrNull(1)
        ?.replace(Regex("<[^>]+>"), "")
        ?.let { unescapeHtml(it).trim() }
        .orEmpty()
      val name = rawName.ifBlank {
        runCatching { java.net.URLDecoder.decode(slug, "UTF-8") }.getOrDefault(slug)
          .replace('-', ' ')
          .trim()
      }
      if (name.isBlank()) return@forEach
      val type = TagType.fromApi(ns)
      val key = "${type.apiType}:${name.lowercase()}"
      if (!seen.add(key)) return@forEach
      val rawCount = countSpanRegex.find(inner)?.groupValues?.getOrNull(1)
        ?.replace(Regex("<[^>]+>"), "")
        .orEmpty()
      val count = parseCompactCount(rawCount)
      tags.add(GalleryTag(id = key.hashCode(), type = type, name = name, count = count))
    }
    return tags
  }

  override suspend fun getRelated(
    source: GallerySource,
    galleryId: Long,
  ): List<Gallery> = withContext(Dispatchers.IO) {
    val base = baseUrl()
    val endpoints = listOf(
      "$base/api/v2/galleries/$galleryId/related",
      "$base/api/gallery/$galleryId/related",
    )
    for (url in endpoints) {
      val parsed = runCatching {
        val raw = executeGet(url, expectJson = true)
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("result") ?: obj.optJSONArray("galleries") ?: JSONArray()
        (0 until arr.length()).mapNotNull { idx ->
          arr.optJSONObject(idx)?.let { parseGalleryJson(it) }
        }
      }.getOrNull()
      if (!parsed.isNullOrEmpty()) return@withContext parsed
    }
    emptyList()
  }

  override suspend fun resolvePageImageUrl(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): String {
    val spec = gallery.pages.getOrNull(pageIndexZeroBased)
    if (spec != null && spec.directUrl.isNotBlank()) {
      return spec.directUrl
    }
    return gallery.pageUrl(pageIndexZeroBased, imageHost)
  }

  override suspend fun syncFullTagCatalog(
    source: GallerySource,
    onBatch: suspend (TagCatalogBatch) -> Unit,
  ) = withContext(Dispatchers.IO) {
    val base = baseUrl()
    val sections = listOf(
      Triple("languages", "$base/languages/popular", 1),
      Triple("categories", "$base/categories/", 1),
      Triple("tags", "$base/tags/popular", 500),
      Triple("parodies", "$base/parodies/popular", 500),
      Triple("artists", "$base/artists/popular", 500),
      Triple("characters", "$base/characters/popular", 500),
      Triple("groups", "$base/groups/popular", 500),
    )

    var estimatedSiteTotal = 0
    val sectionLastPages = mutableListOf<Triple<String, String, Int>>()

    // Pass 1: Fetch page 1 of every nhentai namespace to immediately compute global site tag count + top tags
    for ((sectionName, sectionUrl, maxPages) in sections) {
      val html = runCatching { executeGet(sectionUrl, expectJson = false) }.getOrNull()
        ?: if (sectionName == "tags") {
          runCatching { executeGet("$base/tags/", expectJson = false) }.getOrNull()
        } else null
      if (html.isNullOrBlank()) {
        if (sectionName == "tags") return@withContext
        continue
      }
      val tags = parseHtmlDetailTags(html)
      val lastPage = extractLastPage(html).coerceAtLeast(1)
      val perPageEstimate = tags.size.coerceAtLeast(if (sectionName == "languages") tags.size else 120)
      estimatedSiteTotal += if (lastPage == 1) tags.size else lastPage * perPageEstimate
      if (tags.isNotEmpty()) {
        onBatch(TagCatalogBatch(tags = tags, estimatedSiteTotalTags = estimatedSiteTotal))
      } else if (sectionName == "tags") {
        // Cloudflare is currently blocking HTML requests; stop early until user clears Cloudflare
        return@withContext
      }
      if (lastPage > 1 && maxPages > 1) {
        sectionLastPages.add(Triple(sectionName, sectionUrl, minOf(lastPage, maxPages)))
      }
    }

    // Pass 2: Progressively paginate remaining pages in waves of 4 with transient retry so every tag & its global count are indexed
    val semaphore = Semaphore(permits = 4)
    for ((_, sectionUrl, targetMaxPage) in sectionLastPages) {
      var page = 2
      var consecutiveEmptyWaves = 0
      while (page <= targetMaxPage) {
        val waveEnd = (page + 3).coerceAtMost(targetMaxPage)
        val waveTags = coroutineScope {
          (page..waveEnd).map { p ->
            async(Dispatchers.IO) {
              semaphore.withPermit {
                val firstTry = runCatching {
                  parseHtmlDetailTags(executeGet("$sectionUrl?page=$p", expectJson = false))
                }.getOrDefault(emptyList())
                if (firstTry.isNotEmpty()) {
                  firstTry
                } else {
                  kotlinx.coroutines.delay(500L)
                  runCatching {
                    parseHtmlDetailTags(executeGet("$sectionUrl?page=$p", expectJson = false))
                  }.getOrDefault(emptyList())
                }
              }
            }
          }.awaitAll().flatten()
        }
        if (waveTags.isEmpty()) {
          consecutiveEmptyWaves++
          if (consecutiveEmptyWaves >= 2) break
        } else {
          consecutiveEmptyWaves = 0
          onBatch(TagCatalogBatch(tags = waveTags, estimatedSiteTotalTags = estimatedSiteTotal))
        }
        page = waveEnd + 1
      }
    }
  }

  override suspend fun searchRemoteTags(
    source: GallerySource,
    query: String,
    namespaceFilterKey: String?,
  ): List<GalleryTag> = withContext(Dispatchers.IO) {
    val clean = query.replace("\"", "").replace('_', ' ').replace(Regex("""\s+"""), " ").trim().lowercase()
    if (clean.length < 2) return@withContext emptyList()
    val base = baseUrl()
    val collected = linkedMapOf<String, GalleryTag>()

    fun absorb(tags: List<GalleryTag>) {
      for (t in tags) {
        val key = "${t.type.apiType}:${t.name.lowercase()}"
        val prev = collected[key]
        if (prev == null || t.count > prev.count) {
          collected[key] = t
        }
      }
    }

    // 1. Direct slug probe on matching nhentai namespace endpoint(s) for exact global count
    val candidateSlugs = buildSlugCandidates(clean)
    if (candidateSlugs.isNotEmpty()) {
      val nsPaths = when (namespaceFilterKey) {
        "tag" -> listOf("tag")
        "artist" -> listOf("artist")
        "parody" -> listOf("parody")
        "character" -> listOf("character")
        "group" -> listOf("group")
        "language" -> listOf("language")
        "category" -> listOf("category")
        else -> listOf("tag", "artist", "parody", "character", "group")
      }
      coroutineScope {
        nsPaths.map { ns ->
          async(Dispatchers.IO) {
            for (candSlug in candidateSlugs) {
              val hit = runCatching {
                val html = executeGet("$base/$ns/$candSlug/", expectJson = false)
                val count = parseTagHeaderCount(html)
                if (count > 0) {
                  val officialName = parseTagHeaderName(html).ifBlank { clean }
                  listOf(GalleryTag(id = "$ns:${officialName.lowercase()}".hashCode(), type = TagType.fromApi(ns), name = officialName, count = count))
                } else {
                  emptyList()
                }
              }.getOrDefault(emptyList())
              if (hit.isNotEmpty()) return@async hit
            }
            emptyList()
          }
        }.awaitAll().forEach(::absorb)
      }
    }

    // 2. Harvest full tag objects (with exact global counts) from nhentai gallery search API
    // Try exact + wildcard prefix query so partial prefixes (e.g. "bond", "ahe") harvest matching tags immediately.
    val searchTerms = buildList {
      add(clean)
      if (!clean.contains(' ') && clean.length >= 3 && !clean.endsWith("*")) {
        add("$clean*")
      }
    }
    val v2FallbackIds = LinkedHashSet<Long>()
    for (term in searchTerms) {
      val encoded = URLEncoder.encode(term, "UTF-8")
      for (url in listOf("$base/api/galleries/search?query=$encoded&page=1", "$base/api/v2/search?query=$encoded&page=1")) {
        val page = runCatching { parseListResponseJson(executeGet(url, expectJson = true), 1) }.getOrNull()
        if (page != null && page.galleries.isNotEmpty()) {
          val harvested = page.galleries.flatMap { it.tags }
          absorb(harvested)
          page.galleries.map { it.id }.filter { it > 0L }.take(4).forEach { v2FallbackIds.add(it) }
          if (harvested.any { it.type != TagType.LANGUAGE && it.name.contains(clean, ignoreCase = true) && it.count > 0 }) {
            break
          }
        }
      }
      if (collected.values.any { it.type == TagType.TAG && it.name.contains(clean, ignoreCase = true) && it.count > 0 }) {
        break
      }
    }

    // 3. If v2 search only gave lightweight cards with tag_ids, fetch top matching gallery details to harvest real tag names + exact counts
    val hasMatchingTag = collected.values.any {
      it.type != TagType.LANGUAGE && it.name.contains(clean, ignoreCase = true) && it.count > 0
    }
    if (v2FallbackIds.isNotEmpty() && !hasMatchingTag) {
      coroutineScope {
        v2FallbackIds.take(4).map { gid ->
          async(Dispatchers.IO) {
            runCatching {
              val raw = executeGet("$base/api/v2/galleries/$gid", expectJson = true)
              parseGalleryJson(JSONObject(raw)).tags
            }.getOrDefault(emptyList())
          }
        }.awaitAll().forEach(::absorb)
      }
    }

    // 4. HTML search fallback when JSON endpoints returned nothing (e.g., API format changes)
    if (collected.values.none { it.name.contains(clean, ignoreCase = true) }) {
      val encoded = URLEncoder.encode(clean, "UTF-8")
      val searchHtml = runCatching { executeGet("$base/search/?q=$encoded", expectJson = false) }.getOrNull()
      if (!searchHtml.isNullOrBlank()) {
        val htmlGalleryIds = Regex("""href="/g/(\d+)/"""")
          .findAll(searchHtml)
          .mapNotNull { it.groupValues[1].toLongOrNull() }
          .distinct()
          .take(2)
          .toList()
        if (htmlGalleryIds.isNotEmpty()) {
          coroutineScope {
            htmlGalleryIds.map { gid ->
              async(Dispatchers.IO) {
                runCatching {
                  parseHtmlDetailTags(executeGet("$base/g/$gid/", expectJson = false))
                }.getOrDefault(emptyList())
              }
            }.awaitAll().forEach(::absorb)
          }
        }
      }
    }

    collected.values.toList()
  }

  override suspend fun fetchTagGlobalCount(
    source: GallerySource,
    tag: GalleryTag,
  ): Int = withContext(Dispatchers.IO) {
    val slugs = buildSlugCandidates(tag.name.trim().lowercase())
    if (slugs.isEmpty()) return@withContext 0
    val ns = tag.type.apiType
    for (slug in slugs) {
      val count = runCatching {
        val html = executeGet("${baseUrl()}/$ns/$slug/", expectJson = false)
        parseTagHeaderCount(html)
      }.getOrDefault(0)
      if (count > 0) return@withContext count
    }
    0
  }

  private fun buildSlugCandidates(clean: String): List<String> {
    val hyphenated = clean.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
    val apostropheCollapsed = clean.replace("'", "").replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
    val spaceCollapsed = clean.replace(Regex("""[^a-z0-9]+"""), "")
    return listOf(hyphenated, apostropheCollapsed, spaceCollapsed)
      .filter { it.isNotBlank() }
      .distinct()
  }

  private fun parseTagHeaderName(html: String): String =
    Regex("""<h1[^>]*>[\s\S]*?<span\b[^>]*class="[^"]*\bname\b[^"]*"[^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
      .find(html)?.groupValues?.getOrNull(1)
      ?.replace(Regex("<[^>]+>"), "")
      ?.let { unescapeHtml(it.trim()) }
      .orEmpty()

  private fun extractLastPage(html: String): Int =
    Regex("""class="last"[^>]*href="[^"]*page=(\d+)"""", RegexOption.IGNORE_CASE)
      .find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
      ?: Regex("""href="[^"]*page=(\d+)"[^>]*class="last"""", RegexOption.IGNORE_CASE)
        .find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
      ?: 1

  private fun parseTagHeaderCount(html: String): Int {
    val headerCount = Regex(
      """<h1[^>]*>[\s\S]*?<span\b[^>]*class="[^"]*\bcount\b[^"]*"[^>]*>([\s\S]*?)</span>""",
      RegexOption.IGNORE_CASE,
    ).find(html)?.groupValues?.getOrNull(1)
    if (!headerCount.isNullOrBlank()) {
      return parseCompactCount(headerCount)
    }
    return 0
  }

  private fun parseCompactCount(raw: String): Int {
    val clean = raw
      .replace(Regex("<[^>]+>"), "")
      .replace("&nbsp;", "")
      .replace("(", "")
      .replace(")", "")
      .replace(",", "")
      .replace(" ", "")
      .trim()
      .uppercase()
    if (clean.isEmpty()) return 0
    return when {
      clean.endsWith("M") -> ((clean.removeSuffix("M").toDoubleOrNull() ?: 0.0) * 1_000_000).toInt()
      clean.endsWith("K") -> ((clean.removeSuffix("K").toDoubleOrNull() ?: 0.0) * 1_000).toInt()
      else -> clean.toIntOrNull() ?: 0
    }
  }

  private fun fetchListingWithFallbacks(
    v2Url: String,
    v1Url: String,
    htmlUrl: String,
    page: Int,
    directTagHtmlUrl: String? = null,
  ): GalleryPageResult {
    var lastCloudflare: CloudflareChallengeException? = null
    var lastError: Exception? = null
    var emptySuccessResult: GalleryPageResult? = null

    for (apiUrl in listOf(v2Url, v1Url)) {
      try {
        val raw = executeGet(apiUrl, expectJson = true)
        val parsed = parseListResponseJson(raw, page)
        if (parsed.galleries.isNotEmpty()) {
          return parsed
        }
        emptySuccessResult = parsed
      } catch (cf: CloudflareChallengeException) {
        lastCloudflare = cf
      } catch (e: Exception) {
        lastError = e
      }
    }

    // Tier 3: Direct HTML listing fallback (search HTML + direct /tag/<slug>/ HTML when applicable)
    val htmlCandidates = listOfNotNull(directTagHtmlUrl, htmlUrl).distinct()
    for (url in htmlCandidates) {
      try {
        val html = executeGet(url, expectJson = false)
        val htmlResult = parseHtmlListing(html, page)
        if (htmlResult.galleries.isNotEmpty()) {
          return htmlResult
        }
        if (!looksLikeCloudflareHtml(html) && emptySuccessResult == null) {
          emptySuccessResult = htmlResult
        }
      } catch (cf: CloudflareChallengeException) {
        lastCloudflare = cf
      } catch (e: Exception) {
        lastError = e
      }
    }

    if (emptySuccessResult != null) return emptySuccessResult
    throw lastCloudflare ?: lastError ?: IOException("Unable to load nhentai.net galleries.")
  }

  private fun executeGet(url: String, expectJson: Boolean): String {
    val request = Request.Builder().url(url).get().build()
    networkFactory.okHttpClient.newCall(request).execute().use { response ->
      val code = response.code
      val body = response.body?.string().orEmpty()

      if (code == 403 || code == 503 || code == 429 || looksLikeCloudflareHtml(body)) {
        throw CloudflareChallengeException(
          source = GallerySource.NHENTAI,
          challengeUrl = "${baseUrl()}/",
          httpCode = if (code == 200) 403 else code,
        )
      }

      if (!response.isSuccessful) {
        throw IOException("nhentai.net returned HTTP $code")
      }

      if (expectJson) {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
          throw IOException("Expected JSON from nhentai API")
        }
      }
      return body
    }
  }

  private fun looksLikeCloudflareHtml(body: String): Boolean {
    if (body.isBlank()) return false
    return body.contains("Just a moment", ignoreCase = true) ||
      body.contains("cf-browser-verification", ignoreCase = true) ||
      body.contains("cdn-cgi/challenge-platform", ignoreCase = true) ||
      body.contains("Attention Required! | Cloudflare", ignoreCase = true)
  }

  private fun parseListResponseJson(raw: String, page: Int): GalleryPageResult {
    val root = JSONObject(raw)
    if (root.has("error") && !root.has("result")) {
      throw IOException(root.optString("error", "nhentai API error"))
    }
    val arr = root.optJSONArray("result")
      ?: root.optJSONArray("galleries")
      ?: JSONArray()
    val galleries = (0 until arr.length()).mapNotNull { idx ->
      arr.optJSONObject(idx)?.let { parseGalleryJson(it) }
    }
    val numPages = root.optInt("num_pages", 1).coerceAtLeast(1)
    val perPage = root.optInt("per_page", 25).coerceAtLeast(1)
    return GalleryPageResult(
      galleries = galleries,
      numPages = numPages,
      perPage = perPage,
      hasMore = page < numPages,
    )
  }

  private fun parseGalleryJson(obj: JSONObject): Gallery {
    val id = obj.optString("id", "").toLongOrNull() ?: obj.optLong("id", 0L)
    val mediaId = obj.optString("media_id", "")
    val scanlator = obj.optString("scanlator", "").takeUnless { it == "null" }.orEmpty()
    val uploadDate = obj.optLong("upload_date", 0L)
    val numFavorites = obj.optInt("num_favorites", 0)

    // Titles: supports both nested title { english, japanese, pretty } and API v2 flat fields
    val titleObj = obj.optJSONObject("title")
    val titleEnglish = titleObj?.optString("english", "").takeUnless { it.isNullOrBlank() || it == "null" }
      ?: obj.optString("english_title", "").takeUnless { it == "null" }.orEmpty()
        .ifBlank { (obj.opt("title") as? String).orEmpty() }
    val titleJapanese = titleObj?.optString("japanese", "").takeUnless { it.isNullOrBlank() || it == "null" }
      ?: obj.optString("japanese_title", "").takeUnless { it == "null" }.orEmpty()
    val titlePretty = titleObj?.optString("pretty", "").takeUnless { it.isNullOrBlank() || it == "null" }
      ?: obj.optString("pretty_title", "").takeUnless { it == "null" }.orEmpty()
        .ifBlank { titleEnglish }

    // Legacy images wrapper (v1) vs top-level cover/thumbnail/pages (v2)
    val imagesObj = obj.optJSONObject("images")

    val coverSpec = parseImageSpec(
      raw = obj.opt("cover") ?: imagesObj?.opt("cover") ?: obj.opt("thumbnail") ?: imagesObj?.opt("thumbnail"),
      defaultHost = Gallery.DEFAULT_THUMB_HOST,
    )
    val thumbSpec = parseImageSpec(
      raw = obj.opt("thumbnail") ?: imagesObj?.opt("thumbnail") ?: obj.opt("cover") ?: imagesObj?.opt("cover"),
      defaultHost = Gallery.DEFAULT_THUMB_HOST,
    )

    val pagesArr = obj.optJSONArray("pages") ?: imagesObj?.optJSONArray("pages")
    val pages = mutableListOf<GalleryImage>()
    if (pagesArr != null) {
      for (i in 0 until pagesArr.length()) {
        val item = pagesArr.opt(i) ?: continue
        val parsed = parseImageSpec(item, defaultHost = Gallery.DEFAULT_IMAGE_HOST)
        val thumbPath = (item as? JSONObject)?.optString("thumbnail", "").orEmpty()
        val finalThumb = if (thumbPath.isNotBlank()) resolveCdnPath(thumbPath, Gallery.DEFAULT_THUMB_HOST) else ""
        pages.add(parsed.copy(thumbUrl = finalThumb.ifBlank { parsed.thumbUrl }))
      }
    }

    val numPages = obj.optInt("num_pages", 0).let { if (it > 0) it else pages.size }

    // Parse full tag objects across array, grouped object, or top-level namespace arrays
    val tags = mutableListOf<GalleryTag>()
    val seenTagKeys = hashSetOf<String>()

    fun addParsedTag(rawType: String, item: Any?) {
      when (item) {
        is JSONObject -> {
          val tName = item.optString("name", "")
            .ifBlank { item.optString("slug", "").replace('-', ' ') }
            .trim()
          if (tName.isBlank()) return
          val type = TagType.fromApi(item.optString("type", rawType).ifBlank { rawType })
          val key = "${type.apiType}:${tName.lowercase()}"
          if (!seenTagKeys.add(key)) return
          tags.add(
            GalleryTag(
              id = item.optInt("id", key.hashCode()),
              type = type,
              name = tName,
              count = item.optInt("count", 0),
            )
          )
        }
        is String -> {
          val tName = item.trim()
          if (tName.isBlank()) return
          val type = TagType.fromApi(rawType)
          val key = "${type.apiType}:${tName.lowercase()}"
          if (!seenTagKeys.add(key)) return
          tags.add(GalleryTag(id = key.hashCode(), type = type, name = tName))
        }
      }
    }

    val rawTagsField = obj.opt("tags")
    when (rawTagsField) {
      is JSONArray -> {
        for (i in 0 until rawTagsField.length()) {
          addParsedTag("tag", rawTagsField.opt(i))
        }
      }
      is JSONObject -> {
        val keys = rawTagsField.keys()
        while (keys.hasNext()) {
          val ns = keys.next()
          val arr = rawTagsField.optJSONArray(ns) ?: continue
          for (i in 0 until arr.length()) {
            addParsedTag(ns, arr.opt(i))
          }
        }
      }
    }

    // Also inspect top-level namespace arrays if present in v2 variants
    for (nsKey in listOf("artists", "parodies", "characters", "groups", "languages", "categories")) {
      val arr = obj.optJSONArray(nsKey) ?: continue
      for (i in 0 until arr.length()) {
        addParsedTag(nsKey, arr.opt(i))
      }
    }

    // Fallback to tag_ids on lightweight v2 list cards for language badges
    if (tags.isEmpty()) {
      val tagIds = obj.optJSONArray("tag_ids")
      if (tagIds != null) {
        for (i in 0 until tagIds.length()) {
          when (tagIds.optInt(i, -1)) {
            12227 -> tags.add(GalleryTag(12227, TagType.LANGUAGE, "english"))
            6346 -> tags.add(GalleryTag(6346, TagType.LANGUAGE, "japanese"))
            29963 -> tags.add(GalleryTag(29963, TagType.LANGUAGE, "chinese"))
          }
        }
      }
    }

    // Cover URL override if API v2 provided an explicit relative/absolute path
    val explicitCover = thumbSpec.directUrl.ifBlank { coverSpec.directUrl }

    return Gallery(
      id = id,
      source = GallerySource.NHENTAI,
      mediaId = mediaId,
      titleEnglish = titleEnglish,
      titleJapanese = titleJapanese,
      titlePretty = titlePretty,
      cover = coverSpec,
      thumbnail = thumbSpec,
      coverUrlOverride = explicitCover,
      pages = pages,
      tags = tags,
      numPages = numPages,
      numFavorites = numFavorites,
      uploadDateEpochSeconds = uploadDate,
      scanlator = scanlator,
    )
  }

  private fun parseImageSpec(raw: Any?, defaultHost: String): GalleryImage {
    return when (raw) {
      is String -> {
        val url = resolveCdnPath(raw, defaultHost)
        val ext = raw.substringAfterLast('.', "jpg").lowercase().take(4)
        GalleryImage(extension = ext, directUrl = url, thumbUrl = url)
      }
      is JSONObject -> {
        val path = raw.optString("path", "").takeUnless { it == "null" }.orEmpty()
        val tCode = raw.optString("t", "").ifBlank {
          path.substringAfterLast('.', "jpg")
        }
        val ext = if (tCode.length == 1) mapImageExtension(tCode) else tCode.lowercase()
        val width = raw.optInt("w", raw.optInt("width", 0))
        val height = raw.optInt("h", raw.optInt("height", 0))
        val url = if (path.isNotBlank()) resolveCdnPath(path, defaultHost) else ""
        GalleryImage(
          extension = ext,
          width = width,
          height = height,
          directUrl = url,
          thumbUrl = if (defaultHost.startsWith("t")) url else "",
        )
      }
      else -> GalleryImage()
    }
  }

  private fun resolveCdnPath(path: String, defaultHost: String): String {
    val clean = path.trim()
    if (clean.isBlank()) return ""
    return when {
      clean.startsWith("http://") || clean.startsWith("https://") -> clean
      clean.startsWith("//") -> "https:$clean"
      else -> "https://$defaultHost/${clean.trimStart('/')}"
    }
  }

  private fun extractWindowGalleryJson(html: String): JSONObject? {
    val regex = Regex("""window\._gallery\s*=\s*JSON\.parse\(\s*"((?:\\.|[^"\\])*)"\s*\)""")
    val match = regex.find(html) ?: return null
    val escaped = match.groupValues[1]
    val unescaped = unescapeJsString(escaped)
    return runCatching { JSONObject(unescaped) }.getOrNull()
  }

  private fun unescapeJsString(input: String): String {
    val sb = StringBuilder(input.length)
    var i = 0
    while (i < input.length) {
      val ch = input[i]
      if (ch == '\\' && i + 1 < input.length) {
        when (val next = input[i + 1]) {
          'u' -> {
            if (i + 5 < input.length) {
              val hex = input.substring(i + 2, i + 6)
              val code = hex.toIntOrNull(16)
              if (code != null) {
                sb.append(code.toChar())
                i += 6
                continue
              }
            }
            sb.append(next)
            i += 2
          }
          '"' -> { sb.append('"'); i += 2 }
          '\\' -> { sb.append('\\'); i += 2 }
          '/' -> { sb.append('/'); i += 2 }
          'n' -> { sb.append('\n'); i += 2 }
          'r' -> { sb.append('\r'); i += 2 }
          't' -> { sb.append('\t'); i += 2 }
          else -> { sb.append(next); i += 2 }
        }
      } else {
        sb.append(ch)
        i += 1
      }
    }
    return sb.toString()
  }

  private fun parseHtmlListing(html: String, page: Int): GalleryPageResult {
    val cardRegex = Regex(
      """<div\s+class="gallery"([^>]*)>[\s\S]*?<a\s+href="/g/(\d+)/"[\s\S]*?(<img[^>]+>)[\s\S]*?<div\s+class="caption">([\s\S]*?)</div>""",
      setOf(RegexOption.IGNORE_CASE),
    )
    val dataTagsRegex = Regex("""data-tags="([^"]*)"""", RegexOption.IGNORE_CASE)
    val dataSrcRegex = Regex("""data-src="([^"]+)"""", RegexOption.IGNORE_CASE)
    val srcRegex = Regex("""\bsrc="([^"]+)"""", RegexOption.IGNORE_CASE)
    val galleries = mutableListOf<Gallery>()
    val seenIds = hashSetOf<Long>()

    cardRegex.findAll(html).forEach { match ->
      val divAttrs = match.groupValues[1]
      val rawTags = dataTagsRegex.find(divAttrs)?.groupValues?.getOrNull(1).orEmpty()
      val id = match.groupValues[2].toLongOrNull() ?: return@forEach
      if (!seenIds.add(id)) return@forEach
      val imgTag = match.groupValues[3]
      val rawImgUrl = dataSrcRegex.find(imgTag)?.groupValues?.getOrNull(1)
        ?.takeUnless { it.startsWith("data:", ignoreCase = true) }
        ?: srcRegex.find(imgTag)?.groupValues?.getOrNull(1)
          ?.takeUnless { it.startsWith("data:", ignoreCase = true) }
        ?: ""
      val thumbUrl = resolveCdnPath(rawImgUrl, Gallery.DEFAULT_THUMB_HOST)
      val caption = unescapeHtml(match.groupValues[4].replace(Regex("<[^>]+>"), "").trim())
      val mediaId = Regex("""/galleries/(\d+)/""").find(thumbUrl)?.groupValues?.getOrNull(1).orEmpty()

      val tagIds = rawTags.split(" ").mapNotNull { it.trim().toIntOrNull() }
      val tags = mutableListOf<GalleryTag>()
      if (12227 in tagIds) tags.add(GalleryTag(12227, TagType.LANGUAGE, "english"))
      if (6346 in tagIds) tags.add(GalleryTag(6346, TagType.LANGUAGE, "japanese"))
      if (29963 in tagIds) tags.add(GalleryTag(29963, TagType.LANGUAGE, "chinese"))

      galleries.add(
        Gallery(
          id = id,
          source = GallerySource.NHENTAI,
          mediaId = mediaId,
          titleEnglish = caption,
          titlePretty = caption,
          cover = GalleryImage(extension = "jpg", directUrl = thumbUrl, thumbUrl = thumbUrl),
          thumbnail = GalleryImage(extension = "jpg", directUrl = thumbUrl, thumbUrl = thumbUrl),
          coverUrlOverride = thumbUrl,
          tags = tags,
        )
      )
    }

    val lastPage = Regex("""class="last"[^>]*href="[^"]*page=(\d+)"""")
      .find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
      ?: if (html.contains("class=\"next\"")) page + 1 else page

    return GalleryPageResult(
      galleries = galleries,
      numPages = lastPage.coerceAtLeast(page),
      perPage = 25,
      hasMore = page < lastPage || html.contains("class=\"next\""),
    )
  }

  private fun unescapeHtml(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&quot;", "\"")
      .replace("&#039;", "'")
      .replace("&#39;", "'")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
}
