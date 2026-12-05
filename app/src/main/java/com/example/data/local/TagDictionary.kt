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
 * High-speed per-site tag autocomplete & definition engine over 100% authentic, unfiltered
 * bundled and live-synced host tag catalogs.
 */
object TagDictionary {

  @Volatile
  private var bundledDescriptions: Map<String, String> = emptyMap()

  fun installDescriptions(descriptions: Map<String, String>) {
    if (descriptions.isNotEmpty()) {
      bundledDescriptions = descriptions
    }
  }

  fun lookupDefinition(source: GallerySource, type: TagType, name: String): String {
    val ns = resolveEffectiveNamespace(type, name, source)
    val bare = stripExplicitNamespacePrefix(name.trim().lowercase()).replace('_', ' ')
    val descs = bundledDescriptions
    if (descs.isNotEmpty()) {
      descs["$ns:$bare"]?.let { return it }
      descs[bare]?.let { return it }
      if (bare.contains('-')) {
        val spaced = bare.replace('-', ' ')
        descs["$ns:$spaced"]?.let { return it }
        descs[spaced]?.let { return it }
      }
    }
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
   * and [indexedTags] (authentic bundled catalog + live synced/browsed tags) for that site.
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
    val operators = SiteTagCatalogs.operatorsFor(bucket)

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

    // 1. Operators-only or raw operator clause (pages:, uploaded:)
    if (operatorsOnly || isRawOperatorClause) {
      return operators.mapNotNull { op ->
        if (isRawOperatorClause && !op.name.startsWith("pages:") && !op.name.startsWith("uploaded:")) {
          return@mapNotNull null
        }
        val score = scoreOperator(queryTerm, queryWords, op)
        if (score <= 0) return@mapNotNull null
        score to TagSuggestion(
          name = op.name,
          namespaceKey = "op",
          type = op.type,
          definition = op.definition,
          count = 0,
          origin = SuggestionOrigin.OPERATOR,
          isOperator = true,
          insertTemplate = op.insertTemplate,
          defaultExclude = false,
        )
      }
        .sortedWith(compareByDescending<Pair<Int, TagSuggestion>> { it.first }.thenBy { it.second.name })
        .take(limit)
        .map { it.second }
    }

    // 2. Empty query: collect up to limit (or all counted tags) and sort by count descending
    if (queryTerm.isEmpty()) {
      if (indexedTags.isEmpty()) return emptyList()
      val results = ArrayList<Pair<Int, TagSuggestion>>(limit.coerceAtMost(indexedTags.size))
      val seen = HashSet<String>(limit * 2)
      for (idx in indexedTags.indices) {
        val tag = indexedTags[idx]
        val cleanName = tag.name
        if (cleanName.isEmpty()) continue
        val ns = resolveEffectiveNamespace(tag.type, cleanName, activeSource)
        if (effectiveNsFilter != null && ns != effectiveNsFilter) continue
        val dedupeKey = "$ns:${cleanName.lowercase()}"
        if (!seen.add(dedupeKey)) continue
        results.add(
          idx to TagSuggestion(
            name = cleanName,
            namespaceKey = ns,
            type = tag.type,
            definition = lookupDefinition(activeSource, tag.type, cleanName),
            count = tag.count,
            origin = SuggestionOrigin.OBSERVED,
            isOperator = false,
            defaultExclude = isNegated,
          )
        )
        if (results.size >= limit * 4 && tag.count == 0 && idx > 500) break
      }
      return results
        .sortedWith(
          compareByDescending<Pair<Int, TagSuggestion>> { it.second.count }
            .thenBy { it.first }
            .thenBy { it.second.displayLabel }
        )
        .take(limit)
        .map { it.second }
    }

    // 3. Non-empty query: single-pass scan over indexedTags + alias expansion + matching operators
    val aliasesMap = SiteTagCatalogs.queryAliasesFor(bucket)
    val exactAliasTargets = HashSet<String>()
    val prefixAliasTargets = HashSet<String>()
    for ((alias, targets) in aliasesMap) {
      if (alias.equals(queryTerm, ignoreCase = true)) {
        for (t in targets) exactAliasTargets.add(t.lowercase())
      } else if (queryTerm.length >= 2 && alias.startsWith(queryTerm, ignoreCase = true)) {
        for (t in targets) prefixAliasTargets.add(t.lowercase())
      }
    }
    val hasAliasTargets = exactAliasTargets.isNotEmpty() || prefixAliasTargets.isNotEmpty()
    val isMultiWord = queryWords.size > 1

    data class ScoredCandidate(val score: Int, val catalogIdx: Int, val suggestion: TagSuggestion)

    val deduped = LinkedHashMap<String, ScoredCandidate>(256)

    if (effectiveNsFilter == null) {
      for (op in operators) {
        if (op.name.startsWith(queryTerm, ignoreCase = true) ||
          op.aliases.any { it.startsWith(queryTerm, ignoreCase = true) }
        ) {
          val opScore = scoreOperator(queryTerm, queryWords, op)
          if (opScore > 0) {
            deduped["op:${op.name}"] = ScoredCandidate(
              score = opScore,
              catalogIdx = -1,
              suggestion = TagSuggestion(
                name = op.name,
                namespaceKey = "op",
                type = op.type,
                definition = op.definition,
                count = 0,
                origin = SuggestionOrigin.OPERATOR,
                isOperator = true,
                insertTemplate = op.insertTemplate,
                defaultExclude = false,
              ),
            )
          }
        }
      }
    }

    for (idx in indexedTags.indices) {
      val tag = indexedTags[idx]
      val cleanName = tag.name
      if (cleanName.isEmpty()) continue
      val ns = resolveEffectiveNamespace(tag.type, cleanName, activeSource)
      if (effectiveNsFilter != null && ns != effectiveNsFilter) continue

      val basePop = popularityFromGlobalCount(tag.count)
      var matchScore = 0

      if (hasAliasTargets) {
        if (exactAliasTargets.any { matchesBareAliasTarget(cleanName, it) }) {
          matchScore = 960 + basePop
        } else if (prefixAliasTargets.any { matchesBareAliasTarget(cleanName, it) }) {
          matchScore = 800 + basePop
        }
      }

      if (matchScore <= 0) {
        if (isMultiWord) {
          if (!matchesAllWordsFast(cleanName, queryWords)) continue
        } else {
          if (!matchesSingleQueryFast(cleanName, queryTerm)) continue
        }
        matchScore = scoreIndexedTagFast(
          query = queryTerm,
          queryWords = queryWords,
          name = cleanName,
          basePopularity = basePop,
        )
      }

      if (matchScore <= 0) continue

      val dedupeKey = "$ns:${cleanName.lowercase()}"
      val existing = deduped[dedupeKey]
      if (existing != null) {
        if (matchScore > existing.score || tag.count > existing.suggestion.count) {
          deduped[dedupeKey] = ScoredCandidate(
            score = maxOf(existing.score, matchScore),
            catalogIdx = minOf(existing.catalogIdx, idx),
            suggestion = existing.suggestion.copy(count = maxOf(existing.suggestion.count, tag.count)),
          )
        }
      } else {
        deduped[dedupeKey] = ScoredCandidate(
          score = matchScore,
          catalogIdx = idx,
          suggestion = TagSuggestion(
            name = cleanName,
            namespaceKey = ns,
            type = tag.type,
            definition = lookupDefinition(activeSource, tag.type, cleanName),
            count = tag.count,
            origin = SuggestionOrigin.OBSERVED,
            isOperator = false,
            defaultExclude = isNegated,
          ),
        )
      }
    }

    return deduped.values
      .sortedWith(
        compareBy<ScoredCandidate> { if (it.suggestion.isOperator) 1 else 0 }
          .thenByDescending { it.suggestion.count }
          .thenByDescending { it.score }
          .thenBy { it.catalogIdx }
          .thenBy { it.suggestion.displayLabel }
      )
      .take(limit)
      .map { it.suggestion }
  }

  /**
   * Returns top popular content tags for [activeSource] directly from [indexedTags] with zero filtering.
   */
  fun popularDiscoveryTags(
    activeSource: GallerySource,
    indexedTags: List<GalleryTag> = emptyList(),
  ): List<TagSuggestion> {
    if (indexedTags.isEmpty()) return emptyList()
    val countedTags = indexedTags.filter {
      it.count > 0 && it.type != TagType.LANGUAGE && it.type != TagType.CATEGORY
    }
    val sourceList = if (countedTags.size >= 15) {
      countedTags.sortedWith(compareByDescending<GalleryTag> { it.count }.thenBy { it.name })
    } else {
      indexedTags.filter { it.type != TagType.LANGUAGE && it.type != TagType.CATEGORY }
    }
    return sourceList.take(20).map { tag ->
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

  private val activePhraseBoundaryNamespaces = setOf(
    "tag", "t", "female", "f", "male", "m", "mixed", "x", "other", "o",
    "location", "loc", "temp", "artist", "a", "author", "cosplayer", "cos",
    "parody", "p", "series", "character", "char", "c", "group", "g", "circle",
    "language", "lang", "l", "category", "cat", "type", "reclass", "r",
    "pages", "uploaded", "uploader",
  )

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

  private fun matchesBareAliasTarget(cleanName: String, targetLower: String): Boolean {
    val colonIdx = cleanName.indexOf(':')
    val startIdx = if (colonIdx > 0) {
      val prefix = cleanName.substring(0, colonIdx).lowercase()
      if (prefix in explicitStoredPrefixes) colonIdx + 1 else 0
    } else {
      0
    }
    val len = cleanName.length - startIdx
    if (len != targetLower.length) return false
    for (i in 0 until len) {
      val c = cleanName[startIdx + i]
      val norm = if (c == '_') ' ' else c.lowercaseChar()
      if (norm != targetLower[i]) return false
    }
    return true
  }

  private val explicitStoredPrefixes = setOf(
    "female", "male", "mixed", "other", "location", "cosplayer", "reclass", "temp",
  )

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

  private fun scoreOperator(
    query: String,
    queryWords: List<String>,
    op: SiteOperatorEntry,
  ): Int {
    if (query.isBlank()) return op.popularity
    val lower = op.name.lowercase()
    if (lower == query) return 1040 + op.popularity
    if (op.aliases.any { it.equals(query, ignoreCase = true) }) return 960 + op.popularity
    if (lower.startsWith(query)) return 880 + op.popularity
    if (op.aliases.any { it.startsWith(query, ignoreCase = true) }) return 800 + op.popularity
    if (queryWords.size > 1) {
      val multiScore = scoreMultiWordAgainstLabel(lower, queryWords, op.popularity)
      if (multiScore > 0) return multiScore
    }
    if (lower.contains(query)) return 540 + op.popularity
    if (op.aliases.any { it.contains(query, ignoreCase = true) }) return 470 + op.popularity
    if (query.length >= 3 && op.definition.contains(query, ignoreCase = true)) return 320 + op.popularity
    return 0
  }
}
