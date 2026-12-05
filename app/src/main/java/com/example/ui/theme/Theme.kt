package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.ThemeMode

private val KomaDarkScheme = darkColorScheme(
  primary = KomaPrimaryDark,
  onPrimary = KomaOnPrimaryDark,
  primaryContainer = KomaPrimaryContainerDark,
  onPrimaryContainer = KomaOnPrimaryContainerDark,
  secondary = KomaSecondaryDark,
  onSecondary = KomaOnSecondaryDark,
  secondaryContainer = KomaSecondaryContainerDark,
  onSecondaryContainer = KomaOnSecondaryContainerDark,
  tertiary = KomaTertiaryDark,
  onTertiary = KomaOnTertiaryDark,
  tertiaryContainer = KomaTertiaryContainerDark,
  onTertiaryContainer = KomaOnTertiaryContainerDark,
  background = KomaBackgroundDark,
  onBackground = KomaOnSurfaceDark,
  surface = KomaSurfaceDark,
  onSurface = KomaOnSurfaceDark,
  surfaceVariant = KomaSurfaceContainerHighDark,
  onSurfaceVariant = KomaOnSurfaceVariantDark,
  surfaceContainerLowest = KomaSurfaceContainerLowestDark,
  surfaceContainerLow = KomaSurfaceContainerLowDark,
  surfaceContainer = KomaSurfaceContainerDark,
  surfaceContainerHigh = KomaSurfaceContainerHighDark,
  surfaceContainerHighest = KomaSurfaceContainerHighestDark,
  outline = KomaOutlineDark,
  outlineVariant = KomaOutlineVariantDark,
)

private val KomaLightScheme = lightColorScheme(
  primary = KomaPrimaryLight,
  onPrimary = KomaOnPrimaryLight,
  primaryContainer = KomaPrimaryContainerLight,
  onPrimaryContainer = KomaOnPrimaryContainerLight,
  secondary = KomaSecondaryLight,
  onSecondary = KomaOnSecondaryLight,
  secondaryContainer = KomaSecondaryContainerLight,
  onSecondaryContainer = KomaOnSecondaryContainerLight,
  tertiary = KomaTertiaryLight,
  onTertiary = KomaOnTertiaryLight,
  tertiaryContainer = KomaTertiaryContainerLight,
  onTertiaryContainer = KomaOnTertiaryContainerLight,
  background = KomaBackgroundLight,
  onBackground = KomaOnSurfaceLight,
  surface = KomaSurfaceLight,
  onSurface = KomaOnSurfaceLight,
  surfaceVariant = KomaSurfaceContainerHighLight,
  onSurfaceVariant = KomaOnSurfaceVariantLight,
  surfaceContainerLow = KomaSurfaceContainerLowLight,
  surfaceContainer = KomaSurfaceContainerLight,
  surfaceContainerHigh = KomaSurfaceContainerHighLight,
  surfaceContainerHighest = KomaSurfaceContainerHighestLight,
  outline = KomaOutlineLight,
  outlineVariant = KomaOutlineVariantLight,
)

private fun ColorScheme.withPureBlack(): ColorScheme = copy(
  background = PureBlackSurface,
  surface = PureBlackSurface,
  surfaceContainerLowest = PureBlackSurface,
  surfaceContainerLow = PureBlackContainerLow,
  surfaceContainer = PureBlackContainer,
  surfaceContainerHigh = PureBlackContainerHigh,
  surfaceContainerHighest = PureBlackContainerHighest,
)

// Material 3 Expressive rounded geometry
val KomaShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun KomaTheme(
  themeMode: ThemeMode = ThemeMode.DARK,
  pureBlack: Boolean = false,
  dynamicColor: Boolean = true,
  content: @Composable () -> Unit,
) {
  val systemDark = isSystemInDarkTheme()
  val isDark = when (themeMode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
  }

  val baseScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val context = LocalContext.current
      if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    isDark -> KomaDarkScheme
    else -> KomaLightScheme
  }

  val colorScheme = if (isDark && pureBlack) baseScheme.withPureBlack() else baseScheme

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window ?: return@SideEffect
      val controller = WindowCompat.getInsetsController(window, view)
      controller.isAppearanceLightStatusBars = !isDark
      controller.isAppearanceLightNavigationBars = !isDark
    }
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = KomaTypography,
    shapes = KomaShapes,
    content = content,
  )
}
