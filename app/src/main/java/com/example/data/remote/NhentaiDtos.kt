package com.example.data.remote

import com.example.model.Gallery
import com.example.model.GalleryImage
import com.example.model.GalleryTag
import com.example.model.TagType
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GalleryListResponseDto(
  @Json(name = "result") val result: List<GalleryDto> = emptyList(),
  @Json(name = "num_pages") val numPages: Int = 1,
  @Json(name = "per_page") val perPage: Int = 25,
)

@JsonClass(generateAdapter = true)
data class RelatedGalleriesResponseDto(
  @Json(name = "result") val result: List<GalleryDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class GalleryDto(
  @Json(name = "id") val id: String = "0",
  @Json(name = "media_id") val mediaId: String = "",
  @Json(name = "title") val title: TitleDto = TitleDto(),
  @Json(name = "images") val images: ImagesDto = ImagesDto(),
  @Json(name = "scanlator") val scanlator: String? = null,
  @Json(name = "upload_date") val uploadDate: Long = 0L,
  @Json(name = "tags") val tags: List<TagDto> = emptyList(),
  @Json(name = "num_pages") val numPages: Int = 0,
  @Json(name = "num_favorites") val numFavorites: Int = 0,
)

@JsonClass(generateAdapter = true)
data class TitleDto(
  @Json(name = "english") val english: String? = null,
  @Json(name = "japanese") val japanese: String? = null,
  @Json(name = "pretty") val pretty: String? = null,
)

@JsonClass(generateAdapter = true)
data class ImagesDto(
  @Json(name = "pages") val pages: List<ImageSpecDto> = emptyList(),
  @Json(name = "cover") val cover: ImageSpecDto = ImageSpecDto(),
  @Json(name = "thumbnail") val thumbnail: ImageSpecDto = ImageSpecDto(),
)

@JsonClass(generateAdapter = true)
data class ImageSpecDto(
  @Json(name = "t") val t: String = "j",
  @Json(name = "w") val w: Int = 0,
  @Json(name = "h") val h: Int = 0,
)

@JsonClass(generateAdapter = true)
data class TagDto(
  @Json(name = "id") val id: Int = 0,
  @Json(name = "type") val type: String = "tag",
  @Json(name = "name") val name: String = "",
  @Json(name = "url") val url: String = "",
  @Json(name = "count") val count: Int = 0,
)

fun mapImageExtension(code: String): String =
  when (code.lowercase()) {
    "p" -> "png"
    "g" -> "gif"
    "w" -> "webp"
    else -> "jpg"
  }

fun ImageSpecDto.toDomain(): GalleryImage =
  GalleryImage(
    extension = mapImageExtension(t),
    width = w,
    height = h,
  )

fun TagDto.toDomain(): GalleryTag =
  GalleryTag(
    id = id,
    type = TagType.fromApi(type),
    name = name,
    count = count,
  )

fun GalleryDto.toDomain(): Gallery {
  val mappedPages = images.pages.map { it.toDomain() }
  return Gallery(
    id = id.toLongOrNull() ?: 0L,
    mediaId = mediaId,
    titleEnglish = title.english.orEmpty(),
    titleJapanese = title.japanese.orEmpty(),
    titlePretty = title.pretty.orEmpty(),
    cover = images.cover.toDomain(),
    thumbnail = images.thumbnail.toDomain(),
    pages = mappedPages,
    tags = tags.map { it.toDomain() },
    numPages = if (numPages > 0) numPages else mappedPages.size,
    numFavorites = numFavorites,
    uploadDateEpochSeconds = uploadDate,
    scanlator = scanlator.orEmpty(),
  )
}
