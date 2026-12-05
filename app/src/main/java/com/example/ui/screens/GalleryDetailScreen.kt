package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DownloadStatus
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.TagType
import com.example.model.UserPreferences
import com.example.ui.components.GalleryGridCard
import com.example.ui.components.NetworkErrorCard
import com.example.ui.components.formatBytes
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentCrimson
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.GalleryDetailViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryDetailScreen(
  viewModel: GalleryDetailViewModel,
  prefs: UserPreferences,
  onNavigateBack: () -> Unit,
  onOpenReader: (String, Int) -> Unit,
  onTagSearchOnly: (GalleryTag, GallerySource) -> Unit,
  onTagAddToSearch: (GalleryTag, GallerySource) -> Unit,
  onTagExcludeFromSearch: (GalleryTag, GallerySource) -> Unit,
  onBlacklistTagGlobally: (String) -> Unit,
  onRelatedGalleryClick: (String) -> Unit,
  onOpenNetworkSettings: () -> Unit,
  onOpenOfflineLibrary: () -> Unit,
  onOpenWebViewSolver: (GallerySource, () -> Unit) -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
  val globalTagCounts by viewModel.globalTagCounts.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val haptics = LocalAppHaptics.current

  var showAllThumbnails by remember { mutableStateOf(false) }
  var expandedTagMenuKey by remember { mutableStateOf<String?>(null) }

  // Auto-open WebView solver if Cloudflare blocks detail loading
  LaunchedEffect(uiState.needsCloudflareVerification) {
    val src = uiState.needsCloudflareVerification ?: return@LaunchedEffect
    viewModel.consumeCloudflareVerification()
    onOpenWebViewSolver(src) { viewModel.loadGallery() }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = modifier.fillMaxSize(),
  ) { _ ->
    when {
      uiState.isLoading && uiState.gallery == null -> {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      }

      uiState.errorMessage != null && uiState.gallery == null -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        ) {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier
              .padding(8.dp)
              .align(Alignment.TopStart),
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
          NetworkErrorCard(
            message = uiState.errorMessage.orEmpty(),
            isCloudflareOrNetworkBlock = true,
            onRetry = { viewModel.loadGallery() },
            onOpenNetworkSettings = onOpenNetworkSettings,
            onOpenOfflineLibrary = onOpenOfflineLibrary,
            onOpenWebViewSolver = { onOpenWebViewSolver(prefs.activeSource) { viewModel.loadGallery() } },
            modifier = Modifier.align(Alignment.Center),
          )
        }
      }

      uiState.gallery != null -> {
        val gallery = uiState.gallery!!
        val coverModel = remember(gallery.storageKey, gallery.isDownloaded, prefs.thumbCdnHost) {
          viewModel.repository.resolveCoverModel(gallery, prefs.thumbCdnHost)
        }
        val activeProgress = activeDownloads[gallery.storageKey]
        val isActivelyDownloading = activeProgress != null &&
          (activeProgress.status == DownloadStatus.QUEUED || activeProgress.status == DownloadStatus.DOWNLOADING)

        val surfaceColor = MaterialTheme.colorScheme.surface

        LazyColumn(
          modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag("gallery_detail_screen"),
          contentPadding = PaddingValues(bottom = 36.dp),
        ) {
          item {
            Box(modifier = Modifier.fillMaxWidth()) {
              AsyncImage(
                model = ImageRequest.Builder(context)
                  .data(coverModel)
                  .crossfade(true)
                  .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(340.dp)
                  .blur(32.dp),
              )
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(340.dp)
                  .background(
                    Brush.verticalGradient(
                      colors = listOf(
                        surfaceColor.copy(alpha = 0.45f),
                        surfaceColor.copy(alpha = 0.80f),
                        surfaceColor,
                      ),
                    )
                  ),
              )

              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .statusBarsPadding()
                  .padding(horizontal = 16.dp),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                  ) {
                    IconButton(
                      onClick = onNavigateBack,
                      modifier = Modifier.testTag("detail_back_button"),
                    ) {
                      Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                    }
                  }

                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.isOfflineSnapshot || gallery.isDownloaded) {
                      Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AccentMint.copy(alpha = 0.2f),
                      ) {
                        Row(
                          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                          Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = null,
                            tint = AccentMint,
                            modifier = Modifier.size(16.dp),
                          )
                          Text(
                            text = if (gallery.downloadSizeBytes > 0L) {
                              "OFFLINE · ${formatBytes(gallery.downloadSizeBytes)}"
                            } else "OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentMint,
                          )
                        }
                      }
                    }

                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                    ) {
                      IconButton(
                        onClick = {
                          haptics.click()
                          val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                              Intent.EXTRA_TEXT,
                              "${gallery.displayTitle}\n${gallery.galleryWebUrl(prefs.apiBaseUrl)}",
                            )
                          }
                          context.startActivity(Intent.createChooser(shareIntent, "Share Gallery"))
                        },
                        modifier = Modifier.testTag("detail_share_button"),
                      ) {
                        Icon(Icons.Filled.Share, contentDescription = "Share gallery")
                      }
                    }
                  }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(16.dp),
                  verticalAlignment = Alignment.Top,
                ) {
                  Surface(
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                      .width(136.dp)
                      .aspectRatio(0.71f),
                  ) {
                    AsyncImage(
                      model = ImageRequest.Builder(context)
                        .data(coverModel)
                        .crossfade(true)
                        .build(),
                      contentDescription = gallery.displayTitle,
                      contentScale = ContentScale.Crop,
                      modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                          haptics.click()
                          onOpenReader(gallery.storageKey, (gallery.lastReadPage - 1).coerceAtLeast(0))
                        }
                        .then(if (prefs.privacyBlur) Modifier.blur(16.dp) else Modifier),
                    )
                  }

                  Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text(
                      text = gallery.displayTitle,
                      style = MaterialTheme.typography.titleLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 4,
                      overflow = TextOverflow.Ellipsis,
                    )

                    if (gallery.titleJapanese.isNotBlank() && gallery.titleJapanese != gallery.displayTitle) {
                      Text(
                        text = gallery.titleJapanese,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }

                    FlowRow(
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                          .clip(RoundedCornerShape(10.dp))
                          .clickable {
                            haptics.confirm()
                            clipboard.setText(AnnotatedString(gallery.id.toString()))
                            scope.launch { snackbarHostState.showSnackbar("Copied #${gallery.id}") }
                          }
                          .testTag("detail_copy_id"),
                      ) {
                        Row(
                          modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                          Text(
                            text = "#${gallery.id}",
                            style = MaterialTheme.typography.labelSmall.copy(
                              fontFamily = MonoFontFamily,
                              fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                          )
                          Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy ID",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(12.dp),
                          )
                        }
                      }

                      MetadataPill("${gallery.numPages} pages")
                      if (gallery.numFavorites > 0) {
                        MetadataPill("♥ ${gallery.numFavorites}")
                      }
                      if (gallery.uploadDateEpochSeconds > 0L) {
                        MetadataPill(formatEpochDate(gallery.uploadDateEpochSeconds))
                      }
                    }
                  }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Button(
                    onClick = {
                      haptics.heavy()
                      onOpenReader(gallery.storageKey, (gallery.lastReadPage - 1).coerceAtLeast(0))
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                      .weight(1f)
                      .height(52.dp)
                      .testTag("detail_read_button"),
                  ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                      text = if (gallery.lastReadPage > 1) {
                        "Continue (p.${gallery.lastReadPage})"
                      } else {
                        "Read Now"
                      },
                      style = MaterialTheme.typography.labelLarge,
                    )
                  }

                  when {
                    isActivelyDownloading -> {
                      FilledTonalButton(
                        onClick = {
                          haptics.click()
                          viewModel.cancelDownload()
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                          .height(52.dp)
                          .testTag("detail_cancel_download_button"),
                      ) {
                        CircularProgressIndicator(
                          progress = { activeProgress!!.fraction },
                          modifier = Modifier.size(18.dp),
                          strokeWidth = 2.5.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("${activeProgress.downloadedPages}/${activeProgress.totalPages}")
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Filled.Close, contentDescription = "Cancel", modifier = Modifier.size(16.dp))
                      }
                    }

                    gallery.isDownloaded -> {
                      FilledTonalIconButton(
                        onClick = {
                          haptics.heavy()
                          viewModel.deleteDownload()
                          scope.launch { snackbarHostState.showSnackbar("Removed offline copy") }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                          .size(52.dp)
                          .testTag("detail_delete_download_button"),
                      ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove offline download")
                      }
                    }

                    else -> {
                      FilledTonalIconButton(
                        onClick = {
                          haptics.confirm()
                          viewModel.startDownload(prefs)
                          scope.launch { snackbarHostState.showSnackbar("Downloading for offline reading…") }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                          .size(52.dp)
                          .testTag("detail_download_button"),
                      ) {
                        Icon(Icons.Filled.Download, contentDescription = "Download offline")
                      }
                    }
                  }

                  FilledTonalIconButton(
                    onClick = {
                      haptics.heavy()
                      viewModel.toggleFavorite()
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                      .size(52.dp)
                      .testTag("detail_favorite_button"),
                  ) {
                    Icon(
                      imageVector = if (gallery.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                      contentDescription = if (gallery.isFavorite) "Remove favorite" else "Favorite",
                      tint = if (gallery.isFavorite) AccentCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }

          if (gallery.tags.isNotEmpty()) {
            item {
              Spacer(modifier = Modifier.height(20.dp))
              Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp),
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(text = "Tags", style = MaterialTheme.typography.titleMedium)
                    Text(
                      text = "Tap for menu · Hold to block globally",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }

                  val grouped = remember(gallery.tags) {
                    val order = listOf(
                      TagType.PARODY,
                      TagType.CHARACTER,
                      TagType.TAG,
                      TagType.ARTIST,
                      TagType.GROUP,
                      TagType.LANGUAGE,
                      TagType.CATEGORY,
                    )
                    order.mapNotNull { type ->
                      val list = gallery.tags.filter { it.type == type }
                      if (list.isEmpty()) null else type to list
                    }
                  }

                  grouped.forEach { (type, tags) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                      Text(
                        text = type.displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                      )
                      FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                      ) {
                        tags.forEach { tag ->
                          val menuKey = "${tag.type.apiType}:${tag.name.lowercase()}"
                          val resolvedCount = maxOf(tag.count, globalTagCounts[menuKey] ?: 0)
                          val isMenuExpanded = expandedTagMenuKey == menuKey
                          Box {
                            Surface(
                              shape = RoundedCornerShape(12.dp),
                              color = if (isMenuExpanded) {
                                MaterialTheme.colorScheme.primaryContainer
                              } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                              },
                              modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                  onClick = {
                                    haptics.click()
                                    expandedTagMenuKey = menuKey
                                  },
                                  onLongClick = {
                                    haptics.heavy()
                                    onBlacklistTagGlobally(tag.name)
                                    scope.launch {
                                      snackbarHostState.showSnackbar("Added '${tag.name}' to global blacklist")
                                    }
                                  },
                                )
                                .testTag("detail_tag_${tag.type.apiType}_${tag.name.lowercase()}"),
                            ) {
                              Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                              ) {
                                Text(
                                  text = tag.name,
                                  style = MaterialTheme.typography.labelMedium,
                                  color = if (isMenuExpanded) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                  } else {
                                    MaterialTheme.colorScheme.onSurface
                                  },
                                )
                                Text(
                                  text = if (resolvedCount > 0) formatCompactCount(resolvedCount) else "…",
                                  style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoFontFamily,
                                  ),
                                  color = if (isMenuExpanded) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(
                                      alpha = if (resolvedCount > 0) 0.85f else 0.55f,
                                    )
                                  } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                      alpha = if (resolvedCount > 0) 1f else 0.55f,
                                    )
                                  },
                                )
                              }
                            }

                            DropdownMenu(
                              expanded = isMenuExpanded,
                              onDismissRequest = { expandedTagMenuKey = null },
                              shape = RoundedCornerShape(16.dp),
                              containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                              Text(
                                text = tag.name,
                                style = MaterialTheme.typography.labelSmall.copy(
                                  fontWeight = FontWeight.Bold,
                                  fontFamily = MonoFontFamily,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                              )
                              HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                              )
                              DropdownMenuItem(
                                text = { Text("Search", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                  Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                  )
                                },
                                onClick = {
                                  haptics.heavy()
                                  expandedTagMenuKey = null
                                  onTagSearchOnly(tag, gallery.source)
                                },
                                modifier = Modifier.testTag("tag_menu_search_only"),
                              )
                              DropdownMenuItem(
                                text = { Text("Add", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                  Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp),
                                  )
                                },
                                onClick = {
                                  haptics.confirm()
                                  expandedTagMenuKey = null
                                  onTagAddToSearch(tag, gallery.source)
                                },
                                modifier = Modifier.testTag("tag_menu_add_to_current"),
                              )
                              DropdownMenuItem(
                                text = {
                                  Text(
                                    text = "Blacklist",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                  )
                                },
                                leadingIcon = {
                                  Icon(
                                    imageVector = Icons.Filled.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                  )
                                },
                                onClick = {
                                  haptics.heavy()
                                  expandedTagMenuKey = null
                                  onTagExcludeFromSearch(tag, gallery.source)
                                },
                                modifier = Modifier.testTag("tag_menu_blacklist_current"),
                              )
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          if (gallery.pages.isNotEmpty()) {
            item {
              Spacer(modifier = Modifier.height(22.dp))
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Pages (${gallery.pages.size})",
                  style = MaterialTheme.typography.titleMedium,
                )
                if (gallery.pages.size > 12) {
                  TextButton(
                    onClick = {
                      haptics.click()
                      showAllThumbnails = !showAllThumbnails
                    },
                  ) {
                    Text(if (showAllThumbnails) "Collapse" else "Show All")
                  }
                }
              }
              Spacer(modifier = Modifier.height(8.dp))

              val previewCount = if (showAllThumbnails) gallery.pages.size else gallery.pages.size.coerceAtMost(12)
              if (!showAllThumbnails) {
                LazyRow(
                  contentPadding = PaddingValues(horizontal = 16.dp),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  items(previewCount) { index ->
                    PagePreviewThumb(
                      gallery = gallery,
                      pageIndex = index,
                      model = viewModel.repository.getLocalPageFile(gallery, index)
                        ?: gallery.pageThumbUrl(index, prefs.thumbCdnHost),
                      privacyBlur = prefs.privacyBlur,
                      onClick = {
                        haptics.click()
                        onOpenReader(gallery.storageKey, index)
                      },
                      modifier = Modifier.width(96.dp),
                    )
                  }
                }
              } else {
                val chunked = (0 until previewCount).chunked(4)
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  chunked.forEach { rowIndices ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      rowIndices.forEach { idx ->
                        PagePreviewThumb(
                          gallery = gallery,
                          pageIndex = idx,
                          model = viewModel.repository.getLocalPageFile(gallery, idx)
                            ?: gallery.pageThumbUrl(idx, prefs.thumbCdnHost),
                          privacyBlur = prefs.privacyBlur,
                          onClick = {
                            haptics.click()
                            onOpenReader(gallery.storageKey, idx)
                          },
                          modifier = Modifier.weight(1f),
                        )
                      }
                      repeat(4 - rowIndices.size) {
                        Spacer(modifier = Modifier.weight(1f))
                      }
                    }
                  }
                }
              }
            }
          }

          if (uiState.related.isNotEmpty()) {
            item {
              Spacer(modifier = Modifier.height(24.dp))
              Text(
                text = "Related Galleries",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
              )
              Spacer(modifier = Modifier.height(10.dp))
              LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                items(
                  items = uiState.related,
                  key = { it.storageKey },
                ) { related ->
                  GalleryGridCard(
                    gallery = related,
                    coverModel = viewModel.repository.resolveCoverModel(related, prefs.thumbCdnHost),
                    isFavorite = related.isFavorite,
                    isDownloaded = related.isDownloaded,
                    downloadProgress = activeDownloads[related.storageKey],
                    privacyBlur = prefs.privacyBlur,
                    onClick = {
                      haptics.click()
                      onRelatedGalleryClick(related.storageKey)
                    },
                    onLongClick = {
                      haptics.click()
                      onRelatedGalleryClick(related.storageKey)
                    },
                    onDoubleClick = {
                      haptics.confirm()
                      onOpenReader(related.storageKey, (related.lastReadPage - 1).coerceAtLeast(0))
                    },
                    modifier = Modifier.width(148.dp),
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MetadataPill(text: String) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun PagePreviewThumb(
  gallery: Gallery,
  pageIndex: Int,
  model: Any,
  privacyBlur: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val shape = RoundedCornerShape(12.dp)
  Surface(
    shape = shape,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    modifier = modifier
      .aspectRatio(0.72f)
      .clip(shape)
      .clickable(onClick = onClick),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      AsyncImage(
        model = ImageRequest.Builder(context)
          .data(model)
          .crossfade(true)
          .build(),
        contentDescription = "Page ${pageIndex + 1} of ${gallery.displayTitle}",
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .then(if (privacyBlur) Modifier.blur(12.dp) else Modifier),
      )
      Surface(
        color = Color.Black.copy(alpha = 0.68f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(4.dp),
      ) {
        Text(
          text = "${pageIndex + 1}",
          style = MaterialTheme.typography.labelSmall,
          color = Color.White,
          modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
        )
      }
    }
  }
}

private fun formatEpochDate(epochSeconds: Long): String =
  runCatching {
    val sdf = SimpleDateFormat("MMM d, yyyy", Locale.US)
    sdf.format(Date(epochSeconds * 1000L))
  }.getOrDefault("")

private fun formatCompactCount(count: Int): String =
  when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
  }
