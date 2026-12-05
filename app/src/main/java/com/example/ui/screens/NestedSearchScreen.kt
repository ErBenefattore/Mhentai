package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.TagDictionary
import com.example.model.GallerySource
import com.example.model.SortOrder
import com.example.ui.components.ActiveSearchChipBar
import com.example.ui.components.ExpressiveEmptyState
import com.example.ui.components.GalleryGridCard
import com.example.ui.components.NetworkErrorCard
import com.example.ui.components.SearchLanguageSelectorPill
import com.example.ui.components.SearchNamespaceTab
import com.example.ui.components.TagAutocompleteTray
import com.example.ui.components.resolveActiveSearchLanguage
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.NestedSearchViewModel

@Composable
fun NestedSearchScreen(
  viewModel: NestedSearchViewModel,
  onNavigateBack: () -> Unit,
  onGalleryClick: (String, String) -> Unit,
  onOpenReader: (String, Int) -> Unit,
  onOpenOfflineLibrary: () -> Unit,
  onOpenNetworkSettings: () -> Unit,
  onOpenWebViewSolver: (GallerySource, () -> Unit) -> Unit,
  modifier: Modifier = Modifier,
) {
  val searchState by viewModel.searchState.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
  val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
  val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
  val liveSuggestions by viewModel.liveTagSuggestions.collectAsStateWithLifecycle()
  val siteTagStats by viewModel.siteTagStats.collectAsStateWithLifecycle()
  val selectedNamespaceTab by viewModel.selectedNamespace.collectAsStateWithLifecycle()
  val needsWebViewAuth by viewModel.needsWebViewAuth.collectAsStateWithLifecycle()

  val source = viewModel.source
  val focusManager = LocalFocusManager.current
  val haptics = LocalAppHaptics.current
  val gridState = rememberLazyGridState()

  var searchFocused by remember { mutableStateOf(false) }
  var showSavePresetDialog by remember { mutableStateOf(false) }
  var presetLabel by remember { mutableStateOf("") }

  LaunchedEffect(needsWebViewAuth) {
    val authSource = needsWebViewAuth ?: return@LaunchedEffect
    viewModel.consumeWebViewAuth()
    onOpenWebViewSolver(authSource) { viewModel.executeSearch(reset = true) }
  }

  val availableTabs = remember(source) { SearchNamespaceTab.forSource(source) }
  val effectiveNamespaceTab = if (selectedNamespaceTab in availableTabs) {
    selectedNamespaceTab
  } else {
    SearchNamespaceTab.ALL
  }

  val activeToken = remember(searchState.textQuery) {
    TagDictionary.extractActiveToken(searchState.textQuery)
  }
  val showAutocomplete = searchFocused || activeToken.isNotBlank()

  val compositeQuery = remember(searchState, source) {
    searchState.buildCompositeQuery(source)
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
    if (compositeQuery.isNotBlank()) {
      viewModel.executeSearch(reset = true)
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = modifier.fillMaxSize(),
  ) { _ ->
    LazyVerticalGrid(
      columns = gridCells,
      state = gridState,
      contentPadding = PaddingValues(
        start = 14.dp,
        end = 14.dp,
        top = 10.dp,
        bottom = 28.dp,
      ),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("nested_search_screen"),
    ) {
      item(span = { GridItemSpan(maxLineSpan) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          // Top Back + Site Badge + Save Preset bar
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilledTonalIconButton(
              onClick = onNavigateBack,
              modifier = Modifier
                .size(44.dp)
                .testTag("nested_search_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back to previous gallery",
              )
            }

            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Tag Search",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = source.displayName,
                style = MaterialTheme.typography.labelSmall.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.primary,
              )
            }

            if (compositeQuery.isNotBlank()) {
              FilledTonalIconButton(
                onClick = {
                  haptics.click()
                  presetLabel = compositeQuery.take(28)
                  showSavePresetDialog = true
                },
                modifier = Modifier
                  .size(44.dp)
                  .testTag("nested_save_preset_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.BookmarkAdd,
                  contentDescription = "Save search preset",
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }

          // Unified Search Bar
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
                  Text(
                    text = "Add tags or refine ${source.displayName} search…",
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
                  .testTag("nested_search_input"),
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
                  .testTag("nested_execute_search_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Search,
                  contentDescription = "Run search",
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }

          // Active Include / Exclude Tag Chips
          ActiveSearchChipBar(
            activeSource = source,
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

          // Live Autocomplete Tray
          AnimatedVisibility(visible = showAutocomplete) {
            TagAutocompleteTray(
              activeSource = source,
              siteStats = siteTagStats,
              availableTabs = availableTabs,
              suggestions = liveSuggestions,
              activeToken = activeToken,
              selectedTab = effectiveNamespaceTab,
              onSelectTab = viewModel::setNamespaceTab,
              onIncludeSuggestion = { suggestion ->
                haptics.click()
                focusManager.clearFocus()
                searchFocused = false
                viewModel.acceptTagSuggestion(suggestion, excluded = false)
              },
              onExcludeSuggestion = { suggestion ->
                haptics.click()
                focusManager.clearFocus()
                searchFocused = false
                viewModel.acceptTagSuggestion(suggestion, excluded = true)
              },
              onAddCustomToken = { type, name, excluded ->
                haptics.click()
                focusManager.clearFocus()
                searchFocused = false
                viewModel.updateSearchText(TagDictionary.stripActiveToken(searchState.textQuery))
                viewModel.addTagChip(type, name, excluded = excluded)
              },
            )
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
              source = source,
              activeLanguage = activeSearchLanguage,
              onSelectLanguage = viewModel::setSearchLanguageFilter,
              testTag = "nested_search_language_selector",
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
                    viewModel.setSortOrder(sort)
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
              onOpenWebViewSolver = {
                onOpenWebViewSolver(source) { viewModel.executeSearch(reset = true) }
              },
            )
          }
        }

        searchState.results.isEmpty() && searchState.hasSearched -> {
          item(span = { GridItemSpan(maxLineSpan) }) {
            ExpressiveEmptyState(
              icon = Icons.Outlined.SearchOff,
              title = "No matching galleries",
              subtitle = "Try adjusting the tag pills above or go back to the previous gallery.",
              actionLabel = "Go Back",
              onAction = onNavigateBack,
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
                text = "${source.displayName} · Page ${searchState.currentPage}",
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
                viewModel.toggleFavorite(gallery)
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
      title = { Text("Save ${source.displayName} Preset") },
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
            viewModel.saveAsPreset(presetLabel)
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
