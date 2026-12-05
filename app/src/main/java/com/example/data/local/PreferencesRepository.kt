package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.Gallery
import com.example.model.GallerySource
import com.example.model.GridDensity
import com.example.model.ReadingMode
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mhentaiDataStore: DataStore<Preferences> by preferencesDataStore(name = "mhentai_prefs")

class PreferencesRepository(private val context: Context) {

  private object Keys {
    val ACTIVE_SOURCE = stringPreferencesKey("active_source")
    val EXHENTAI_ELIGIBLE = booleanPreferencesKey("exhentai_eligible")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val PURE_BLACK = booleanPreferencesKey("pure_black")
    val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
    val GRID_DENSITY = stringPreferencesKey("grid_density")
    val PRIVACY_BLUR = booleanPreferencesKey("privacy_blur")
    val READING_MODE = stringPreferencesKey("reading_mode")
    val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
    val BLACKLISTED_TAGS = stringPreferencesKey("blacklisted_tags")
    val API_BASE_URL = stringPreferencesKey("api_base_url")
    val IMAGE_CDN_HOST = stringPreferencesKey("image_cdn_host")
    val THUMB_CDN_HOST = stringPreferencesKey("thumb_cdn_host")
    val CUSTOM_USER_AGENT = stringPreferencesKey("custom_user_agent")
    val NHENTAI_COOKIE = stringPreferencesKey("nhentai_cookie")
    val EHENTAI_COOKIE = stringPreferencesKey("ehentai_cookie")
    val HITOMI_COOKIE = stringPreferencesKey("hitomi_cookie")
    val HAPTIC_STRENGTH = intPreferencesKey("haptic_strength")
    val AUTO_TRANSLATE_NON_ENGLISH = booleanPreferencesKey("auto_translate_non_english")
    val TRANSLATION_ENGINE_MODE = stringPreferencesKey("translation_engine_mode")
  }

  val preferences: Flow<UserPreferences> = context.mhentaiDataStore.data.map { prefs ->
    UserPreferences(
      activeSource = GallerySource.fromKey(prefs[Keys.ACTIVE_SOURCE]),
      exHentaiEligible = prefs[Keys.EXHENTAI_ELIGIBLE] ?: false,
      themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
        ?: ThemeMode.DARK,
      pureBlack = prefs[Keys.PURE_BLACK] ?: false,
      dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
      gridDensity = prefs[Keys.GRID_DENSITY]?.let {
        runCatching { GridDensity.valueOf(it) }.getOrNull()
      } ?: GridDensity.AUTO,
      privacyBlur = prefs[Keys.PRIVACY_BLUR] ?: false,
      defaultReadingMode = prefs[Keys.READING_MODE]?.let {
        runCatching { ReadingMode.valueOf(it) }.getOrNull()
      } ?: ReadingMode.RTL,
      keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
      preferredLanguage = prefs[Keys.PREFERRED_LANGUAGE] ?: "",
      blacklistedTags = prefs[Keys.BLACKLISTED_TAGS]
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?: emptyList(),
      apiBaseUrl = prefs[Keys.API_BASE_URL]?.ifBlank { Gallery.DEFAULT_API_BASE_URL }
        ?: Gallery.DEFAULT_API_BASE_URL,
      imageCdnHost = prefs[Keys.IMAGE_CDN_HOST]?.ifBlank { Gallery.DEFAULT_IMAGE_HOST }
        ?: Gallery.DEFAULT_IMAGE_HOST,
      thumbCdnHost = prefs[Keys.THUMB_CDN_HOST]?.ifBlank { Gallery.DEFAULT_THUMB_HOST }
        ?: Gallery.DEFAULT_THUMB_HOST,
      customUserAgent = prefs[Keys.CUSTOM_USER_AGENT]?.ifBlank { Gallery.DEFAULT_USER_AGENT }
        ?: Gallery.DEFAULT_USER_AGENT,
      nhentaiCookie = prefs[Keys.NHENTAI_COOKIE] ?: "",
      ehentaiCookie = prefs[Keys.EHENTAI_COOKIE] ?: "",
      hitomiCookie = prefs[Keys.HITOMI_COOKIE] ?: "",
      hapticStrength = (prefs[Keys.HAPTIC_STRENGTH] ?: 70).coerceIn(0, 100),
      autoTranslateNonEnglish = prefs[Keys.AUTO_TRANSLATE_NON_ENGLISH] ?: false,
      translationEngineMode = prefs[Keys.TRANSLATION_ENGINE_MODE]?.let {
        runCatching { com.example.data.ai.TranslationEngineMode.valueOf(it) }.getOrNull()
      } ?: com.example.data.ai.TranslationEngineMode.GEMINI_NATURAL,
    )
  }

  suspend fun setActiveSource(source: GallerySource) {
    context.mhentaiDataStore.edit { it[Keys.ACTIVE_SOURCE] = source.key }
  }

  suspend fun saveCloudflareSession(
    source: GallerySource,
    cookie: String,
    userAgent: String,
  ) {
    context.mhentaiDataStore.edit { prefs ->
      when (source) {
        GallerySource.NHENTAI -> prefs[Keys.NHENTAI_COOKIE] = cookie.trim()
        GallerySource.EHENTAI, GallerySource.EXHENTAI -> prefs[Keys.EHENTAI_COOKIE] = cookie.trim()
        GallerySource.HITOMI -> prefs[Keys.HITOMI_COOKIE] = cookie.trim()
      }
      if (userAgent.isNotBlank()) {
        prefs[Keys.CUSTOM_USER_AGENT] = userAgent.trim()
      }
    }
  }

  suspend fun saveEHentaiSession(
    cookie: String,
    userAgent: String,
    exHentaiEligible: Boolean,
  ) {
    context.mhentaiDataStore.edit { prefs ->
      prefs[Keys.EHENTAI_COOKIE] = cookie.trim()
      prefs[Keys.EXHENTAI_ELIGIBLE] = exHentaiEligible
      if (userAgent.isNotBlank()) {
        prefs[Keys.CUSTOM_USER_AGENT] = userAgent.trim()
      }
    }
  }

  suspend fun clearEHentaiSession() {
    context.mhentaiDataStore.edit { prefs ->
      prefs[Keys.EHENTAI_COOKIE] = ""
      prefs[Keys.EXHENTAI_ELIGIBLE] = false
      if (prefs[Keys.ACTIVE_SOURCE] == GallerySource.EXHENTAI.key) {
        prefs[Keys.ACTIVE_SOURCE] = GallerySource.EHENTAI.key
      }
    }
  }

  suspend fun setThemeMode(mode: ThemeMode) {
    context.mhentaiDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun setPureBlack(enabled: Boolean) {
    context.mhentaiDataStore.edit { it[Keys.PURE_BLACK] = enabled }
  }

  suspend fun setDynamicColor(enabled: Boolean) {
    context.mhentaiDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
  }

  suspend fun setGridDensity(density: GridDensity) {
    context.mhentaiDataStore.edit { it[Keys.GRID_DENSITY] = density.name }
  }

  suspend fun setPrivacyBlur(enabled: Boolean) {
    context.mhentaiDataStore.edit { it[Keys.PRIVACY_BLUR] = enabled }
  }

  suspend fun setDefaultReadingMode(mode: ReadingMode) {
    context.mhentaiDataStore.edit { it[Keys.READING_MODE] = mode.name }
  }

  suspend fun setKeepScreenOn(enabled: Boolean) {
    context.mhentaiDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
  }

  suspend fun setPreferredLanguage(language: String) {
    context.mhentaiDataStore.edit { it[Keys.PREFERRED_LANGUAGE] = language.trim() }
  }

  suspend fun setHapticStrength(strength: Int) {
    context.mhentaiDataStore.edit { it[Keys.HAPTIC_STRENGTH] = strength.coerceIn(0, 100) }
  }

  suspend fun setAutoTranslateNonEnglish(enabled: Boolean) {
    context.mhentaiDataStore.edit { it[Keys.AUTO_TRANSLATE_NON_ENGLISH] = enabled }
  }

  suspend fun setTranslationEngineMode(mode: com.example.data.ai.TranslationEngineMode) {
    context.mhentaiDataStore.edit { it[Keys.TRANSLATION_ENGINE_MODE] = mode.name }
  }

  suspend fun addBlacklistedTag(tag: String) {
    val entries = tag.split(",")
      .map { it.trim().lowercase().removePrefix("-") }
      .filter { it.isNotEmpty() }
    if (entries.isEmpty()) return
    context.mhentaiDataStore.edit { prefs ->
      val current = prefs[Keys.BLACKLISTED_TAGS]
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toMutableSet() ?: mutableSetOf()
      current.addAll(entries)
      prefs[Keys.BLACKLISTED_TAGS] = current.sorted().joinToString(",")
    }
  }

  suspend fun removeBlacklistedTag(tag: String) {
    context.mhentaiDataStore.edit { prefs ->
      val current = prefs[Keys.BLACKLISTED_TAGS]
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() && !it.equals(tag, ignoreCase = true) }
        ?: emptyList()
      prefs[Keys.BLACKLISTED_TAGS] = current.joinToString(",")
    }
  }

  suspend fun clearBlacklistedTags() {
    context.mhentaiDataStore.edit { prefs ->
      prefs[Keys.BLACKLISTED_TAGS] = ""
    }
  }

  suspend fun updateNetworkConfig(
    apiBaseUrl: String,
    imageCdnHost: String,
    thumbCdnHost: String,
    userAgent: String,
    nhentaiCookie: String,
    ehentaiCookie: String,
  ) {
    context.mhentaiDataStore.edit { prefs ->
      prefs[Keys.API_BASE_URL] = apiBaseUrl.trim().ifBlank { Gallery.DEFAULT_API_BASE_URL }
      prefs[Keys.IMAGE_CDN_HOST] = imageCdnHost.trim().ifBlank { Gallery.DEFAULT_IMAGE_HOST }
      prefs[Keys.THUMB_CDN_HOST] = thumbCdnHost.trim().ifBlank { Gallery.DEFAULT_THUMB_HOST }
      prefs[Keys.CUSTOM_USER_AGENT] = userAgent.trim().ifBlank { Gallery.DEFAULT_USER_AGENT }
      prefs[Keys.NHENTAI_COOKIE] = nhentaiCookie.trim()
      prefs[Keys.EHENTAI_COOKIE] = ehentaiCookie.trim()
    }
  }
}
