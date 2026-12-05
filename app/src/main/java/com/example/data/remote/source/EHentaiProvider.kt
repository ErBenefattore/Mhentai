package com.example.data.remote.source

import com.example.data.remote.CloudflareChallengeException
import com.example.data.remote.ExHentaiAuthRequiredException
import com.example.model.CategoryFilter
import com.example.model.Gallery
import com.example.model.GalleryImage
import com.example.model.GalleryPageResult
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.SortOrder
import com.example.model.TagCatalogBatch
import com.example.model.TagType
import com.example.model.resolveEffectiveNamespace
import com.example.model.stripExplicitNamespacePrefix
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real E-Hentai (e-hentai.org) and ExHentai (exhentai.org) source provider.
 * Uses HTML listing extraction + official E-Hentai JSON-RPC api.php (gdata) + lazy page image resolver.
 */
class EHentaiProvider(
  private val okHttpClient: OkHttpClient,
) : SourceProvider {

  private val resolvedPageUrlCache = ConcurrentHashMap<String, String>()
  private val nextCursorByQueryPage = ConcurrentHashMap<String, String>()
  private val galleryLinkRegex = Regex("""https?://(?:e-hentai|exhentai)\.org/g/(\d+)/([0-9a-f]+)/""")
  private val nextCursorRegex = Regex("""[?&]next=(\d+)""", RegexOption.IGNORE_CASE)
  private val unextAnchorRegex = Regex("""<a[^>]+id="unext"[^>]+href="([^"]+)"|<a[^>]+href="([^"]+)"[^>]+id="unext"""", RegexOption.IGNORE_CASE)
  private val viewerLinkRegex = Regex("""https?://(?:e-hentai|exhentai)\.org/s/([0-9a-f]+)/(\d+)-(\d+)""")
  private val fullImageRegex = Regex("""<img\s+id="img"\s+src="([^"]+)"""")
  private val fallbackImageRegex = Regex("""<img[^>]+id="img"[^>]+src="([^"]+)"""")
  private val reverseImageRegex = Regex("""<img[^>]+src="([^"]+)"[^>]+id="img"""")

  private fun baseUrlFor(source: GallerySource): String =
    if (source == GallerySource.EXHENTAI) "https://exhentai.org" else "https://e-hentai.org"

  override suspend fun getExplore(
    source: GallerySource,
    page: Int,
    sortOrder: SortOrder,
    languageFilter: String,
    categoryFilters: Set<CategoryFilter>,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val host = baseUrlFor(source)
    val queryParts = mutableListOf<String>()
    if (languageFilter.isNotBlank()) {
      queryParts.add(formatEhExactTag("", "language", languageFilter))
    }
    blacklistedTags.forEach { tag ->
      formatEhBlacklistToken(tag)?.let { queryParts.add(it) }
    }

    val validEh = CategoryFilter.forSource(source)
    val selectedBits = categoryFilters.filter { it in validEh }.mapNotNull { it.ehBit }
    val hasCategoryFilter = selectedBits.isNotEmpty() && selectedBits.size < validEh.size
    val fCats = if (hasCategoryFilter) (1023 - selectedBits.sum()).coerceIn(0, 1023) else null

    val cursorBaseKey = "explore:${source.key}:${sortOrder.name}:${languageFilter.lowercase()}:${fCats ?: -1}:${blacklistedTags.joinToString(",")}"
    val url = if (sortOrder != SortOrder.RECENT && queryParts.isEmpty() && !hasCategoryFilter && page == 1) {
      "$host/popular"
    } else {
      val params = mutableListOf<String>()
      if (page > 1) {
        val cursor = nextCursorByQueryPage["$cursorBaseKey:$page"]
        if (!cursor.isNullOrBlank()) {
          params.add("next=$cursor")
        } else {
          params.add("page=${(page - 1).coerceAtLeast(0)}")
        }
      }
      fCats?.let { params.add("f_cats=$it") }
      if (queryParts.isNotEmpty()) {
        params.add("f_search=${URLEncoder.encode(queryParts.joinToString(" "), "UTF-8")}")
      }
      if (params.isEmpty()) "$host/" else "$host/?${params.joinToString("&")}"
    }

    val html = fetchHtml(source, url)
    val pairs = extractGalleryPairs(html)
    if (pairs.isEmpty()) {
      return@withContext GalleryPageResult(
        galleries = emptyList(),
        numPages = page,
        perPage = 25,
        hasMore = false,
      )
    }

    val nextCursor = extractNextCursor(html) ?: pairs.lastOrNull()?.first?.toString()
    if (!nextCursor.isNullOrBlank()) {
      nextCursorByQueryPage["$cursorBaseKey:${page + 1}"] = nextCursor
    }

    val galleries = fetchGDataBatch(source, pairs)
    val hasNext = html.contains("id=\"unext\"") || html.contains("dnext") || pairs.size >= 20
    GalleryPageResult(
      galleries = galleries,
      numPages = if (hasNext) page + 1 else page,
      perPage = 25,
      hasMore = hasNext,
    )
  }

  override suspend fun search(
    source: GallerySource,
    rawQuery: String,
    page: Int,
    sortOrder: SortOrder,
    blacklistedTags: List<String>,
  ): GalleryPageResult = withContext(Dispatchers.IO) {
    val host = baseUrlFor(source)
    val (cleanedQuery, fCats) = extractCategoriesForEH(rawQuery)
    val converted = if (cleanedQuery.isNotBlank()) convertToEHQuery(cleanedQuery) else ""
    val parts = mutableListOf<String>()
    if (converted.isNotBlank()) {
      parts.add(converted)
    }
    blacklistedTags.forEach { tag ->
      val bare = tag.trim().lowercase().substringAfter(':').replace("\"", "").trim()
      val excl = formatEhBlacklistToken(tag) ?: return@forEach
      val explicitlyIncluded = bare.isNotBlank() &&
        Regex("""(?<!-)(?:[a-z]+:)?"?${Regex.escape(bare)}\$?"?""", RegexOption.IGNORE_CASE)
          .containsMatchIn(converted)
      if (!explicitlyIncluded && !converted.contains(excl, ignoreCase = true)) {
        parts.add(excl)
      }
    }

    val searchJoined = parts.joinToString(" ").trim()
    val cursorBaseKey = "search:${source.key}:${fCats ?: -1}:$searchJoined"
    val params = mutableListOf<String>()
    if (page > 1) {
      val cursor = nextCursorByQueryPage["$cursorBaseKey:$page"]
      if (!cursor.isNullOrBlank()) {
        params.add("next=$cursor")
      } else {
        params.add("page=${(page - 1).coerceAtLeast(0)}")
      }
    }
    fCats?.let { params.add("f_cats=$it") }
    if (searchJoined.isNotEmpty()) {
      params.add("f_search=${URLEncoder.encode(searchJoined, "UTF-8")}")
    }
    val url = if (params.isEmpty()) "$host/" else "$host/?${params.joinToString("&")}"

    var html = fetchHtml(source, url)
    var pairs = extractGalleryPairs(html)

    // Fallback: for a single positive namespaced tag on page 1, also try E-Hentai's native /tag/<ns>:<name> endpoint
    if (pairs.isEmpty() && page == 1 && fCats == null && searchJoined.isNotEmpty()) {
      val singleTagPath = extractSingleEhTagPath(searchJoined)
      if (singleTagPath != null) {
        val tagHtml = runCatching { fetchHtml(source, "$host/tag/$singleTagPath") }.getOrNull()
        if (!tagHtml.isNullOrBlank()) {
          val tagPairs = extractGalleryPairs(tagHtml)
          if (tagPairs.isNotEmpty()) {
            html = tagHtml
            pairs = tagPairs
          }
        }
      }
    }

    if (pairs.isEmpty()) {
      return@withContext GalleryPageResult(
        galleries = emptyList(),
        numPages = page,
        perPage = 25,
        hasMore = false,
      )
    }

    val nextCursor = extractNextCursor(html) ?: pairs.lastOrNull()?.first?.toString()
    if (!nextCursor.isNullOrBlank()) {
      nextCursorByQueryPage["$cursorBaseKey:${page + 1}"] = nextCursor
    }

    val galleries = fetchGDataBatch(source, pairs)
    val hasNext = html.contains("id=\"unext\"") || html.contains("dnext") || pairs.size >= 20
    GalleryPageResult(
      galleries = galleries,
      numPages = if (hasNext) page + 1 else page,
      perPage = 25,
      hasMore = hasNext,
    )
  }

  override suspend fun getDetail(
    source: GallerySource,
    galleryId: Long,
    existingToken: String,
  ): Gallery = withContext(Dispatchers.IO) {
    val host = baseUrlFor(source)
    var token = existingToken
    if (token.isBlank()) {
      throw IOException("Missing E-Hentai gallery token for #$galleryId. Open from Explore or Search.")
    }

    val meta = fetchGDataBatch(source, listOf(galleryId to token)).firstOrNull()
      ?: throw IOException("Unable to fetch metadata for gallery #$galleryId")

    // Scrape gallery thumbnail pages (40 thumbnails per page by default; fetch up to 5 pages = 200 pages)
    val viewerByPageNum = linkedMapOf<Int, String>()
    val totalPages = meta.numPages.coerceAtLeast(1)
    val listingPagesToFetch = ((totalPages - 1) / 40 + 1).coerceIn(1, 5)

    for (p in 0 until listingPagesToFetch) {
      val pageHtml = runCatching {
        fetchHtml(source, "$host/g/$galleryId/$token/?p=$p&nw=session")
      }.getOrNull() ?: break

      var addedOnPage = 0
      viewerLinkRegex.findAll(pageHtml).forEach { match ->
        val pToken = match.groupValues[1]
        val gid = match.groupValues[2].toLongOrNull() ?: return@forEach
        val pageNum = match.groupValues[3].toIntOrNull() ?: return@forEach
        if (gid == galleryId && !viewerByPageNum.containsKey(pageNum)) {
          viewerByPageNum[pageNum] = "$host/s/$pToken/$gid-$pageNum"
          addedOnPage++
        }
      }
      if (addedOnPage == 0) break
      if (viewerByPageNum.size >= totalPages) break
    }

    val pages = (1..totalPages).map { pageNum ->
      val viewerUrl = viewerByPageNum[pageNum].orEmpty()
      GalleryImage(
        extension = "jpg",
        width = 0,
        height = 0,
        directUrl = resolvedPageUrlCache[viewerUrl].orEmpty(),
        viewerUrl = viewerUrl,
        thumbUrl = meta.coverUrlOverride,
      )
    }

    meta.copy(pages = pages)
  }

  override suspend fun getRelated(
    source: GallerySource,
    galleryId: Long,
  ): List<Gallery> = emptyList()

  override suspend fun resolvePageImageUrl(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): String = withContext(Dispatchers.IO) {
    val pageSpec = gallery.pages.getOrNull(pageIndexZeroBased)
      ?: throw IOException("Page ${pageIndexZeroBased + 1} unavailable")

    if (pageSpec.directUrl.isNotBlank()) return@withContext pageSpec.directUrl

    val viewerUrl = pageSpec.viewerUrl
    if (viewerUrl.isBlank()) {
      throw IOException("Missing E-Hentai viewer link for page ${pageIndexZeroBased + 1}")
    }

    resolvedPageUrlCache[viewerUrl]?.let { return@withContext it }

    val html = fetchHtml(gallery.source, viewerUrl)
    val rawUrl = fullImageRegex.find(html)?.groupValues?.getOrNull(1)
      ?: fallbackImageRegex.find(html)?.groupValues?.getOrNull(1)
      ?: reverseImageRegex.find(html)?.groupValues?.getOrNull(1)
      ?: throw IOException("Could not parse image URL from E-Hentai viewer page")

    val cleanUrl = rawUrl.replace("&amp;", "&")
    resolvedPageUrlCache[viewerUrl] = cleanUrl
    cleanUrl
  }

  override suspend fun syncFullTagCatalog(
    source: GallerySource,
    onBatch: suspend (TagCatalogBatch) -> Unit,
  ): Unit = withContext(Dispatchers.IO) {
    // 1. Download complete official EhTagTranslation full E-Hentai / ExHentai tag database (~55,000+ tags across all namespaces)
    val dbUrls = listOf(
      "https://github.com/EhTagTranslation/Database/releases/latest/download/db.text.json.gz",
      "https://cdn.jsdelivr.net/gh/EhTagTranslation/DatabaseReleases@master/db.text.json",
      "https://raw.githubusercontent.com/EhTagTranslation/DatabaseReleases/master/db.text.json.gz",
      "https://raw.githubusercontent.com/EhTagTranslation/DatabaseReleases/master/db.text.json",
      "https://cdn.jsdelivr.net/gh/EhTagTranslation/DatabaseReleases@master/db.raw.json",
    )

    for (url in dbUrls) {
      val parsedTags = runCatching { downloadEhTagDatabase(url) }.getOrNull()
      if (!parsedTags.isNullOrEmpty()) {
        onBatch(TagCatalogBatch(tags = parsedTags, estimatedSiteTotalTags = parsedTags.size))
        break
      }
    }

    // 2. Also harvest live trending tags from E-Hentai/ExHentai popular feed
    runCatching {
      val host = baseUrlFor(source)
      val html = fetchHtml(source, "$host/popular")
      val pairs = extractGalleryPairs(html)
      if (pairs.isNotEmpty()) {
        val popTags = fetchGDataBatch(source, pairs).flatMap { it.tags }
        if (popTags.isNotEmpty()) {
          onBatch(TagCatalogBatch(tags = popTags, estimatedSiteTotalTags = 0))
        }
      }
    }
    Unit
  }

  override suspend fun searchRemoteTags(
    source: GallerySource,
    query: String,
    namespaceFilterKey: String?,
  ): List<GalleryTag> = withContext(Dispatchers.IO) {
    val clean = query.replace("\"", "").replace('_', ' ').replace(Regex("""\s+"""), " ").trim()
    if (clean.length < 2) return@withContext emptyList()
    val candidates = buildList {
      if (!namespaceFilterKey.isNullOrBlank() && !clean.contains(':')) {
        add("$namespaceFilterKey:$clean")
      }
      add(clean)
    }.distinct()

    val endpoints = if (source == GallerySource.EXHENTAI) {
      listOf(
        "https://exhentai.org/api.php",
        "https://s.exhentai.org/api.php",
        "https://api.e-hentai.org/api.php",
        "https://e-hentai.org/api.php",
      )
    } else {
      listOf(
        "https://api.e-hentai.org/api.php",
        "https://e-hentai.org/api.php",
      )
    }

    val merged = linkedMapOf<String, GalleryTag>()
    val host = baseUrlFor(source)
    for (effectiveText in candidates) {
      val payload = JSONObject()
        .put("method", "tagsuggest")
        .put("text", effectiveText)
        .toString()

      for (apiEndpoint in endpoints) {
        val parsed = runCatching {
          val originHost = if (apiEndpoint.contains("exhentai")) "https://exhentai.org" else "https://e-hentai.org"
          val request = Request.Builder()
            .url(apiEndpoint)
            .header("Origin", originHost)
            .header("Referer", "$originHost/")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
          okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList()
            val raw = response.body?.string().orEmpty()
            val root = JSONObject(raw)
            val out = mutableListOf<GalleryTag>()

            fun consumeEntry(idHint: Int, entry: JSONObject) {
              val ns = entry.optString("ns", "").lowercase().trim()
              val tn = entry.optString("tn", "").trim()
              if (tn.isNotBlank()) {
                out.add(buildEhTag(ns, tn, idHint))
              }
              // Also include canonical master tag if tagsuggest returned a synonym
              val mns = entry.optString("mns", "").lowercase().trim()
              val mn = entry.optString("mn", "").trim()
              if (mn.isNotBlank() && (mns != ns || !mn.equals(tn, ignoreCase = true))) {
                out.add(buildEhTag(mns.ifBlank { ns }, mn, "$mns:$mn".hashCode()))
              }
            }

            val tagsObj = root.optJSONObject("tags")
            if (tagsObj != null) {
              val keys = tagsObj.keys()
              while (keys.hasNext()) {
                val idStr = keys.next()
                val entry = tagsObj.optJSONObject(idStr) ?: continue
                consumeEntry(idStr.toIntOrNull() ?: idStr.hashCode(), entry)
              }
            } else {
              val tagsArr = root.optJSONArray("tags")
              if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                  val entry = tagsArr.optJSONObject(i) ?: continue
                  consumeEntry(entry.optInt("id", i), entry)
                }
              }
            }
            out
          }
        }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) {
          parsed.forEach { t -> merged["${t.type.apiType}:${t.name.lowercase()}"] = t }
          break
        }
      }
      if (merged.isNotEmpty()) break
    }

    // Direct live /tag/<ns>:<term> probe fallback if tagsuggest returned no exact match
    val bareClean = clean.substringAfter(':').trim()
    val hasExactMatch = merged.values.any {
      stripExplicitNamespacePrefix(it.name).equals(bareClean, ignoreCase = true)
    }
    if (!hasExactMatch && bareClean.length >= 3) {
      val probeNamespaces = when (namespaceFilterKey?.lowercase()) {
        "female", "male", "mixed", "other", "location", "temp", "artist", "parody", "character", "group", "cosplayer", "reclass" ->
          listOf(namespaceFilterKey.lowercase())
        else -> listOf("female", "male", "mixed", "other")
      }
      for (ns in probeNamespaces) {
        val encodedTag = URLEncoder.encode("$ns:$bareClean", "UTF-8").replace("%3A", ":")
        val count = runCatching {
          parseResultCountFromHtml(fetchHtml(source, "$host/tag/$encodedTag"))
        }.getOrDefault(0)
        if (count > 0) {
          val tag = buildEhTag(ns, bareClean, "$ns:$bareClean".hashCode()).copy(count = count)
          merged["${tag.type.apiType}:${tag.name.lowercase()}"] = tag
        }
      }
    }

    merged.values.toList()
  }

  override suspend fun fetchTagGlobalCount(
    source: GallerySource,
    tag: GalleryTag,
  ): Int = withContext(Dispatchers.IO) {
    val ns = resolveEffectiveNamespace(tag.type, tag.name, source)
    val bare = stripExplicitNamespacePrefix(tag.name).replace('_', ' ').trim()
    if (bare.isBlank()) return@withContext 0
    val host = baseUrlFor(source)
    val urls = if (ns == "category") {
      val bit = when (bare.lowercase().replace(" ", "")) {
        "doujinshi" -> 2
        "manga" -> 4
        "artistcg" -> 8
        "gamecg" -> 16
        "imageset" -> 32
        "cosplay" -> 64
        "asianporn" -> 128
        "non-h", "nonh" -> 256
        "western" -> 512
        "misc" -> 1
        else -> null
      } ?: return@withContext 0
      listOf("$host/?f_cats=${(1023 - bit).coerceIn(0, 1023)}")
    } else if (ns == "tag") {
      val searchExpr = if (bare.contains(' ')) "\"$bare\"" else bare
      listOf(
        "$host/tag/${URLEncoder.encode(bare, "UTF-8")}",
        "$host/?f_cats=0&f_search=${URLEncoder.encode(searchExpr, "UTF-8")}",
        "$host/?f_cats=0&f_sh=on&f_search=${URLEncoder.encode(searchExpr, "UTF-8")}",
      )
    } else {
      val encodedTag = URLEncoder.encode("$ns:$bare", "UTF-8").replace("%3A", ":")
      val exactSearch = formatEhExactTag("", ns, bare)
      listOf(
        "$host/tag/$encodedTag",
        "$host/?f_cats=0&f_search=${URLEncoder.encode(exactSearch, "UTF-8")}",
        "$host/?f_cats=0&f_sh=on&f_search=${URLEncoder.encode(exactSearch, "UTF-8")}",
      )
    }
    for (url in urls) {
      val count = runCatching {
        val html = fetchHtml(source, url)
        parseResultCountFromHtml(html)
      }.getOrDefault(0)
      if (count > 0) return@withContext count
    }
    0
  }

  private fun parseResultCountFromHtml(html: String): Int {
    val plain = html
      .replace(Regex("""<script\b[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<style\b[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<[^>]+>"""), " ")
      .replace("&nbsp;", " ")
      .replace(Regex("""\s+"""), " ")

    val found = Regex("""Found\s+(?:about\s+)?([\d,]+)\s+results?""", RegexOption.IGNORE_CASE)
      .find(plain)?.groupValues?.getOrNull(1)
      ?: Regex("""Showing\s+[\d,]+\s*[-–—]\s*[\d,]+\s+of\s+(?:about\s+)?([\d,]+)""", RegexOption.IGNORE_CASE)
        .find(plain)?.groupValues?.getOrNull(1)
      ?: Regex("""Showing\s+([\d,]+)\s+results?""", RegexOption.IGNORE_CASE)
        .find(plain)?.groupValues?.getOrNull(1)
    if (!found.isNullOrBlank()) {
      return found.replace(",", "").toIntOrNull() ?: 0
    }
    // Single-page small result sets sometimes omit the banner; fall back to visible gallery count if not empty
    if (!plain.contains("No unfiltered results", ignoreCase = true) &&
      !plain.contains("No hits found", ignoreCase = true)
    ) {
      val pairs = extractGalleryPairs(html)
      if (pairs.isNotEmpty()) return pairs.size
    }
    return 0
  }

  private fun formatEhBlacklistToken(raw: String): String? {
    val clean = raw.trim().lowercase().removePrefix("-")
    if (clean.isEmpty()) return null
    val colon = clean.indexOf(':')
    return if (colon > 0) {
      val ns = clean.substring(0, colon)
      val value = clean.substring(colon + 1).trim().replace("\"", "").replace('_', ' ')
      if (value.isBlank()) return null
      if (ns == "tag") {
        if (value.contains(' ')) "-\"$value\"" else "-$value"
      } else {
        formatEhExactTag("-", ns, value)
      }
    } else {
      val value = clean.replace("\"", "").replace('_', ' ')
      if (value.contains(' ')) "-\"$value\"" else "-$value"
    }
  }

  private fun downloadEhTagDatabase(url: String): List<GalleryTag> {
    val request = Request.Builder()
      .url(url)
      .header("Accept-Encoding", "identity")
      .get()
      .build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return emptyList()
      val body = response.body ?: return emptyList()
      val buffered = java.io.BufferedInputStream(body.byteStream())
      buffered.mark(4)
      val b0 = buffered.read()
      val b1 = buffered.read()
      buffered.reset()
      val isGzip = (b0 == 0x1F && b1 == 0x8B)
      val jsonText = if (isGzip) {
        GZIPInputStream(buffered).bufferedReader(Charsets.UTF_8).use { it.readText() }
      } else {
        buffered.bufferedReader(Charsets.UTF_8).use { it.readText() }
      }
      val root = JSONObject(jsonText)
      val dataArr = root.optJSONArray("data") ?: return emptyList()
      val out = ArrayList<GalleryTag>(60_000)
      for (i in 0 until dataArr.length()) {
        val group = dataArr.optJSONObject(i) ?: continue
        val ns = group.optString("namespace", "").lowercase().trim()
        if (ns.isBlank() || ns == "rows") continue
        val tagMap = group.optJSONObject("data") ?: continue
        val keys = tagMap.keys()
        while (keys.hasNext()) {
          val rawName = keys.next().trim()
          if (rawName.isBlank()) continue
          out.add(buildEhTag(ns, rawName, "$ns:$rawName".hashCode()))
        }
      }
      return out
    }
  }

  private fun buildEhTag(ns: String, rawName: String, id: Int): GalleryTag {
    val mappedType = when (ns) {
      "artist", "cosplayer" -> TagType.ARTIST
      "parody" -> TagType.PARODY
      "character" -> TagType.CHARACTER
      "group" -> TagType.GROUP
      "language" -> TagType.LANGUAGE
      "category", "reclass" -> TagType.CATEGORY
      else -> TagType.TAG
    }
    val storedName = if (ns in setOf("female", "male", "mixed", "other", "location", "cosplayer", "reclass", "temp")) {
      "$ns:$rawName"
    } else {
      rawName
    }
    return GalleryTag(id = id, type = mappedType, name = storedName, count = 0)
  }

  private fun fetchHtml(source: GallerySource, url: String): String {
    val request = Request.Builder().url(url).get().build()
    okHttpClient.newCall(request).execute().use { response ->
      val code = response.code
      val contentType = response.header("Content-Type").orEmpty().lowercase()
      val body = response.body?.string().orEmpty()

      if (source == GallerySource.EXHENTAI &&
        (contentType.startsWith("image/") || body.isBlank() || body.length < 200)
      ) {
        throw ExHentaiAuthRequiredException(
          "ExHentai returned Sad Panda. Sign in with an eligible E-Hentai account."
        )
      }

      if (code == 403 || code == 503 || body.contains("Just a moment", ignoreCase = true)) {
        throw CloudflareChallengeException(
          source = source,
          challengeUrl = "${baseUrlFor(source)}/",
          httpCode = code,
        )
      }
      if (!response.isSuccessful) {
        throw IOException("${source.displayName} returned HTTP $code")
      }
      return body
    }
  }

  private fun extractGalleryPairs(html: String): List<Pair<Long, String>> {
    val seen = linkedMapOf<Long, String>()
    galleryLinkRegex.findAll(html).forEach { match ->
      val id = match.groupValues[1].toLongOrNull() ?: return@forEach
      val token = match.groupValues[2]
      if (!seen.containsKey(id)) {
        seen[id] = token
      }
    }
    return seen.entries.take(25).map { it.key to it.value }
  }

  private fun fetchGDataBatch(
    source: GallerySource,
    pairs: List<Pair<Long, String>>,
  ): List<Gallery> {
    if (pairs.isEmpty()) return emptyList()

    val gidList = JSONArray()
    pairs.forEach { (gid, token) ->
      gidList.put(JSONArray().put(gid).put(token))
    }

    val payload = JSONObject()
      .put("method", "gdata")
      .put("gidlist", gidList)
      .put("namespace", 1)
      .toString()

    val apiEndpoint = if (source == GallerySource.EXHENTAI) {
      "https://exhentai.org/api.php"
    } else {
      "https://api.e-hentai.org/api.php"
    }

    val request = Request.Builder()
      .url(apiEndpoint)
      .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("${source.displayName} API returned HTTP ${response.code}")
      }
      val raw = response.body?.string().orEmpty()
      val root = JSONObject(raw)
      val array = root.optJSONArray("gmetadata") ?: return emptyList()

      val result = mutableListOf<Gallery>()
      for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        if (obj.has("error")) continue

        val gid = obj.optLong("gid", 0L)
        val token = obj.optString("token", "")
        val title = unescapeHtml(obj.optString("title", "#$gid"))
        val titleJpn = unescapeHtml(obj.optString("title_jpn", ""))
        val thumb = obj.optString("thumb", "")
        val category = obj.optString("category", "")
        val fileCount = obj.optString("filecount", "0").toIntOrNull() ?: 0
        val posted = obj.optString("posted", "0").toLongOrNull() ?: 0L
        val rating = (obj.optString("rating", "0").toDoubleOrNull() ?: 0.0) * 100.0

        val tagsJson = obj.optJSONArray("tags")
        val tags = mutableListOf<GalleryTag>()
        if (category.isNotBlank()) {
          tags.add(GalleryTag(id = category.hashCode(), type = TagType.CATEGORY, name = category.lowercase()))
        }
        if (tagsJson != null) {
          for (t in 0 until tagsJson.length()) {
            val rawTag = tagsJson.optString(t, "")
            if (rawTag.isBlank()) continue
            val colonIdx = rawTag.indexOf(':')
            if (colonIdx > 0) {
              val ns = rawTag.substring(0, colonIdx).lowercase()
              val name = rawTag.substring(colonIdx + 1)
              val mappedType = when (ns) {
                "artist", "cosplayer" -> TagType.ARTIST
                "parody" -> TagType.PARODY
                "character" -> TagType.CHARACTER
                "group" -> TagType.GROUP
                "language" -> TagType.LANGUAGE
                "category", "reclass" -> TagType.CATEGORY
                else -> TagType.TAG
              }
              val displayName = if (ns in setOf("female", "male", "mixed", "other", "location", "cosplayer", "reclass", "temp")) {
                "$ns:$name"
              } else {
                name
              }
              tags.add(GalleryTag(id = rawTag.hashCode(), type = mappedType, name = displayName))
            } else {
              tags.add(GalleryTag(id = rawTag.hashCode(), type = TagType.TAG, name = rawTag))
            }
          }
        }

        result.add(
          Gallery(
            id = gid,
            source = source,
            sourceToken = token,
            mediaId = gid.toString(),
            titleEnglish = title,
            titleJapanese = titleJpn,
            titlePretty = title,
            cover = GalleryImage(extension = "jpg", directUrl = thumb, thumbUrl = thumb),
            thumbnail = GalleryImage(extension = "jpg", directUrl = thumb, thumbUrl = thumb),
            coverUrlOverride = thumb,
            pages = emptyList(),
            tags = tags,
            numPages = fileCount,
            numFavorites = rating.toInt(),
            uploadDateEpochSeconds = posted,
          )
        )
      }
      return result
    }
  }

  private fun extractCategoriesForEH(rawQuery: String): Pair<String, Int?> {
    val includeBits = mutableSetOf<Int>()
    val excludeBits = mutableSetOf<Int>()
    val tokenRegex = Regex("""(-?)category:(?:"([^"]+)"|(\S+))""", RegexOption.IGNORE_CASE)
    val stripped = tokenRegex.replace(rawQuery) { match ->
      val negated = match.groupValues[1] == "-"
      val rawCat = (match.groupValues[2].ifBlank { match.groupValues[3] }).trim().lowercase()
      val bit = when (rawCat.replace(" ", "")) {
        "doujinshi" -> 2
        "manga" -> 4
        "artistcg" -> 8
        "gamecg" -> 16
        "imageset" -> 32
        "cosplay" -> 64
        "asianporn" -> 128
        "non-h", "nonh" -> 256
        "western" -> 512
        "misc" -> 1
        else -> null
      }
      if (bit != null) {
        if (negated) excludeBits.add(bit) else includeBits.add(bit)
        ""
      } else {
        match.value
      }
    }
    val fCats = when {
      includeBits.isNotEmpty() -> (1023 - includeBits.sum()).coerceIn(0, 1023)
      excludeBits.isNotEmpty() -> excludeBits.sum().coerceIn(0, 1023)
      else -> null
    }
    return stripped to fCats
  }

  private val ehExactNamespaces = setOf(
    "female", "male", "mixed", "other", "location", "artist", "cosplayer",
    "parody", "character", "group", "language", "reclass", "temp",
  )

  private fun formatEhExactTag(prefix: String, ns: String, rawValue: String): String {
    val cleanNs = if (ns.equals("series", ignoreCase = true)) "parody" else ns.lowercase().trim()
    val cleanVal = rawValue
      .replace("\"", "")
      .replace('_', ' ')
      .removeSuffix("$")
      .replace(Regex("""\s+"""), " ")
      .trim()
    if (cleanVal.isEmpty()) return ""
    // CRITICAL E-Hentai syntax: for multi-word/special tags, '$' MUST be INSIDE the closing quote!
    val needsQuotes = cleanVal.any { it.isWhitespace() || it == '-' || it == '\'' || it == '/' || it == '.' }
    return if (needsQuotes) {
      "$prefix$cleanNs:\"$cleanVal$\""
    } else {
      "$prefix$cleanNs:$cleanVal$"
    }
  }

  private fun extractNextCursor(html: String): String? {
    val anchorHref = unextAnchorRegex.find(html)?.groupValues?.getOrNull(1)
    if (!anchorHref.isNullOrBlank()) {
      nextCursorRegex.find(anchorHref)?.groupValues?.getOrNull(1)?.let { return it }
    }
    return null
  }

  private fun extractSingleEhTagPath(searchJoined: String): String? {
    val trimmed = searchJoined.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("-")) return null
    val match = Regex("""^([a-z]+):(?:"([^"]+)\$"|([^\s"]+)\$)$""", RegexOption.IGNORE_CASE)
      .matchEntire(trimmed) ?: return null
    val ns = match.groupValues[1].lowercase()
    if (ns !in ehExactNamespaces) return null
    val value = (match.groupValues[2].ifBlank { match.groupValues[3] }).trim()
    if (value.isBlank()) return null
    return URLEncoder.encode("$ns:$value", "UTF-8").replace("%3A", ":")
  }

  private fun convertToEHQuery(rawQuery: String): String {
    // Strip nhentai-only pages:>=N operators
    val cleaned = rawQuery
      .replace(Regex("""pages:[<>]=?\d+""", RegexOption.IGNORE_CASE), "")
      .trim()
    if (cleaned.isBlank()) return ""

    // Group unquoted multi-word values after explicit E-Hentai namespaces up to the next namespace or -negation
    val grouped = groupUnquotedEhNamespacePhrases(cleaned)

    // Tokenize quoted & unquoted clauses and apply exact E-Hentai tag syntax ($ inside quotes!)
    val tokenRegex = Regex("""(-?)([a-zA-Z]+):"([^"]+)"\$?|(-?)"([^"]+)"|(\S+)""")
    val out = mutableListOf<String>()
    tokenRegex.findAll(grouped).forEach { match ->
      val nsNeg = match.groupValues[1]
      val ns = match.groupValues[2].lowercase()
      val nsQuotedVal = match.groupValues[3]
      val bareNeg = match.groupValues[4]
      val bareQuotedVal = match.groupValues[5]
      val plain = match.groupValues[6]

      when {
        ns.isNotEmpty() -> {
          val normalizedNs = if (ns == "series") "parody" else ns
          val cleanVal = nsQuotedVal.replace('_', ' ').removeSuffix("$").trim()
          if (cleanVal.isBlank()) return@forEach
          if (normalizedNs == "tag") {
            out.add(if (cleanVal.contains(' ')) "$nsNeg\"$cleanVal\"" else "$nsNeg$cleanVal")
          } else if (normalizedNs in ehExactNamespaces) {
            out.add(formatEhExactTag(nsNeg, normalizedNs, cleanVal))
          } else {
            out.add(if (cleanVal.contains(' ')) "$nsNeg$normalizedNs:\"$cleanVal\"" else "$nsNeg$normalizedNs:$cleanVal")
          }
        }
        bareQuotedVal.isNotEmpty() -> {
          val cleanVal = bareQuotedVal.replace('_', ' ').trim()
          if (cleanVal.isNotBlank()) out.add("$bareNeg\"$cleanVal\"")
        }
        plain.isNotEmpty() -> {
          val isNeg = plain.startsWith("-")
          val prefix = if (isNeg) "-" else ""
          val body = plain.removePrefix("-")
          val colon = body.indexOf(':')
          if (colon > 0) {
            val pNs = body.substring(0, colon).lowercase().let { if (it == "series") "parody" else it }
            val pVal = body.substring(colon + 1).replace("\"", "").replace('_', ' ').removeSuffix("$").trim()
            if (pVal.isBlank()) return@forEach
            if (pNs == "tag") {
              out.add(if (pVal.contains(' ')) "$prefix\"$pVal\"" else "$prefix$pVal")
            } else if (pNs in ehExactNamespaces) {
              out.add(formatEhExactTag(prefix, pNs, pVal))
            } else {
              out.add("$prefix$pNs:$pVal")
            }
          } else {
            out.add(plain)
          }
        }
      }
    }
    return out.filter { it.isNotBlank() }.joinToString(" ").trim()
  }

  private fun groupUnquotedEhNamespacePhrases(input: String): String {
    val allNs = ehExactNamespaces + setOf("series", "tag", "category", "uploader")
    val parts = mutableListOf<String>()
    var i = 0
    while (i < input.length) {
      while (i < input.length && input[i].isWhitespace()) i++
      if (i >= input.length) break

      val start = i
      var inQuotes = false
      while (i < input.length) {
        val ch = input[i]
        if (ch == '"') inQuotes = !inQuotes
        else if (ch.isWhitespace() && !inQuotes) break
        i++
      }
      val word = input.substring(start, i)
      val body = word.removePrefix("-")
      val colon = body.indexOf(':')
      val isUnquotedNs = colon > 0 &&
        !body.contains('"') &&
        body.substring(0, colon).lowercase() in allNs

      if (isUnquotedNs) {
        val negPrefix = if (word.startsWith("-")) "-" else ""
        val ns = body.substring(0, colon).lowercase()
        val valueParts = mutableListOf<String>()
        val firstVal = body.substring(colon + 1).removeSuffix("$")
        if (firstVal.isNotEmpty()) valueParts.add(firstVal)

        while (i < input.length) {
          val saveIdx = i
          while (i < input.length && input[i].isWhitespace()) i++
          if (i >= input.length) break
          val nextStart = i
          var nq = false
          while (i < input.length) {
            val ch = input[i]
            if (ch == '"') nq = !nq
            else if (ch.isWhitespace() && !nq) break
            i++
          }
          val nextWord = input.substring(nextStart, i)
          val nextBody = nextWord.removePrefix("-")
          val nextColon = nextBody.indexOf(':')
          val nextIsBoundary = nextWord.startsWith("-") ||
            nextWord.startsWith("\"") ||
            (nextColon > 0 && nextBody.substring(0, nextColon).lowercase() in allNs)
          if (nextIsBoundary) {
            i = saveIdx
            break
          }
          valueParts.add(nextWord.removeSuffix("$"))
        }

        val combined = valueParts.joinToString(" ").replace('_', ' ').trim()
        if (combined.contains(' ')) {
          parts.add("$negPrefix$ns:\"$combined\"")
        } else if (combined.isNotEmpty()) {
          parts.add("$negPrefix$ns:$combined")
        }
      } else {
        parts.add(word)
      }
    }
    return parts.joinToString(" ")
  }

  private fun unescapeHtml(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&quot;", "\"")
      .replace("&#039;", "'")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
}
