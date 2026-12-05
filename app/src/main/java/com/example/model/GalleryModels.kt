package com.example.model

enum class GallerySource(
  val key: String,
  val shortLabel: String,
  val displayName: String,
  val defaultHost: String,
  val baseUrl: String,
) {
  NHENTAI("nh", "nH", "nhentai.net", "nhentai.net", "https://nhentai.net"),
  EHENTAI("eh", "EH", "E-Hentai", "e-hentai.org", "https://e-hentai.org"),
  EXHENTAI("exh", "ExH", "ExHentai", "exhentai.org", "https://exhentai.org"),
  HITOMI("hitomi", "Hitomi", "Hitomi.la", "hitomi.la", "https://hitomi.la");

  companion object {
    fun fromKey(raw: String?): GallerySource =
      entries.firstOrNull { it.key.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
        ?: NHENTAI
  }
}

enum class WebViewAuthMode {
  CLOUDFLARE_CHALLENGE,
  EXHENTAI_LOGIN,
}

data class WebViewAuthRequest(
  val source: GallerySource,
  val targetUrl: String,
  val mode: WebViewAuthMode,
  val reason: String,
)

enum class SortOrder(val apiValue: String?, val label: String) {
  RECENT(null, "Latest"),
  POPULAR_TODAY("popular-today", "Today"),
  POPULAR_WEEK("popular-week", "This Week"),
  POPULAR_ALL("popular", "All Time"),
}

enum class CategoryFilter(
  val key: String,
  val label: String,
  val shortLabel: String,
  val nhentaiQuery: String? = null,
  val ehBit: Int? = null,
  val hitomiType: String? = null,
) {
  DOUJINSHI("doujinshi", "Doujinshi", "Doujin", "category:doujinshi", 2, "doujinshi"),
  MANGA("manga", "Manga", "Manga", "category:manga", 4, "manga"),
  ARTIST_CG("artistcg", "Artist CG", "Artist CG", "category:artistcg", 8, "artistcg"),
  GAME_CG("gamecg", "Game CG", "Game CG", "category:gamecg", 16, "gamecg"),
  WESTERN("western", "Western", "Western", "category:western", 512, null),
  IMAGE_SET("imageset", "Image Set", "Image Set", "category:imageset", 32, "imageset"),
  NON_H("nonh", "Non-H", "Non-H", null, 256, null),
  COSPLAY("cosplay", "Cosplay", "Cosplay", null, 64, null),
  ASIAN_PORN("asianporn", "Asian Porn", "Asian Porn", null, 128, null),
  ANIME("anime", "Anime", "Anime", null, null, "anime"),
  MISC("misc", "Misc", "Misc", "category:misc", 1, null);

  companion object {
    /**
     * Exact native categories/types supported by each source website:
     * - nhentai.net: No explore category toggle (emptyList)
     * - E-Hentai / ExHentai: Doujinshi, Manga, Artist CG, Game CG, Western, Non-H, Image Set, Cosplay, Asian Porn, Misc (10)
     * - Hitomi.la: Doujinshi, Manga, Artist CG, Game CG, Image Set, Anime (6)
     */
    fun forSource(source: GallerySource): List<CategoryFilter> = when (source) {
      GallerySource.NHENTAI -> emptyList()
      GallerySource.EHENTAI, GallerySource.EXHENTAI -> listOf(
        DOUJINSHI, MANGA, ARTIST_CG, GAME_CG, WESTERN, NON_H, IMAGE_SET, COSPLAY, ASIAN_PORN, MISC
      )
      GallerySource.HITOMI -> listOf(
        DOUJINSHI, MANGA, ARTIST_CG, GAME_CG, IMAGE_SET, ANIME
      )
    }
  }
}

enum class ReadingMode(val label: String, val shortLabel: String) {
  RTL("Right to Left (Manga)", "RTL"),
  LTR("Left to Right", "LTR"),
  WEBTOON("Vertical Strip", "Strip"),
}

enum class ThemeMode(val label: String) {
  SYSTEM("System"),
  LIGHT("Light"),
  DARK("Dark"),
}

enum class GridDensity(val label: String, val fixedColumns: Int?) {
  AUTO("Auto", null),
  TWO("2 Columns", 2),
  THREE("3 Columns", 3),
  FOUR("4 Columns", 4),
}

enum class TagType(val apiType: String, val displayName: String, val queryPrefix: String) {
  TAG("tag", "Tags", "tag"),
  ARTIST("artist", "Artists", "artist"),
  PARODY("parody", "Parodies", "parody"),
  CHARACTER("character", "Characters", "character"),
  GROUP("group", "Groups", "group"),
  LANGUAGE("language", "Languages", "language"),
  CATEGORY("category", "Categories", "category");

  companion object {
    fun fromApi(raw: String): TagType = when (raw.trim().lowercase()) {
      "tag", "tags", "female", "male", "mixed", "other", "temp", "location" -> TAG
      "artist", "artists", "cosplayer" -> ARTIST
      "parody", "parodies", "series" -> PARODY
      "character", "characters" -> CHARACTER
      "group", "groups", "circle" -> GROUP
      "language", "languages" -> LANGUAGE
      "category", "categories", "type", "reclass" -> CATEGORY
      else -> entries.firstOrNull { it.apiType.equals(raw, ignoreCase = true) } ?: TAG
    }
  }
}

enum class TagTaxonomyBucket(val key: String, val displayName: String) {
  NHENTAI("nh", "nhentai.net"),
  EHENTAI("eh", "E-Hentai / ExHentai"),
  HITOMI("hitomi", "Hitomi.la");

  companion object {
    fun forSource(source: GallerySource): TagTaxonomyBucket = when (source) {
      GallerySource.NHENTAI -> NHENTAI
      GallerySource.EHENTAI, GallerySource.EXHENTAI -> EHENTAI
      GallerySource.HITOMI -> HITOMI
    }
  }
}

data class SiteTagIndexStats(
  val bucket: TagTaxonomyBucket,
  val indexedTagCount: Int = 0,
  val globalTotalTagCount: Int = 0,
  val isSyncing: Boolean = false,
  val isSearchingRemote: Boolean = false,
) {
  val displayGlobalTagCount: Int
    get() = maxOf(globalTotalTagCount, indexedTagCount)
}

data class TagCatalogBatch(
  val tags: List<GalleryTag>,
  val estimatedSiteTotalTags: Int = 0,
)

private val EXPLICIT_SUB_NAMESPACES = setOf(
  "female",
  "male",
  "mixed",
  "other",
  "location",
  "cosplayer",
  "reclass",
  "temp",
  "uploader",
)

fun validNamespacesForSource(source: GallerySource): Set<String> = when (source) {
  GallerySource.NHENTAI -> setOf("tag", "artist", "parody", "character", "group", "language", "category")
  GallerySource.EHENTAI, GallerySource.EXHENTAI -> setOf(
    "female", "male", "mixed", "other", "location", "artist", "cosplayer",
    "parody", "character", "group", "language", "reclass", "temp", "category", "uploader",
  )
  GallerySource.HITOMI -> setOf(
    "female", "male", "tag", "artist", "series", "character", "group", "language", "type",
  )
}

fun resolveEffectiveNamespace(type: TagType, rawName: String, source: GallerySource): String {
  val trimmed = rawName.trim()
  val colonIdx = trimmed.indexOf(':')
  if (colonIdx > 0) {
    val prefix = trimmed.substring(0, colonIdx).lowercase()
    if (prefix in EXPLICIT_SUB_NAMESPACES) return prefix
  }
  return when (type) {
    TagType.PARODY -> if (source == GallerySource.HITOMI) "series" else "parody"
    TagType.CATEGORY -> if (source == GallerySource.HITOMI) "type" else "category"
    else -> type.queryPrefix
  }
}

fun stripExplicitNamespacePrefix(rawName: String): String {
  val trimmed = rawName
    .replace("\u2640", "")
    .replace("\u2642", "")
    .trim()
  val colonIdx = trimmed.indexOf(':')
  if (colonIdx > 0) {
    val prefix = trimmed.substring(0, colonIdx).lowercase()
    if (prefix in EXPLICIT_SUB_NAMESPACES) {
      return trimmed.substring(colonIdx + 1).trim()
    }
  }
  return trimmed
}

private fun formatTagQueryValue(value: String): String {
  val clean = value.replace("\"", "").trim()
  val needsQuotes = clean.any { ch ->
    ch.isWhitespace() || ch == '-' || ch == '\'' || ch == '/' || ch == '+' || ch == '&'
  }
  return if (needsQuotes) "\"$clean\"" else clean
}

data class GalleryTag(
  val id: Int,
  val type: TagType,
  val name: String,
  val count: Int = 0,
) {
  fun effectiveNamespace(source: GallerySource): String =
    resolveEffectiveNamespace(type, name, source)

  val bareName: String
    get() = stripExplicitNamespacePrefix(name)

  fun toQueryToken(exclude: Boolean = false, source: GallerySource = GallerySource.NHENTAI): String {
    val prefix = if (exclude) "-" else ""
    val ns = effectiveNamespace(source)
    val value = bareName
    return "$prefix$ns:${formatTagQueryValue(value)}"
  }
}

data class GalleryImage(
  val extension: String = "jpg",
  val width: Int = 0,
  val height: Int = 0,
  val directUrl: String = "",
  val viewerUrl: String = "",
  val thumbUrl: String = "",
  val hash: String = "",
) {
  val aspectRatio: Float
    get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 0.71f
}

data class Gallery(
  val id: Long,
  val source: GallerySource = GallerySource.NHENTAI,
  val sourceToken: String = "",
  val mediaId: String = "",
  val titleEnglish: String = "",
  val titleJapanese: String = "",
  val titlePretty: String = "",
  val cover: GalleryImage = GalleryImage(),
  val thumbnail: GalleryImage = GalleryImage(),
  val coverUrlOverride: String = "",
  val pages: List<GalleryImage> = emptyList(),
  val tags: List<GalleryTag> = emptyList(),
  val numPages: Int = 0,
  val numFavorites: Int = 0,
  val uploadDateEpochSeconds: Long = 0L,
  val scanlator: String = "",
  val isFavorite: Boolean = false,
  val isDownloaded: Boolean = false,
  val downloadedPages: Int = 0,
  val downloadSizeBytes: Long = 0L,
  val lastReadPage: Int = 0,
  val lastReadAt: Long = 0L,
) {
  val storageKey: String
    get() = makeStorageKey(source, id)

  val displayTitle: String
    get() = titlePretty.ifBlank { titleEnglish.ifBlank { titleJapanese.ifBlank { "#$id" } } }

  val languageCode: String
    get() {
      val langTag = tags.firstOrNull { it.type == TagType.LANGUAGE && it.name != "translated" }?.name
      return when (langTag?.lowercase()) {
        "english" -> "EN"
        "japanese" -> "JP"
        "chinese" -> "CN"
        "korean" -> "KR"
        else -> ""
      }
    }

  val languageTags: List<String>
    get() = tags
      .filter { it.type == TagType.LANGUAGE }
      .map { it.bareName.lowercase() }
      .filter { it != "translated" && it != "rewrite" }

  val isNonEnglish: Boolean
    get() {
      val langNames = languageTags
      if ("english" in langNames || "speechless" in langNames || "text cleaned" in langNames) {
        return false
      }
      if (langNames.isNotEmpty()) return true
      return titleJapanese.isNotBlank() && titleJapanese.any { ch ->
        val code = ch.code
        code in 0x3040..0x30FF || code in 0x4E00..0x9FFF || code in 0xAC00..0xD7AF
      }
    }

  val primaryArtist: String
    get() = tags.firstOrNull { it.type == TagType.ARTIST }?.name.orEmpty()

  val readingProgressFraction: Float
    get() = if (numPages > 0 && lastReadPage > 0) {
      (lastReadPage.toFloat() / numPages.toFloat()).coerceIn(0f, 1f)
    } else 0f

  fun coverUrl(thumbHost: String = DEFAULT_THUMB_HOST): String {
    if (coverUrlOverride.isNotBlank()) return coverUrlOverride
    if (cover.directUrl.isNotBlank()) return cover.directUrl
    if (cover.thumbUrl.isNotBlank()) return cover.thumbUrl
    return "https://$thumbHost/galleries/$mediaId/cover.${cover.extension}"
  }

  fun pageThumbUrl(pageIndexZeroBased: Int, thumbHost: String = DEFAULT_THUMB_HOST): String {
    val spec = pages.getOrNull(pageIndexZeroBased)
    if (spec != null && spec.thumbUrl.isNotBlank()) return spec.thumbUrl
    if (spec != null && spec.directUrl.isNotBlank()) return spec.directUrl
    val ext = spec?.extension ?: "jpg"
    return "https://$thumbHost/galleries/$mediaId/${pageIndexZeroBased + 1}t.$ext"
  }

  fun pageUrl(pageIndexZeroBased: Int, imageHost: String = DEFAULT_IMAGE_HOST): String {
    val spec = pages.getOrNull(pageIndexZeroBased)
    if (spec != null && spec.directUrl.isNotBlank()) return spec.directUrl
    val ext = spec?.extension ?: "jpg"
    return "https://$imageHost/galleries/$mediaId/${pageIndexZeroBased + 1}.$ext"
  }

  fun galleryWebUrl(nhentaiBaseUrl: String = DEFAULT_API_BASE_URL): String =
    when (source) {
      GallerySource.NHENTAI -> "${nhentaiBaseUrl.trimEnd('/')}/g/$id/"
      GallerySource.EHENTAI -> "https://e-hentai.org/g/$id/$sourceToken/"
      GallerySource.EXHENTAI -> "https://exhentai.org/g/$id/$sourceToken/"
      GallerySource.HITOMI -> "https://hitomi.la/galleries/$id.html"
    }

  companion object {
    const val DEFAULT_API_BASE_URL = "https://nhentai.net"
    const val DEFAULT_IMAGE_HOST = "i3.nhentai.net"
    const val DEFAULT_THUMB_HOST = "t3.nhentai.net"
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun makeStorageKey(source: GallerySource, id: Long): String = "${source.key}_$id"

    fun parseStorageKey(storageKey: String): Pair<GallerySource, Long> {
      val idx = storageKey.indexOf('_')
      if (idx <= 0) {
        return GallerySource.NHENTAI to (storageKey.toLongOrNull() ?: 0L)
      }
      val src = GallerySource.fromKey(storageKey.substring(0, idx))
      val id = storageKey.substring(idx + 1).toLongOrNull() ?: 0L
      return src to id
    }
  }
}

data class TagFilterChip(
  val type: TagType,
  val name: String,
  val excluded: Boolean = false,
) {
  fun effectiveNamespace(source: GallerySource): String =
    resolveEffectiveNamespace(type, name, source)

  fun displayToken(source: GallerySource): String {
    val ns = effectiveNamespace(source)
    val value = stripExplicitNamespacePrefix(name)
    return "$ns:$value"
  }

  fun toQueryToken(source: GallerySource = GallerySource.NHENTAI): String {
    val prefix = if (excluded) "-" else ""
    val ns = effectiveNamespace(source)
    val value = stripExplicitNamespacePrefix(name)
    return "$prefix$ns:${formatTagQueryValue(value)}"
  }
}

data class ParsedSearchQuery(
  val chips: List<TagFilterChip>,
  val remainingText: String,
  val minPages: String = "",
  val maxPages: String = "",
)

private val QUERY_KNOWN_NAMESPACES = setOf(
  "tag", "female", "male", "mixed", "other", "location", "artist", "cosplayer",
  "parody", "series", "character", "group", "language", "category",
  "type", "reclass", "temp", "uploader",
)

/**
 * Parses a composite search query string (including quoted multi-word tags, namespaces,
 * exclusions, and page operators) back into structured TagFilterChip pills + free text.
 */
fun parseSearchQueryToChips(rawQuery: String): ParsedSearchQuery {
  val trimmed = rawQuery.trim()
  if (trimmed.isEmpty()) return ParsedSearchQuery(emptyList(), "")

  val tokenRegex = Regex("""(-?)([a-zA-Z]+):(?:"([^"]+)"|([^\s"]+))|(-?"[^"]+")|(\S+)""")
  val chips = mutableListOf<TagFilterChip>()
  val remainder = mutableListOf<String>()
  var minPages = ""
  var maxPages = ""

  for (match in tokenRegex.findAll(trimmed)) {
    val ns = match.groupValues[2].lowercase()
    if (ns.isNotEmpty()) {
      val excluded = match.groupValues[1] == "-"
      val rawVal = (match.groupValues[3].ifBlank { match.groupValues[4] })
        .trim()
        .removeSuffix("$")
        .trim()
      if (ns == "pages") {
        val minM = Regex("""^>=?(\d+)$""").find(rawVal)
        val maxM = Regex("""^<=?(\d+)$""").find(rawVal)
        if (minM != null) {
          minPages = minM.groupValues[1]
        } else if (maxM != null) {
          maxPages = maxM.groupValues[1]
        } else {
          remainder.add(match.value)
        }
        continue
      }
      if (ns in QUERY_KNOWN_NAMESPACES && rawVal.isNotBlank()) {
        val type = TagType.fromApi(ns)
        val storedName = if (ns in EXPLICIT_SUB_NAMESPACES) "$ns:${rawVal.lowercase()}" else rawVal.lowercase()
        val dedupe = chips.indexOfFirst { it.type == type && it.name.equals(storedName, ignoreCase = true) }
        val chip = TagFilterChip(type = type, name = storedName, excluded = excluded)
        if (dedupe >= 0) chips[dedupe] = chip else chips.add(chip)
        continue
      }
    }
    remainder.add(match.value)
  }

  return ParsedSearchQuery(
    chips = chips,
    remainingText = remainder.joinToString(" ").trim(),
    minPages = minPages,
    maxPages = maxPages,
  )
}

/**
 * Combines an existing search query with a tapped tag (either replacing it if already present
 * or appending it as include/exclude) while preserving multi-word quoting and site namespaces.
 */
fun combineSearchQueryWithTag(
  baseQuery: String,
  tag: GalleryTag,
  source: GallerySource,
  excluded: Boolean,
): String {
  val parsed = parseSearchQueryToChips(baseQuery)
  val cleanName = tag.name.trim().lowercase()
  if (cleanName.isEmpty()) return baseQuery.trim()
  val updatedChips = parsed.chips.filterNot {
    it.type == tag.type && it.name.equals(cleanName, ignoreCase = true)
  } + TagFilterChip(type = tag.type, name = cleanName, excluded = excluded)

  val parts = mutableListOf<String>()
  if (parsed.remainingText.isNotBlank()) parts.add(parsed.remainingText)
  updatedChips.forEach { parts.add(it.toQueryToken(source)) }
  if (source == GallerySource.NHENTAI) {
    if (parsed.minPages.isNotBlank()) parts.add("pages:>=${parsed.minPages}")
    if (parsed.maxPages.isNotBlank()) parts.add("pages:<=${parsed.maxPages}")
  }
  return parts.joinToString(" ").trim()
}

enum class DownloadStatus {
  QUEUED,
  DOWNLOADING,
  COMPLETED,
  FAILED,
  CANCELLED,
}

data class DownloadProgress(
  val storageKey: String,
  val galleryId: Long,
  val title: String,
  val downloadedPages: Int,
  val totalPages: Int,
  val status: DownloadStatus,
  val errorMessage: String? = null,
) {
  val fraction: Float
    get() = if (totalPages > 0) (downloadedPages.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) else 0f
}

data class UserPreferences(
  val activeSource: GallerySource = GallerySource.NHENTAI,
  val exHentaiEligible: Boolean = false,
  val themeMode: ThemeMode = ThemeMode.DARK,
  val pureBlack: Boolean = false,
  val dynamicColor: Boolean = true,
  val gridDensity: GridDensity = GridDensity.AUTO,
  val privacyBlur: Boolean = false,
  val defaultReadingMode: ReadingMode = ReadingMode.RTL,
  val keepScreenOn: Boolean = true,
  val autoTranslateNonEnglish: Boolean = false,
  val translationEngineMode: com.example.data.ai.TranslationEngineMode = com.example.data.ai.TranslationEngineMode.GEMINI_NATURAL,
  val preferredLanguage: String = "",
  val blacklistedTags: List<String> = emptyList(),
  val apiBaseUrl: String = Gallery.DEFAULT_API_BASE_URL,
  val imageCdnHost: String = Gallery.DEFAULT_IMAGE_HOST,
  val thumbCdnHost: String = Gallery.DEFAULT_THUMB_HOST,
  val customUserAgent: String = Gallery.DEFAULT_USER_AGENT,
  val nhentaiCookie: String = "",
  val ehentaiCookie: String = "",
  val hitomiCookie: String = "",
  val hapticStrength: Int = 70,
)

data class GalleryPageResult(
  val galleries: List<Gallery>,
  val numPages: Int,
  val perPage: Int,
  val hasMore: Boolean = true,
)
