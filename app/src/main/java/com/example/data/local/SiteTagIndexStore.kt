package com.example.data.local

import android.content.Context
import com.example.model.GalleryTag
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PersistedSiteTagCache(
  val bucket: TagTaxonomyBucket,
  val globalTotalTagCount: Int,
  val syncedAtMs: Long,
  val tags: List<GalleryTag>,
)

/**
 * Lightweight, high-speed TSV disk cache for per-site complete tag catalogs (50,000+ tags/site).
 * Each website taxonomy bucket (nhentai, E-Hentai/ExHentai, Hitomi.la) is persisted in its own
 * strictly isolated file inside filesDir/site_tag_indexes/.
 */
class SiteTagIndexStore(context: Context) {

  private val dir = File(context.filesDir, "site_tag_indexes").apply { mkdirs() }

  private fun fileFor(bucket: TagTaxonomyBucket): File = File(dir, "${bucket.key}_tags_v2.tsv")

  suspend fun load(bucket: TagTaxonomyBucket): PersistedSiteTagCache? = withContext(Dispatchers.IO) {
    val file = fileFor(bucket)
    if (!file.exists() || file.length() == 0L) return@withContext null

    runCatching {
      var globalTotal = 0
      var syncedAtMs = 0L
      val tags = ArrayList<GalleryTag>(4096)

      BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8), 32 * 1024).use { reader ->
        val header = reader.readLine() ?: return@runCatching null
        if (header.startsWith("#META\t")) {
          val parts = header.split('\t')
          globalTotal = parts.getOrNull(1)?.toIntOrNull() ?: 0
          syncedAtMs = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        }
        while (true) {
          val line = reader.readLine() ?: break
          if (line.isEmpty()) continue
          val tab1 = line.indexOf('\t')
          if (tab1 <= 0) continue
          val tab2 = line.indexOf('\t', tab1 + 1)
          if (tab2 <= tab1 + 1) continue
          val type = TagType.fromApi(line.substring(0, tab1))
          val name = line.substring(tab1 + 1, tab2)
            .replace("\u2640", "")
            .replace("\u2642", "")
            .trim()
          val count = line.substring(tab2 + 1).toIntOrNull() ?: 0
          if (name.isNotBlank()) {
            tags.add(
              GalleryTag(
                id = "${type.apiType}:${name.lowercase()}".hashCode(),
                type = type,
                name = name,
                count = count,
              )
            )
          }
        }
      }

      PersistedSiteTagCache(
        bucket = bucket,
        globalTotalTagCount = maxOf(globalTotal, tags.size),
        syncedAtMs = syncedAtMs,
        tags = tags,
      )
    }.getOrNull()
  }

  suspend fun save(
    bucket: TagTaxonomyBucket,
    globalTotalTagCount: Int,
    syncedAtMs: Long,
    tags: Collection<GalleryTag>,
  ) = withContext(Dispatchers.IO) {
    runCatching {
      val target = fileFor(bucket)
      val tmp = File(dir, "${bucket.key}_tags_v1.tsv.tmp")
      BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8), 32 * 1024).use { writer ->
        writer.write("#META\t")
        writer.write(maxOf(globalTotalTagCount, tags.size).toString())
        writer.write("\t")
        writer.write(syncedAtMs.toString())
        writer.newLine()
        for (tag in tags) {
          val safeName = tag.name.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
          if (safeName.isEmpty()) continue
          writer.write(tag.type.apiType)
          writer.write('\t'.code)
          writer.write(safeName)
          writer.write('\t'.code)
          writer.write(tag.count.toString())
          writer.newLine()
        }
      }
      if (!tmp.renameTo(target)) {
        tmp.copyTo(target, overwrite = true)
        tmp.delete()
      }
    }
  }
}
