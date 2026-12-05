package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.Gallery
import com.example.model.GalleryImage
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.TagType
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

@Entity(tableName = "galleries")
data class GalleryEntity(
  @PrimaryKey val storageKey: String,
  val id: Long,
  val sourceKey: String,
  val sourceToken: String = "",
  val mediaId: String,
  val titleEnglish: String,
  val titleJapanese: String,
  val titlePretty: String,
  val coverExt: String,
  val coverWidth: Int,
  val coverHeight: Int,
  val coverUrlOverride: String = "",
  val thumbExt: String,
  val thumbWidth: Int,
  val thumbHeight: Int,
  val pagesJson: String,
  val tagsJson: String,
  val numPages: Int,
  val numFavorites: Int,
  val uploadDateEpochSeconds: Long,
  val scanlator: String,
  val isFavorite: Boolean = false,
  val favoritedAt: Long = 0L,
  val isDownloaded: Boolean = false,
  val downloadedPages: Int = 0,
  val downloadSizeBytes: Long = 0L,
  val downloadedAt: Long = 0L,
  val lastReadPage: Int = 0,
  val lastReadAt: Long = 0L,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
  @PrimaryKey val entryKey: String,
  val sourceKey: String,
  val query: String,
  val label: String,
  val sortApiValue: String? = null,
  val isSavedPreset: Boolean = false,
  val updatedAt: Long = System.currentTimeMillis(),
) {
  companion object {
    fun makeKey(source: GallerySource, query: String): String =
      "${source.key}|${query.trim()}"
  }
}

@JsonClass(generateAdapter = true)
data class StoredPage(
  val e: String,
  val w: Int,
  val h: Int,
  val u: String = "",
  val v: String = "",
  val t: String = "",
  val hs: String = "",
)

@JsonClass(generateAdapter = true)
data class StoredTag(
  val i: Int,
  val t: String,
  val n: String,
  val c: Int,
)

class GalleryEntityMapper(moshi: Moshi) {
  private val pagesAdapter = moshi.adapter<List<StoredPage>>(
    Types.newParameterizedType(List::class.java, StoredPage::class.java)
  )
  private val tagsAdapter = moshi.adapter<List<StoredTag>>(
    Types.newParameterizedType(List::class.java, StoredTag::class.java)
  )

  fun toEntity(
    gallery: Gallery,
    existing: GalleryEntity? = null,
  ): GalleryEntity {
    val existingPages = existing?.let { parsePages(it.pagesJson) } ?: emptyList()
    val pages = if (gallery.pages.size >= existingPages.size && gallery.pages.isNotEmpty()) {
      gallery.pages
    } else {
      existingPages.ifEmpty { gallery.pages }
    }
    val existingTags = existing?.let { parseTags(it.tagsJson) } ?: emptyList()
    val tags = if (gallery.tags.size >= existingTags.size && gallery.tags.isNotEmpty()) {
      gallery.tags
    } else {
      existingTags.ifEmpty { gallery.tags }
    }

    return GalleryEntity(
      storageKey = gallery.storageKey,
      id = gallery.id,
      sourceKey = gallery.source.key,
      sourceToken = gallery.sourceToken.ifBlank { existing?.sourceToken.orEmpty() },
      mediaId = gallery.mediaId.ifBlank { existing?.mediaId.orEmpty() },
      titleEnglish = gallery.titleEnglish.ifBlank { existing?.titleEnglish.orEmpty() },
      titleJapanese = gallery.titleJapanese.ifBlank { existing?.titleJapanese.orEmpty() },
      titlePretty = gallery.titlePretty.ifBlank { existing?.titlePretty.orEmpty() },
      coverExt = gallery.cover.extension,
      coverWidth = gallery.cover.width,
      coverHeight = gallery.cover.height,
      coverUrlOverride = gallery.coverUrlOverride.ifBlank { existing?.coverUrlOverride.orEmpty() },
      thumbExt = gallery.thumbnail.extension,
      thumbWidth = gallery.thumbnail.width,
      thumbHeight = gallery.thumbnail.height,
      pagesJson = pagesAdapter.toJson(
        pages.map {
          StoredPage(
            e = it.extension,
            w = it.width,
            h = it.height,
            u = it.directUrl,
            v = it.viewerUrl,
            t = it.thumbUrl,
            hs = it.hash,
          )
        }
      ),
      tagsJson = tagsAdapter.toJson(tags.map { StoredTag(it.id, it.type.apiType, it.name, it.count) }),
      numPages = gallery.numPages.takeIf { it > 0 } ?: existing?.numPages ?: pages.size,
      numFavorites = gallery.numFavorites.takeIf { it > 0 } ?: existing?.numFavorites ?: 0,
      uploadDateEpochSeconds = gallery.uploadDateEpochSeconds.takeIf { it > 0L }
        ?: existing?.uploadDateEpochSeconds ?: 0L,
      scanlator = gallery.scanlator.ifBlank { existing?.scanlator.orEmpty() },
      isFavorite = existing?.isFavorite ?: gallery.isFavorite,
      favoritedAt = existing?.favoritedAt ?: 0L,
      isDownloaded = existing?.isDownloaded ?: gallery.isDownloaded,
      downloadedPages = existing?.downloadedPages ?: gallery.downloadedPages,
      downloadSizeBytes = existing?.downloadSizeBytes ?: gallery.downloadSizeBytes,
      downloadedAt = existing?.downloadedAt ?: 0L,
      lastReadPage = existing?.lastReadPage ?: gallery.lastReadPage,
      lastReadAt = existing?.lastReadAt ?: gallery.lastReadAt,
    )
  }

  fun toDomain(entity: GalleryEntity): Gallery = Gallery(
    id = entity.id,
    source = GallerySource.fromKey(entity.sourceKey),
    sourceToken = entity.sourceToken,
    mediaId = entity.mediaId,
    titleEnglish = entity.titleEnglish,
    titleJapanese = entity.titleJapanese,
    titlePretty = entity.titlePretty,
    cover = GalleryImage(
      extension = entity.coverExt,
      width = entity.coverWidth,
      height = entity.coverHeight,
      directUrl = entity.coverUrlOverride,
    ),
    thumbnail = GalleryImage(entity.thumbExt, entity.thumbWidth, entity.thumbHeight),
    coverUrlOverride = entity.coverUrlOverride,
    pages = parsePages(entity.pagesJson),
    tags = parseTags(entity.tagsJson),
    numPages = entity.numPages,
    numFavorites = entity.numFavorites,
    uploadDateEpochSeconds = entity.uploadDateEpochSeconds,
    scanlator = entity.scanlator,
    isFavorite = entity.isFavorite,
    isDownloaded = entity.isDownloaded,
    downloadedPages = entity.downloadedPages,
    downloadSizeBytes = entity.downloadSizeBytes,
    lastReadPage = entity.lastReadPage,
    lastReadAt = entity.lastReadAt,
  )

  private fun parsePages(json: String): List<GalleryImage> =
    runCatching {
      pagesAdapter.fromJson(json)?.map {
        GalleryImage(
          extension = it.e,
          width = it.w,
          height = it.h,
          directUrl = it.u,
          viewerUrl = it.v,
          thumbUrl = it.t,
          hash = it.hs,
        )
      } ?: emptyList()
    }.getOrDefault(emptyList())

  private fun parseTags(json: String): List<GalleryTag> =
    runCatching {
      tagsAdapter.fromJson(json)?.map { GalleryTag(it.i, TagType.fromApi(it.t), it.n, it.c) }
        ?: emptyList()
    }.getOrDefault(emptyList())
}
