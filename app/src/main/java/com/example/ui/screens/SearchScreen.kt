package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.TagDictionary
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.SortOrder
import com.example.model.TagTaxonomyBucket
import com.example.ui.components.ActiveSearchChipBar
import com.example.ui.components.ExpressiveEmptyState
import com.example.ui.components.GalleryGridCard
import com.example.ui.components.NetworkErrorCard
import com.example.ui.components.SearchLanguageSelectorPill
import com.example.ui.components.SearchNamespaceTab
import com.example.ui.components.SourceSelectorPill
import com.example.ui.components.TagAutocompleteTray
import com.example.ui.components.TagDiscoveryCard
import com.example.ui.components.formatExactGlobalCount
import com.example.ui.components.resolveActiveSearchLanguage
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.MainViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
  viewModel: MainViewModel,
  bottomContentPadding: PaddingValues,
  onGalleryClick: (String, String) -> Unit,
  onOpenReader: (String, Int) -> Unit,
  onOpenOfflineLibrary: () -> Unit,
  onOpenNetworkSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val searchState by viewModel.searchState.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
  val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
  val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
  val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
  val savedPresets by viewModel.savedPresets.collectAsStateWithLifecycle()
  val liveSuggestions by viewModel.liveTagSuggestions.collectAsStateWithLifecycle()
  val popularTags by viewModel.popularDiscoveryTags.collectAsStateWithLifecycle()
  val activeSiteTagStats by viewModel.activeSiteTagStats.collectAsStateWithLifecycle()
  val allSiteTagStats by viewModel.allSiteTagStats.collectAsStateWithLifecycle()
  val selectedNamespaceTab by viewModel.selectedSearchNamespace.collectAsStateWithLifecycle()

  val focusManager = LocalFocusManager.current
  val haptics = LocalAppHaptics.current
  val gridState = rememberLazyGridState()

  var searchFocused by remember { mutableStateOf(false) }
  var showOptionsDrawer by remember { mutableStateOf(false) }
  var showSavePresetDialog by remember { mutableStateOf(false) }
  var presetLabel by remember { mutableStateOf("") }

  val availableTabs = remember(prefs.activeSource) {
    SearchNamespaceTab.forSource(prefs.activeSource)
  }

  val effectiveNamespaceTab = if (selectedNamespaceTab in availableTabs) {
    selectedNamespaceTab
  } else {
    SearchNamespaceTab.ALL
  }

  // Direct numeric gallery code supported on nhentai and Hitomi
  val directCode = remember(searchState.textQuery, prefs.activeSource) {
    if (prefs.activeSource == GallerySource.NHENTAI || prefs.activeSource == GallerySource.HITOMI) {
      val cleaned = searchState.textQuery.trim().removePrefix("#")
      if (cleaned.length in 1..8 && cleaned.all { it.isDigit() }) cleaned.toLongOrNull() else null
    } else null
  }

  val activeToken = remember(searchState.textQuery) {
    TagDictionary.extractActiveToken(searchState.textQuery)
  }

  // Show redesigned nhentai-inspired live autocomplete whenever focused or typing (unless it's a pure #id)
  val showAutocomplete = (searchFocused || activeToken.isNotBlank()) && directCode == null

  val compositeQuery = remember(searchState, prefs.activeSource) {
    searchState.buildCompositeQuery(prefs.activeSource)
  }

  val gridCells = remember(prefs.gridDensity) {
    prefs.gridDensity.fixedColumns?.let { GridCells.Fixed(it) } ?: GridCells.Adaptive(minSize = 158.dp)
  }

  val shouldLoadMore by remember {
    derivedStateOf {
      val info = gridState.layoutInfo
      val total = info.totalItemsCount
      val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
      total > 0 && lastVisible >= total - 6
    }
  }

  LaunchedEffect(shouldLoadMore, searchState.currentPage, searchState.isLoadingMore) {
    if (shouldLoadMore && searchState.hasSearched && !searchState.isLoading && !searchState.isLoadingMore) {
      viewModel.executeSearch(reset = false)
    }
  }

  fun submitSearch() {
    haptics.heavy()
    focusManager.clearFocus()
    searchFocused = false
    showOptionsDrawer = false
    if (directCode != null && searchState.tagChips.isEmpty()) {
      onGalleryClick(Gallery.makeStorageKey(prefs.activeSource, directCode), "")
    } else if (compositeQuery.isNotBlank()) {
      viewModel.executeSearch(reset = true)
    }
  }

  LazyVerticalGrid(
    columns = gridCells,
    state = gridState,
    contentPadding = PaddingValues(
      start = 14.dp,
      end = 14.dp,
      top = 10.dp,
      bottom = bottomContentPadding.calculateBottomPadding() + 20.dp,
    ),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    modifier = modifier
      .fillMaxSize()
      .testTag("search_screen"),
  ) {
    // Unified redesigned nhentai-inspired Search Header + Live Autocomplete Bar
    item(span = { GridItemSpan(maxLineSpan) }) {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Header row: Source Selector Pill + Title + Options/Preset buttons
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            SourceSelectorPill(
              activeSource = prefs.activeSource,
              exHentaiEligible = prefs.exHentaiEligible,
              onSelectSource = viewModel::selectSource,
              onRequestExHentaiLogin = viewModel::openExHentaiLogin,
              onRequestCloudflareSolver = { source -> viewModel.openCloudflareSolver(source) },
            )
            Text(
              text = "Search",
              style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (compositeQuery.isNotBlank()) {
              FilledTonalIconButton(
                onClick = {
                  haptics.click()
                  presetLabel = compositeQuery.take(28)
                  showSavePresetDialog = true
                },
                modifier = Modifier
                  .size(44.dp)
                  .testTag("save_preset_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.BookmarkAdd,
                  contentDescription = "Save search preset",
                  modifier = Modifier.size(20.dp),
                )
              }
            }

            if (prefs.activeSource == GallerySource.NHENTAI) {
              val hasRange = searchState.minPages.isNotBlank() || searchState.maxPages.isNotBlank()
              FilledTonalIconButton(
                onClick = {
                  haptics.click()
                  showOptionsDrawer = !showOptionsDrawer
                },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                  containerColor = if (showOptionsDrawer || hasRange) {
                    MaterialTheme.colorScheme.primaryContainer
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                  },
                  contentColor = if (showOptionsDrawer || hasRange) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                ),
                modifier = Modifier
                  .size(44.dp)
                  .testTag("toggle_search_options"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Tune,
                  contentDescription = "Page range & options",
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
        }

        // Prominent Unified Search Bar (redesigned nhentai style)
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(
            width = if (searchFocused) 1.75.dp else 1.dp,
            color = if (searchFocused) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            },
          ),
          tonalElevation = if (searchFocused) 4.dp else 1.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(start = 4.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = searchState.textQuery,
              onValueChange = viewModel::updateSearchText,
              placeholder = {
                val hint = when (prefs.activeSource) {
                  GallerySource.NHENTAI -> "nhentai tags, artist:, -exclude, or #id…"
                  GallerySource.EHENTAI, GallerySource.EXHENTAI -> "female:, male:, mixed:, other:, artist:…"
                  GallerySource.HITOMI -> "female:, male:, series:, type:, or #id…"
                }
                Text(
                  text = hint,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Filled.Search,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
              },
              trailingIcon = {
                if (searchState.textQuery.isNotEmpty() || searchState.tagChips.isNotEmpty()) {
                  IconButton(
                    onClick = {
                      haptics.click()
                      viewModel.clearSearchBuilder()
                    },
                  ) {
                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                  }
                }
              },
              singleLine = true,
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
              ),
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
              keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
              modifier = Modifier
                .weight(1f)
                .onFocusChanged { searchFocused = it.isFocused }
                .testTag("search_query_input"),
            )

            FilledTonalIconButton(
              onClick = { submitSearch() },
              enabled = compositeQuery.isNotBlank(),
              colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier
                .size(42.dp)
                .testTag("execute_search_button"),
            ) {
              Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "Run search",
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }

        // Active Include / Exclude Tag Chips directly beneath the search bar
        ActiveSearchChipBar(
          activeSource = prefs.activeSource,
          chips = searchState.tagChips,
          minPages = searchState.minPages,
          maxPages = searchState.maxPages,
          onToggleExclude = { chip ->
            haptics.click()
            viewModel.toggleTagChipExclusion(chip)
          },
          onRemoveChip = { chip ->
            haptics.click()
            viewModel.removeTagChip(chip)
          },
          onClearPageRange = {
            haptics.click()
            viewModel.updatePageRange("", "")
          },
        )

        // Direct #code jump banner for nhentai & Hitomi
        AnimatedVisibility(visible = directCode != null) {
          directCode?.let { code ->
            Surface(
              shape = RoundedCornerShape(18.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  haptics.click()
                  focusManager.clearFocus()
                  onGalleryClick(Gallery.makeStorageKey(prefs.activeSource, code), "")
                }
                .testTag("direct_code_jump_button"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Filled.Tag,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Jump to ${prefs.activeSource.displayName} #$code",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                  Text(
                    text = "Open gallery directly by ID",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                  )
                }
              }
            }
          }
        }

        // Live Site-Specific Autocomplete Dropdown with Tag Definitions & Global Counts
        AnimatedVisibility(visible = showAutocomplete) {
          TagAutocompleteTray(
            activeSource = prefs.activeSource,
            siteStats = activeSiteTagStats,
            availableTabs = availableTabs,
            suggestions = liveSuggestions,
            activeToken = activeToken,
            selectedTab = effectiveNamespaceTab,
            onSelectTab = viewModel::setSearchNamespaceTab,
            onIncludeSuggestion = { suggestion ->
              haptics.click()
              viewModel.acceptTagSuggestion(suggestion, excluded = false)
            },
            onExcludeSuggestion = { suggestion ->
              haptics.click()
              viewModel.acceptTagSuggestion(suggestion, excluded = true)
            },
            onAddCustomToken = { type, name, excluded ->
              haptics.click()
              viewModel.updateSearchText(TagDictionary.stripActiveToken(searchState.textQuery))
              viewModel.addTagChip(type, name, excluded = excluded)
            },
          )
        }

        // Optional collapsible page range drawer (nhentai)
        AnimatedVisibility(visible = showOptionsDrawer && prefs.activeSource == GallerySource.NHENTAI) {
          Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "Page Length Filter",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedTextField(
                  value = searchState.minPages,
                  onValueChange = { viewModel.updatePageRange(it, searchState.maxPages) },
                  label = { Text("Min pages") },
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  shape = RoundedCornerShape(14.dp),
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = searchState.maxPages,
                  onValueChange = { viewModel.updatePageRange(searchState.minPages, it) },
                  label = { Text("Max pages") },
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  shape = RoundedCornerShape(14.dp),
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }

        // Compact Language + Sort Strip
        val activeSearchLanguage = remember(searchState.tagChips) {
          resolveActiveSearchLanguage(searchState.tagChips)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SearchLanguageSelectorPill(
            source = prefs.activeSource,
            activeLanguage = activeSearchLanguage,
            onSelectLanguage = viewModel::setSearchLanguageFilter,
            testTag = "search_results_language_selector",
          )
          Row(
            modifier = Modifier
              .weight(1f)
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SortOrder.entries.forEach { sort ->
              val selected = searchState.sortOrder == sort
              FilterChip(
                selected = selected,
                onClick = {
                  haptics.click()
                  viewModel.setSearchSort(sort)
                },
                label = { Text(sort.label, style = MaterialTheme.typography.labelMedium) },
                shape = RoundedCornerShape(14.dp),
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                  selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
              )
            }
          }
        }
      }
    }

    if (!searchState.hasSearched) {
      if (savedPresets.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "${prefs.activeSource.displayName} Saved Presets",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              modifier = Modifier.padding(top = 4.dp),
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              savedPresets.forEach { preset ->
                InputChip(
                  selected = false,
                  onClick = {
                    haptics.click()
                    focusManager.clearFocus()
                    searchFocused = false
                    viewModel.applyRawQueryAndSearch(preset.query)
                  },
                  label = { Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  trailingIcon = {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Delete preset",
                      modifier = Modifier
                        .size(16.dp)
                        .clickable {
                          haptics.click()
                          viewModel.deleteSearchHistoryItem(preset.entryKey)
                        },
                    )
                  },
                  shape = RoundedCornerShape(14.dp),
                )
              }
            }
          }
        }
      }

      if (recentSearches.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${prefs.activeSource.displayName} Recent Searches",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
              TextButton(
                onClick = {
                  haptics.click()
                  viewModel.clearRecentSearches()
                },
              ) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Clear")
              }
            }
            recentSearches.take(6).forEach { entry ->
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable {
                    haptics.click()
                    focusManager.clearFocus()
                    searchFocused = false
                    viewModel.applyRawQueryAndSearch(entry.query)
                  },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = entry.query,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(
                    onClick = {
                      haptics.click()
                      viewModel.deleteSearchHistoryItem(entry.entryKey)
                    },
                    modifier = Modifier.size(32.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Delete history entry",
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Global Tag Catalog Index + All-Sites Global Tag Counts + Discovery Cards
      item(span = { GridItemSpan(maxLineSpan) }) {
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.padding(top = 6.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${prefs.activeSource.displayName} Global Tag Index",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
              val activeCount = activeSiteTagStats.displayGlobalTagCount
              Text(
                text = when {
                  activeCount > 0 && activeSiteTagStats.isSyncing ->
                    "${formatExactGlobalCount(activeCount)} tags · syncing full catalog…"
                  activeCount > 0 ->
                    "${formatExactGlobalCount(activeCount)} global tags indexed"
                  activeSiteTagStats.isSyncing ->
                    "Syncing full tag catalog…"
                  else ->
                    "Tap refresh to sync complete tag catalog"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
              )
            }

            if (activeSiteTagStats.isSyncing) {
              CircularProgressIndicator(
                modifier = Modifier
                  .padding(8.dp)
                  .size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
              )
            } else {
              IconButton(
                onClick = {
                  haptics.click()
                  viewModel.refreshActiveSiteTagIndex()
                },
                modifier = Modifier
                  .size(38.dp)
                  .testTag("refresh_site_tag_index_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Refresh,
                  contentDescription = "Refresh global tag catalog",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }

          // All-Sites Global Tag Count Strip (shows live global total for every site; tap to switch)
          val ehTargetSource = if (prefs.exHentaiEligible) GallerySource.EXHENTAI else GallerySource.EHENTAI
          val siteEntries = listOf(
            Triple(TagTaxonomyBucket.NHENTAI, GallerySource.NHENTAI, "nhentai"),
            Triple(TagTaxonomyBucket.EHENTAI, ehTargetSource, if (prefs.exHentaiEligible) "ExHentai" else "E-Hentai"),
            Triple(TagTaxonomyBucket.HITOMI, GallerySource.HITOMI, "Hitomi.la"),
          )
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            siteEntries.forEach { (bucket, targetSource, shortName) ->
              val stats = allSiteTagStats[bucket]
              val isCurrent = TagTaxonomyBucket.forSource(prefs.activeSource) == bucket
              val countValue = stats?.displayGlobalTagCount ?: 0
              Surface(
                onClick = {
                  if (!isCurrent) {
                    haptics.click()
                    viewModel.selectSource(targetSource)
                  }
                },
                shape = RoundedCornerShape(14.dp),
                color = if (isCurrent) {
                  MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                  width = if (isCurrent) 1.25.dp else 1.dp,
                  color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                  },
                ),
                modifier = Modifier.testTag("site_tag_count_pill_${bucket.key}"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text = shortName,
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (isCurrent) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onSurface
                    },
                  )
                  Text(
                    text = if (countValue > 0) formatExactGlobalCount(countValue) else "…",
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontFamily = MonoFontFamily,
                      fontWeight = FontWeight.Bold,
                    ),
                    color = if (isCurrent) {
                      MaterialTheme.colorScheme.primary
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                }
              }
            }
          }

          popularTags.forEach { tagSuggestion ->
            TagDiscoveryCard(
              suggestion = tagSuggestion,
              onInclude = {
                haptics.click()
                viewModel.addTagChip(tagSuggestion.type, tagSuggestion.name, excluded = false)
              },
              onExclude = {
                haptics.click()
                viewModel.addTagChip(tagSuggestion.type, tagSuggestion.name, excluded = true)
              },
            )
          }
        }
      }
    } else {
      when {
        searchState.isLoading && searchState.results.isEmpty() -> {
          item(span = { GridItemSpan(maxLineSpan) }) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp),
              contentAlignment = Alignment.Center,
            ) {
              CircularProgressIndicator()
            }
          }
        }

        searchState.errorMessage != null && searchState.results.isEmpty() -> {
          item(span = { GridItemSpan(maxLineSpan) }) {
            NetworkErrorCard(
              message = searchState.errorMessage.orEmpty(),
              isCloudflareOrNetworkBlock = searchState.isCloudflareOrNetworkBlock,
              onRetry = { viewModel.executeSearch(reset = true) },
              onOpenNetworkSettings = onOpenNetworkSettings,
              onOpenOfflineLibrary = onOpenOfflineLibrary,
              onOpenWebViewSolver = { viewModel.openCloudflareSolver(prefs.activeSource) },
            )
          }
        }

        searchState.results.isEmpty() -> {
          item(span = { GridItemSpan(maxLineSpan) }) {
            ExpressiveEmptyState(
              icon = Icons.Outlined.SearchOff,
              title = "No matching galleries",
              subtitle = "Try tweaking your tag pills or switching source in the top pill.",
              actionLabel = "Clear Filters",
              onAction = { viewModel.clearSearchBuilder() },
            )
          }
        }

        else -> {
          item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${prefs.activeSource.displayName} · Page ${searchState.currentPage}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = "${searchState.results.size} loaded",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }

          items(
            items = searchState.results,
            key = { it.storageKey },
          ) { gallery ->
            val coverModel = remember(gallery.storageKey, prefs.thumbCdnHost, downloadedKeys.contains(gallery.storageKey)) {
              viewModel.repository.resolveCoverModel(gallery, prefs.thumbCdnHost)
            }
            GalleryGridCard(
              gallery = gallery,
              coverModel = coverModel,
              isFavorite = favoriteKeys.contains(gallery.storageKey) || gallery.isFavorite,
              isDownloaded = downloadedKeys.contains(gallery.storageKey) || gallery.isDownloaded,
              downloadProgress = activeDownloads[gallery.storageKey],
              privacyBlur = prefs.privacyBlur,
              onClick = {
                haptics.click()
                onGalleryClick(gallery.storageKey, compositeQuery)
              },
              onLongClick = {
                haptics.heavy()
                viewModel.toggleFavorite(gallery, showFeedback = true)
              },
              onDoubleClick = {
                haptics.confirm()
                onOpenReader(gallery.storageKey, (gallery.lastReadPage - 1).coerceAtLeast(0))
              },
            )
          }

          if (searchState.isLoadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center,
              ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
              }
            }
          }
        }
      }
    }
  }

  if (showSavePresetDialog) {
    AlertDialog(
      onDismissRequest = { showSavePresetDialog = false },
      title = { Text("Save Search Preset") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = compositeQuery,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
          )
          OutlinedTextField(
            value = presetLabel,
            onValueChange = { presetLabel = it },
            label = { Text("Preset Name") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            haptics.confirm()
            viewModel.saveCurrentSearchAsPreset(presetLabel)
            showSavePresetDialog = false
          },
        ) {
          Text("Save")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            haptics.click()
            showSavePresetDialog = false
          },
        ) {
          Text("Cancel")
        }
      },
    )
  }
}
