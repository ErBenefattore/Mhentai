package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.model.DownloadProgress
import com.example.model.DownloadStatus
import com.example.model.Gallery
import com.example.ui.theme.AccentCrimson
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily

private val GalleryCardShape = RoundedCornerShape(18.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryGridCard(
  gallery: Gallery,
  coverModel: Any,
  isFavorite: Boolean,
  isDownloaded: Boolean,
  downloadProgress: DownloadProgress?,
  privacyBlur: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  modifier: Modifier = Modifier,
  onDoubleClick: (() -> Unit)? = null,
  selectionMode: Boolean = false,
  isSelected: Boolean = false,
) {
  val context = LocalContext.current
  val cardScale = if (selectionMode) {
    animateFloatAsState(
      targetValue = if (isSelected) 0.94f else 1f,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "gallery_select_scale",
    ).value
  } else {
    1f
  }
  val selectionOverlayAlpha = if (selectionMode) {
    animateFloatAsState(
      targetValue = if (isSelected) 0.28f else 0f,
      label = "gallery_select_overlay",
    ).value
  } else {
    0f
  }
  val selectionBorderColor = if (selectionMode) {
    animateColorAsState(
      targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
      label = "gallery_select_border",
    ).value
  } else {
    Color.Transparent
  }
  val imageRequest = remember(coverModel) {
    ImageRequest.Builder(context)
      .data(coverModel)
      .size(450, 640)
      .precision(Precision.INEXACT)
      .crossfade(120)
      .build()
  }

  Surface(
    shape = GalleryCardShape,
    color = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = if (isSelected) 6.dp else 2.dp,
    border = if (isSelected) BorderStroke(3.dp, selectionBorderColor) else null,
    modifier = modifier
      .fillMaxWidth()
      .graphicsLayer {
        scaleX = cardScale
        scaleY = cardScale
      }
      .clip(GalleryCardShape)
      .combinedClickable(
        onClick = onClick,
        onLongClick = onLongClick,
        onDoubleClick = if (selectionMode) null else onDoubleClick,
      )
      .testTag("gallery_card_${gallery.id}"),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(0.71f),
    ) {
      AsyncImage(
        model = imageRequest,
        contentDescription = gallery.displayTitle,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.surfaceContainerHigh)
          .then(if (privacyBlur) Modifier.blur(18.dp) else Modifier),
      )

      if (selectionOverlayAlpha > 0.005f) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = selectionOverlayAlpha)),
        )
      }

      // Top metadata pills (Language + Selection Badge or Offline/Favorite badges)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(8.dp)
          .align(Alignment.TopStart),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        if (gallery.languageCode.isNotEmpty()) {
          Surface(
            color = Color.Black.copy(alpha = 0.68f),
            shape = RoundedCornerShape(8.dp),
          ) {
            Text(
              text = gallery.languageCode,
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
              ),
              color = Color.White,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            )
          }
        } else {
          Spacer(modifier = Modifier.width(1.dp))
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (downloadProgress != null &&
            (downloadProgress.status == DownloadStatus.DOWNLOADING ||
              downloadProgress.status == DownloadStatus.QUEUED)
          ) {
            Surface(
              color = Color.Black.copy(alpha = 0.72f),
              shape = CircleShape,
            ) {
              Box(
                modifier = Modifier.padding(5.dp),
                contentAlignment = Alignment.Center,
              ) {
                CircularProgressIndicator(
                  progress = { downloadProgress.fraction },
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = AccentMint,
                  trackColor = Color.White.copy(alpha = 0.25f),
                )
              }
            }
          } else if (isDownloaded) {
            Surface(
              color = Color.Black.copy(alpha = 0.72f),
              shape = CircleShape,
            ) {
              Icon(
                imageVector = Icons.Filled.CloudDone,
                contentDescription = "Downloaded offline",
                tint = AccentMint,
                modifier = Modifier
                  .padding(5.dp)
                  .size(14.dp),
              )
            }
          }

          if (selectionMode) {
            Surface(
              color = if (isSelected) {
                MaterialTheme.colorScheme.primary
              } else {
                Color.Black.copy(alpha = 0.55f)
              },
              border = if (isSelected) null else BorderStroke(1.8.dp, Color.White.copy(alpha = 0.85f)),
              shape = CircleShape,
              modifier = Modifier.size(24.dp),
            ) {
              if (isSelected) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(15.dp),
                  )
                }
              }
            }
          } else if (isFavorite) {
            Surface(
              color = Color.Black.copy(alpha = 0.72f),
              shape = CircleShape,
            ) {
              Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = "Favorited",
                tint = AccentCrimson,
                modifier = Modifier
                  .padding(5.dp)
                  .size(14.dp),
              )
            }
          }
        }
      }

      // Bottom expressive scrim with title, page count, and reading progress
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .align(Alignment.BottomStart)
          .background(
            Brush.verticalGradient(
              colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.65f),
                Color.Black.copy(alpha = 0.92f),
              ),
            )
          )
          .padding(horizontal = 10.dp, vertical = 9.dp)
          .animateContentSize(),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = gallery.displayTitle,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "#${gallery.id}",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.72f),
            )
            Surface(
              color = Color.White.copy(alpha = 0.16f),
              shape = RoundedCornerShape(6.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
              ) {
                if (gallery.lastReadPage > 0) {
                  Icon(
                    imageVector = Icons.Filled.Bookmark,
                    contentDescription = null,
                    tint = AccentCrimson,
                    modifier = Modifier.size(10.dp),
                  )
                  Spacer(modifier = Modifier.width(2.dp))
                  Text(
                    text = "${gallery.lastReadPage}/${gallery.numPages}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                  )
                } else {
                  Text(
                    text = "${gallery.numPages}p",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                  )
                }
              }
            }
          }

          if (gallery.readingProgressFraction > 0f) {
            Spacer(modifier = Modifier.height(2.dp))
            LinearProgressIndicator(
              progress = { gallery.readingProgressFraction },
              modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp)),
              color = AccentCrimson,
              trackColor = Color.White.copy(alpha = 0.25f),
            )
          }
        }
      }
    }
  }
}
