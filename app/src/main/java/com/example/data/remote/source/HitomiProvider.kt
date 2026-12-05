package com.example.data.remote.source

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
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real Hitomi.la source provider using gold-usergeneratedcontent.net (.nozomi binary indexes,
 * galleries/{id}.js JSON metadata, and dynamic gg.js subdomain/hash URL computation).
 */
class HitomiProvider(
  private val okHttpClient: OkHttpClient,
) : SourceProvider {

  internal companion object {
    const val LTN_HOST = "https://ltn.gold-usergeneratedcontent.net"
    const val TAG_INDEX_HOST = "https://tagindex.hitomi.la"
    const val PAGE_SIZE = 20
    const val GG_TTL_MS = 10 * 60 * 1000L

    internal fun parseHitomiTagIndexJson(rawJson: String): List<GalleryTag> {
      val trimmed = rawJson.trim()
      if (!trimmed.startsWith("[")) return emptyList()
      val arr = JSONArray(trimmed)
      val out = ArrayList<GalleryTag>(arr.length())
      for (i in 0 until arr.length()) {
        val item = arr.optJSONArray(i) ?: continue
        val rawName = item.optString(0, "").trim()
        if (rawName.isBlank()) continue
        val count = item.optInt(1, 0).coerceAtLeast(0)
        val ns = item.optString(2, "tag").lowercase().trim()
        val (type, storedName) = when (ns) {
          "female" -> TagType.TAG to "female:$rawName"
          "male" -> TagType.TAG to "male:$rawName"
          "artist" -> TagType.ARTIST to rawName
          "group" -> TagType.GROUP to rawName
          "series" -> TagType.PARODY to rawName
          "character" -> TagType.CHARACTER to rawName
          "language" -> TagType.LANGUAGE to rawName
          "type" -> TagType.CATEGORY to rawName
          else -> TagType.TAG to rawName
        }
        out.add(
          GalleryTag(
            id = "${type.apiType}:${storedName.lowercase()}".hashCode(),
            type = type,
            name = storedName,
            count = count,
          )
        )
      }
      return out
    }
  }

  private data class GgConfig(
    val bPrefix: String,
    val defaultO: Int,
    val caseO: Int,
    val cases: Set<Int>,
    val fetchedAtMs: Long,
  ) {
    fun subdomainNumber(hash: String): Int {
      if (hash.length < 3) return defaultO
      val keyHex = hash.substring(hash.length - 1) + hash.substring(hash.length - 3, hash.length - 1)
      val g = keyHex.toIntOrNull(16) ?: return defaultO
      return if (cases.contains(g)) caseO else defaultO
    }

    fun sFromHash(hash: String): String {
      if (hash.length < 3) return "0"
      val m = Regex("(..)(.)$").find(hash) ?: return "0"
      return (m.groupValues[2] + m.groupValues[1]).toIntOrNull(16)?.toString() ?: "0"
    }

    fun webpUrl(hash: String): String {
      val sub = "w${subdomainNumber(hash) + 1}"
      val s = sFromHash(hash)
      return "https://$sub.gold-usergeneratedcontent.net/$bPrefix$s/$hash.webp"
    }

    fun thumbUrl(hash: String): String {
      if (hash.length < 3) return ""
      val sub = if (subdomainNumber(hash) == 0) "atn" else "btn"
      val last1 = hash.substring(hash.length - 1)
      val prev2 = hash.substring(hash.length - 3, hash.length - 1)
      return "https://$sub.gold-usergeneratedcontent.net/webpbigtn/$last1/$prev2/$hash.webp"
    }
  }

  private val ggMutex = Mutex()
  @Volatile private var cachedGg: GgConfig? = null
  @Volatile private var preferNPrefix: Boolean = false
  private val nozomiIdCache = ConcurrentHashMap<String, Pair<Long, List<Long>>>()
  private val fetchedDirectoryPages = ConcurrentHashMap.newKeySet<String>()
  private val allDirectoryLinkRegex = Regex(
    """<a\s+[^>]*href=["'](?:https?:)?(?://hitomi\.la)?/(tag|artist|group|series|character)/([^"'<>]+?)-all(?:-\d+)?\.html["'][^>]*>([\s\S]*?)</a>(?:\s*(?:<[^>]+>\s*)*\(([\d,]+)\))?""",
    RegexOption.IGNORE_CASE,
  )

  private suspend fun getGgConfig(): GgConfig {
    val existing = cachedGg
    if (existing != null && System.currentTimeMillis() - existing.fetchedAtMs < GG_TTL_MS) {
      return existing
    }
    return ggMutex.withLock {
      val recheck = cachedGg
      if (recheck != null && System.currentTimeMillis() - recheck.fetchedAtMs < GG_TTL_MS) {
        return@withLock recheck
      }
      val script = fetchString("$LTN_HOST/gg.js")
      val parsed = parseGgScript(script)
      cachedGg = parsed
      parsed
    }
  }

  private fun parseGgScript(script: String): GgConfig {
    val bPrefix = Regex("""b:\s*'([^']+)'""").find(script)?.groupValues?.getOrNull(1) ?: ""
    val defaultO = Regex("""var\s+o\s*=\s*(\d+)""").find(script)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    val caseO = Regex("""case\s+\d+:[\s\S]*?o\s*=\s*(\d+)""").find(script)?.groupValues?.getOrNull(1)?.toIntOrNull()
      ?: (if (defaultO == 0) 1 else 0)
    val cases = Regex("""case\s+(\d+):""").findAll(script)
      .mapNotNull { it.groupValues[1].toIntOrNull() }
      .toSet()

    return GgConfig(
      bPrefix = bPrefix,
      defaultO = defaultO,
      caseO = caseO,
      cases = cases,
      fetchedAtMs = System.currentTimeMillis(),
    )
  }

  override suspend fun getExplore(
    source: GallerySource,
    page: Int,
    sortOrder: SortOrder,
    languageFilter: String,
    categoryFilters: Set<CategoryFilter>,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val lang = languageFilter.lowercase().ifBlank { "all" }
    val validTypes = CategoryFilter.forSource(GallerySource.HITOMI)
    val selectedTypes = categoryFilters.filter { it in validTypes }.mapNotNull { it.hitomiType }

    val gg = getGgConfig()
    val (pageIds, hasMore) = if (selectedTypes.size > 1 && selectedTypes.size < validTypes.size) {
      // Multi-select union across selected Hitomi type indexes sorted newest-first
      val fetchCount = (page * PAGE_SIZE + PAGE_SIZE).coerceAtLeast(100)
      val mergedIds = coroutineScope {
        selectedTypes.map { typeKey ->
          async(Dispatchers.IO) {
            runCatching {
              fetchNozomiRangeSmart("type/$typeKey-$lang.nozomi", 0, fetchCount * 4 - 1)
            }.getOrDefault(emptyList())
          }
        }.awaitAll().flatten().distinct().sortedDescending()
      }
      val from = ((page - 1).coerceAtLeast(0)) * PAGE_SIZE
      val slice = if (from < mergedIds.size) {
        mergedIds.subList(from, (from + PAGE_SIZE).coerceAtMost(mergedIds.size))
      } else emptyList()
      slice to (from + PAGE_SIZE < mergedIds.size)
    } else {
      val nozomiRelPath = if (selectedTypes.size == 1) {
        "type/${selectedTypes.first()}-$lang.nozomi"
      } else {
        when (sortOrder) {
          SortOrder.RECENT -> "index-$lang.nozomi"
          SortOrder.POPULAR_TODAY -> "popular/today-$lang.nozomi"
          SortOrder.POPULAR_WEEK -> "popular/week-$lang.nozomi"
          SortOrder.POPULAR_ALL -> "popular/year-$lang.nozomi"
        }
      }
      val startByte = ((page - 1).coerceAtLeast(0)) * PAGE_SIZE * 4
      val endByte = startByte + PAGE_SIZE * 4 - 1
      val ids = fetchNozomiRangeSmart(nozomiRelPath, startByte, endByte)
      ids to (ids.size >= PAGE_SIZE)
    }

    val galleries = fetchGalleriesParallel(pageIds, gg).filter { gallery ->
      if (blacklistedTags.isEmpty()) true
      else gallery.tags.none { t -> blacklistedTags.any { b -> t.name.equals(b, ignoreCase = true) } }
    }

    GalleryPageResult(
      galleries = galleries,
      numPages = if (hasMore) page + 1 else page,
      perPage = PAGE_SIZE,
      hasMore = hasMore,
    )
  }

  override suspend fun search(
    source: GallerySource,
    rawQuery: String,
    page: Int,
    sortOrder: SortOrder,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val trimmed = rawQuery.trim()
    val gg = getGgConfig()

    // Direct numeric gallery ID lookup
    val directId = trimmed.removePrefix("#").toLongOrNull()
    if (directId != null) {
      val single = runCatching { fetchGalleryInfo(directId, gg) }.getOrNull()
      return@withContext GalleryPageResult(
        galleries = listOfNotNull(single),
        numPages = 1,
        perPage = PAGE_SIZE,
        hasMore = false,
      )
    }

    // Parse include / exclude tokens and intersect Hitomi .nozomi binary tag indexes
    val tokens = tokenizeQuery(trimmed)
    val positiveTokens = mutableListOf<String>()
    val negativeTokens = mutableListOf<String>()

    tokens.forEach { token ->
      val isExclude = token.startsWith("-")
      val cleanToken = token.removePrefix("-").trim()
      if (cleanToken.isBlank() || cleanToken.startsWith("pages:", ignoreCase = true)) return@forEach
      if (isExclude) negativeTokens.add(cleanToken) else positiveTokens.add(cleanToken)
    }

    // Extract single positive language token so we can use Hitomi's native pre-intersected -{lang}.nozomi files
    var langSuffix = "all"
    val nonLangPositive = mutableListOf<String>()
    for (tok in positiveTokens) {
      val colon = tok.indexOf(':')
      if (colon > 0 && tok.substring(0, colon).equals("language", ignoreCase = true) && langSuffix == "all") {
        val rawLang = tok.substring(colon + 1).trim().lowercase()
        if (rawLang.isNotBlank()) {
          langSuffix = encodeNozomiSegment(rawLang)
          continue
        }
      }
      nonLangPositive.add(tok)
    }

    val explicitlySearchedBare = nonLangPositive.map {
      it.substringAfter(':').trim().lowercase()
    }.toSet()

    val effectiveBlacklist = blacklistedTags
      .map { it.trim().lowercase() }
      .filter { it.isNotBlank() && it.substringAfter(':') !in explicitlySearchedBare }

    effectiveBlacklist.forEach { bTag ->
      val token = if (bTag.contains(':')) bTag else "tag:$bTag"
      negativeTokens.add(token)
    }

    val includeTokens: List<String> = if (nonLangPositive.isEmpty()) {
      emptyList()
    } else {
      nonLangPositive
    }

    val popularPeriod = when (sortOrder) {
      SortOrder.POPULAR_TODAY -> "today"
      SortOrder.POPULAR_WEEK -> "week"
      SortOrder.POPULAR_ALL -> "year"
      SortOrder.RECENT -> null
    }

    var matchedIds: List<Long> = if (includeTokens.isEmpty()) {
      val rel = if (popularPeriod != null) "popular/$popularPeriod-$langSuffix.nozomi" else "index-$langSuffix.nozomi"
      fetchNozomiFullSmart(rel, maxIds = 250_000)
    } else if (popularPeriod != null && includeTokens.size == 1) {
      val popIds = resolveSinglePopularTokenIds(includeTokens.first(), popularPeriod, langSuffix)
      popIds.ifEmpty { resolveAndIntersectTokens(includeTokens, langSuffix) }
    } else {
      resolveAndIntersectTokens(includeTokens, langSuffix)
    }

    // Multi-word fallback: if user typed unquoted multi-word phrase (e.g. "big breasts" or "blue archive")
    // without clicking a chip, retry treating the joined positive tokens as a single multi-word tag/series/artist!
    if (matchedIds.isEmpty() && nonLangPositive.size > 1 && nonLangPositive.none { it.contains(':') }) {
      val joinedPhrase = nonLangPositive.joinToString(" ").trim()
      if (joinedPhrase.isNotBlank()) {
        matchedIds = resolveSingleTokenIds(joinedPhrase, langSuffix, includeExtendedNamespaces = true)
      }
    }

    if (matchedIds.isEmpty()) {
      return@withContext GalleryPageResult(emptyList(), 1, PAGE_SIZE, hasMore = false)
    }

    if (negativeTokens.isNotEmpty()) {
      val excludeRelPaths = negativeTokens.flatMap { tokenToNozomiRelPaths(it, "all") }.distinct()
      val excludedSet = coroutineScope {
        val sem = Semaphore(permits = 6)
        excludeRelPaths.map { relPath ->
          async(Dispatchers.IO) {
            sem.withPermit {
              runCatching { fetchNozomiFullSmart(relPath, maxIds = 250_000) }.getOrDefault(emptyList())
            }
          }
        }.awaitAll().flatten().toHashSet()
      }
      if (excludedSet.isNotEmpty()) {
        matchedIds = matchedIds.filterNot { excludedSet.contains(it) }
      }
    }

    val fromIndex = ((page - 1).coerceAtLeast(0)) * PAGE_SIZE
    val pageIds = if (fromIndex < matchedIds.size) {
      matchedIds.subList(fromIndex, (fromIndex + PAGE_SIZE).coerceAtMost(matchedIds.size))
    } else {
      emptyList()
    }

    val galleries = fetchGalleriesParallel(pageIds, gg).filter { gallery ->
      if (effectiveBlacklist.isEmpty()) true
      else gallery.tags.none { t ->
        val tFull = t.name.lowercase()
        val tBare = tFull.substringAfter(':')
        effectiveBlacklist.any { b -> tFull == b || tBare == b || tBare == b.substringAfter(':') }
      }
    }
    val totalPages = ((matchedIds.size - 1).coerceAtLeast(0) / PAGE_SIZE) + 1
    GalleryPageResult(
      galleries = galleries,
      numPages = totalPages,
      perPage = PAGE_SIZE,
      hasMore = page < totalPages,
    )
  }

  override suspend fun getDetail(
    source: GallerySource,
    galleryId: Long,
    existingToken: String,
  ): Gallery = withContext(Dispatchers.IO) {
    val gg = getGgConfig()
    fetchGalleryInfo(galleryId, gg)
  }

  override suspend fun getRelated(
    source: GallerySource,
    galleryId: Long,
  ): List<Gallery> = withContext(Dispatchers.IO) {
    runCatching {
      val gg = getGgConfig()
      val js = fetchString("$LTN_HOST/galleries/$galleryId.js")
      val json = JSONObject(js.substringAfter("=").trim().trimEnd(';'))
      val relatedArr = json.optJSONArray("related") ?: return@runCatching emptyList()
      val ids = (0 until relatedArr.length().coerceAtMost(10)).mapNotNull { idx ->
        relatedArr.optLong(idx, 0L).takeIf { it > 0L }
      }
      fetchGalleriesParallel(ids, gg)
    }.getOrDefault(emptyList())
  }

  override suspend fun resolvePageImageUrl(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): String = withContext(Dispatchers.IO) {
    val spec = gallery.pages.getOrNull(pageIndexZeroBased)
      ?: throw IOException("Page ${pageIndexZeroBased + 1} unavailable")
    if (spec.hash.isNotBlank()) {
      val gg = getGgConfig()
      return@withContext gg.webpUrl(spec.hash)
    }
    if (spec.directUrl.isNotBlank()) return@withContext spec.directUrl
    throw IOException("Missing Hitomi hash for page ${pageIndexZeroBased + 1}")
  }

  override suspend fun syncFullTagCatalog(
    source: GallerySource,
    onBatch: suspend (TagCatalogBatch) -> Unit,
  ) = withContext(Dispatchers.IO) {
    // Force fresh directory fetches on every boot/refresh so every tag's post count stays up to date
    fetchedDirectoryPages.clear()

    // 1. Fetch Hitomi's native tagindex.hitomi.la top lists + full language trie across a..z immediately
    val topFields = listOf("global", "type", "language", "female", "male", "tag", "artist", "series", "character", "group")
    val topTags = coroutineScope {
      val fieldJobs = topFields.map { field ->
        async(Dispatchers.IO) {
          runCatching { fetchHitomiTagIndex(field, "") }.getOrDefault(emptyList())
        }
      }
      val langLetterJobs = ('a'..'z').map { ch ->
        async(Dispatchers.IO) {
          runCatching { fetchHitomiTagIndex("language", ch.toString()) }.getOrDefault(emptyList())
        }
      }
      (fieldJobs + langLetterJobs).awaitAll().flatten()
    }
    if (topTags.isNotEmpty()) {
      onBatch(TagCatalogBatch(tags = topTags))
    }

    // 2. Exact global gallery counts for all Hitomi native types and languages via 0-body HEAD .nozomi requests
    val headSemaphore = Semaphore(permits = 6)
    val hitomiTypes = listOf("doujinshi", "manga", "artistcg", "gamecg", "imageset", "anime")
    val hitomiLangs = listOf(
      "english", "japanese", "chinese", "korean", "spanish", "french",
      "russian", "german", "italian", "portuguese", "vietnamese", "indonesian",
      "thai", "polish", "ukrainian", "speechless", "textless narrative",
    )
    val metaTags = coroutineScope {
      val typeJobs = hitomiTypes.map { t ->
        async(Dispatchers.IO) {
          headSemaphore.withPermit {
            val count = fetchNozomiTotalCountSmart("type/$t-all.nozomi")
            GalleryTag("type:$t".hashCode(), TagType.CATEGORY, t, count)
          }
        }
      }
      val langJobs = hitomiLangs.map { l ->
        async(Dispatchers.IO) {
          headSemaphore.withPermit {
            val count = fetchNozomiTotalCountSmart("index-$l.nozomi")
            GalleryTag("lang:$l".hashCode(), TagType.LANGUAGE, l, count)
          }
        }
      }
      (typeJobs + langJobs).awaitAll()
    }
    if (metaTags.isNotEmpty()) {
      onBatch(TagCatalogBatch(tags = metaTags))
    }

    // 3. Full A-Z + 123 Hitomi tag, series, group, artist, and character static directories (exact global count per tag!)
    val letters = listOf("123") + ('a'..'z').map { it.toString() }
    val directories = listOf("alltags", "allseries", "allgroups", "allartists", "allcharacters")
    val dirSemaphore = Semaphore(permits = 8)

    for (dir in directories) {
      // Process in chunks of 6 letters so batches stream cleanly to UI & disk
      for (chunk in letters.chunked(6)) {
        val chunkTags = coroutineScope {
          chunk.map { letter ->
            async(Dispatchers.IO) {
              dirSemaphore.withPermit {
                fetchDirectoryPageOnce(dir, letter)
              }
            }
          }.awaitAll().flatten()
        }
        if (chunkTags.isNotEmpty()) {
          onBatch(TagCatalogBatch(tags = chunkTags))
        }
      }
    }
  }

  override suspend fun searchRemoteTags(
    source: GallerySource,
    query: String,
    namespaceFilterKey: String?,
  ): List<GalleryTag> = withContext(Dispatchers.IO) {
    val clean = query.replace("\"", "").replace('_', ' ').replace(Regex("""\s+"""), " ").trim().lowercase()
    if (clean.isEmpty()) return@withContext emptyList()
    val firstChar = clean.first()
    val letter = if (firstChar in 'a'..'z') firstChar.toString() else "123"

    val targetDirs = when (namespaceFilterKey) {
      "female", "male", "tag" -> listOf("alltags")
      "artist" -> listOf("allartists")
      "series" -> listOf("allseries")
      "group" -> listOf("allgroups")
      "character" -> listOf("allcharacters")
      else -> listOf("alltags", "allseries", "allartists", "allgroups", "allcharacters")
    }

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

    coroutineScope {
      // 1. Query Hitomi's native tagindex.hitomi.la JSON trie API (instant 1-to-1 live autocomplete + exact counts)
      val trieField = when (namespaceFilterKey) {
        "female", "male", "tag", "artist", "series", "character", "group", "language", "type" -> namespaceFilterKey
        else -> "global"
      }
      val trieJob = async(Dispatchers.IO) {
        runCatching { fetchHitomiTagIndex(trieField, clean) }.getOrDefault(emptyList())
      }

      // 2. Directly probe Hitomi's binary .nozomi CDN for the exact typed phrase across matching namespaces!
      val probeJob = async(Dispatchers.IO) {
        if (clean.length < 2) return@async emptyList<GalleryTag>()
        val enc = encodeNozomiSegment(clean)
        val probeTargets = when (namespaceFilterKey) {
          "female" -> listOf(Triple("tag/female:$enc-all.nozomi", TagType.TAG, "female:$clean"))
          "male" -> listOf(Triple("tag/male:$enc-all.nozomi", TagType.TAG, "male:$clean"))
          "tag" -> listOf(Triple("tag/$enc-all.nozomi", TagType.TAG, clean))
          "artist" -> listOf(Triple("artist/$enc-all.nozomi", TagType.ARTIST, clean))
          "series" -> listOf(Triple("series/$enc-all.nozomi", TagType.PARODY, clean))
          "group" -> listOf(Triple("group/$enc-all.nozomi", TagType.GROUP, clean))
          "character" -> listOf(Triple("character/$enc-all.nozomi", TagType.CHARACTER, clean))
          "language" -> listOf(Triple("index-$enc.nozomi", TagType.LANGUAGE, clean))
          "type" -> listOf(Triple("type/${encodeNozomiSegment(clean.replace(" ", ""))}-all.nozomi", TagType.CATEGORY, clean.replace(" ", "")))
          else -> listOf(
            Triple("tag/female:$enc-all.nozomi", TagType.TAG, "female:$clean"),
            Triple("tag/male:$enc-all.nozomi", TagType.TAG, "male:$clean"),
            Triple("tag/$enc-all.nozomi", TagType.TAG, clean),
            Triple("series/$enc-all.nozomi", TagType.PARODY, clean),
            Triple("artist/$enc-all.nozomi", TagType.ARTIST, clean),
            Triple("character/$enc-all.nozomi", TagType.CHARACTER, clean),
            Triple("group/$enc-all.nozomi", TagType.GROUP, clean),
          )
        }
        probeTargets.map { (relPath, type, storedName) ->
          async(Dispatchers.IO) {
            val count = fetchNozomiTotalCountSmart(relPath)
            if (count > 0) {
              GalleryTag(id = "${type.apiType}:${storedName.lowercase()}".hashCode(), type = type, name = storedName, count = count)
            } else null
          }
        }.awaitAll().filterNotNull()
      }

      val trieHits = trieJob.await()
      absorb(trieHits)
      absorb(probeJob.await())

      if (trieHits.isEmpty()) {
        val dirHits = targetDirs.map { dir ->
          async(Dispatchers.IO) { fetchDirectoryPageOnce(dir, letter) }
        }.awaitAll().flatten()
        absorb(dirHits)
      }
    }
    collected.values.toList()
  }

  private fun encodeTagIndexChar(ch: Char): String = when (ch) {
    ' ' -> "_"
    '/' -> "slash"
    '.' -> "dot"
    else -> URLEncoder.encode(ch.toString(), "UTF-8")
  }

  private fun fetchHitomiTagIndex(field: String, term: String): List<GalleryTag> {
    val cleanTerm = term.replace('_', ' ').trim().lowercase()
    val url = if (cleanTerm.isEmpty()) {
      "$TAG_INDEX_HOST/$field.json"
    } else {
      val path = cleanTerm.map(::encodeTagIndexChar).joinToString("/")
      "$TAG_INDEX_HOST/$field/$path.json"
    }
    return parseHitomiTagIndexJson(fetchString(url))
  }

  override suspend fun fetchTagGlobalCount(
    source: GallerySource,
    tag: GalleryTag,
  ): Int = withContext(Dispatchers.IO) {
    val token = tag.toQueryToken(exclude = false, source = GallerySource.HITOMI).replace("\"", "")
    val relPaths = tokenToNozomiRelPaths(token, "all").distinct()
    if (relPaths.isEmpty()) return@withContext 0
    for (relPath in relPaths) {
      val c = fetchNozomiTotalCountSmart(relPath)
      if (c > 0) return@withContext c
    }
    0
  }

  private fun fetchDirectoryPageOnce(dir: String, letter: String): List<GalleryTag> {
    val pageKey = "$dir-$letter"
    if (!fetchedDirectoryPages.add(pageKey)) return emptyList()
    val html = runCatching { fetchString("https://hitomi.la/$pageKey.html") }.getOrNull()
    if (html.isNullOrBlank()) {
      fetchedDirectoryPages.remove(pageKey)
      return emptyList()
    }
    val out = ArrayList<GalleryTag>(512)
    allDirectoryLinkRegex.findAll(html).forEach { match ->
      val section = match.groupValues[1].lowercase()
      val rawSlug = match.groupValues[2]
      val rawLabelHtml = unescapeHtml(match.groupValues[3].replace(Regex("<[^>]+>"), ""))
      val hasFemaleSymbol = rawLabelHtml.contains('\u2640')
      val hasMaleSymbol = rawLabelHtml.contains('\u2642')
      val label = rawLabelHtml
        .replace("\u2640", "")
        .replace("\u2642", "")
        .trim()
      val count = match.groupValues[4].replace(",", "").toIntOrNull() ?: 0
      val decodedSlug = runCatching {
        URLDecoder.decode(rawSlug.replace("+", "%2B"), "UTF-8")
      }.getOrDefault(rawSlug).trim()
      if (decodedSlug.isBlank() && label.isBlank()) return@forEach

      val (type, name) = when (section) {
        "artist" -> TagType.ARTIST to (label.ifBlank { decodedSlug })
        "group" -> TagType.GROUP to (label.ifBlank { decodedSlug })
        "series" -> TagType.PARODY to (label.ifBlank { decodedSlug })
        "character" -> TagType.CHARACTER to (label.ifBlank { decodedSlug })
        else -> {
          val lowerSlug = decodedSlug.lowercase()
          val slugValue = when {
            lowerSlug.startsWith("female:") || lowerSlug.startsWith("male:") ->
              decodedSlug.substringAfter(':').trim()
            else -> decodedSlug
          }
          val cleanLabel = slugValue.ifBlank { label }
          val tagName = when {
            lowerSlug.startsWith("female:") || hasFemaleSymbol -> "female:$cleanLabel"
            lowerSlug.startsWith("male:") || hasMaleSymbol -> "male:$cleanLabel"
            else -> cleanLabel
          }
          TagType.TAG to tagName
        }
      }
      out.add(GalleryTag(id = "${type.apiType}:${name.lowercase()}".hashCode(), type = type, name = name, count = count))
    }
    if (out.isEmpty()) {
      fetchedDirectoryPages.remove(pageKey)
    }
    return out
  }

  private fun unescapeHtml(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&quot;", "\"")
      .replace("&#039;", "'")
      .replace("&#39;", "'")
      .replace("&#x27;", "'")
      .replace("&#9792;", "\u2640")
      .replace("&#9794;", "\u2642")
      .replace("&lt;", "<")
      .replace("&gt;", ">")

  private fun fetchNozomiTotalCount(url: String): Int {
    // Primary: 4-byte Range GET with identity encoding — returns exact uncompressed size in Content-Range!
    val rangeCount = runCatching {
      val request = Request.Builder()
        .url(url)
        .header("Range", "bytes=0-3")
        .header("Accept-Encoding", "identity")
        .get()
        .build()
      okHttpClient.newCall(request).execute().use { response ->
        if (response.code == 416 || response.code == 404) return@use 0
        if (!response.isSuccessful) return@use -1
        val contentRange = response.header("Content-Range")
        if (!contentRange.isNullOrBlank()) {
          val totalBytes = contentRange.substringAfter('/', "").trim().toLongOrNull()
          if (totalBytes != null && totalBytes > 0L) {
            return@use (totalBytes / 4L).toInt().coerceAtLeast(0)
          }
        }
        val contentLength = response.header("Content-Length")?.toLongOrNull()
        if (response.code == 200 && contentLength != null && contentLength > 0L) {
          return@use (contentLength / 4L).toInt().coerceAtLeast(0)
        }
        if (response.code == 200) {
          val bytes = response.body?.bytes()?.size ?: 0
          return@use (bytes / 4).coerceAtLeast(0)
        }
        -1
      }
    }.getOrDefault(-1)
    if (rangeCount >= 0) return rangeCount

    // Secondary fallback: HEAD with identity encoding
    return runCatching {
      val request = Request.Builder()
        .url(url)
        .header("Accept-Encoding", "identity")
        .head()
        .build()
      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use 0
        val len = response.header("Content-Length")?.toLongOrNull() ?: 0L
        (len / 4L).toInt().coerceAtLeast(0)
      }
    }.getOrDefault(0)
  }

  private suspend fun fetchGalleriesParallel(ids: List<Long>, gg: GgConfig): List<Gallery> =
    coroutineScope {
      val semaphore = Semaphore(permits = 6)
      ids.map { id ->
        async(Dispatchers.IO) {
          semaphore.withPermit {
            runCatching { fetchGalleryInfo(id, gg) }.getOrNull()
          }
        }
      }.awaitAll().filterNotNull()
    }

  private fun fetchGalleryInfo(id: Long, gg: GgConfig): Gallery {
    val js = fetchString("$LTN_HOST/galleries/$id.js")
    val jsonStr = js.substringAfter("=", missingDelimiterValue = js).trim().trimEnd(';')
    val obj = JSONObject(jsonStr)

    val title = obj.optString("title", "#$id")
    val jpnTitle = obj.optString("japanese_title", "").takeUnless { it == "null" }.orEmpty()
    val typeStr = obj.optString("type", "")
    val language = obj.optString("language", "").takeUnless { it == "null" }.orEmpty()
    val dateStr = obj.optString("date", "")
    val epochSeconds = parseHitomiDate(dateStr)

    val tags = mutableListOf<GalleryTag>()
    if (typeStr.isNotBlank()) {
      tags.add(GalleryTag(typeStr.hashCode(), TagType.CATEGORY, typeStr.lowercase()))
    }
    if (language.isNotBlank()) {
      tags.add(GalleryTag(language.hashCode(), TagType.LANGUAGE, language.lowercase()))
    }
    extractNamedArray(obj.optJSONArray("artists"), "artist", TagType.ARTIST, tags)
    extractNamedArray(obj.optJSONArray("groups"), "group", TagType.GROUP, tags)
    extractNamedArray(obj.optJSONArray("parodys"), "parody", TagType.PARODY, tags)
    extractNamedArray(obj.optJSONArray("characters"), "character", TagType.CHARACTER, tags)

    val tagsArr = obj.optJSONArray("tags")
    if (tagsArr != null) {
      for (i in 0 until tagsArr.length()) {
        val tObj = tagsArr.optJSONObject(i) ?: continue
        val rawName = tObj.optString("tag", "")
        if (rawName.isBlank()) continue
        val isFemale = tObj.opt("female").toString().let { it == "1" || it.equals("true", ignoreCase = true) }
        val isMale = tObj.opt("male").toString().let { it == "1" || it.equals("true", ignoreCase = true) }
        val label = when {
          isFemale -> "female:$rawName"
          isMale -> "male:$rawName"
          else -> rawName
        }
        tags.add(GalleryTag(label.hashCode(), TagType.TAG, label))
      }
    }

    val filesArr = obj.optJSONArray("files")
    val pages = mutableListOf<GalleryImage>()
    if (filesArr != null) {
      for (i in 0 until filesArr.length()) {
        val f = filesArr.optJSONObject(i) ?: continue
        val hash = f.optString("hash", "")
        if (hash.isBlank()) continue
        val width = f.optInt("width", 0)
        val height = f.optInt("height", 0)
        pages.add(
          GalleryImage(
            extension = "webp",
            width = width,
            height = height,
            directUrl = gg.webpUrl(hash),
            thumbUrl = gg.thumbUrl(hash),
            hash = hash,
          )
        )
      }
    }

    val firstPage = pages.firstOrNull()
    val coverUrl = firstPage?.thumbUrl?.ifBlank { firstPage.directUrl }.orEmpty()

    return Gallery(
      id = obj.optString("id", id.toString()).toLongOrNull() ?: id,
      source = GallerySource.HITOMI,
      mediaId = id.toString(),
      titleEnglish = title,
      titleJapanese = jpnTitle,
      titlePretty = title,
      cover = firstPage ?: GalleryImage(extension = "webp", directUrl = coverUrl, thumbUrl = coverUrl),
      thumbnail = firstPage ?: GalleryImage(extension = "webp", directUrl = coverUrl, thumbUrl = coverUrl),
      coverUrlOverride = coverUrl,
      pages = pages,
      tags = tags,
      numPages = pages.size,
      numFavorites = 0,
      uploadDateEpochSeconds = epochSeconds,
    )
  }

  private fun extractNamedArray(
    arr: JSONArray?,
    field: String,
    type: TagType,
    out: MutableList<GalleryTag>,
  ) {
    if (arr == null) return
    for (i in 0 until arr.length()) {
      val name = arr.optJSONObject(i)?.optString(field, "").orEmpty()
      if (name.isNotBlank()) {
        out.add(GalleryTag(name.hashCode(), type, name))
      }
    }
  }

  private suspend fun resolveAndIntersectTokens(
    tokens: List<String>,
    langSuffix: String,
  ): List<Long> = coroutineScope {
    val includeSets = tokens.map { tok ->
      async(Dispatchers.IO) {
        resolveSingleTokenIds(tok, langSuffix, includeExtendedNamespaces = false)
      }
    }.awaitAll()

    if (includeSets.any { it.isEmpty() }) return@coroutineScope emptyList()

    val sortedBySize = includeSets.sortedBy { it.size }
    var matched = sortedBySize.first()
    for (i in 1 until sortedBySize.size) {
      val otherSet = sortedBySize[i].toHashSet()
      matched = matched.filter { otherSet.contains(it) }
      if (matched.isEmpty()) break
    }
    matched
  }

  private suspend fun resolveSingleTokenIds(
    token: String,
    langSuffix: String,
    includeExtendedNamespaces: Boolean,
  ): List<Long> = coroutineScope {
    val primaryPaths = tokenToNozomiRelPaths(token, langSuffix, includeExtendedNamespaces)
    if (primaryPaths.isEmpty()) return@coroutineScope emptyList()

    suspend fun fetchUnion(paths: List<String>): List<Long> {
      val fetchedLists = paths.map { relPath ->
        async(Dispatchers.IO) {
          runCatching { fetchNozomiFullSmart(relPath, maxIds = 250_000) }.getOrNull()
        }
      }.awaitAll().filterNotNull().filter { it.isNotEmpty() }
      return when {
        fetchedLists.isEmpty() -> emptyList()
        fetchedLists.size == 1 -> fetchedLists.first()
        else -> fetchedLists.flatten().distinct().sortedDescending()
      }
    }

    var ids = fetchUnion(primaryPaths)

    // If a specific language suffix returned empty, intersect the "-all" tag file with index-{lang}.nozomi
    if (ids.isEmpty() && langSuffix != "all") {
      val allLangPaths = tokenToNozomiRelPaths(token, "all", includeExtendedNamespaces)
      val allIds = fetchUnion(allLangPaths)
      if (allIds.isNotEmpty()) {
        val langIndex = runCatching { fetchNozomiFullSmart("index-$langSuffix.nozomi", maxIds = 250_000) }
          .getOrDefault(emptyList())
          .toHashSet()
        if (langIndex.isNotEmpty()) {
          ids = allIds.filter { langIndex.contains(it) }
        }
      }
    }

    // If explicit female:/male: returned empty, fall back to ungendered tag/ in case Hitomi stores it ungendered
    if (ids.isEmpty()) {
      val clean = token.trim().lowercase()
      if (clean.startsWith("female:") || clean.startsWith("male:")) {
        val bare = clean.substringAfter(':').trim()
        if (bare.isNotBlank()) {
          val enc = encodeNozomiSegment(bare)
          ids = runCatching { fetchNozomiFullSmart("tag/$enc-$langSuffix.nozomi", maxIds = 250_000) }
            .getOrDefault(emptyList())
        }
      }
    }

    ids
  }

  private fun nozomiUrlVariants(relativePath: String): List<String> {
    val cleanRel = relativePath.trimStart('/')
    val rootUrl = "$LTN_HOST/$cleanRel"
    val nUrl = "$LTN_HOST/n/$cleanRel"
    return if (preferNPrefix) listOf(nUrl, rootUrl) else listOf(rootUrl, nUrl)
  }

  private fun fetchNozomiTotalCountSmart(relativePath: String): Int {
    for (url in nozomiUrlVariants(relativePath)) {
      val count = fetchNozomiTotalCount(url)
      if (count > 0) {
        if (url.contains("/n/")) preferNPrefix = true
        return count
      }
    }
    return 0
  }

  private fun fetchNozomiRangeSmart(relativePath: String, startByte: Int, endByte: Int): List<Long> {
    var lastError: Exception? = null
    for (url in nozomiUrlVariants(relativePath)) {
      try {
        val ids = fetchNozomiRange(url, startByte, endByte)
        if (ids.isNotEmpty()) {
          if (url.contains("/n/")) preferNPrefix = true
          return ids
        }
      } catch (e: Exception) {
        lastError = e
      }
    }
    if (lastError != null && startByte == 0) throw lastError
    return emptyList()
  }

  private fun fetchNozomiFullSmart(relativePath: String, maxIds: Int = 250_000): List<Long> {
    val now = System.currentTimeMillis()
    nozomiIdCache[relativePath]?.let { (ts, cached) ->
      if (now - ts < 5 * 60 * 1000L) return cached
    }
    for (url in nozomiUrlVariants(relativePath)) {
      val ids = runCatching { fetchNozomiFullPlain(url, maxIds) }.getOrNull()
      if (!ids.isNullOrEmpty()) {
        if (url.contains("/n/")) preferNPrefix = true
        if (nozomiIdCache.size > 120) nozomiIdCache.clear()
        nozomiIdCache[relativePath] = now to ids
        return ids
      }
    }
    return emptyList()
  }

  private fun fetchNozomiFullPlain(url: String, maxIds: Int = 250_000): List<Long> {
    val request = Request.Builder().url(url).get().build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("Hitomi index HTTP ${response.code}")
      }
      val stream = response.body?.byteStream() ?: return emptyList()
      val maxBytes = maxIds * 4
      val out = java.io.ByteArrayOutputStream()
      val buf = ByteArray(16 * 1024)
      var total = 0
      while (total < maxBytes) {
        val toRead = minOf(buf.size, maxBytes - total)
        val n = stream.read(buf, 0, toRead)
        if (n <= 0) break
        out.write(buf, 0, n)
        total += n
      }
      val bytes = out.toByteArray()
      val count = bytes.size / 4
      val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
      val ids = ArrayList<Long>(count)
      repeat(count) {
        val raw = buffer.int.toLong() and 0xFFFFFFFFL
        if (raw > 0L) ids.add(raw)
      }
      return ids
    }
  }

  private fun fetchNozomiRange(url: String, startByte: Int, endByte: Int): List<Long> {
    val request = Request.Builder()
      .url(url)
      .header("Range", "bytes=$startByte-$endByte")
      .get()
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (response.code == 416) return emptyList()
      if (!response.isSuccessful) {
        throw IOException("Hitomi index HTTP ${response.code}")
      }
      val bytes = response.body?.bytes() ?: return emptyList()
      val count = bytes.size / 4
      val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
      val ids = ArrayList<Long>(count)
      repeat(count) {
        val raw = buffer.int.toLong() and 0xFFFFFFFFL
        if (raw > 0L) ids.add(raw)
      }
      return ids
    }
  }

  private fun fetchString(url: String): String {
    val request = Request.Builder().url(url).get().build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("Hitomi HTTP ${response.code} for $url")
      }
      return response.body?.string().orEmpty()
    }
  }

  private fun tokenizeQuery(query: String): List<String> {
    // First group unquoted multi-word values after an explicit namespace until the next namespace or -negation
    val nsBoundary = Regex(
      """(?<=^|\s)(-?(?:female|male|tag|artist|group|series|parody|character|language|type|category):)([^"\r\n]+?)(?=\s+(?:-?(?:female|male|tag|artist|group|series|parody|character|language|type|category|pages):|-\S)|$)""",
      RegexOption.IGNORE_CASE,
    )
    val normalized = nsBoundary.replace(query.trim()) { match ->
      val prefix = match.groupValues[1]
      val rawVal = match.groupValues[2].trim()
      if (rawVal.contains(' ')) "$prefix\"$rawVal\"" else "$prefix$rawVal"
    }
    val regex = Regex("""-?\w+:"[^"]+"|-?"[^"]+"|\S+""")
    return regex.findAll(normalized).map { it.value.replace("\"", "") }.toList()
  }

  private fun encodeNozomiSegment(raw: String): String {
    val normalized = raw.replace('_', ' ').trim()
    return URLEncoder.encode(normalized, "UTF-8")
      .replace("+", "%20")
      .replace("%3A", ":")
      .replace("%27", "'")
      .replace("%28", "(")
      .replace("%29", ")")
      .replace("%21", "!")
      .replace("%7E", "~")
      .replace("%2A", "*")
  }

  private fun resolveSinglePopularTokenIds(
    token: String,
    popularPeriod: String,
    langSuffix: String,
  ): List<Long> {
    val sanitized = token.replace("\u2640", "").replace("\u2642", "").trim()
    val colon = sanitized.indexOf(':')
    val (ns, rawVal) = if (colon > 0) {
      sanitized.substring(0, colon).lowercase() to sanitized.substring(colon + 1).trim().lowercase()
    } else {
      "tag" to sanitized.lowercase()
    }
    if (rawVal.isBlank()) return emptyList()
    val encoded = encodeNozomiSegment(rawVal)
    val relPath = when (ns) {
      "female", "male" -> "tag/popular/$popularPeriod/$ns:$encoded-$langSuffix.nozomi"
      "artist", "group", "character" -> "$ns/popular/$popularPeriod/$encoded-$langSuffix.nozomi"
      "parody", "series" -> "series/popular/$popularPeriod/$encoded-$langSuffix.nozomi"
      "category", "type" -> "type/popular/$popularPeriod/${encodeNozomiSegment(rawVal.replace(" ", "").replace("_", ""))}-$langSuffix.nozomi"
      else -> "tag/popular/$popularPeriod/$encoded-$langSuffix.nozomi"
    }
    return runCatching { fetchNozomiFullSmart(relPath, maxIds = 250_000) }.getOrDefault(emptyList())
  }

  private fun tokenToNozomiRelPaths(
    token: String,
    langSuffix: String = "all",
    includeExtendedNamespaces: Boolean = false,
  ): List<String> {
    val sanitized = token.replace("\u2640", "").replace("\u2642", "").trim()
    val colon = sanitized.indexOf(':')
    val (ns, rawVal) = if (colon > 0) {
      sanitized.substring(0, colon).lowercase() to sanitized.substring(colon + 1).trim().lowercase()
    } else {
      "tag" to sanitized.lowercase()
    }
    if (rawVal.isBlank()) return emptyList()
    val encoded = encodeNozomiSegment(rawVal)
    return when (ns) {
      "language" -> listOf("index-$encoded.nozomi")
      "artist" -> listOf("artist/$encoded-$langSuffix.nozomi")
      "group" -> listOf("group/$encoded-$langSuffix.nozomi")
      "parody", "series" -> listOf("series/$encoded-$langSuffix.nozomi")
      "character" -> listOf("character/$encoded-$langSuffix.nozomi")
      "category", "type" -> {
        val compactType = rawVal.replace(" ", "").replace("_", "")
        listOf("type/${encodeNozomiSegment(compactType)}-$langSuffix.nozomi")
      }
      "female" -> listOf("tag/female:$encoded-$langSuffix.nozomi")
      "male" -> listOf("tag/male:$encoded-$langSuffix.nozomi")
      else -> buildList {
        add("tag/$encoded-$langSuffix.nozomi")
        add("tag/female:$encoded-$langSuffix.nozomi")
        add("tag/male:$encoded-$langSuffix.nozomi")
        if (includeExtendedNamespaces) {
          add("series/$encoded-$langSuffix.nozomi")
          add("artist/$encoded-$langSuffix.nozomi")
          add("character/$encoded-$langSuffix.nozomi")
          add("group/$encoded-$langSuffix.nozomi")
        }
      }
    }
  }

  private fun parseHitomiDate(dateStr: String): Long {
    if (dateStr.isBlank()) return 0L
    return runCatching {
      val clean = dateStr.substringBeforeLast("-").substringBeforeLast("+").trim()
      val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
      (sdf.parse(clean)?.time ?: 0L) / 1000L
    }.getOrDefault(0L)
  }
}
