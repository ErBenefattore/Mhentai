package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.GallerySource
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily

/**
 * Material 3 Expressive geometric "M" emblem that dynamically adapts its colors
 * to the device's Material You / MaterialTheme.colorScheme palette.
 */
@Composable
fun MhentaiBrandMark(
  modifier: Modifier = Modifier,
  size: Dp = 28.dp,
) {
  val primary = MaterialTheme.colorScheme.primary
  val secondary = MaterialTheme.colorScheme.tertiary
  val container = MaterialTheme.colorScheme.primaryContainer

  Surface(
    shape = RoundedCornerShape(size * 0.34f),
    color = container,
    modifier = modifier.size(size),
  ) {
    Canvas(modifier = Modifier.padding(size * 0.2f)) {
      val w = this.size.width
      val h = this.size.height
      val pillarW = w * 0.28f
      val corner = CornerRadius(w * 0.12f, w * 0.12f)

      // Center folded ribbon V
      val vPath = Path().apply {
        moveTo(pillarW * 0.72f, 0f)
        lineTo(w * 0.5f, h * 0.44f)
        lineTo(w - pillarW * 0.72f, 0f)
        lineTo(w - pillarW * 0.72f, h * 0.34f)
        lineTo(w * 0.5f, h * 0.76f)
        lineTo(pillarW * 0.72f, h * 0.34f)
        close()
      }
      drawPath(path = vPath, color = secondary)

      // Left pillar
      drawRoundRect(
        color = primary,
        topLeft = Offset(0f, 0f),
        size = Size(pillarW, h),
        cornerRadius = corner,
      )
      // Right pillar
      drawRoundRect(
        color = primary,
        topLeft = Offset(w - pillarW, 0f),
        size = Size(pillarW, h),
        cornerRadius = corner,
      )
    }
  }
}

/**
 * Compact Material 3 Expressive top pill dropdown for toggling between
 * nhentai.net, E-Hentai, ExHentai (when eligible), and Hitomi.la.
 */
@Composable
fun SourceSelectorPill(
  activeSource: GallerySource,
  exHentaiEligible: Boolean,
  onSelectSource: (GallerySource) -> Unit,
  onRequestExHentaiLogin: () -> Unit,
  onRequestCloudflareSolver: (GallerySource) -> Unit,
  modifier: Modifier = Modifier,
) {
  var expanded by remember { mutableStateOf(false) }
  val haptics = LocalAppHaptics.current

  Box(modifier = modifier) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = MaterialTheme.colorScheme.primaryContainer,
      tonalElevation = 2.dp,
      modifier = Modifier
        .height(48.dp)
        .clip(RoundedCornerShape(24.dp))
        .clickable {
          haptics.click()
          expanded = true
        }
        .testTag("source_selector_pill"),
    ) {
      Row(
        modifier = Modifier.padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        MhentaiBrandMark(size = 24.dp)
        Text(
          text = activeSource.shortLabel,
          style = MaterialTheme.typography.labelLarge.copy(
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Icon(
          imageVector = Icons.Filled.KeyboardArrowDown,
          contentDescription = "Switch source",
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(18.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      shape = RoundedCornerShape(20.dp),
      containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Text(
        text = "Gallery Source",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
      )

      val visibleSources = remember(exHentaiEligible) {
        if (exHentaiEligible) {
          GallerySource.entries.filter { it != GallerySource.EHENTAI }
        } else {
          GallerySource.entries
        }
      }

      visibleSources.forEach { source ->
        val selected = source == activeSource
        val lockedExH = source == GallerySource.EXHENTAI && !exHentaiEligible

        DropdownMenuItem(
          text = {
            Column {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = source.displayName,
                  style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                )
                if (source == GallerySource.EXHENTAI && !exHentaiEligible) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                  ) {
                    Text(
                      text = "Sign in",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                  }
                }
              }
              Text(
                text = source.defaultHost,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
          leadingIcon = {
            if (lockedExH) {
              Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            } else if (selected) {
              Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
            } else {
              Spacer(modifier = Modifier.width(18.dp))
            }
          },
          onClick = {
            haptics.click()
            expanded = false
            if (lockedExH) {
              onRequestExHentaiLogin()
            } else {
              onSelectSource(source)
            }
          },
          modifier = Modifier.testTag("source_option_${source.key}"),
        )
      }

      HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

      DropdownMenuItem(
        text = {
          Text(
            text = "Open ${activeSource.displayName} in WebView",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Filled.VerifiedUser,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
        },
        onClick = {
          haptics.click()
          expanded = false
          onRequestCloudflareSolver(activeSource)
        },
        modifier = Modifier.testTag("source_open_webview_solver"),
      )
    }
  }
}
