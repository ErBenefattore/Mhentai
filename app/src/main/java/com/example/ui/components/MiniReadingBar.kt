package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.Gallery
import com.example.ui.haptics.LocalAppHaptics

/**
 * Metrolist-inspired floating "Continue Reading" mini-bar sitting cleanly above navigation chrome.
 */
@Composable
fun MiniReadingBar(
  gallery: Gallery,
  coverModel: Any,
  privacyBlur: Boolean,
  onResumeClick: () -> Unit,
  onOpenDetailClick: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val haptics = LocalAppHaptics.current
  val shape = RoundedCornerShape(20.dp)

  Surface(
    shape = shape,
    color = MaterialTheme.colorScheme.surfaceContainerHighest,
    tonalElevation = 6.dp,
    shadowElevation = 6.dp,
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp)
      .clip(shape)
      .clickable {
        haptics.click()
        onOpenDetailClick()
      }
      .testTag("mini_reading_bar"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        AsyncImage(
          model = ImageRequest.Builder(context)
            .data(coverModel)
            .crossfade(true)
            .build(),
          contentDescription = gallery.displayTitle,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(width = 36.dp, height = 46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (privacyBlur) Modifier.blur(10.dp) else Modifier),
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = gallery.displayTitle,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "Continue · Page ${gallery.lastReadPage.coerceAtLeast(1)} / ${gallery.numPages.coerceAtLeast(1)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
          )
        }

        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable {
              haptics.click()
              onResumeClick()
            }
            .testTag("mini_reading_bar_resume"),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.MenuBook,
              contentDescription = "Resume reading",
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(20.dp),
            )
          }
        }

        IconButton(
          onClick = {
            haptics.click()
            onDismiss()
          },
          modifier = Modifier
            .size(40.dp)
            .testTag("mini_reading_bar_dismiss"),
        ) {
          Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "Dismiss continue reading bar",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      LinearProgressIndicator(
        progress = { gallery.readingProgressFraction.coerceAtLeast(0.04f) },
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      )
    }
  }
}
