package com.example.data.remote.source

import com.example.model.CategoryFilter
import com.example.model.Gallery
import com.example.model.GalleryPageResult
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.SortOrder
import com.example.model.TagCatalogBatch

interface SourceProvider {
  suspend fun getExplore(
    source: GallerySource,
    page: Int,
    sortOrder: SortOrder,
    languageFilter: String,
    categoryFilters: Set<CategoryFilter> = emptySet(),
    blacklistedTags: List<String>,
  ): GalleryPageResult

  suspend fun search(
    source: GallerySource,
    rawQuery: String,
    page: Int,
    sortOrder: SortOrder,
    blacklistedTags: List<String>,
  ): GalleryPageResult

  suspend fun getDetail(
    source: GallerySource,
    galleryId: Long,
    existingToken: String = "",
  ): Gallery

  suspend fun getRelated(
    source: GallerySource,
    galleryId: Long,
  ): List<Gallery>

  suspend fun resolvePageImageUrl(
    gallery: Gallery,
    pageIndexZeroBased: Int,
    imageHost: String,
  ): String

  /** Progressive full-catalog remote tag sync with real global counts (best-effort, never throws). */
  suspend fun syncFullTagCatalog(
    source: GallerySource,
    onBatch: suspend (TagCatalogBatch) -> Unit,
  ) {}

  /** Live remote tag search on keystroke for 100% coverage of every tag, artist, character, and group. */
  suspend fun searchRemoteTags(
    source: GallerySource,
    query: String,
    namespaceFilterKey: String? = null,
  ): List<GalleryTag> = emptyList()

  /** Fetches the exact live global gallery count on [source] for a single tag. */
  suspend fun fetchTagGlobalCount(
    source: GallerySource,
    tag: GalleryTag,
  ): Int = 0
}
