package com.example.data.remote

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.model.Gallery
import com.example.model.GallerySource
import com.squareup.moshi.Moshi
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class CloudflareChallengeException(
  val source: GallerySource,
  val challengeUrl: String,
  val httpCode: Int = 403,
  message: String = "Cloudflare verification required for ${source.displayName} (HTTP $httpCode)",
) : IOException(message)

class ExHentaiAuthRequiredException(
  message: String = "ExHentai requires an eligible E-Hentai account session.",
) : IOException(message)

data class RuntimeNetworkConfig(
  val apiBaseUrl: String = Gallery.DEFAULT_API_BASE_URL,
  val userAgent: String = Gallery.DEFAULT_USER_AGENT,
  val nhentaiCookie: String = "",
  val ehentaiCookie: String = "",
  val hitomiCookie: String = "",
)

class NetworkClientFactory(context: Context) {

  private val configRef = AtomicReference(RuntimeNetworkConfig())

  fun updateConfig(config: RuntimeNetworkConfig) {
    configRef.set(config)
  }

  fun currentConfig(): RuntimeNetworkConfig = configRef.get()

  private val dynamicHeadersAndHostInterceptor = Interceptor { chain ->
    val original = chain.request()
    val cfg = configRef.get()
    val host = original.url.host.lowercase()

    // Rewrite nhentai.net API host if user configured a custom mirror
    val newUrl = if (host == "nhentai.net") {
      val customBase = cfg.apiBaseUrl.trim().trimEnd('/').toHttpUrlOrNull()
      if (customBase != null) {
        original.url.newBuilder()
          .scheme(customBase.scheme)
          .host(customBase.host)
          .port(customBase.port)
          .build()
      } else {
        original.url
      }
    } else {
      original.url
    }

    val effectiveHost = newUrl.host.lowercase()
    val builder = original.newBuilder()
      .url(newUrl)
      .header("User-Agent", cfg.userAgent.ifBlank { Gallery.DEFAULT_USER_AGENT })

    when {
      effectiveHost.contains("hitomi.la") || effectiveHost.contains("gold-usergeneratedcontent.net") -> {
        builder.header("Referer", "https://hitomi.la/")
        if (original.header("Accept") == null) {
          builder.header("Accept", "*/*")
        }
        if (cfg.hitomiCookie.isNotBlank()) {
          builder.header("Cookie", cfg.hitomiCookie.trim())
        }
      }

      effectiveHost.contains("exhentai.org") -> {
        builder.header("Referer", "https://exhentai.org/")
        val cookie = buildEHentaiCookieHeader(cfg.ehentaiCookie)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
      }

      effectiveHost.contains("e-hentai.org") || effectiveHost.contains("ehgt.org") -> {
        builder.header("Referer", "https://e-hentai.org/")
        val cookie = buildEHentaiCookieHeader(cfg.ehentaiCookie)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
      }

      else -> {
        val customBaseHost = cfg.apiBaseUrl.trim().trimEnd('/').toHttpUrlOrNull()?.host?.lowercase()
        val isNhentaiHost = effectiveHost.contains("nhentai") ||
          (customBaseHost != null && effectiveHost == customBaseHost)
        if (isNhentaiHost) {
          val base = cfg.apiBaseUrl.trimEnd('/')
          builder.header("Referer", "$base/")
          builder.header("Accept-Language", "en-US,en;q=0.9")
          if (original.url.encodedPath.startsWith("/api/")) {
            builder.header("Accept", "application/json, text/plain, */*")
            builder.header("Sec-Fetch-Site", "same-origin")
            builder.header("Sec-Fetch-Mode", "cors")
            builder.header("Sec-Fetch-Dest", "empty")
          } else if (original.header("Accept") == null) {
            builder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8")
          }
          if (cfg.nhentaiCookie.isNotBlank()) {
            builder.header("Cookie", cfg.nhentaiCookie.trim())
          }
        }
      }
    }

    chain.proceed(builder.build())
  }

  private val nwCookieRegex = Regex("""\bnw=[^;]*""")

  private fun buildEHentaiCookieHeader(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return "nw=1"
    val normalized = trimmed.replace(nwCookieRegex, "nw=1")
    return if (normalized.contains("nw=1")) normalized else "$normalized; nw=1"
  }

  val okHttpClient: OkHttpClient = OkHttpClient.Builder()
    .dispatcher(Dispatcher().apply {
      maxRequests = 64
      maxRequestsPerHost = 12
    })
    .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
    .addInterceptor(dynamicHeadersAndHostInterceptor)
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .writeTimeout(25, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()

  val moshi: Moshi = Moshi.Builder().build()

  val apiService: NhentaiApiService = Retrofit.Builder()
    .baseUrl("${Gallery.DEFAULT_API_BASE_URL}/")
    .client(okHttpClient)
    .addConverterFactory(MoshiConverterFactory.create(moshi))
    .build()
    .create(NhentaiApiService::class.java)

  val imageLoader: ImageLoader = ImageLoader.Builder(context.applicationContext)
    .okHttpClient(okHttpClient)
    .memoryCache {
      MemoryCache.Builder(context.applicationContext)
        .maxSizePercent(0.30)
        .build()
    }
    .diskCache {
      DiskCache.Builder()
        .directory(File(context.applicationContext.cacheDir, "mhentai_image_cache"))
        .maxSizeBytes(300L * 1024L * 1024L)
        .build()
    }
    .crossfade(120)
    .respectCacheHeaders(false)
    .build()
}
