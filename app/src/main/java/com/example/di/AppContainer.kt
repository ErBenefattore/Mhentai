package com.example.di

import android.content.Context
import coil.ImageLoader
import com.example.data.ai.MangaPageTranslator
import com.example.data.download.OfflineDownloadManager
import com.example.data.local.GalleryEntityMapper
import com.example.data.local.KomaDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.local.SiteTagIndexStore
import com.example.data.remote.NetworkClientFactory
import com.example.data.remote.RuntimeNetworkConfig
import com.example.data.remote.source.EHentaiProvider
import com.example.data.remote.source.HitomiProvider
import com.example.data.remote.source.NhentaiProvider
import com.example.data.remote.source.SourceProvider
import com.example.data.repository.GalleryRepository
import com.example.model.GallerySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  val preferencesRepository: PreferencesRepository = PreferencesRepository(context)
  val networkClientFactory: NetworkClientFactory = NetworkClientFactory(context)
  val database: KomaDatabase = KomaDatabase.build(context)
  val entityMapper: GalleryEntityMapper = GalleryEntityMapper(networkClientFactory.moshi)
  val siteTagIndexStore: SiteTagIndexStore = SiteTagIndexStore(context)

  private val nhentaiProvider = NhentaiProvider(
    apiService = networkClientFactory.apiService,
    networkFactory = networkClientFactory,
  )
  private val eHentaiProvider = EHentaiProvider(
    okHttpClient = networkClientFactory.okHttpClient,
  )
  private val hitomiProvider = HitomiProvider(
    okHttpClient = networkClientFactory.okHttpClient,
  )

  fun providerFor(source: GallerySource): SourceProvider =
    when (source) {
      GallerySource.NHENTAI -> nhentaiProvider
      GallerySource.EHENTAI, GallerySource.EXHENTAI -> eHentaiProvider
      GallerySource.HITOMI -> hitomiProvider
    }

  val downloadManager: OfflineDownloadManager = OfflineDownloadManager(
    context = context,
    okHttpClient = networkClientFactory.okHttpClient,
    galleryDao = database.galleryDao(),
    mapper = entityMapper,
    providerFor = ::providerFor,
  )

  val galleryRepository: GalleryRepository = GalleryRepository(
    providerFor = ::providerFor,
    galleryDao = database.galleryDao(),
    searchHistoryDao = database.searchHistoryDao(),
    mapper = entityMapper,
    downloadManager = downloadManager,
    tagIndexStore = siteTagIndexStore,
  )

  val imageLoader: ImageLoader
    get() = networkClientFactory.imageLoader

  val mangaPageTranslator: MangaPageTranslator = MangaPageTranslator(
    appContext = context.applicationContext,
    imageLoader = networkClientFactory.imageLoader,
  )

  init {
    appScope.launch {
      preferencesRepository.preferences.collectLatest { prefs ->
        networkClientFactory.updateConfig(
          RuntimeNetworkConfig(
            apiBaseUrl = prefs.apiBaseUrl,
            userAgent = prefs.customUserAgent,
            nhentaiCookie = prefs.nhentaiCookie,
            ehentaiCookie = prefs.ehentaiCookie,
            hitomiCookie = prefs.hitomiCookie,
          )
        )
      }
    }
  }
}
