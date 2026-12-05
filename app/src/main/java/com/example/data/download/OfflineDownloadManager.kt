package com.example.data.download

import android.content.Context
import com.example.data.local.GalleryDao
import com.example.data.local.GalleryEntityMapper
import com.example.data.remote.source.SourceProvider
import com.example.model.DownloadProgress
import com.example.model.DownloadStatus
import com.example.model.Gallery
import com.example.model.GallerySource
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class OfflineDownloadManager(
  private val context: Context,
  private val okHttpClient: OkHttpClient,
  private val galleryDao: GalleryDao,
  private val mapper: GalleryEntityMapper,
  private val providerFor: (GallerySource) -> SourceProvider,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val activeJobs = ConcurrentHashMap<String, Job>()

  private val _downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
  val downloads: StateFlow<Map<String, DownloadProgress>> = _downloads.asStateFlow()

  private val rootDir: File
    get() = File(context.filesDir, "downloads").apply { mkdirs() }

  fun galleryDir(storageKey: String): File = File(rootDir, storageKey)

  fun getLocalCoverFile(gallery: Gallery): File? {
    val dir = galleryDir(gallery.storageKey)
    val candidates = listOf(
      File(dir, "cover.${gallery.cover.extension}"),
      File(dir, "cover.jpg"),
      File(dir, "cover.webp"),
      File(dir, "cover.png"),
    )
    return candidates.firstOrNull { it.exists() && it.length() > 0L }
  }

  fun getLocalPageFile(gallery: Gallery, pageIndexZeroBased: Int): File? {
    val dir = galleryDir(gallery.storageKey)
    val ext = gallery.pages.getOrNull(pageIndexZeroBased)?.extension ?: "jpg"
    val candidates = listOf(
      File(dir, "${pageIndexZeroBased + 1}.$ext"),
      File(dir, "${pageIndexZeroBased + 1}.webp"),
      File(dir, "${pageIndexZeroBased + 1}.jpg"),
      File(dir, "${pageIndexZeroBased + 1}.png"),
    )
    return candidates.firstOrNull { it.exists() && it.length() > 0L }
  }

  fun enqueueDownload(
    gallery: Gallery,
    imageHost: String,
    thumbHost: String,
  ) {
    val key = gallery.storageKey
    if (activeJobs[key]?.isActive == true) return
    val totalPages = gallery.pages.size.coerceAtLeast(gallery.numPages)
    if (totalPages == 0) return

    updateProgress(
      DownloadProgress(
        storageKey = key,
        galleryId = gallery.id,
        title = gallery.displayTitle,
        downloadedPages = 0,
        totalPages = totalPages,
        status = DownloadStatus.QUEUED,
      )
    )

    val job = scope.launch {
      try {
        val existing = galleryDao.getByStorageKey(key)
        galleryDao.upsert(mapper.toEntity(gallery, existing))

        val dir = galleryDir(key).apply { mkdirs() }
        val coverUrl = gallery.coverUrl(thumbHost)
        val coverFile = File(dir, "cover.${gallery.cover.extension.ifBlank { "jpg" }}")
        if (coverUrl.isNotBlank() && (!coverFile.exists() || coverFile.length() == 0L)) {
          runCatching { downloadToFile(coverUrl, coverFile) }
        }

        val provider = providerFor(gallery.source)
        val completedCounter = AtomicInteger(0)
        // Use conservative concurrency for E-Hentai to respect image limits
        val maxConcurrent = if (gallery.source == GallerySource.EHENTAI || gallery.source == GallerySource.EXHENTAI) 2 else 3
        val semaphore = Semaphore(permits = maxConcurrent)

        updateProgress(
          DownloadProgress(
            storageKey = key,
            galleryId = gallery.id,
            title = gallery.displayTitle,
            downloadedPages = 0,
            totalPages = totalPages,
            status = DownloadStatus.DOWNLOADING,
          )
        )

        coroutineScope {
          gallery.pages.mapIndexed { index, pageSpec ->
            async(Dispatchers.IO) {
              semaphore.withPermit {
                val targetFile = File(dir, "${index + 1}.${pageSpec.extension.ifBlank { "jpg" }}")
                if (!targetFile.exists() || targetFile.length() == 0L) {
                  val pageUrl = provider.resolvePageImageUrl(gallery, index, imageHost)
                  downloadToFile(pageUrl, targetFile)
                }
                val done = completedCounter.incrementAndGet()
                updateProgress(
                  DownloadProgress(
                    storageKey = key,
                    galleryId = gallery.id,
                    title = gallery.displayTitle,
                    downloadedPages = done,
                    totalPages = totalPages,
                    status = DownloadStatus.DOWNLOADING,
                  )
                )
              }
            }
          }.awaitAll()
        }

        val totalSizeBytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        galleryDao.updateDownloadState(
          storageKey = key,
          downloaded = true,
          downloadedPages = totalPages,
          sizeBytes = totalSizeBytes,
          timestamp = System.currentTimeMillis(),
        )

        updateProgress(
          DownloadProgress(
            storageKey = key,
            galleryId = gallery.id,
            title = gallery.displayTitle,
            downloadedPages = totalPages,
            totalPages = totalPages,
            status = DownloadStatus.COMPLETED,
          )
        )
      } catch (ce: CancellationException) {
        updateProgress(
          DownloadProgress(
            storageKey = key,
            galleryId = gallery.id,
            title = gallery.displayTitle,
            downloadedPages = _downloads.value[key]?.downloadedPages ?: 0,
            totalPages = totalPages,
            status = DownloadStatus.CANCELLED,
          )
        )
        throw ce
      } catch (e: Exception) {
        updateProgress(
          DownloadProgress(
            storageKey = key,
            galleryId = gallery.id,
            title = gallery.displayTitle,
            downloadedPages = _downloads.value[key]?.downloadedPages ?: 0,
            totalPages = totalPages,
            status = DownloadStatus.FAILED,
            errorMessage = e.message ?: "Download failed",
          )
        )
      } finally {
        activeJobs.remove(key)
      }
    }

    activeJobs[key] = job
  }

  fun cancelDownload(storageKey: String) {
    activeJobs.remove(storageKey)?.cancel()
    _downloads.update { it - storageKey }
  }

  suspend fun deleteDownload(storageKey: String) = withContext(Dispatchers.IO) {
    cancelDownload(storageKey)
    galleryDir(storageKey).deleteRecursively()
    galleryDao.updateDownloadState(
      storageKey = storageKey,
      downloaded = false,
      downloadedPages = 0,
      sizeBytes = 0L,
      timestamp = 0L,
    )
    _downloads.update { it - storageKey }
  }

  suspend fun deleteAllDownloads() = withContext(Dispatchers.IO) {
    activeJobs.values.forEach { it.cancel() }
    activeJobs.clear()
    rootDir.deleteRecursively()
    rootDir.mkdirs()
    galleryDao.clearAllDownloadFlags()
    _downloads.value = emptyMap()
  }

  private fun updateProgress(progress: DownloadProgress) {
    _downloads.update { current -> current + (progress.storageKey to progress) }
  }

  private fun downloadToFile(url: String, destination: File) {
    val tempFile = File(destination.parentFile, "${destination.name}.part")
    val request = Request.Builder().url(url).get().build()
    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("HTTP ${response.code} downloading $url")
      }
      val body = response.body ?: throw IOException("Empty body for $url")
      body.byteStream().use { input ->
        tempFile.outputStream().use { output ->
          input.copyTo(output)
        }
      }
      if (!tempFile.renameTo(destination)) {
        tempFile.copyTo(destination, overwrite = true)
        tempFile.delete()
      }
    }
  }
}
