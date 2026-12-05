package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.CategoryFilter
import com.example.model.SortOrder
import com.example.ui.components.ExpressiveEmptyState
import com.example.ui.components.GalleryGridCard
import com.example.ui.components.NetworkErrorCard
import com.example.ui.components.SourceSelectorPill
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.viewmodel.MainViewModel

private data class LanguageOption(
  val key: String,
  val label: String,
  val shortCode: String,
)

private val ExploreLanguageOptions = listOf(
  LanguageOption("", "All Languages", "All"),
  LanguageOption("english", "English", "EN"),
  LanguageOption("japanese", "Japanese", "JP"),
  LanguageOption("chinese", "Chinese", "CN"),
  LanguageOption("korean", "Korean", "KR"),
  LanguageOption("spanish", "Spanish", "ES"),
  LanguageOption("french", "French", "FR"),
  LanguageOption("russian", "Russian", "RU"),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(
  viewModel: MainViewModel,
  bottomContentPadding: PaddingValues,
  onGalleryClick: (String) -> Unit,
  onOpenReader: (String, Int) -> Unit,
  onOpenSearch: () -> Unit,
  onOpenOfflineLibrary: () -> Unit,
  onOpenNetworkSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val exploreState by viewModel.exploreState.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
  val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
  val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()

  val gridState = rememberLazyGridState()
  val haptics = LocalAppHaptics.current

  var showLanguageMenu by remember { mutableStateOf(false) }
  var showCategoryMenu by remember { mutableStateOf(false) }

  val activeLanguageOption = remember(exploreState.languageFilter) {
    ExploreLanguageOptions.firstOrNull {
      it.key.equals(exploreState.languageFilter, ignoreCase = true)
    } ?: ExploreLanguageOptions.first()
  }

  val availableCategories = remember(prefs.activeSource) {
    CategoryFilter.forSource(prefs.activeSource)
  }

  val shouldLoadMore by remember {
    derivedStateOf {
      val layoutInfo = gridState.layoutInfo
      val totalItems = layoutInfo.totalItemsCount
      val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
      totalItems > 0 && lastVisible >= totalItems - 6
    }
  }

  LaunchedEffect(shouldLoadMore, exploreState.currentPage, exploreState.isLoadingMore) {
    if (shouldLoadMore && !exploreState.isLoading && !exploreState.isLoadingMore) {
      viewModel.loadMoreExplore()
    }
  }

  val gridCells = remember(prefs.gridDensity) {
    prefs.gridDensity.fixedColumns?.let { GridCells.Fixed(it) } ?: GridCells.Adaptive(minSize = 158.dp)
  }

  Column(modifier = modifier.fillMaxSize()) {
    // Expressive top bar: Source Selector Pill + Search Pill + Language Filter + Category Filter
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SourceSelectorPill(
        activeSource = prefs.activeSource,
        exHentaiEligible = prefs.exHentaiEligible,
        onSelectSource = viewModel::selectSource,
        onRequestExHentaiLogin = viewModel::openExHentaiLogin,
        onRequestCloudflareSolver = { source -> viewModel.openCloudflareSolver(source) },
      )

      Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = Modifier
          .weight(1f)
          .height(48.dp)
          .clip(RoundedCornerShape(24.dp))
          .clickable {
            haptics.click()
            onOpenSearch()
          }
          .testTag("explore_search_pill"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = "Open search",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = "Search ${prefs.activeSource.displayName}…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      // Top-bar Language Filter button + clean highlight pill popover
      Box {
        val langActive = exploreState.languageFilter.isNotBlank()
        FilledTonalIconButton(
          onClick = {
            haptics.click()
            showLanguageMenu = true
          },
          colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (langActive) {
              MaterialTheme.colorScheme.primaryContainer
            } else {
              MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (langActive) {
              MaterialTheme.colorScheme.onPrimaryContainer
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          ),
          modifier = Modifier
            .size(48.dp)
            .testTag("explore_language_filter_button"),
        ) {
          Icon(
            imageVector = Icons.Filled.Translate,
            contentDescription = "Filter by language (${activeLanguageOption.label})",
          )
        }

        DropdownMenu(
          expanded = showLanguageMenu,
          onDismissRequest = { showLanguageMenu = false },
          shape = RoundedCornerShape(24.dp),
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
          Column(
            modifier = Modifier
              .widthIn(min = 244.dp, max = 280.dp)
              .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "Language",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              ExploreLanguageOptions.forEach { option ->
                val selected = exploreState.languageFilter.equals(option.key, ignoreCase = true)
                HighlightSelectPill(
                  label = option.label,
                  selected = selected,
                  onClick = {
                    haptics.click()
                    showLanguageMenu = false
                    viewModel.setExploreLanguage(option.key)
                  },
                  modifier = Modifier.testTag("lang_option_${option.key.ifEmpty { "all" }}"),
                )
              }
            }
          }
        }
      }

      // Top-bar Multi-Select Source-Specific Category Filter button + highlight pill popover (hidden for nhentai)
      if (availableCategories.isNotEmpty()) {
        Box {
          val selectedCats = exploreState.selectedCategories.filter { it in availableCategories }
          val catActive = selectedCats.isNotEmpty()
          FilledTonalIconButton(
            onClick = {
              haptics.click()
              showCategoryMenu = true
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
              containerColor = if (catActive) {
                MaterialTheme.colorScheme.secondaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
              },
              contentColor = if (catActive) {
                MaterialTheme.colorScheme.onSecondaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            ),
            modifier = Modifier
              .size(48.dp)
              .testTag("explore_category_filter_button"),
          ) {
            BadgedBox(
              badge = {
                if (catActive) {
                  Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ) {
                    Text("${selectedCats.size}")
                  }
                }
              }
            ) {
              Icon(
                imageVector = Icons.Filled.Category,
                contentDescription = "Filter ${prefs.activeSource.displayName} categories",
              )
            }
          }

          DropdownMenu(
            expanded = showCategoryMenu,
            onDismissRequest = { showCategoryMenu = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Column(
              modifier = Modifier
                .widthIn(min = 264.dp, max = 304.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column {
                  Text(
                    text = "${prefs.activeSource.displayName} Categories",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    text = if (catActive) {
                      "${selectedCats.size} selected · tap to toggle"
                    } else {
                      "Tap any to filter · multi-select"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                if (catActive) {
                  TextButton(
                    onClick = {
                      haptics.click()
                      viewModel.clearExploreCategories()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                  ) {
                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                  }
                }
              }

              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                availableCategories.forEach { category ->
                  val isSelected = category in exploreState.selectedCategories
                  HighlightSelectPill(
                    label = category.label,
                    selected = isSelected,
                    onClick = {
                      haptics.click()
                      viewModel.toggleExploreCategory(category)
                    },
                    modifier = Modifier.testTag("category_option_${category.key}"),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Expressive horizontal sort rail + dismissible active filter badges
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      SortOrder.entries.forEach { sort ->
        val selected = exploreState.sortOrder == sort
        FilterChip(
          selected = selected,
          onClick = {
            haptics.click()
            viewModel.setExploreSort(sort)
          },
          label = { Text(sort.label, style = MaterialTheme.typography.labelMedium) },
          shape = RoundedCornerShape(14.dp),
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
          ),
          modifier = Modifier.testTag("sort_chip_${sort.name.lowercase()}"),
        )
      }

      if (exploreState.languageFilter.isNotBlank()) {
        InputChip(
          selected = true,
          onClick = {
            haptics.click()
            viewModel.setExploreLanguage("")
          },
          label = { Text(activeLanguageOption.shortCode, style = MaterialTheme.typography.labelMedium) },
          trailingIcon = {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Clear language filter",
              modifier = Modifier.size(15.dp),
            )
          },
          shape = RoundedCornerShape(14.dp),
          colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
          ),
          modifier = Modifier.testTag("active_language_chip"),
        )
      }

      availableCategories.filter { it in exploreState.selectedCategories }.forEach { category ->
        InputChip(
          selected = true,
          onClick = {
            haptics.click()
            viewModel.toggleExploreCategory(category)
          },
          label = { Text(category.shortLabel, style = MaterialTheme.typography.labelMedium) },
          trailingIcon = {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Remove ${category.label} filter",
              modifier = Modifier.size(15.dp),
            )
          },
          shape = RoundedCornerShape(14.dp),
          colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
          ),
          modifier = Modifier.testTag("active_category_chip_${category.key}"),
        )
      }
    }

    PullToRefreshBox(
      isRefreshing = exploreState.isRefreshing,
      onRefresh = {
        haptics.tick()
        viewModel.refreshExplore()
      },
      modifier = Modifier.weight(1f),
    ) {
      when {
        exploreState.isLoading && exploreState.galleries.isEmpty() -> {
          Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              CircularProgressIndicator(strokeWidth = 3.dp)
              Text(
                text = "Loading ${prefs.activeSource.displayName}…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        exploreState.errorMessage != null && exploreState.galleries.isEmpty() -> {
          Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
          ) {
            NetworkErrorCard(
              message = exploreState.errorMessage.orEmpty(),
              isCloudflareOrNetworkBlock = exploreState.isCloudflareOrNetworkBlock,
              onRetry = { viewModel.refreshExplore() },
              onOpenNetworkSettings = onOpenNetworkSettings,
              onOpenOfflineLibrary = onOpenOfflineLibrary,
              onOpenWebViewSolver = { viewModel.openCloudflareSolver(prefs.activeSource) },
            )
          }
        }

        exploreState.galleries.isEmpty() -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ExpressiveEmptyState(
              icon = Icons.Outlined.Explore,
              title = "No galleries matched",
              subtitle = "Try clearing your language or category filters, or switching sources.",
              actionLabel = "Refresh",
              onAction = { viewModel.refreshExplore() },
            )
          }
        }

        else -> {
          LazyVerticalGrid(
            columns = gridCells,
            state = gridState,
            contentPadding = PaddingValues(
              start = 12.dp,
              end = 12.dp,
              top = 6.dp,
              bottom = bottomContentPadding.calculateBottomPadding() + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
              .fillMaxSize()
              .testTag("explore_gallery_grid"),
          ) {
            items(
              items = exploreState.galleries,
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
                  onGalleryClick(gallery.storageKey)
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

            if (exploreState.isLoadingMore) {
              item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                      CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                      Text(
                        text = "Loading page ${exploreState.currentPage + 1}…",
                        style = MaterialTheme.typography.labelMedium,
                      )
                    }
                  }
                }
              }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
              androidx.compose.animation.AnimatedVisibility(
                visible = exploreState.errorMessage != null && exploreState.galleries.isNotEmpty()
              ) {
                NetworkErrorCard(
                  message = exploreState.errorMessage.orEmpty(),
                  isCloudflareOrNetworkBlock = exploreState.isCloudflareOrNetworkBlock,
                  onRetry = { viewModel.loadMoreExplore() },
                  onOpenNetworkSettings = onOpenNetworkSettings,
                  onOpenOfflineLibrary = onOpenOfflineLibrary,
                  onOpenWebViewSolver = { viewModel.openCloudflareSolver(prefs.activeSource) },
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
private fun HighlightSelectPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val containerColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
    },
    label = "pill_container",
  )
  val contentColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.onPrimaryContainer
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    label = "pill_content",
  )
  val borderColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    },
    label = "pill_border",
  )

  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    color = containerColor,
    contentColor = contentColor,
    border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    tonalElevation = if (selected) 4.dp else 0.dp,
    modifier = modifier.heightIn(min = 38.dp),
  ) {
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
