package com.example.data.remote

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface NhentaiApiService {

  @GET("api/galleries/all")
  suspend fun getAllGalleries(
    @Query("page") page: Int = 1,
  ): GalleryListResponseDto

  @GET("api/galleries/search")
  suspend fun searchGalleries(
    @Query("query") query: String,
    @Query("page") page: Int = 1,
    @Query("sort") sort: String? = null,
  ): GalleryListResponseDto

  @GET("api/gallery/{id}")
  suspend fun getGallery(
    @Path("id") galleryId: Long,
  ): GalleryDto

  @GET("api/gallery/{id}/related")
  suspend fun getRelatedGalleries(
    @Path("id") galleryId: Long,
  ): RelatedGalleriesResponseDto
}
