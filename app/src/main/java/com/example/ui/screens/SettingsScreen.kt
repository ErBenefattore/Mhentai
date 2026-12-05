package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ChromeReaderMode
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.MangaPageTranslator
import com.example.data.local.TagDictionary
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.GridDensity
import com.example.model.ReadingMode
import com.example.model.ThemeMode
import com.example.ui.components.MhentaiBrandMark
import com.example.ui.components.formatBytes
import com.example.ui.haptics.LocalAppHaptics
import com.example.ui.theme.AccentMint
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.MainViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  viewModel: MainViewModel,
  openNetworkDialogInitially: Boolean = false,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
) {
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val observedTags by viewModel.observedTags.collectAsStateWithLifecycle()
  val totalDownloadBytes by viewModel.totalDownloadBytes.collectAsStateWithLifecycle()
  val downloadedModels by viewModel.downloadedTranslationModels.collectAsStateWithLifecycle()
  val downloadingModels by viewModel.downloadingTranslationModels.collectAsStateWithLifecycle()
  val haptics = LocalAppHaptics.current

  LaunchedEffect(Unit) {
    viewModel.refreshDownloadedTranslationModels()
  }

  var blacklistInput by remember { mutableStateOf("") }
  var showNetworkDialog by remember(openNetworkDialogInitially) {
    mutableStateOf(openNetworkDialogInitially)
  }
  var showClearDownloadsConfirm by remember { mutableStateOf(false) }
  var cacheClearedBanner by remember { mutableStateOf(false) }
  var lastEnabledHapticStrength by remember { mutableIntStateOf(70) }
  if (prefs.hapticStrength > 0) {
    lastEnabledHapticStrength = prefs.hapticStrength
  }

  LazyColumn(
    contentPadding = PaddingValues(
      start = 16.dp,
      end = 16.dp,
      top = 12.dp,
      bottom = bottomContentPadding.calculateBottomPadding() + 24.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    modifier = modifier
      .fillMaxSize()
      .testTag("settings_screen"),
  ) {
    item {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        MhentaiBrandMark(size = 42.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Mhentai",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Material 3 Expressive · Multi-Source Client",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Sources, Automatic WebView Cloudflare & ExHentai Account Group
    item {
      SettingsGroupCard(title = "Sources & Sessions") {
        SettingsActionItem(
          icon = Icons.Filled.VerifiedUser,
          title = "Auto-Capture nhentai.net Cloudflare Cookie",
          subtitle = if (prefs.nhentaiCookie.contains("cf_clearance")) {
            "cf_clearance active · Tap to open nhentai.net WebView and refresh"
          } else {
            "Opens nhentai.net in-app and automatically extracts cf_clearance + User-Agent"
          },
          onClick = { viewModel.openCloudflareSolver(GallerySource.NHENTAI) },
          testTag = "setting_webview_nhentai",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsActionItem(
          icon = Icons.Filled.AccountCircle,
          title = if (prefs.exHentaiEligible) "ExHentai Account" else "E-Hentai / ExHentai Account",
          subtitle = when {
            prefs.exHentaiEligible -> "Eligible & active · Replaces E-Hentai (igneous verified)"
            prefs.ehentaiCookie.contains("ipb_member_id") -> "Signed in to E-Hentai · Tap to re-check ExHentai eligibility"
            else -> "Sign in via WebView to unlock exhentai.org if your account is eligible"
          },
          accentColor = if (prefs.exHentaiEligible) AccentMint else MaterialTheme.colorScheme.primary,
          onClick = { viewModel.openExHentaiLogin() },
          testTag = "setting_webview_exhentai",
        )

        if (prefs.ehentaiCookie.isNotBlank() || prefs.exHentaiEligible) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
          SettingsActionItem(
            icon = Icons.AutoMirrored.Filled.Logout,
            title = if (prefs.exHentaiEligible) "Sign Out of ExHentai" else "Sign Out of E-Hentai",
            subtitle = if (prefs.exHentaiEligible) {
              "Clears saved session and restores E-Hentai in the source switcher"
            } else {
              "Clears saved ipb_member_id, ipb_pass_hash, and igneous cookies"
            },
            onClick = { viewModel.clearEHentaiSession() },
            testTag = "setting_signout_exhentai",
          )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsActionItem(
          icon = Icons.Filled.SettingsEthernet,
          title = "Manual Mirror, CDN & Raw Cookies",
          subtitle = "${prefs.apiBaseUrl} · Advanced network overrides",
          onClick = { showNetworkDialog = true },
          testTag = "setting_network_config",
        )
      }
    }

    // Appearance Group
    item {
      SettingsGroupCard(title = "Appearance") {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(Icons.Filled.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Theme", style = MaterialTheme.typography.titleSmall)
          }
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { index, mode ->
              SegmentedButton(
                selected = prefs.themeMode == mode,
                onClick = {
                  haptics.click()
                  viewModel.setThemeMode(mode)
                },
                shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
              ) {
                Text(mode.label, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsSwitchItem(
          icon = Icons.Filled.Contrast,
          title = "Pure Black (AMOLED)",
          subtitle = "True #000000 surfaces in dark theme",
          checked = prefs.pureBlack,
          onCheckedChange = viewModel::setPureBlack,
          testTag = "setting_pure_black",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsSwitchItem(
          icon = Icons.Filled.Palette,
          title = "Dynamic Color (Material You)",
          subtitle = "Match system Material 3E wallpaper palette on Android 12+",
          checked = prefs.dynamicColor,
          onCheckedChange = viewModel::setDynamicColor,
          testTag = "setting_dynamic_color",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(Icons.Filled.GridView, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Grid Columns", style = MaterialTheme.typography.titleSmall)
          }
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            GridDensity.entries.forEachIndexed { index, density ->
              SegmentedButton(
                selected = prefs.gridDensity == density,
                onClick = {
                  haptics.click()
                  viewModel.setGridDensity(density)
                },
                shape = SegmentedButtonDefaults.itemShape(index, GridDensity.entries.size),
              ) {
                Text(density.label.replace(" Columns", ""), style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsSwitchItem(
          icon = Icons.Filled.VisibilityOff,
          title = "Privacy Cover Blur",
          subtitle = "Blur gallery thumbnails in grids and mini-bar",
          checked = prefs.privacyBlur,
          onCheckedChange = viewModel::setPrivacyBlur,
          testTag = "setting_privacy_blur",
        )
      }
    }

    // Vibration & Haptics Group (Gboard-like adjustable crisp tactile feedback)
    item {
      SettingsGroupCard(title = "Vibration & Haptics") {
        val hapticsEnabled = prefs.hapticStrength > 0
        var sliderStrength by remember(prefs.hapticStrength) {
          mutableIntStateOf(prefs.hapticStrength)
        }

        SettingsSwitchItem(
          icon = Icons.Filled.Vibration,
          title = "Tactile Vibration",
          subtitle = if (hapticsEnabled) {
            "Firm, crisp feedback on taps, switches & actions"
          } else {
            "Off · Slide or switch on to enable haptic feedback"
          },
          checked = hapticsEnabled,
          onCheckedChange = { enable ->
            val target = if (enable) lastEnabledHapticStrength.coerceIn(20, 100) else 0
            sliderStrength = target
            viewModel.setHapticStrength(target)
            if (target > 0) haptics.click(overrideStrength = target)
          },
          triggerDefaultHaptic = false,
          testTag = "setting_haptics_toggle",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Vibration Strength",
              style = MaterialTheme.typography.titleSmall,
            )
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = when {
                  sliderStrength == 0 -> "Off"
                  sliderStrength <= 40 -> "Light · $sliderStrength%"
                  sliderStrength <= 80 -> "Firm · $sliderStrength%"
                  else -> "Strong · $sliderStrength%"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                  fontFamily = MonoFontFamily,
                  fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }

          Slider(
            value = sliderStrength.toFloat(),
            onValueChange = { raw ->
              val snapped = (raw / 5f).roundToInt() * 5
              if (snapped != sliderStrength) {
                sliderStrength = snapped
                if (snapped > 0) {
                  haptics.tick(overrideStrength = snapped)
                }
              }
            },
            onValueChangeFinished = {
              viewModel.setHapticStrength(sliderStrength)
              if (sliderStrength > 0) {
                haptics.click(overrideStrength = sliderStrength)
              }
            },
            valueRange = 0f..100f,
            steps = 19,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("setting_haptic_strength_slider"),
          )

          val presets = listOf(
            0 to "Off",
            35 to "Light",
            70 to "Firm",
            100 to "Max",
          )
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            presets.forEachIndexed { index, (value, label) ->
              SegmentedButton(
                selected = sliderStrength == value,
                onClick = {
                  sliderStrength = value
                  viewModel.setHapticStrength(value)
                  if (value > 0) haptics.click(overrideStrength = value)
                },
                shape = SegmentedButtonDefaults.itemShape(index, presets.size),
                modifier = Modifier.testTag("setting_haptic_preset_$value"),
              ) {
                Text(label, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }
      }
    }

    // Reader Group
    item {
      SettingsGroupCard(title = "Reader") {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              Icons.AutoMirrored.Filled.ChromeReaderMode,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text("Default Reading Mode", style = MaterialTheme.typography.titleSmall)
          }
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ReadingMode.entries.forEachIndexed { index, mode ->
              SegmentedButton(
                selected = prefs.defaultReadingMode == mode,
                onClick = {
                  haptics.click()
                  viewModel.setDefaultReadingMode(mode)
                },
                shape = SegmentedButtonDefaults.itemShape(index, ReadingMode.entries.size),
              ) {
                Text(mode.shortLabel, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsSwitchItem(
          icon = Icons.Filled.ScreenLockPortrait,
          title = "Keep Screen On",
          subtitle = "Prevent display timeout while reading",
          checked = prefs.keepScreenOn,
          onCheckedChange = viewModel::setKeepScreenOn,
          testTag = "setting_keep_screen_on",
        )
      }
    }

    // AI Manga Translation Group
    item {
      SettingsGroupCard(title = "AI Manga Translation") {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              Icons.Filled.AutoAwesome,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Column {
              Text("Translation Engine", style = MaterialTheme.typography.titleSmall)
              Text(
                text = if (prefs.translationEngineMode == com.example.data.ai.TranslationEngineMode.GEMINI_NATURAL) {
                  "Gemini AI localizes full pages in context for natural dialogue, with automatic offline fallback"
                } else {
                  "100% offline on-device OCR & translation — zero network needed"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          val modes = com.example.data.ai.TranslationEngineMode.entries
          SingleChoiceSegmentedButtonRow(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("setting_translation_engine_selector"),
          ) {
            modes.forEachIndexed { index, mode ->
              SegmentedButton(
                selected = prefs.translationEngineMode == mode,
                onClick = {
                  haptics.click()
                  viewModel.setTranslationEngineMode(mode)
                },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
              ) {
                Text(mode.label, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsSwitchItem(
          icon = Icons.Filled.Translate,
          title = "Auto-Translate Non-English Manga",
          subtitle = "Automatically translate foreign speech bubbles when opening a gallery",
          checked = prefs.autoTranslateNonEnglish,
          onCheckedChange = viewModel::setAutoTranslateNonEnglish,
          testTag = "setting_auto_translate_non_english",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Offline Fallback Language Models (~30 MB each)",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          )
          Text(
            text = "Used in Offline mode and as an instant automatic fallback if a page is filtered or you lose connection. Tap a language to download or remove it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            MangaPageTranslator.supportedOfflineModels.forEach { modelInfo ->
              val isDownloaded = modelInfo.languageCode in downloadedModels
              val isDownloading = modelInfo.languageCode in downloadingModels
              InputChip(
                selected = isDownloaded,
                onClick = {
                  if (isDownloading) return@InputChip
                  haptics.click()
                  if (isDownloaded) {
                    viewModel.deleteTranslationModel(modelInfo.languageCode)
                  } else {
                    viewModel.downloadTranslationModel(modelInfo.languageCode)
                  }
                },
                label = {
                  Text(
                    text = "${modelInfo.displayName} (${modelInfo.nativeName})",
                    style = MaterialTheme.typography.labelMedium,
                  )
                },
                leadingIcon = {
                  when {
                    isDownloading -> CircularProgressIndicator(
                      modifier = Modifier.size(14.dp),
                      strokeWidth = 2.dp,
                    )
                    isDownloaded -> Icon(
                      imageVector = Icons.Filled.CheckCircle,
                      contentDescription = "Installed",
                      tint = AccentMint,
                      modifier = Modifier.size(16.dp),
                    )
                    else -> Icon(
                      imageVector = Icons.Filled.Download,
                      contentDescription = "Download offline model",
                      modifier = Modifier.size(16.dp),
                    )
                  }
                },
                trailingIcon = if (isDownloaded && !isDownloading) {
                  {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Remove ${modelInfo.displayName} model",
                      modifier = Modifier.size(14.dp),
                    )
                  }
                } else null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("setting_ai_model_${modelInfo.languageCode}"),
              )
            }
          }
        }
      }
    }

    // Content & Filters Group
    item {
      SettingsGroupCard(title = "Content & Filters") {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(Icons.Filled.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Preferred Feed Language", style = MaterialTheme.typography.titleSmall)
          }
          val languages = listOf("" to "All", "english" to "EN", "japanese" to "JP", "chinese" to "CN")
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            languages.forEachIndexed { index, (key, label) ->
              SegmentedButton(
                selected = prefs.preferredLanguage.equals(key, ignoreCase = true),
                onClick = {
                  haptics.click()
                  viewModel.setPreferredLanguage(key)
                },
                shape = SegmentedButtonDefaults.itemShape(index, languages.size),
              ) {
                Text(label, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("setting_tag_blacklist"),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Filled.Block,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
              )
              Column {
                Text(
                  text = "General Tag Blacklist",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                  text = "Hidden globally in Explore and Search across all sources",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            if (prefs.blacklistedTags.isNotEmpty()) {
              TextButton(
                onClick = {
                  haptics.heavy()
                  viewModel.clearBlacklistedTags()
                },
                modifier = Modifier.testTag("setting_blacklist_clear_all"),
              ) {
                Text("Clear All", style = MaterialTheme.typography.labelMedium)
              }
            }
          }

          fun commitBlacklistInput() {
            val cleaned = blacklistInput.trim()
            if (cleaned.isNotEmpty()) {
              haptics.confirm()
              viewModel.addBlacklistedTag(cleaned)
              blacklistInput = ""
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedTextField(
              value = blacklistInput,
              onValueChange = { blacklistInput = it },
              placeholder = { Text("Add tag to blacklist…") },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
              keyboardActions = KeyboardActions(onDone = { commitBlacklistInput() }),
              modifier = Modifier
                .weight(1f)
                .testTag("setting_blacklist_input"),
            )
            FilledTonalIconButton(
              onClick = { commitBlacklistInput() },
              enabled = blacklistInput.isNotBlank(),
              modifier = Modifier
                .size(48.dp)
                .testTag("setting_blacklist_add_button"),
            ) {
              Icon(Icons.Filled.Add, contentDescription = "Add blacklisted tag")
            }
          }

          val blacklistSuggestions = remember(blacklistInput, prefs.activeSource, observedTags, prefs.blacklistedTags) {
            val trimmed = blacklistInput.trim()
            if (trimmed.length < 2) {
              emptyList()
            } else {
              val existing = prefs.blacklistedTags.map { it.lowercase() }.toSet()
              TagDictionary.suggest(
                rawInput = trimmed,
                activeSource = prefs.activeSource,
                indexedTags = observedTags,
                limit = 8,
              )
                .filterNot { it.isOperator || it.name.lowercase() in existing || it.displayLabel.lowercase() in existing }
                .take(6)
            }
          }

          if (blacklistSuggestions.isNotEmpty()) {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              blacklistSuggestions.forEach { suggestion ->
                InputChip(
                  selected = false,
                  onClick = {
                    haptics.click()
                    val storedToken = if (suggestion.name.contains(':')) {
                      suggestion.name.lowercase()
                    } else {
                      "${suggestion.namespaceKey}:${suggestion.name.lowercase()}"
                    }
                    viewModel.addBlacklistedTag(storedToken)
                    blacklistInput = ""
                  },
                  label = { Text("+ ${suggestion.namespaceKey}:${suggestion.displayLabel}", style = MaterialTheme.typography.labelMedium) },
                  shape = RoundedCornerShape(12.dp),
                )
              }
            }
          }

          if (prefs.blacklistedTags.isEmpty()) {
            Text(
              text = "No blacklisted tags yet. Add tags above or long-press a tag on any gallery.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              prefs.blacklistedTags.forEach { tag ->
                InputChip(
                  selected = true,
                  onClick = {
                    haptics.click()
                    viewModel.removeBlacklistedTag(tag)
                  },
                  label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                  trailingIcon = {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Remove $tag from blacklist",
                      modifier = Modifier.size(16.dp),
                    )
                  },
                  colors = InputChipDefaults.inputChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer,
                    selectedTrailingIconColor = MaterialTheme.colorScheme.onErrorContainer,
                  ),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.testTag("setting_blacklist_chip_$tag"),
                )
              }
            }
          }
        }
      }
    }

    // Storage Group
    item {
      SettingsGroupCard(title = "Offline Storage & Cache") {
        SettingsActionItem(
          icon = Icons.Filled.CleaningServices,
          title = "Clear Image Cache",
          subtitle = if (cacheClearedBanner) "Memory & disk image cache cleared" else "Free temporary cover & page cache",
          onClick = {
            viewModel.clearImageCache { cacheClearedBanner = true }
          },
          testTag = "setting_clear_cache",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        SettingsActionItem(
          icon = Icons.Filled.DeleteForever,
          title = "Delete All Offline Downloads",
          subtitle = "Currently using ${formatBytes(totalDownloadBytes)} on device",
          onClick = { showClearDownloadsConfirm = true },
          testTag = "setting_delete_all_downloads",
        )
      }
    }
  }



  if (showNetworkDialog) {
    var apiBase by remember(prefs.apiBaseUrl) { mutableStateOf(prefs.apiBaseUrl) }
    var imageHost by remember(prefs.imageCdnHost) { mutableStateOf(prefs.imageCdnHost) }
    var thumbHost by remember(prefs.thumbCdnHost) { mutableStateOf(prefs.thumbCdnHost) }
    var userAgent by remember(prefs.customUserAgent) { mutableStateOf(prefs.customUserAgent) }
    var nhCookie by remember(prefs.nhentaiCookie) { mutableStateOf(prefs.nhentaiCookie) }
    var ehCookie by remember(prefs.ehentaiCookie) { mutableStateOf(prefs.ehentaiCookie) }

    AlertDialog(
      onDismissRequest = { showNetworkDialog = false },
      title = { Text("Manual Network & Cookies") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = apiBase,
            onValueChange = { apiBase = it },
            label = { Text("nhentai Base URL") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = imageHost,
            onValueChange = { imageHost = it },
            label = { Text("nhentai Image CDN") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = thumbHost,
            onValueChange = { thumbHost = it },
            label = { Text("nhentai Thumb CDN") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = userAgent,
            onValueChange = { userAgent = it },
            label = { Text("User-Agent") },
            maxLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = nhCookie,
            onValueChange = { nhCookie = it },
            label = { Text("nhentai Cookie") },
            maxLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = ehCookie,
            onValueChange = { ehCookie = it },
            label = { Text("E-Hentai / ExHentai Cookie") },
            maxLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          TextButton(
            onClick = {
              haptics.click()
              apiBase = Gallery.DEFAULT_API_BASE_URL
              imageHost = Gallery.DEFAULT_IMAGE_HOST
              thumbHost = Gallery.DEFAULT_THUMB_HOST
              userAgent = Gallery.DEFAULT_USER_AGENT
              nhCookie = ""
              ehCookie = ""
            },
          ) {
            Text("Reset to Defaults")
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            haptics.confirm()
            viewModel.updateNetworkConfig(
              apiBaseUrl = apiBase,
              imageCdnHost = imageHost,
              thumbCdnHost = thumbHost,
              userAgent = userAgent,
              nhentaiCookie = nhCookie,
              ehentaiCookie = ehCookie,
            )
            showNetworkDialog = false
          },
        ) {
          Text("Apply")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            haptics.click()
            showNetworkDialog = false
          },
        ) { Text("Cancel") }
      },
    )
  }

  if (showClearDownloadsConfirm) {
    AlertDialog(
      onDismissRequest = { showClearDownloadsConfirm = false },
      title = { Text("Delete all offline downloads?") },
      text = { Text("This removes all locally saved pages (${formatBytes(totalDownloadBytes)}). Favorites and history stay intact.") },
      confirmButton = {
        Button(
          onClick = {
            haptics.heavy()
            viewModel.deleteAllDownloads()
            showClearDownloadsConfirm = false
          },
        ) {
          Text("Delete All")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            haptics.click()
            showClearDownloadsConfirm = false
          },
        ) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun SettingsGroupCard(
  title: String,
  content: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(start = 6.dp),
    )
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      tonalElevation = 1.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        content()
      }
    }
  }
}

@Composable
private fun SettingsSwitchItem(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
  triggerDefaultHaptic: Boolean = true,
) {
  val haptics = LocalAppHaptics.current
  ListItem(
    headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
    supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
    leadingContent = {
      Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    },
    trailingContent = {
      Switch(
        checked = checked,
        onCheckedChange = { next ->
          if (triggerDefaultHaptic) haptics.click()
          onCheckedChange(next)
        },
        modifier = Modifier.testTag(testTag),
      )
    },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable {
      if (triggerDefaultHaptic) haptics.click()
      onCheckedChange(!checked)
    },
  )
}

@Composable
private fun SettingsActionItem(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  testTag: String,
  accentColor: Color = MaterialTheme.colorScheme.primary,
) {
  val haptics = LocalAppHaptics.current
  ListItem(
    headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
    supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
    leadingContent = {
      Icon(icon, contentDescription = null, tint = accentColor)
    },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier
      .clickable {
        haptics.click()
        onClick()
      }
      .testTag(testTag),
  )
}
