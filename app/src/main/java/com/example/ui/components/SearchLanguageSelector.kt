package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.GallerySource
import com.example.model.TagFilterChip
import com.example.model.TagType
import com.example.ui.haptics.LocalAppHaptics

data class SearchLanguageOption(
  val key: String,
  val label: String,
  val shortLabel: String,
)

fun searchLanguageOptionsForSource(source: GallerySource): List<SearchLanguageOption> =
  when (source) {
    GallerySource.NHENTAI -> listOf(
      SearchLanguageOption("", "All Languages", "All"),
      SearchLanguageOption("english", "English", "EN"),
      SearchLanguageOption("japanese", "Japanese", "JP"),
      SearchLanguageOption("chinese", "Chinese", "CN"),
      SearchLanguageOption("translated", "Translated", "TL"),
      SearchLanguageOption("speechless", "Speechless", "Textless"),
    )
    GallerySource.EHENTAI, GallerySource.EXHENTAI, GallerySource.HITOMI -> listOf(
      SearchLanguageOption("", "All Languages", "All"),
      SearchLanguageOption("english", "English", "EN"),
      SearchLanguageOption("japanese", "Japanese", "JP"),
      SearchLanguageOption("chinese", "Chinese", "CN"),
      SearchLanguageOption("korean", "Korean", "KR"),
      SearchLanguageOption("spanish", "Spanish", "ES"),
      SearchLanguageOption("french", "French", "FR"),
      SearchLanguageOption("russian", "Russian", "RU"),
      SearchLanguageOption("speechless", "Speechless", "Textless"),
    )
  }

fun resolveActiveSearchLanguage(tagChips: List<TagFilterChip>): String =
  tagChips.firstOrNull { it.type == TagType.LANGUAGE && !it.excluded }?.name.orEmpty()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchLanguageSelectorPill(
  source: GallerySource,
  activeLanguage: String,
  onSelectLanguage: (String) -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "search_language_selector_pill",
) {
  val haptics = LocalAppHaptics.current
  var expanded by remember { mutableStateOf(false) }
  val options = remember(source) { searchLanguageOptionsForSource(source) }
  val activeOption = remember(options, activeLanguage) {
    options.firstOrNull { it.key.equals(activeLanguage, ignoreCase = true) }
      ?: if (activeLanguage.isNotBlank()) {
        SearchLanguageOption(
          key = activeLanguage.lowercase(),
          label = activeLanguage.replaceFirstChar { it.uppercase() },
          shortLabel = activeLanguage.take(2).uppercase(),
        )
      } else {
        options.first()
      }
  }
  val isFiltered = activeLanguage.isNotBlank()

  val bgColor by animateColorAsState(
    targetValue = if (isFiltered) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    },
    label = "search_lang_pill_bg",
  )
  val fgColor by animateColorAsState(
    targetValue = if (isFiltered) {
      MaterialTheme.colorScheme.onPrimaryContainer
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    label = "search_lang_pill_fg",
  )

  Box(modifier = modifier) {
    Surface(
      shape = RoundedCornerShape(14.dp),
      color = bgColor,
      border = BorderStroke(
        width = 1.dp,
        color = if (isFiltered) {
          MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        } else {
          MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        },
      ),
      modifier = Modifier
        .minimumInteractiveComponentSize()
        .heightIn(min = 34.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable {
          haptics.click()
          expanded = true
        }
        .testTag(testTag),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Icon(
          imageVector = Icons.Filled.Translate,
          contentDescription = "Filter search results by language (${activeOption.label})",
          tint = fgColor,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = if (isFiltered) activeOption.label else "Lang: All",
          style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = if (isFiltered) FontWeight.Bold else FontWeight.SemiBold,
          ),
          color = fgColor,
        )
        Icon(
          imageVector = Icons.Filled.KeyboardArrowDown,
          contentDescription = null,
          tint = fgColor,
          modifier = Modifier.size(16.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      shape = RoundedCornerShape(22.dp),
      containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Column(
        modifier = Modifier
          .widthIn(min = 240.dp, max = 286.dp)
          .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "Filter Results by Language",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          options.forEach { option ->
            val selected = activeLanguage.equals(option.key, ignoreCase = true)
            val pillBg by animateColorAsState(
              targetValue = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
              },
              label = "lang_opt_bg_${option.key}",
            )
            val pillFg by animateColorAsState(
              targetValue = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
              } else {
                MaterialTheme.colorScheme.onSurface
              },
              label = "lang_opt_fg_${option.key}",
            )
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = pillBg,
              border = if (selected) {
                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
              } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
              },
              modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                  haptics.click()
                  expanded = false
                  onSelectLanguage(option.key)
                }
                .testTag("${testTag}_option_${option.key.ifBlank { "all" }}"),
            ) {
              Text(
                text = option.label,
                style = MaterialTheme.typography.labelMedium.copy(
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = pillFg,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }
        }
      }
    }
  }
}
