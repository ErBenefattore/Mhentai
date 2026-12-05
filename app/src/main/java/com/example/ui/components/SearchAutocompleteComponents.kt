package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SubdirectoryArrowLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.data.local.TagDictionary
import com.example.data.local.TagSuggestion
import com.example.model.GallerySource
import com.example.model.SiteTagIndexStats
import com.example.model.TagFilterChip
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.MonoFontFamily
import java.text.NumberFormat
import java.util.Locale

enum class SearchNamespaceTab(
  val label: String,
  val namespaceKey: String?,
  val fallbackTagType: TagType?,
  val operatorsOnly: Boolean = false,
) {
  ALL("All", null, null),
  TAG("Tags", "tag", TagType.TAG),
  FEMALE("Female", "female", TagType.TAG),
  MALE("Male", "male", TagType.TAG),
  MIXED("Mixed", "mixed", TagType.TAG),
  OTHER("Other", "other", TagType.TAG),
  LOCATION("Location", "location", TagType.TAG),
  ARTIST("Artists", "artist", TagType.ARTIST),
  COSPLAYER("Cosplayer", "cosplayer", TagType.ARTIST),
  PARODY("Parodies", "parody", TagType.PARODY),
  SERIES("Series", "series", TagType.PARODY),
  CHARACTER("Characters", "character", TagType.CHARACTER),
  GROUP("Groups", "group", TagType.GROUP),
  LANGUAGE("Language", "language", TagType.LANGUAGE),
  RECLASS("Reclass", "reclass", TagType.CATEGORY),
  CATEGORY("Category", "category", TagType.CATEGORY),
  TYPE("Type", "type", TagType.CATEGORY),
  OPERATORS("Syntax", null, null, operatorsOnly = true);

  companion object {
    /** Exact native namespace tabs for each supported website. */
    fun forSource(source: GallerySource): List<SearchNamespaceTab> = when (source) {
      GallerySource.NHENTAI -> listOf(
        ALL, TAG, ARTIST, PARODY, CHARACTER, GROUP, LANGUAGE, CATEGORY, OPERATORS
      )
      GallerySource.EHENTAI, GallerySource.EXHENTAI -> listOf(
        ALL, FEMALE, MALE, MIXED, OTHER, LOCATION, ARTIST, COSPLAYER, PARODY, CHARACTER, GROUP, LANGUAGE, RECLASS, CATEGORY, OPERATORS
      )
      GallerySource.HITOMI -> listOf(
        ALL, FEMALE, MALE, TAG, ARTIST, SERIES, CHARACTER, GROUP, LANGUAGE, TYPE, OPERATORS
      )
    }
  }
}

@Composable
fun NamespaceBadge(
  namespaceKey: String,
  isOperator: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val key = if (isOperator) "op" else namespaceKey.lowercase()
  val (bg, fg, label) = when (key) {
    "op" -> Triple(
      MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.14f),
      MaterialTheme.colorScheme.onSurface,
      "OP",
    )
    "female" -> Triple(
      MaterialTheme.colorScheme.primaryContainer,
      MaterialTheme.colorScheme.onPrimaryContainer,
      "FEMALE",
    )
    "male" -> Triple(
      MaterialTheme.colorScheme.tertiaryContainer,
      MaterialTheme.colorScheme.onTertiaryContainer,
      "MALE",
    )
    "mixed" -> Triple(
      MaterialTheme.colorScheme.secondaryContainer,
      MaterialTheme.colorScheme.onSecondaryContainer,
      "MIXED",
    )
    "other" -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "OTHER",
    )
    "location" -> Triple(
      MaterialTheme.colorScheme.secondaryContainer,
      MaterialTheme.colorScheme.onSecondaryContainer,
      "LOC",
    )
    "temp" -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "TEMP",
    )
    "uploader" -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "USER",
    )
    "tag" -> Triple(
      MaterialTheme.colorScheme.primaryContainer,
      MaterialTheme.colorScheme.onPrimaryContainer,
      "TAG",
    )
    "artist" -> Triple(
      MaterialTheme.colorScheme.tertiaryContainer,
      MaterialTheme.colorScheme.onTertiaryContainer,
      "ARTIST",
    )
    "cosplayer" -> Triple(
      MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
      MaterialTheme.colorScheme.tertiary,
      "COSPLAY",
    )
    "parody" -> Triple(
      MaterialTheme.colorScheme.secondaryContainer,
      MaterialTheme.colorScheme.onSecondaryContainer,
      "PARODY",
    )
    "series" -> Triple(
      MaterialTheme.colorScheme.secondaryContainer,
      MaterialTheme.colorScheme.onSecondaryContainer,
      "SERIES",
    )
    "character" -> Triple(
      MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
      MaterialTheme.colorScheme.primary,
      "CHAR",
    )
    "group" -> Triple(
      MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
      MaterialTheme.colorScheme.tertiary,
      "GROUP",
    )
    "language" -> Triple(
      MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
      MaterialTheme.colorScheme.secondary,
      "LANG",
    )
    "type" -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "TYPE",
    )
    "reclass" -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "RECLASS",
    )
    else -> Triple(
      MaterialTheme.colorScheme.surfaceContainerHighest,
      MaterialTheme.colorScheme.onSurfaceVariant,
      "CAT",
    )
  }

  Surface(
    shape = RoundedCornerShape(8.dp),
    color = bg,
    modifier = modifier,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.ExtraBold,
        fontFamily = MonoFontFamily,
      ),
      color = fg,
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
  }
}

@Composable
fun TagAutocompleteTray(
  activeSource: GallerySource,
  siteStats: SiteTagIndexStats,
  availableTabs: List<SearchNamespaceTab>,
  suggestions: List<TagSuggestion>,
  activeToken: String,
  selectedTab: SearchNamespaceTab,
  onSelectTab: (SearchNamespaceTab) -> Unit,
  onIncludeSuggestion: (TagSuggestion) -> Unit,
  onExcludeSuggestion: (TagSuggestion) -> Unit,
  onAddCustomToken: (TagType, String, Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val haptics = LocalAppHaptics.current
  val cleanHighlightQuery = activeToken
    .removePrefix("-")
    .substringAfter(':', activeToken.removePrefix("-"))
    .removePrefix("\"")
    .trim()

  val isNegatedInput = activeToken.startsWith("-")
  val (customNs, customType) = resolveCustomNamespaceAndType(activeToken, selectedTab, activeSource)
  val customStoredName = if (customNs in setOf("female", "male", "mixed", "other", "location", "cosplayer", "reclass", "temp", "uploader")) {
    "$customNs:$cleanHighlightQuery"
  } else {
    cleanHighlightQuery
  }
  val hasExactMatch = cleanHighlightQuery.isNotBlank() && suggestions.any {
    !it.isOperator && it.displayLabel.equals(cleanHighlightQuery, ignoreCase = true)
  }

  Surface(
    shape = RoundedCornerShape(22.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation = 6.dp,
    shadowElevation = 6.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    modifier = modifier
      .fillMaxWidth()
      .testTag("search_autocomplete_tray"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Compact site global tag count & live sync status strip
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = if (siteStats.displayGlobalTagCount > 0) {
            "${activeSource.displayName} · ${formatExactGlobalCount(siteStats.displayGlobalTagCount)} global tags"
          } else {
            "${activeSource.displayName} · Tag Catalog"
          },
          style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            fontFamily = MonoFontFamily,
          ),
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        if (siteStats.isSearchingRemote || siteStats.isSyncing) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(11.dp),
              strokeWidth = 1.6.dp,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = if (siteStats.isSearchingRemote) "Searching live…" else "Syncing…",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Site-specific namespace filter strip
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        availableTabs.forEach { tab ->
          val active = tab == selectedTab
          val bg by animateColorAsState(
            targetValue = if (active) {
              MaterialTheme.colorScheme.primaryContainer
            } else {
              MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
            },
            label = "ns_tab_bg",
          )
          val fg by animateColorAsState(
            targetValue = if (active) {
              MaterialTheme.colorScheme.onPrimaryContainer
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
            label = "ns_tab_fg",
          )

          Surface(
            onClick = {
              haptics.click()
              onSelectTab(tab)
            },
            shape = RoundedCornerShape(12.dp),
            color = bg,
            border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier.testTag("search_ns_tab_${tab.name.lowercase()}"),
          ) {
            Text(
              text = tab.label,
              style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
              ),
              color = fg,
              modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            )
          }
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 352.dp),
      ) {
        if (suggestions.isEmpty() && cleanHighlightQuery.isBlank()) {
          item(key = "empty_hint") {
            val emptyHint = when (activeSource) {
              GallerySource.NHENTAI -> "Browse galleries or type a nhentai tag, artist:, parody:, or -exclude…"
              GallerySource.EHENTAI, GallerySource.EXHENTAI -> "Type E-Hentai/ExHentai tags like female:, male:, mixed:, other:, cosplayer:…"
              GallerySource.HITOMI -> "Type Hitomi.la tags like female:, male:, tag:, series:, or type:…"
            }
            Text(
              text = emptyHint,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
          }
        } else {
          itemsIndexed(
            items = suggestions,
            key = { idx, s -> "${s.isOperator}:${s.namespaceKey}:${s.name}:$idx" },
          ) { idx, suggestion ->
            TagSuggestionRow(
              suggestion = suggestion,
              highlightQuery = cleanHighlightQuery,
              onPrimaryClick = {
                if (suggestion.isOperator) {
                  onIncludeSuggestion(suggestion)
                } else if (suggestion.defaultExclude) {
                  onExcludeSuggestion(suggestion)
                } else {
                  onIncludeSuggestion(suggestion)
                }
              },
              onExcludeClick = { onExcludeSuggestion(suggestion) },
            )
            if (idx < suggestions.lastIndex || (cleanHighlightQuery.length >= 2 && !hasExactMatch && !selectedTab.operatorsOnly)) {
              HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                modifier = Modifier.padding(horizontal = 14.dp),
              )
            }
          }

          // Instant custom site-native token creation for niche artists/characters not yet indexed
          if (cleanHighlightQuery.length >= 2 && !hasExactMatch && !selectedTab.operatorsOnly) {
            item(key = "custom_token") {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onAddCustomToken(customType, customStoredName, isNegatedInput) }
                  .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                NamespaceBadge(namespaceKey = customNs)
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Add \"$customNs:$cleanHighlightQuery\"",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "Custom ${activeSource.displayName} filter token",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                CompactActionPill(
                  icon = Icons.Filled.Add,
                  contentDescription = "Include custom tag",
                  containerColor = MaterialTheme.colorScheme.primaryContainer,
                  contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                  onClick = { onAddCustomToken(customType, customStoredName, false) },
                )
                CompactActionPill(
                  icon = Icons.Filled.Remove,
                  contentDescription = "Exclude custom tag",
                  containerColor = MaterialTheme.colorScheme.errorContainer,
                  contentColor = MaterialTheme.colorScheme.onErrorContainer,
                  onClick = { onAddCustomToken(customType, customStoredName, true) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TagSuggestionRow(
  suggestion: TagSuggestion,
  highlightQuery: String,
  onPrimaryClick: () -> Unit,
  onExcludeClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onPrimaryClick)
      .padding(horizontal = 14.dp, vertical = 10.dp)
      .testTag("tag_suggestion_${suggestion.name.replace(" ", "_")}"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
      ) {
        NamespaceBadge(namespaceKey = suggestion.namespaceKey, isOperator = suggestion.isOperator)

        Text(
          text = buildHighlightedLabel(
            text = if (suggestion.defaultExclude) "− ${suggestion.displayLabel}" else suggestion.displayLabel,
            query = highlightQuery,
            accentColor = if (suggestion.defaultExclude) {
              MaterialTheme.colorScheme.error
            } else {
              MaterialTheme.colorScheme.primary
            },
          ),
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
          color = if (suggestion.defaultExclude) {
            MaterialTheme.colorScheme.error
          } else {
            MaterialTheme.colorScheme.onSurface
          },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )

        if (!suggestion.isOperator) {
          Surface(
            shape = CircleShape,
            color = if (suggestion.count > 0) {
              MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
              MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
            },
          ) {
            Text(
              text = if (suggestion.count > 0) formatSuggestionCount(suggestion.count) else "…",
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = if (suggestion.count > 0) FontWeight.SemiBold else FontWeight.Normal,
              ),
              color = if (suggestion.count > 0) {
                MaterialTheme.colorScheme.onSurfaceVariant
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
              },
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            )
          }
        }
      }

      if (suggestion.definition.isNotBlank()) {
        Text(
          text = suggestion.definition,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    if (suggestion.isOperator) {
      CompactActionPill(
        icon = Icons.Filled.SubdirectoryArrowLeft,
        contentDescription = "Insert ${suggestion.name}",
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        onClick = onPrimaryClick,
      )
    } else {
      CompactActionPill(
        icon = Icons.Filled.Remove,
        contentDescription = "Exclude ${suggestion.displayLabel}",
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        onClick = onExcludeClick,
      )
    }
  }
}

@Composable
private fun CompactActionPill(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  contentDescription: String,
  containerColor: Color,
  contentColor: Color,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(12.dp),
    color = containerColor,
    contentColor = contentColor,
    modifier = Modifier.size(36.dp),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActiveSearchChipBar(
  activeSource: GallerySource,
  chips: List<TagFilterChip>,
  minPages: String,
  maxPages: String,
  onToggleExclude: (TagFilterChip) -> Unit,
  onRemoveChip: (TagFilterChip) -> Unit,
  onClearPageRange: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val hasPageRange = activeSource == GallerySource.NHENTAI && (minPages.isNotBlank() || maxPages.isNotBlank())
  if (chips.isEmpty() && !hasPageRange) return

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(7.dp),
      verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
      chips.forEach { chip ->
        val bg = if (chip.excluded) {
          MaterialTheme.colorScheme.errorContainer
        } else {
          MaterialTheme.colorScheme.primaryContainer
        }
        val fg = if (chip.excluded) {
          MaterialTheme.colorScheme.onErrorContainer
        } else {
          MaterialTheme.colorScheme.onPrimaryContainer
        }
        val border = if (chip.excluded) {
          MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        } else {
          MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        }

        Surface(
          shape = RoundedCornerShape(14.dp),
          color = bg,
          contentColor = fg,
          border = BorderStroke(1.dp, border),
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onToggleExclude(chip) }
            .testTag("active_filter_chip_${chip.name.replace(" ", "_")}"),
        ) {
          Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Text(
              text = if (chip.excluded) "−" else "+",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
            )
            Text(
              text = chip.displayToken(activeSource),
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .clickable { onRemoveChip(chip) },
            ) {
              Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Remove ${chip.name}",
                modifier = Modifier.size(14.dp),
              )
            }
          }
        }
      }

      if (hasPageRange) {
        val label = when {
          minPages.isNotBlank() && maxPages.isNotBlank() -> "pages: $minPages–$maxPages"
          minPages.isNotBlank() -> "pages: ≥$minPages"
          else -> "pages: ≤$maxPages"
        }
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.tertiaryContainer,
          contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClearPageRange),
        ) {
          Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Text(
              text = label,
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Clear page range",
              modifier = Modifier.size(14.dp),
            )
          }
        }
      }
    }

    Text(
      text = "Tap any pill to switch + Include / − Exclude",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
    )
  }
}

@Composable
fun TagDiscoveryCard(
  suggestion: TagSuggestion,
  onInclude: () -> Unit,
  onExclude: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onInclude),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          NamespaceBadge(namespaceKey = suggestion.namespaceKey)
          Text(
            text = suggestion.displayLabel,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          Surface(
            shape = CircleShape,
            color = if (suggestion.count > 0) {
              MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
              MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
            },
          ) {
            Text(
              text = if (suggestion.count > 0) formatSuggestionCount(suggestion.count) else "…",
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = if (suggestion.count > 0) FontWeight.SemiBold else FontWeight.Normal,
              ),
              color = if (suggestion.count > 0) {
                MaterialTheme.colorScheme.onSurfaceVariant
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
              },
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            )
          }
        }
        Text(
          text = suggestion.definition,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      CompactActionPill(
        icon = Icons.Filled.Add,
        contentDescription = "Include ${suggestion.displayLabel}",
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        onClick = onInclude,
      )
      CompactActionPill(
        icon = Icons.Filled.Remove,
        contentDescription = "Exclude ${suggestion.displayLabel}",
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        onClick = onExclude,
      )
    }
  }
}

private fun buildHighlightedLabel(
  text: String,
  query: String,
  accentColor: Color,
): AnnotatedString {
  val normalizedQuery = query.replace('_', ' ').trim()
  if (normalizedQuery.isBlank()) return AnnotatedString(text)

  val exactStart = text.indexOf(normalizedQuery, ignoreCase = true)
  if (exactStart >= 0) {
    val end = (exactStart + normalizedQuery.length).coerceAtMost(text.length)
    return buildAnnotatedString {
      append(text.substring(0, exactStart))
      withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.ExtraBold)) {
        append(text.substring(exactStart, end))
      }
      append(text.substring(end))
    }
  }

  val words = normalizedQuery.split(Regex("""\s+""")).filter { it.isNotBlank() }
  if (words.size <= 1) return AnnotatedString(text)

  val highlightMask = BooleanArray(text.length)
  for (word in words) {
    var searchFrom = 0
    while (searchFrom < text.length) {
      val idx = text.indexOf(word, startIndex = searchFrom, ignoreCase = true)
      if (idx < 0) break
      val end = (idx + word.length).coerceAtMost(text.length)
      for (pos in idx until end) highlightMask[pos] = true
      searchFrom = end
    }
  }

  return buildAnnotatedString {
    var i = 0
    while (i < text.length) {
      val highlighted = highlightMask[i]
      var j = i + 1
      while (j < text.length && highlightMask[j] == highlighted) j++
      val chunk = text.substring(i, j)
      if (highlighted) {
        withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.ExtraBold)) {
          append(chunk)
        }
      } else {
        append(chunk)
      }
      i = j
    }
  }
}

private fun resolveCustomNamespaceAndType(
  activeToken: String,
  selectedTab: SearchNamespaceTab,
  source: GallerySource,
): Pair<String, TagType> {
  val body = activeToken.removePrefix("-")
  val colon = body.indexOf(':')
  if (colon > 0) {
    val rawNs = body.substring(0, colon).lowercase()
    val normalized = TagDictionary.normalizeTypedNamespace(rawNs, TagTaxonomyBucket.forSource(source))
    if (normalized != null && normalized != "pages" && normalized != "uploaded") {
      return normalized to TagType.fromApi(normalized)
    }
  }
  if (selectedTab.namespaceKey != null && selectedTab.fallbackTagType != null) {
    return selectedTab.namespaceKey to selectedTab.fallbackTagType
  }
  return "tag" to TagType.TAG
}

fun formatExactGlobalCount(count: Int): String =
  NumberFormat.getIntegerInstance(Locale.US).format(count.coerceAtLeast(0))

fun formatSuggestionCount(count: Int): String =
  when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 10_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    count >= 1_000 -> NumberFormat.getIntegerInstance(Locale.US).format(count)
    else -> count.toString()
  }
