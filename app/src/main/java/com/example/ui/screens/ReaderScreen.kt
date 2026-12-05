package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ChromeReaderMode
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.data.ai.MangaSourceLanguage
import com.example.data.ai.PageTranslationResult
import com.example.data.ai.TranslationEngineMode
import com.example.data.ai.TranslationEngineUsed
import com.example.model.Gallery
import com.example.model.ReadingMode
import com.example.model.UserPreferences
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.ReaderViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
  viewModel: ReaderViewModel,
  prefs: UserPreferences,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val view = LocalView.current
  val scope = rememberCoroutineScope()
  val haptics = LocalAppHaptics.current
  // Start completely clean (images only); tapping the screen reveals the top bar & bottom slidebar
  var hudVisible by remember { mutableStateOf(false) }

  // Keep screen awake while reading if enabled
  DisposableEffect(prefs.keepScreenOn) {
    val window = (context as? Activity)?.window
    if (prefs.keepScreenOn) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  // Hide system status & navigation bars when HUD is hidden for pure image reading
  LaunchedEffect(hudVisible) {
    val window = (context as? Activity)?.window ?: return@LaunchedEffect
    val controller = WindowCompat.getInsetsController(window, view)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (hudVisible) {
      controller.show(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.hide(WindowInsetsCompat.Type.systemBars())
    }
  }

  // Restore system bars cleanly when leaving the reader
  DisposableEffect(Unit) {
    onDispose {
      val window = (context as? Activity)?.window ?: return@onDispose
      WindowCompat.getInsetsController(window, view)
        .show(WindowInsetsCompat.Type.systemBars())
    }
  }

  Box(
    modifier = modifier
      .fillMaxSize()
      .background(Color.Black)
      .testTag("reader_screen"),
  ) {
    when {
      uiState.isLoading && uiState.gallery == null -> {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
      }

      uiState.errorMessage != null && uiState.gallery == null -> {
        Column(
          modifier = Modifier
            .align(Alignment.Center)
            .padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = uiState.errorMessage.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
              onClick = {
                haptics.click()
                viewModel.loadGallery()
              },
            ) {
              Icon(Icons.Filled.Refresh, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Retry")
            }
            Button(onClick = onNavigateBack) {
              Text("Back")
            }
          }
        }
      }

      uiState.gallery != null -> {
        val gallery = uiState.gallery!!
        val totalPages = gallery.numPages.coerceAtLeast(gallery.pages.size).coerceAtLeast(1)

        if (uiState.readingMode == ReadingMode.WEBTOON) {
          val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = uiState.currentPageZeroBased.coerceIn(0, totalPages - 1)
          )

          val firstVisible by remember {
            derivedStateOf { listState.firstVisibleItemIndex }
          }

          LaunchedEffect(firstVisible) {
            viewModel.onPageChanged(firstVisible, context, prefs.imageCdnHost)
          }

          LazyColumn(
            state = listState,
            modifier = Modifier
              .fillMaxSize()
              .pointerInput(Unit) {
                detectTapGestures(
                  onTap = {
                    haptics.tick()
                    hudVisible = !hudVisible
                  }
                )
              },
          ) {
            items(
              count = totalPages,
              key = { idx -> "${gallery.storageKey}_webtoon_$idx" },
            ) { pageIndex ->
              val aspect = gallery.pages.getOrNull(pageIndex)?.aspectRatio ?: 0.71f
              val model = uiState.resolvedPageModels[pageIndex]
                ?: viewModel.getPageModel(pageIndex, prefs.imageCdnHost)
              val pageTranslation = uiState.translatedPages[pageIndex]
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .aspectRatio(aspect.coerceIn(0.35f, 2.2f)),
              ) {
                SubcomposeAsyncImage(
                  model = ImageRequest.Builder(context)
                    .data(model)
                    .crossfade(150)
                    .build(),
                  contentDescription = "Page ${pageIndex + 1}",
                  contentScale = ContentScale.FillWidth,
                  modifier = Modifier.fillMaxSize(),
                  loading = {
                    Box(
                      modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0E0E12)),
                      contentAlignment = Alignment.Center,
                    ) {
                      Text(
                        text = "${pageIndex + 1}",
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                        color = Color.White.copy(alpha = 0.25f),
                      )
                    }
                  },
                  error = {
                    PageLoadErrorPlaceholder(pageNumber = pageIndex + 1)
                  },
                )
                if (uiState.translationEnabled && !uiState.showOriginalText && pageTranslation != null) {
                  TranslatedBubblesOverlay(
                    translation = pageTranslation,
                    fitInsideContainer = false,
                    modifier = Modifier.fillMaxSize(),
                  )
                }
              }
            }
          }

          TranslationStatusPill(
            statusMessage = uiState.translationStatusMessage,
            errorMessage = uiState.translationError,
            onRetry = { viewModel.retryCurrentPageTranslation(prefs.imageCdnHost) },
            modifier = Modifier
              .align(Alignment.TopCenter)
              .statusBarsPadding()
              .padding(top = if (hudVisible) 70.dp else 14.dp),
          )

          ReaderOverlayHud(
            gallery = gallery,
            currentPageZeroBased = uiState.currentPageZeroBased,
            totalPages = totalPages,
            isOfflinePage = viewModel.isPageOffline(uiState.currentPageZeroBased),
            readingMode = uiState.readingMode,
            visible = hudVisible,
            translationEnabled = uiState.translationEnabled,
            isTranslatingCurrentPage = uiState.currentPageZeroBased in uiState.translatingPages,
            showOriginalText = uiState.showOriginalText,
            sourceLanguage = uiState.sourceLanguage,
            translationEngineMode = uiState.translationEngineMode,
            currentTranslationResult = uiState.translatedPages[uiState.currentPageZeroBased],
            onBack = onNavigateBack,
            onCycleReadingMode = {
              val modes = ReadingMode.entries
              val next = modes[(modes.indexOf(uiState.readingMode) + 1) % modes.size]
              viewModel.setReadingMode(next)
            },
            onToggleTranslation = { viewModel.toggleTranslation(prefs.imageCdnHost) },
            onToggleShowOriginal = viewModel::toggleShowOriginalText,
            onSelectSourceLanguage = { lang -> viewModel.setSourceLanguage(lang, prefs.imageCdnHost) },
            onToggleEngineMode = {
              val next = if (uiState.translationEngineMode == TranslationEngineMode.GEMINI_NATURAL) {
                TranslationEngineMode.OFFLINE_ONLY
              } else {
                TranslationEngineMode.GEMINI_NATURAL
              }
              viewModel.setTranslationEngineMode(next, prefs.imageCdnHost)
            },
            onJumpToPage = { targetZeroBased ->
              scope.launch {
                listState.scrollToItem(targetZeroBased.coerceIn(0, totalPages - 1))
              }
            },
          )
        } else {
          val isRtl = uiState.readingMode == ReadingMode.RTL
          val pagerState = rememberPagerState(
            initialPage = uiState.currentPageZeroBased.coerceIn(0, totalPages - 1),
            pageCount = { totalPages },
          )

          LaunchedEffect(pagerState.currentPage) {
            viewModel.onPageChanged(pagerState.currentPage, context, prefs.imageCdnHost)
          }

          HorizontalPager(
            state = pagerState,
            reverseLayout = isRtl,
            beyondViewportPageCount = 2,
            key = { idx -> "${gallery.storageKey}_pager_$idx" },
            modifier = Modifier.fillMaxSize(),
          ) { pageIndex ->
            val model = uiState.resolvedPageModels[pageIndex]
              ?: viewModel.getPageModel(pageIndex, prefs.imageCdnHost)
            val pageTranslation = uiState.translatedPages[pageIndex]

            ZoomableReaderPage(
              model = model,
              pageNumber = pageIndex + 1,
              hudVisible = hudVisible,
              translation = if (uiState.translationEnabled && !uiState.showOriginalText) pageTranslation else null,
              onTapCenter = {
                haptics.tick()
                hudVisible = !hudVisible
              },
              onTapLeft = {
                scope.launch {
                  val target = if (isRtl) pagerState.currentPage + 1 else pagerState.currentPage - 1
                  if (target in 0 until totalPages) {
                    haptics.tick()
                    pagerState.animateScrollToPage(target)
                  }
                }
              },
              onTapRight = {
                scope.launch {
                  val target = if (isRtl) pagerState.currentPage - 1 else pagerState.currentPage + 1
                  if (target in 0 until totalPages) {
                    haptics.tick()
                    pagerState.animateScrollToPage(target)
                  }
                }
              },
            )
          }

          TranslationStatusPill(
            statusMessage = uiState.translationStatusMessage,
            errorMessage = uiState.translationError,
            onRetry = { viewModel.retryCurrentPageTranslation(prefs.imageCdnHost) },
            modifier = Modifier
              .align(Alignment.TopCenter)
              .statusBarsPadding()
              .padding(top = if (hudVisible) 70.dp else 14.dp),
          )

          ReaderOverlayHud(
            gallery = gallery,
            currentPageZeroBased = pagerState.currentPage,
            totalPages = totalPages,
            isOfflinePage = viewModel.isPageOffline(pagerState.currentPage),
            readingMode = uiState.readingMode,
            visible = hudVisible,
            translationEnabled = uiState.translationEnabled,
            isTranslatingCurrentPage = pagerState.currentPage in uiState.translatingPages,
            showOriginalText = uiState.showOriginalText,
            sourceLanguage = uiState.sourceLanguage,
            translationEngineMode = uiState.translationEngineMode,
            currentTranslationResult = uiState.translatedPages[pagerState.currentPage],
            onBack = onNavigateBack,
            onCycleReadingMode = {
              val modes = ReadingMode.entries
              val next = modes[(modes.indexOf(uiState.readingMode) + 1) % modes.size]
              viewModel.setReadingMode(next)
            },
            onToggleTranslation = { viewModel.toggleTranslation(prefs.imageCdnHost) },
            onToggleShowOriginal = viewModel::toggleShowOriginalText,
            onSelectSourceLanguage = { lang -> viewModel.setSourceLanguage(lang, prefs.imageCdnHost) },
            onToggleEngineMode = {
              val next = if (uiState.translationEngineMode == TranslationEngineMode.GEMINI_NATURAL) {
                TranslationEngineMode.OFFLINE_ONLY
              } else {
                TranslationEngineMode.GEMINI_NATURAL
              }
              viewModel.setTranslationEngineMode(next, prefs.imageCdnHost)
            },
            onJumpToPage = { targetZeroBased ->
              scope.launch {
                pagerState.scrollToPage(targetZeroBased.coerceIn(0, totalPages - 1))
              }
            },
          )
        }
      }
    }
  }
}

@Composable
private fun ZoomableReaderPage(
  model: Any?,
  pageNumber: Int,
  hudVisible: Boolean,
  translation: PageTranslationResult?,
  onTapCenter: () -> Unit,
  onTapLeft: () -> Unit,
  onTapRight: () -> Unit,
) {
  val context = LocalContext.current
  var scale by remember { mutableFloatStateOf(1f) }
  var offset by remember { mutableStateOf(Offset.Zero) }
  var containerSize by remember { mutableStateOf(IntSize.Zero) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .onSizeChanged { containerSize = it }
      .pointerInput(containerSize, hudVisible) {
        detectTapGestures(
          onDoubleTap = { tapOffset ->
            if (scale > 1.05f) {
              scale = 1f
              offset = Offset.Zero
            } else {
              scale = 2.4f
              val centerX = containerSize.width / 2f
              val centerY = containerSize.height / 2f
              offset = Offset(
                x = ((centerX - tapOffset.x) * (scale - 1f)).coerceIn(
                  -containerSize.width * 0.7f,
                  containerSize.width * 0.7f,
                ),
                y = ((centerY - tapOffset.y) * (scale - 1f)).coerceIn(
                  -containerSize.height * 0.7f,
                  containerSize.height * 0.7f,
                ),
              )
            }
          },
          onTap = { tapOffset ->
            if (hudVisible || scale > 1.05f) {
              onTapCenter()
            } else {
              val width = containerSize.width.coerceAtLeast(1)
              when {
                tapOffset.x < width * 0.22f -> onTapLeft()
                tapOffset.x > width * 0.78f -> onTapRight()
                else -> onTapCenter()
              }
            }
          },
        )
      }
      .pointerInput(containerSize) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          do {
            val event = awaitPointerEvent()
            val pointerCount = event.changes.count { it.pressed }
            if (pointerCount >= 2 || scale > 1.02f) {
              val zoomChange = event.calculateZoom()
              val panChange = event.calculatePan()
              val nextScale = (scale * zoomChange).coerceIn(1f, 4.5f)
              if (nextScale > 1.01f) {
                val maxX = (containerSize.width * (nextScale - 1f)) / 2f
                val maxY = (containerSize.height * (nextScale - 1f)) / 2f
                val nextOffset = Offset(
                  x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                  y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                )
                scale = nextScale
                offset = nextOffset
                event.changes.forEach { it.consume() }
              } else {
                scale = 1f
                offset = Offset.Zero
              }
            }
          } while (event.changes.any { it.pressed })
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
          translationX = offset.x
          translationY = offset.y
        },
      contentAlignment = Alignment.Center,
    ) {
      SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
          .data(model)
          .crossfade(120)
          .build(),
        contentDescription = "Page $pageNumber",
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
        loading = {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              CircularProgressIndicator(strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary)
              Text(
                text = "Page $pageNumber",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = Color.White.copy(alpha = 0.6f),
              )
            }
          }
        },
        error = {
          PageLoadErrorPlaceholder(pageNumber = pageNumber)
        },
      )

      if (translation != null && translation.bubbles.isNotEmpty()) {
        TranslatedBubblesOverlay(
          translation = translation,
          fitInsideContainer = true,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

@Composable
private fun TranslatedBubblesOverlay(
  translation: PageTranslationResult,
  fitInsideContainer: Boolean,
  modifier: Modifier = Modifier,
) {
  if (translation.bubbles.isEmpty()) return
  val density = LocalDensity.current
  val fadeAlpha = remember(translation.pageIndex) { Animatable(0f) }
  LaunchedEffect(translation.pageIndex) {
    fadeAlpha.animateTo(1f, animationSpec = tween(durationMillis = 180))
  }

  BoxWithConstraints(modifier = modifier.graphicsLayer { alpha = fadeAlpha.value }) {
    val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
    val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
    val imgAspect = translation.imageWidth.toFloat().coerceAtLeast(1f) /
      translation.imageHeight.toFloat().coerceAtLeast(1f)
    val containerAspect = containerW / containerH

    val renderedW: Float
    val renderedH: Float
    val offsetX: Float
    val offsetY: Float

    if (!fitInsideContainer) {
      renderedW = containerW
      renderedH = containerH
      offsetX = 0f
      offsetY = 0f
    } else if (imgAspect > containerAspect) {
      renderedW = containerW
      renderedH = containerW / imgAspect
      offsetX = 0f
      offsetY = (containerH - renderedH) / 2f
    } else {
      renderedH = containerH
      renderedW = containerH * imgAspect
      offsetX = (containerW - renderedW) / 2f
      offsetY = 0f
    }

    translation.bubbles.forEach { bubble ->
      val padW = renderedW * 0.014f
      val padH = renderedH * 0.008f
      val rawLeft = offsetX + bubble.rect.left * renderedW - padW
      val rawTop = offsetY + bubble.rect.top * renderedH - padH
      val rawWidth = (bubble.rect.width * renderedW + padW * 2f)
        .coerceAtLeast(with(density) { 46.dp.toPx() })
        .coerceAtMost(renderedW * 0.88f)
      val rawHeight = (bubble.rect.height * renderedH + padH * 2f)
        .coerceAtLeast(with(density) { 24.dp.toPx() })

      val leftPx = rawLeft.coerceIn(offsetX, (offsetX + renderedW - rawWidth).coerceAtLeast(offsetX))
      val topPx = rawTop.coerceIn(offsetY, (offsetY + renderedH - rawHeight).coerceAtLeast(offsetY))

      val widthDp = with(density) { rawWidth.toDp() }
      val heightDp = with(density) { rawHeight.toDp() }
      val textLength = bubble.translatedText.length
      val fontSizeSp = when {
        textLength <= 18 -> 12.sp
        textLength <= 42 -> 11.sp
        textLength <= 80 -> 10.sp
        else -> 9.sp
      }

      Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xF0FFFFFF),
        border = BorderStroke(0.75.dp, Color(0x33000000)),
        shadowElevation = 2.dp,
        modifier = Modifier
          .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
          .widthIn(min = widthDp, max = (widthDp * 1.18f).coerceAtMost(240.dp))
          .padding(1.dp),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
          Text(
            text = bubble.translatedText,
            style = MaterialTheme.typography.labelSmall.copy(
              fontSize = fontSizeSp,
              lineHeight = (fontSizeSp.value + 2.5f).sp,
              fontWeight = FontWeight.SemiBold,
            ),
            color = Color(0xFF121216),
            textAlign = TextAlign.Center,
          )
        }
      }
    }
  }
}

@Composable
private fun TranslationStatusPill(
  statusMessage: String?,
  errorMessage: String?,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val visible = !statusMessage.isNullOrBlank() || !errorMessage.isNullOrBlank()
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier,
  ) {
    Surface(
      shape = CircleShape,
      color = if (errorMessage != null) Color(0xE640151A) else Color(0xDD18151D),
      border = BorderStroke(
        width = 1.dp,
        color = if (errorMessage != null) Color(0x88FF7A85) else Color.White.copy(alpha = 0.16f),
      ),
      onClick = { if (errorMessage != null) onRetry() },
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (errorMessage == null) {
          CircularProgressIndicator(
            modifier = Modifier.size(13.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
          )
        } else {
          Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "Retry translation",
            tint = Color(0xFFFFB4AB),
            modifier = Modifier.size(14.dp),
          )
        }
        Text(
          text = errorMessage ?: statusMessage.orEmpty(),
          style = MaterialTheme.typography.labelSmall,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun PageLoadErrorPlaceholder(pageNumber: Int) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color(0xFF101015)),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.BrokenImage,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.5f),
        modifier = Modifier.size(36.dp),
      )
      Text(
        text = "Failed to load page $pageNumber",
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.7f),
      )
    }
  }
}

@Composable
private fun ReaderOverlayHud(
  gallery: Gallery,
  currentPageZeroBased: Int,
  totalPages: Int,
  isOfflinePage: Boolean,
  readingMode: ReadingMode,
  visible: Boolean,
  translationEnabled: Boolean,
  isTranslatingCurrentPage: Boolean,
  showOriginalText: Boolean,
  sourceLanguage: MangaSourceLanguage,
  translationEngineMode: TranslationEngineMode,
  currentTranslationResult: PageTranslationResult?,
  onBack: () -> Unit,
  onCycleReadingMode: () -> Unit,
  onToggleTranslation: () -> Unit,
  onToggleShowOriginal: () -> Unit,
  onSelectSourceLanguage: (MangaSourceLanguage) -> Unit,
  onToggleEngineMode: () -> Unit,
  onJumpToPage: (Int) -> Unit,
) {
  val haptics = LocalAppHaptics.current
  Box(modifier = Modifier.fillMaxSize()) {
    // Top Translucent Expressive Bar
    AnimatedVisibility(
      visible = visible,
      enter = slideInVertically { -it } + fadeIn(),
      exit = slideOutVertically { -it } + fadeOut(),
      modifier = Modifier.align(Alignment.TopCenter),
    ) {
      Surface(
        color = Color.Black.copy(alpha = 0.78f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("reader_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = "Exit reader",
              tint = Color.White,
            )
          }

          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = gallery.displayTitle,
              style = MaterialTheme.typography.titleSmall,
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = "#${gallery.id}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
              )
              if (isOfflinePage) {
                Surface(
                  color = AccentMint.copy(alpha = 0.22f),
                  shape = RoundedCornerShape(6.dp),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Filled.CloudDone,
                      contentDescription = null,
                      tint = AccentMint,
                      modifier = Modifier.size(11.dp),
                    )
                    Text(
                      text = "OFFLINE",
                      style = MaterialTheme.typography.labelSmall,
                      color = AccentMint,
                    )
                  }
                }
              }
            }
          }

          // On-Device AI Translate Toggle Button
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (translationEnabled) {
              MaterialTheme.colorScheme.primary
            } else {
              Color.White.copy(alpha = 0.14f)
            },
            onClick = {
              haptics.confirm()
              onToggleTranslation()
            },
            modifier = Modifier.testTag("reader_translate_toggle"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              if (isTranslatingCurrentPage) {
                CircularProgressIndicator(
                  modifier = Modifier.size(14.dp),
                  strokeWidth = 2.dp,
                  color = if (translationEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
                )
              } else {
                Icon(
                  imageVector = Icons.Filled.Translate,
                  contentDescription = "Toggle on-device AI translation",
                  tint = if (translationEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
                  modifier = Modifier.size(16.dp),
                )
              }
              Text(
                text = if (translationEnabled) "EN" else "AI",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (translationEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White.copy(alpha = 0.14f),
            onClick = {
              haptics.click()
              onCycleReadingMode()
            },
            modifier = Modifier.testTag("reader_mode_toggle"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.ChromeReaderMode,
                contentDescription = "Switch reading mode",
                tint = Color.White,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = readingMode.shortLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
              )
            }
          }
        }
      }
    }

    // Bottom Floating M3E Scrubber Pill
    AnimatedVisibility(
      visible = visible,
      enter = slideInVertically { it } + fadeIn(),
      exit = slideOutVertically { it } + fadeOut(),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .navigationBarsPadding()
        .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color(0xDD18151D),
        tonalElevation = 8.dp,
        modifier = Modifier
          .widthIn(max = 560.dp)
          .fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            IconButton(
              onClick = {
                haptics.click()
                val target = (currentPageZeroBased - 1).coerceAtLeast(0)
                onJumpToPage(target)
              },
              enabled = currentPageZeroBased > 0,
              modifier = Modifier.size(40.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Previous page",
                tint = Color.White,
              )
            }

            Slider(
              value = currentPageZeroBased.toFloat(),
              onValueChange = { raw ->
                val target = raw.roundToInt()
                if (target != currentPageZeroBased) {
                  haptics.tick()
                  onJumpToPage(target)
                }
              },
              valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
              colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
              ),
              modifier = Modifier
                .weight(1f)
                .testTag("reader_page_slider"),
            )

            IconButton(
              onClick = {
                haptics.click()
                val target = (currentPageZeroBased + 1).coerceAtMost(totalPages - 1)
                onJumpToPage(target)
              },
              enabled = currentPageZeroBased < totalPages - 1,
              modifier = Modifier.size(40.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Next page",
                tint = Color.White,
              )
            }
          }

          if (translationEnabled) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (showOriginalText) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.1f),
                onClick = {
                  haptics.click()
                  onToggleShowOriginal()
                },
                modifier = Modifier.testTag("reader_toggle_original"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = if (showOriginalText) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    contentDescription = "Peek original page",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                  )
                  Text(
                    text = if (showOriginalText) "Original" else "Translated",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                  )
                }
              }

              // Switch between Natural AI (Gemini) and Offline Only
              val isGemini = translationEngineMode == TranslationEngineMode.GEMINI_NATURAL
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isGemini) {
                  AccentMint.copy(alpha = 0.24f)
                } else {
                  Color.White.copy(alpha = 0.12f)
                },
                onClick = {
                  haptics.confirm()
                  onToggleEngineMode()
                },
                modifier = Modifier.testTag("reader_toggle_ai_engine"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  if (isGemini) {
                    Icon(
                      imageVector = Icons.Filled.AutoAwesome,
                      contentDescription = "Gemini Natural AI mode",
                      tint = AccentMint,
                      modifier = Modifier.size(13.dp),
                    )
                  }
                  Text(
                    text = translationEngineMode.shortLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isGemini) AccentMint else Color.White.copy(alpha = 0.9f),
                  )
                }
              }

              MangaSourceLanguage.entries.forEach { lang ->
                val selected = lang == sourceLanguage
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                  } else {
                    Color.White.copy(alpha = 0.08f)
                  },
                  onClick = {
                    haptics.click()
                    onSelectSourceLanguage(lang)
                  },
                ) {
                  Text(
                    text = lang.shortLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }

              if (currentTranslationResult != null) {
                val count = currentTranslationResult.bubbles.size
                val engineNote = if (count > 0) " · ${currentTranslationResult.engineUsed.badgeLabel}" else ""
                Text(
                  text = if (count == 0) {
                    "No foreign text"
                  } else {
                    "$count bubbles$engineNote"
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = if (currentTranslationResult.engineUsed == TranslationEngineUsed.GEMINI && count > 0) {
                    AccentMint.copy(alpha = 0.9f)
                  } else {
                    Color.White.copy(alpha = 0.6f)
                  },
                  modifier = Modifier.padding(start = 2.dp),
                )
              }
            }
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = readingMode.label,
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.65f),
            )
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
            ) {
              Text(
                text = "${currentPageZeroBased + 1} / $totalPages",
                style = MaterialTheme.typography.labelSmall.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
              )
            }
          }
        }
      }
    }
  }
}
