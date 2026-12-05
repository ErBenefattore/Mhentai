package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DownloadStatus
import com.example.ui.components.ExpressiveEmptyState
import com.example.ui.components.GalleryGridCard
import com.example.ui.components.formatBytes
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentMint
import com.example.ui.viewmodel.MainViewModel

@Composable
fun LibraryScreen(
  viewModel: MainViewModel,
  initialTab: Int = 0,
  bottomContentPadding: PaddingValues,
  onGalleryClick: (String) -> Unit,
  onOpenReader: (String, Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }
  var filterQuery by rememberSaveable { mutableStateOf("") }
  var isSelectionMode by rememberSaveable { mutableStateOf(false) }
  var selectedFavoriteKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
  val haptics = LocalAppHaptics.current

  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val favorites by viewModel.favorites.collectAsStateWithLifecycle()
  val downloads by viewModel.downloads.collectAsStateWithLifecycle()
  val history by viewModel.history.collectAsStateWithLifecycle()
  val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
  val downloadedKeys by viewModel.downloadedKeys.collectAsStateWithLifecycle()
  val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
  val totalDownloadBytes by viewModel.totalDownloadBytes.collectAsStateWithLifecycle()

  // Exit selection mode cleanly via system back gesture (no extra vibration since system back vibrates)
  BackHandler(enabled = isSelectionMode) {
    isSelectionMode = false
    selectedFavoriteKeys = emptySet()
  }

  // Exit selection mode automatically when leaving Favorites tab
  LaunchedEffect(selectedTab) {
    if (selectedTab != 0 && isSelectionMode) {
      isSelectionMode = false
      selectedFavoriteKeys = emptySet()
    }
  }

  // Keep selectedFavoriteKeys synced if favorites change
  LaunchedEffect(favorites) {
    if (selectedFavoriteKeys.isNotEmpty()) {
      val validKeys = favorites.map { it.storageKey }.toSet()
      val pruned = selectedFavoriteKeys.intersect(validKeys)
      if (pruned != selectedFavoriteKeys) {
        selectedFavoriteKeys = pruned
      }
    }
    if (favorites.isEmpty() && isSelectionMode) {
      isSelectionMode = false
      selectedFavoriteKeys = emptySet()
    }
  }

  val gridCells = remember(prefs.gridDensity) {
    prefs.gridDensity.fixedColumns?.let { GridCells.Fixed(it) } ?: GridCells.Adaptive(minSize = 158.dp)
  }

  val activeDownloadItems = remember(activeDownloads) {
    activeDownloads.values.filter {
      it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
    }
  }

  val rawList = when (selectedTab) {
    0 -> favorites
    1 -> downloads
    else -> history
  }

  val filteredList = remember(rawList, filterQuery) {
    if (filterQuery.isBlank()) rawList
    else {
      val q = filterQuery.trim().lowercase()
      rawList.filter { g ->
        g.displayTitle.lowercase().contains(q) ||
          g.id.toString().contains(q) ||
          g.source.displayName.lowercase().contains(q) ||
          g.tags.any { it.name.lowercase().contains(q) }
      }
    }
  }

  val visibleFavoriteKeys = remember(filteredList, selectedTab) {
    if (selectedTab == 0) filteredList.map { it.storageKey }.toSet() else emptySet()
  }

  val allVisibleSelected = visibleFavoriteKeys.isNotEmpty() &&
    visibleFavoriteKeys.all { it in selectedFavoriteKeys }

  val selectedGalleries = remember(favorites, selectedFavoriteKeys) {
    favorites.filter { it.storageKey in selectedFavoriteKeys }
  }

  fun toggleFavoriteSelection(storageKey: String) {
    haptics.click()
    selectedFavoriteKeys = if (storageKey in selectedFavoriteKeys) {
      selectedFavoriteKeys - storageKey
    } else {
      selectedFavoriteKeys + storageKey
    }
  }

  Box(
    modifier = modifier
      .fillMaxSize()
      .testTag("library_screen"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (isSelectionMode && selectedTab == 0) {
          // Expressive Favorites Selection Mode Header
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            tonalElevation = 3.dp,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("favorites_selection_header"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                IconButton(
                  onClick = {
                    haptics.click()
                    isSelectionMode = false
                    selectedFavoriteKeys = emptySet()
                  },
                  modifier = Modifier.testTag("favorites_selection_close"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Exit selection mode",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
                Text(
                  text = if (selectedFavoriteKeys.isEmpty()) {
                    "Tap galleries to select"
                  } else {
                    "${selectedFavoriteKeys.size} selected"
                  },
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }

              TextButton(
                onClick = {
                  haptics.click()
                  selectedFavoriteKeys = if (allVisibleSelected) {
                    emptySet()
                  } else {
                    visibleFavoriteKeys
                  }
                },
                modifier = Modifier.testTag("favorites_select_all_button"),
              ) {
                Icon(
                  imageVector = if (allVisibleSelected) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = if (allVisibleSelected) "None" else "All",
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Library",
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )

            when {
              selectedTab == 0 && favorites.isNotEmpty() -> {
                FilledTonalButton(
                  onClick = {
                    haptics.click()
                    isSelectionMode = true
                    selectedFavoriteKeys = emptySet()
                  },
                  shape = RoundedCornerShape(16.dp),
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                  modifier = Modifier.testTag("favorites_select_mode_button"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.Checklist,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Select", style = MaterialTheme.typography.labelLarge)
                }
              }

              selectedTab == 2 && history.isNotEmpty() -> {
                TextButton(
                  onClick = {
                    haptics.heavy()
                    viewModel.clearHistory()
                  },
                  modifier = Modifier.testTag("clear_history_button"),
                ) {
                  Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Clear")
                }
              }
            }
          }
        }

        val tabs = listOf(
          Triple("Favorites", favorites.size, Icons.Filled.Favorite),
          Triple("Offline", downloads.size, Icons.Filled.Download),
          Triple("History", history.size, Icons.Filled.History),
        )

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          tabs.forEachIndexed { index, (label, count, _) ->
            SegmentedButton(
              selected = selectedTab == index,
              onClick = {
                if (selectedTab != index) {
                  haptics.click()
                  selectedTab = index
                }
              },
              shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
              modifier = Modifier.testTag("library_tab_$index"),
            ) {
              Text(
                text = if (count > 0) "$label ($count)" else label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        }

        OutlinedTextField(
          value = filterQuery,
          onValueChange = { filterQuery = it },
          placeholder = { Text("Filter local shelf by title, source, tag, or #id…") },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = {
            if (filterQuery.isNotEmpty()) {
              IconButton(
                onClick = {
                  haptics.click()
                  filterQuery = ""
                },
              ) {
                Icon(Icons.Filled.Close, contentDescription = "Clear filter")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(18.dp),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("library_filter_input"),
        )
      }

      val extraSelectionBottomPad = if (isSelectionMode && selectedFavoriteKeys.isNotEmpty()) 96.dp else 20.dp

      LazyVerticalGrid(
        columns = gridCells,
        contentPadding = PaddingValues(
          start = 12.dp,
          end = 12.dp,
          top = 4.dp,
          bottom = bottomContentPadding.calculateBottomPadding() + extraSelectionBottomPad,
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f),
      ) {
        if (selectedTab == 1) {
          item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              tonalElevation = 2.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Icon(
                    imageVector = Icons.Filled.CloudDone,
                    contentDescription = null,
                    tint = AccentMint,
                    modifier = Modifier.size(26.dp),
                  )
                  Column {
                    Text(
                      text = "${downloads.size} Offline Galleries",
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                      text = "Local storage used: ${formatBytes(totalDownloadBytes)}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }

          if (activeDownloadItems.isNotEmpty()) {
            items(
              items = activeDownloadItems,
              key = { "active_${it.storageKey}" },
              span = { GridItemSpan(maxLineSpan) },
            ) { progress ->
              Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(
                  modifier = Modifier.padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = progress.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = "Downloading ${progress.downloadedPages} / ${progress.totalPages} pages…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                    IconButton(
                      onClick = {
                        haptics.click()
                        viewModel.cancelDownload(progress.storageKey)
                      },
                      modifier = Modifier.size(40.dp),
                    ) {
                      Icon(Icons.Filled.Close, contentDescription = "Cancel download")
                    }
                  }
                  LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(5.dp)
                      .clip(RoundedCornerShape(3.dp)),
                  )
                }
              }
            }
          }
        }

        if (filteredList.isEmpty()) {
          item(span = { GridItemSpan(maxLineSpan) }) {
            Box(
              modifier = Modifier.fillMaxWidth(),
              contentAlignment = Alignment.Center,
            ) {
              when (selectedTab) {
                0 -> ExpressiveEmptyState(
                  icon = Icons.Outlined.FavoriteBorder,
                  title = "Your shelf is quiet",
                  subtitle = "Favorite galleries from nhentai, E-Hentai/ExHentai, or Hitomi to save them here. Hold any favorite to download it.",
                )
                1 -> ExpressiveEmptyState(
                  icon = Icons.Outlined.CloudDownload,
                  title = "No offline downloads yet",
                  subtitle = "Download any gallery to read anywhere with instant zero-latency page turns.",
                )
                else -> ExpressiveEmptyState(
                  icon = Icons.Outlined.History,
                  title = "No reading history",
                  subtitle = "Galleries you read appear here with your exact page bookmark.",
                )
              }
            }
          }
        } else {
          items(
            items = filteredList,
            key = { "${selectedTab}_${it.storageKey}" },
          ) { gallery ->
            val coverModel = remember(gallery.storageKey, prefs.thumbCdnHost, downloadedKeys.contains(gallery.storageKey)) {
              viewModel.repository.resolveCoverModel(gallery, prefs.thumbCdnHost)
            }
            val cardSelectionMode = selectedTab == 0 && isSelectionMode
            val isCardSelected = cardSelectionMode && gallery.storageKey in selectedFavoriteKeys

            GalleryGridCard(
              gallery = gallery,
              coverModel = coverModel,
              isFavorite = favoriteKeys.contains(gallery.storageKey) || gallery.isFavorite,
              isDownloaded = downloadedKeys.contains(gallery.storageKey) || gallery.isDownloaded,
              downloadProgress = activeDownloads[gallery.storageKey],
              privacyBlur = prefs.privacyBlur,
              selectionMode = cardSelectionMode,
              isSelected = isCardSelected,
              onDoubleClick = if (cardSelectionMode) null else {
                {
                  haptics.confirm()
                  onOpenReader(gallery.storageKey, (gallery.lastReadPage - 1).coerceAtLeast(0))
                }
              },
              onClick = {
                if (cardSelectionMode) {
                  toggleFavoriteSelection(gallery.storageKey)
                } else {
                  haptics.click()
                  if (selectedTab == 2 && gallery.lastReadPage > 0) {
                    onOpenReader(gallery.storageKey, (gallery.lastReadPage - 1).coerceAtLeast(0))
                  } else {
                    onGalleryClick(gallery.storageKey)
                  }
                }
              },
              onLongClick = {
                when {
                  cardSelectionMode -> toggleFavoriteSelection(gallery.storageKey)
                  selectedTab == 0 -> {
                    // Long-pressing a gallery in Favorites downloads it instead of unfavoriting
                    haptics.heavy()
                    viewModel.downloadGallery(gallery, showFeedback = true)
                  }
                  else -> {
                    haptics.heavy()
                    viewModel.toggleFavorite(gallery, showFeedback = true)
                  }
                }
              },
            )
          }
        }
      }
    }

    // Floating Expressive Multi-Selection Action Dock (Download / Unfavorite)
    AnimatedVisibility(
      visible = selectedTab == 0 && isSelectionMode && selectedGalleries.isNotEmpty(),
      enter = slideInVertically { it } + fadeIn(),
      exit = slideOutVertically { it } + fadeOut(),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(
          start = 16.dp,
          end = 16.dp,
          bottom = bottomContentPadding.calculateBottomPadding() + 14.dp,
        ),
    ) {
      Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
          .widthIn(max = 460.dp)
          .fillMaxWidth()
          .testTag("favorites_selection_action_bar"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = {
              haptics.confirm()
              viewModel.downloadGalleriesBatch(selectedGalleries)
              isSelectionMode = false
              selectedFavoriteKeys = emptySet()
            },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("favorites_batch_download_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Download,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Download (${selectedGalleries.size})",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.labelLarge,
            )
          }

          FilledTonalButton(
            onClick = {
              haptics.heavy()
              viewModel.unfavoriteGalleriesBatch(selectedGalleries)
              isSelectionMode = false
              selectedFavoriteKeys = emptySet()
            },
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
              containerColor = MaterialTheme.colorScheme.errorContainer,
              contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("favorites_batch_unfavorite_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.HeartBroken,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Unfavorite (${selectedGalleries.size})",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }
      }
    }
  }
}
