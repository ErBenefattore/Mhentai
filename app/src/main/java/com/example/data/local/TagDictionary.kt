package com.example.data.local

import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import com.example.model.resolveEffectiveNamespace
import com.example.model.stripExplicitNamespacePrefix

enum class SuggestionOrigin {
  DICTIONARY,
  OBSERVED,
  OPERATOR,
}

data class TagSuggestion(
  val name: String,
  val namespaceKey: String,
  val type: TagType,
  val definition: String,
  val count: Int = 0,
  val origin: SuggestionOrigin = SuggestionOrigin.DICTIONARY,
  val isOperator: Boolean = false,
  val insertTemplate: String? = null,
  val defaultExclude: Boolean = false,
) {
  /** Clean display label without duplicating the namespace prefix already shown in NamespaceBadge. */
  val displayLabel: String
    get() = if (isOperator) name else stripExplicitNamespacePrefix(name)
}

/**
 * High-speed per-site tag autocomplete & definition engine designed to search 50,000+ tags per site
 * off the main thread while merging site-native definitions with live global gallery counts.
 */
object TagDictionary {

  private val definitionsByBucket: Map<TagTaxonomyBucket, Map<String, String>> =
    TagTaxonomyBucket.entries.associateWith { bucket ->
      SiteTagCatalogs.entriesFor(bucket)
        .filterNot { it.isOperator }
        .associate { "${it.namespaceKey}:${it.name.lowercase()}" to it.definition }
    }

  private val bareDefinitionsByBucket: Map<TagTaxonomyBucket, Map<String, String>> =
    TagTaxonomyBucket.entries.associateWith { bucket ->
      SiteTagCatalogs.entriesFor(bucket)
        .filterNot { it.isOperator }
        .associate { stripExplicitNamespacePrefix(it.name).lowercase() to it.definition }
    }

  private val aliasesByBucket: Map<TagTaxonomyBucket, Map<String, List<String>>> =
    TagTaxonomyBucket.entries.associateWith { bucket ->
      SiteTagCatalogs.entriesFor(bucket)
        .filterNot { it.isOperator || it.aliases.isEmpty() }
        .associate { "${it.namespaceKey}:${it.name.lowercase()}" to it.aliases }
    }

  private val bareAliasesByBucket: Map<TagTaxonomyBucket, Map<String, List<String>>> =
    TagTaxonomyBucket.entries.associateWith { bucket ->
      SiteTagCatalogs.entriesFor(bucket)
        .filterNot { it.isOperator || it.aliases.isEmpty() }
        .associate { stripExplicitNamespacePrefix(it.name).lowercase() to it.aliases }
    }

  fun lookupDefinition(source: GallerySource, type: TagType, name: String): String {
    val bucket = TagTaxonomyBucket.forSource(source)
    val ns = resolveEffectiveNamespace(type, name, source)
    val lower = name.trim().lowercase()
    val bare = stripExplicitNamespacePrefix(lower)

    definitionsByBucket[bucket]?.get("$ns:$lower")?.let { return it }
    definitionsByBucket[bucket]?.get("$ns:$ns:$bare")?.let { return it }
    bareDefinitionsByBucket[bucket]?.get(bare)?.let { return it }

    val siteLabel = source.displayName
    return when (ns) {
      "female" -> "Female tag on $siteLabel."
      "male" -> "Male tag on $siteLabel."
      "mixed" -> "Mixed-namespace tag on $siteLabel."
      "other" -> "Format/metadata tag on $siteLabel."
      "location" -> "Location tag on $siteLabel."
      "temp" -> "Temporary tag on $siteLabel."
      "uploader" -> "Uploader on $siteLabel."
      "cosplayer" -> "Cosplayer on $siteLabel."
      "reclass" -> "Reclassification tag on $siteLabel."
      "artist" -> "Artist on $siteLabel."
      "parody" -> "Parody / franchise on $siteLabel."
      "series" -> "Series / franchise on $siteLabel."
      "character" -> "Character on $siteLabel."
      "group" -> "Circle / group on $siteLabel."
      "language" -> "Language filter on $siteLabel."
      "type" -> "Gallery release type on $siteLabel."
      "category" -> "Gallery category on $siteLabel."
      else -> "Tag on $siteLabel."
    }
  }

  /**
   * Computes ranked autocomplete suggestions strictly scoped to [activeSource]'s taxonomy
   * and [indexedTags] (persisted full catalog + live remote tags + browsed tags) for that site.
   * Optimized to scan 50,000+ tags in a few milliseconds on Dispatchers.Default.
   */
  fun suggest(
    rawInput: String,
    activeSource: GallerySource,
    indexedTags: List<GalleryTag>,
    namespaceFilterKey: String? = null,
    operatorsOnly: Boolean = false,
    limit: Int = 80,
  ): List<TagSuggestion> {
    val bucket = TagTaxonomyBucket.forSource(activeSource)
    val siteEntries = SiteTagCatalogs.entriesFor(bucket)

    val activeToken = extractActiveToken(rawInput)
    val isNegated = activeToken.startsWith("-")
    val body = activeToken.removePrefix("-").trim()

    val colonIdx = body.indexOf(':')
    var explicitNs: String? = null
    var queryTerm = body.lowercase()
    var isRawOperatorClause = false

    if (colonIdx > 0) {
      val rawNs = body.substring(0, colonIdx).lowercase()
      val afterColon = body.substring(colonIdx + 1).trim().removePrefix("\"").lowercase()
      val resolvedNs = normalizeTypedNamespace(rawNs, bucket)
      if (resolvedNs == "pages" || resolvedNs == "uploaded") {
        isRawOperatorClause = true
        queryTerm = body.lowercase()
      } else if (resolvedNs != null) {
        explicitNs = resolvedNs
        queryTerm = afterColon
      }
    }

    if (!isRawOperatorClause) {
      queryTerm = queryTerm
        .removePrefix("\"")
        .replace('_', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()
    }
    val queryWords = if (queryTerm.isBlank() || isRawOperatorClause) {
      emptyList()
    } else {
      queryTerm.split(' ').filter { it.isNotEmpty() }
    }

    val effectiveNsFilter = explicitNs ?: namespaceFilterKey
    val scored = LinkedHashMap<String, Pair<Int, TagSuggestion>>(256)
    val hasSyncedCatalog = indexedTags.size >= 100
    val alwaysAllowSeedNs = setOf("language", "category", "type", "reclass")

    // 1. Site-specific operators, finite meta-namespaces, and offline fallback dictionary
    for (entry in siteEntries) {
      if (operatorsOnly && !entry.isOperator) continue
      if (!operatorsOnly && isRawOperatorClause &&
        !entry.name.startsWith("pages:") && !entry.name.startsWith("uploaded:")
      ) {
        continue
      }
      if (hasSyncedCatalog && !entry.isOperator && entry.namespaceKey !in alwaysAllowSeedNs) continue
      if (effectiveNsFilter != null && !operatorsOnly) {
        if (entry.isOperator) continue
        if (entry.namespaceKey != effectiveNsFilter) continue
      }

      val matchScore = scoreMatch(
        query = queryTerm,
        queryWords = queryWords,
        name = entry.name,
        aliases = entry.aliases,
        definition = entry.definition,
        basePopularity = entry.popularity,
      )
      if (matchScore <= 0) continue

      val dedupeKey = if (entry.isOperator) "op:${entry.name}" else "${entry.namespaceKey}:${entry.name.lowercase()}"
      scored[dedupeKey] = matchScore to TagSuggestion(
        name = entry.name,
        namespaceKey = entry.namespaceKey,
        type = entry.type,
        definition = entry.definition,
        count = 0,
        origin = if (entry.isOperator) SuggestionOrigin.OPERATOR else SuggestionOrigin.DICTIONARY,
        isOperator = entry.isOperator,
        insertTemplate = entry.insertTemplate,
        defaultExclude = isNegated && !entry.isOperator,
      )
    }

    // 2. Full site-specific catalog (up to 60,000+ tags — fast scan with pre-sorted top cap on empty query)
    if (!operatorsOnly && !isRawOperatorClause && indexedTags.isNotEmpty()) {
      var emptyQueryMatched = 0
      val maxEmptyScan = limit * 4
      val isMultiWord = queryWords.size > 1
      val bucketAliases = aliasesByBucket[bucket].orEmpty()
      val bucketBareAliases = bareAliasesByBucket[bucket].orEmpty()

      for (tag in indexedTags) {
        val cleanName = tag.name
        if (cleanName.isEmpty()) continue
        val ns = resolveEffectiveNamespace(tag.type, cleanName, activeSource)
        if (effectiveNsFilter != null && ns != effectiveNsFilter) continue

        val lowerName = cleanName.lowercase()
        val bareLower = stripExplicitNamespacePrefix(lowerName)
        val aliases = bucketAliases["$ns:$lowerName"]
          ?: bucketAliases["$ns:$ns:$bareLower"]
          ?: bucketBareAliases[bareLower]
          ?: emptyList()

        val matchesAlias = queryTerm.isNotEmpty() && aliases.any {
          it.replace('_', ' ').contains(queryTerm, ignoreCase = true)
        }

        if (queryTerm.isEmpty()) {
          // indexedTags is already sorted descending by global count; keep scanning while tags still carry counts
          if (tag.count == 0 && emptyQueryMatched >= maxEmptyScan) break
          emptyQueryMatched++
        } else if (!matchesAlias) {
          if (isMultiWord) {
            // Fast multi-word precheck across 55k tags (normalizing -, _, and spaces)
            if (!matchesAllWordsFast(cleanName, queryWords)) continue
          } else {
            // Fast substring precheck with hyphen/underscore/compact fallback for tags like x-ray / foot job
            if (!matchesSingleQueryFast(cleanName, queryTerm)) continue
          }
        }

        val basePop = popularityFromGlobalCount(tag.count)
        var matchScore = scoreIndexedTagFast(
          query = queryTerm,
          queryWords = queryWords,
          name = cleanName,
          basePopularity = basePop,
        )
        if (matchScore <= 0 && matchesAlias) {
          val exactAlias = aliases.any { it.replace('_', ' ').equals(queryTerm, ignoreCase = true) }
          matchScore = (if (exactAlias) 960 else 780) + basePop
        }
        if (matchScore <= 0) continue

        val dedupeKey = "$ns:${cleanName.lowercase()}"
        val existing = scored[dedupeKey]
        if (existing != null) {
          scored[dedupeKey] = maxOf(existing.first, matchScore + 12) to existing.second.copy(
            count = maxOf(existing.second.count, tag.count),
          )
        } else {
          scored[dedupeKey] = matchScore to TagSuggestion(
            name = cleanName,
            namespaceKey = ns,
            type = tag.type,
            definition = lookupDefinition(activeSource, tag.type, cleanName),
            count = tag.count,
            origin = SuggestionOrigin.OBSERVED,
            isOperator = false,
            defaultExclude = isNegated,
          )
        }
      }
    }

    val comparator = if (queryTerm.isEmpty() && !operatorsOnly) {
      compareByDescending<Pair<Int, TagSuggestion>> { if (it.second.isOperator) 0 else 1 }
        .thenByDescending { it.second.count }
        .thenByDescending { it.first }
        .thenBy { it.second.displayLabel }
    } else {
      compareByDescending<Pair<Int, TagSuggestion>> { it.first }
        .thenByDescending { it.second.count }
        .thenBy { it.second.displayLabel }
    }

    return scored.values
      .sortedWith(comparator)
      .take(limit)
      .map { it.second }
  }

  /**
   * Returns site-specific popular discovery tags for [activeSource], blending live global counts
   * and surfacing top live global-count tags from the synced catalog when available.
   */
  fun popularDiscoveryTags(
    activeSource: GallerySource,
    indexedTags: List<GalleryTag> = emptyList(),
  ): List<TagSuggestion> {
    val countedTags = indexedTags.filter {
      it.count > 0 && it.type != TagType.LANGUAGE && it.type != TagType.CATEGORY
    }
    if (countedTags.size >= 15) {
      return countedTags
        .sortedWith(compareByDescending<GalleryTag> { it.count }.thenBy { it.name })
        .take(20)
        .map { tag ->
          val ns = resolveEffectiveNamespace(tag.type, tag.name, activeSource)
          TagSuggestion(
            name = tag.name,
            namespaceKey = ns,
            type = tag.type,
            definition = lookupDefinition(activeSource, tag.type, tag.name),
            count = tag.count,
            origin = SuggestionOrigin.OBSERVED,
          )
        }
    }

    val bucket = TagTaxonomyBucket.forSource(activeSource)
    val siteEntries = SiteTagCatalogs.entriesFor(bucket)
    val picks = SiteTagCatalogs.popularDiscoveryPicks(bucket)

    val countByKey = HashMap<String, Int>(indexedTags.size.coerceAtMost(4096))
    for (tag in indexedTags) {
      if (tag.count <= 0) continue
      val ns = resolveEffectiveNamespace(tag.type, tag.name, activeSource)
      val key = "$ns:${tag.name.lowercase()}"
      val prev = countByKey[key] ?: 0
      if (tag.count > prev) countByKey[key] = tag.count
    }

    return picks.mapNotNull { (ns, name) ->
      siteEntries.firstOrNull {
        !it.isOperator && it.namespaceKey == ns && it.name.equals(name, ignoreCase = true)
      }?.let { e ->
        TagSuggestion(
          name = e.name,
          namespaceKey = e.namespaceKey,
          type = e.type,
          definition = e.definition,
          count = countByKey["${e.namespaceKey}:${e.name.lowercase()}"] ?: 0,
          origin = SuggestionOrigin.DICTIONARY,
        )
      }
    }
  }

  private val activePhraseBoundaryNamespaces = setOf(
    "tag", "t", "female", "f", "male", "m", "mixed", "x", "other", "o",
    "location", "loc", "temp", "artist", "a", "author", "cosplayer", "cos",
    "parody", "p", "series", "character", "char", "c", "group", "g", "circle",
    "language", "lang", "l", "category", "cat", "type", "reclass", "r",
    "pages", "uploaded", "uploader",
  )

  /**
   * Finds the start index of the active phrase being typed so multi-word tags like
   * `big breasts`, `female:big br`, or `-sole fem` remain intact as one active phrase,
   * while completed quoted tokens (`"..." `), commas (`,`), `pages:` clauses, or a new
   * `-` / `namespace:` boundary start a fresh phrase.
   */
  private fun findActivePhraseStart(rawInput: String): Int {
    if (rawInput.isEmpty()) return 0
    var phraseStart = 0
    var inQuotes = false
    var i = 0
    while (i < rawInput.length) {
      val ch = rawInput[i]
      if (ch == '"') {
        inQuotes = !inQuotes
        if (!inQuotes && i + 1 < rawInput.length && rawInput[i + 1].isWhitespace()) {
          // Completed quoted token followed by whitespace -> next token starts after spaces
          var next = i + 1
          while (next < rawInput.length && rawInput[next].isWhitespace()) next++
          phraseStart = next
          i = next
          continue
        }
        i++
        continue
      }
      if (!inQuotes) {
        if (ch == ',') {
          var next = i + 1
          while (next < rawInput.length && rawInput[next].isWhitespace()) next++
          phraseStart = next
          i = next
          continue
        }
        if (ch.isWhitespace()) {
          var next = i + 1
          while (next < rawInput.length && rawInput[next].isWhitespace()) next++
          if (next < rawInput.length) {
            val prevSegment = rawInput.substring(phraseStart, i).trim()
            val startsNewNegation = rawInput[next] == '-'
            val startsNewNamespace = startsWithKnownNamespace(rawInput, next)
            val prevWasPagesOp = prevSegment.lowercase().startsWith("pages:")
            if (startsNewNegation || startsNewNamespace || prevWasPagesOp) {
              phraseStart = next
            }
          } else {
            // Trailing space: only reset if the previous clause is a completed pages: operator
            val prevSegment = rawInput.substring(phraseStart, i).trim()
            if (prevSegment.lowercase().startsWith("pages:")) {
              phraseStart = rawInput.length
            }
          }
          i = next
          continue
        }
      }
      i++
    }
    return phraseStart.coerceIn(0, rawInput.length)
  }

  private fun startsWithKnownNamespace(input: String, startIndex: Int): Boolean {
    var idx = startIndex
    if (idx < input.length && input[idx] == '-') idx++
    val colon = input.indexOf(':', idx)
    if (colon <= idx) return false
    // Ensure no whitespace between idx and colon
    for (j in idx until colon) {
      if (input[j].isWhitespace() || input[j] == '"') return false
    }
    val candidate = input.substring(idx, colon).lowercase()
    return candidate in activePhraseBoundaryNamespaces
  }

  fun extractActiveToken(rawInput: String): String {
    if (rawInput.isBlank()) return ""
    val start = findActivePhraseStart(rawInput)
    return if (start >= rawInput.length) "" else rawInput.substring(start).trim()
  }

  fun stripActiveToken(rawInput: String): String {
    if (rawInput.isBlank()) return ""
    val start = findActivePhraseStart(rawInput)
    if (start <= 0) return ""
    return rawInput.substring(0, start).trimEnd(',', ' ', '\t')
  }

  fun replaceActiveTokenWithTemplate(rawInput: String, template: String): String {
    val prefix = stripActiveToken(rawInput)
    return if (prefix.isEmpty()) template else "$prefix $template"
  }

  private fun matchesAllWordsFast(candidate: String, queryWords: List<String>): Boolean {
    val norm = if (candidate.indexOf('-') >= 0 || candidate.indexOf('_') >= 0) {
      candidate.replace('-', ' ').replace('_', ' ')
    } else {
      candidate
    }
    for (i in queryWords.indices) {
      if (!norm.contains(queryWords[i], ignoreCase = true)) return false
    }
    return true
  }

  private fun matchesSingleQueryFast(candidate: String, queryTerm: String): Boolean {
    if (candidate.contains(queryTerm, ignoreCase = true)) return true
    if (candidate.indexOf('-') >= 0 || candidate.indexOf('_') >= 0) {
      val spaced = candidate.replace('-', ' ').replace('_', ' ')
      if (spaced.contains(queryTerm, ignoreCase = true)) return true
      if (queryTerm.length >= 3 && queryTerm.indexOf(' ') < 0) {
        val compact = spaced.replace(" ", "")
        if (compact.contains(queryTerm, ignoreCase = true)) return true
      }
    } else if (queryTerm.length >= 3 && candidate.indexOf(' ') >= 0 && queryTerm.indexOf(' ') < 0) {
      if (candidate.replace(" ", "").contains(queryTerm, ignoreCase = true)) return true
    }
    return false
  }

  private fun popularityFromGlobalCount(count: Int): Int = when {
    count >= 250_000 -> 108
    count >= 100_000 -> 102
    count >= 25_000 -> 96
    count >= 5_000 -> 90
    count >= 1_000 -> 84
    count >= 100 -> 76
    count > 0 -> 68
    else -> 58
  }

  fun normalizeTypedNamespace(rawNs: String, bucket: TagTaxonomyBucket): String? =
    when (bucket) {
      TagTaxonomyBucket.NHENTAI -> when (rawNs) {
        "tag", "t" -> "tag"
        "artist", "a", "author" -> "artist"
        "parody", "p", "series" -> "parody"
        "character", "char", "c" -> "character"
        "group", "g", "circle" -> "group"
        "language", "lang", "l" -> "language"
        "category", "cat" -> "category"
        "pages" -> "pages"
        "uploaded" -> "uploaded"
        else -> null
      }
      TagTaxonomyBucket.EHENTAI -> when (rawNs) {
        "female", "f" -> "female"
        "male", "m" -> "male"
        "mixed", "x" -> "mixed"
        "other", "o" -> "other"
        "location", "loc" -> "location"
        "temp", "t" -> "temp"
        "artist", "a", "author" -> "artist"
        "cosplayer", "cos" -> "cosplayer"
        "parody", "p", "series" -> "parody"
        "character", "char", "c" -> "character"
        "group", "g", "circle" -> "group"
        "language", "lang", "l" -> "language"
        "reclass", "r" -> "reclass"
        "category", "cat" -> "category"
        "uploader" -> "uploader"
        else -> null
      }
      TagTaxonomyBucket.HITOMI -> when (rawNs) {
        "female", "f" -> "female"
        "male", "m" -> "male"
        "tag", "t" -> "tag"
        "artist", "a", "author" -> "artist"
        "series", "parody", "p" -> "series"
        "character", "char", "c" -> "character"
        "group", "g", "circle" -> "group"
        "language", "lang", "l" -> "language"
        "type", "category", "cat" -> "type"
        else -> null
      }
    }

  private fun scoreMultiWordAgainstLabel(
    stripped: String,
    queryWords: List<String>,
    basePopularity: Int,
  ): Int {
    if (queryWords.size <= 1) return 0
    val candidateWords = stripped.split(' ', '-', '_').filter { it.isNotEmpty() }
    if (candidateWords.isEmpty()) return 0

    var allPrefix = true
    var inOrder = true
    var lastMatchedIdx = -1
    for (qw in queryWords) {
      val exactOrPrefixIdx = candidateWords.indexOfFirst { it.startsWith(qw) }
      if (exactOrPrefixIdx < 0) {
        allPrefix = false
        break
      }
      if (exactOrPrefixIdx < lastMatchedIdx) inOrder = false
      lastMatchedIdx = exactOrPrefixIdx
    }
    if (allPrefix) {
      val exactCountBonus = if (candidateWords.size == queryWords.size) 45 else 0
      val orderBonus = if (inOrder) 35 else 0
      return 730 + exactCountBonus + orderBonus + basePopularity
    }

    if (queryWords.all { stripped.contains(it) }) {
      return 580 + basePopularity
    }
    return 0
  }

  private fun scoreIndexedTagFast(
    query: String,
    queryWords: List<String>,
    name: String,
    basePopularity: Int,
  ): Int {
    if (query.isEmpty()) return basePopularity
    val lower = name.lowercase().replace('_', ' ')
    val stripped = stripExplicitNamespacePrefix(lower)
    val strippedSpaced = if (stripped.indexOf('-') >= 0) stripped.replace('-', ' ') else stripped
    val querySpaced = if (query.indexOf('-') >= 0) query.replace('-', ' ') else query

    if (lower == query || stripped == query || strippedSpaced == querySpaced) return 1080 + basePopularity
    if (stripped.startsWith(query) || strippedSpaced.startsWith(querySpaced) || lower.startsWith(query)) {
      return 920 + basePopularity
    }
    val idx = strippedSpaced.indexOf(querySpaced)
    if (idx > 0 && strippedSpaced[idx - 1] == ' ') {
      return 790 + basePopularity
    }
    if (queryWords.size > 1) {
      val multiScore = scoreMultiWordAgainstLabel(stripped, queryWords, basePopularity)
      if (multiScore > 0) return multiScore
    }
    if (idx >= 0 || lower.contains(query)) return 540 + basePopularity
    if (querySpaced.length >= 3 && querySpaced.indexOf(' ') < 0) {
      val compact = strippedSpaced.replace(" ", "")
      if (compact == querySpaced) return 960 + basePopularity
      if (compact.startsWith(querySpaced)) return 820 + basePopularity
      if (compact.contains(querySpaced)) return 500 + basePopularity
    }
    return 0
  }

  private fun scoreMatch(
    query: String,
    queryWords: List<String>,
    name: String,
    aliases: List<String>,
    definition: String,
    basePopularity: Int,
  ): Int {
    if (query.isBlank()) return basePopularity
    val lower = name.lowercase().replace('_', ' ')
    val strippedNs = stripExplicitNamespacePrefix(lower)

    if (lower == query || strippedNs == query) return 1040 + basePopularity
    if (aliases.any { it.replace('_', ' ').equals(query, ignoreCase = true) }) return 960 + basePopularity
    if (lower.startsWith(query) || strippedNs.startsWith(query)) return 880 + basePopularity
    if (aliases.any { it.replace('_', ' ').startsWith(query, ignoreCase = true) }) return 800 + basePopularity

    if (queryWords.size > 1) {
      val multiScore = scoreMultiWordAgainstLabel(strippedNs, queryWords, basePopularity)
      if (multiScore > 0) return multiScore
      val aliasMulti = aliases.maxOfOrNull {
        scoreMultiWordAgainstLabel(it.lowercase().replace('_', ' '), queryWords, basePopularity)
      } ?: 0
      if (aliasMulti > 0) return aliasMulti - 30
    }

    val words = strippedNs.split(' ', '-', '_')
    if (words.any { it.startsWith(query) }) return 700 + basePopularity

    if (lower.contains(query)) return 540 + basePopularity
    if (aliases.any { it.replace('_', ' ').contains(query, ignoreCase = true) }) return 470 + basePopularity

    if (query.length >= 3 && definition.contains(query, ignoreCase = true)) {
      return 320 + basePopularity
    }

    return 0
  }
}
