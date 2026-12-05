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
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PersistedSiteTagCache(
  val bucket: TagTaxonomyBucket,
  val globalTotalTagCount: Int,
  val syncedAtMs: Long,
  val tags: List<GalleryTag>,
)

/**
 * Lightweight, high-speed TSV disk cache + bundled asset loader for per-site complete tag catalogs.
 * Each website taxonomy bucket (nhentai, E-Hentai/ExHentai, Hitomi.la) is persisted in its own
 * strictly isolated file inside filesDir/site_tag_indexes/.
 */
class SiteTagIndexStore(context: Context) {

  private val appContext = context.applicationContext
  private val dir = File(appContext.filesDir, "site_tag_indexes").apply { mkdirs() }

  private fun fileFor(bucket: TagTaxonomyBucket): File = File(dir, "${bucket.key}_tags_v3.tsv")

  fun purgeLegacyCaches() {
    runCatching {
      dir.listFiles()?.forEach { f ->
        val n = f.name
        if (n.endsWith("_tags_v1.tsv") || n.endsWith("_tags_v2.tsv") ||
          n.endsWith("_tags_v1.tsv.tmp") || n.endsWith("_tags_v2.tsv.tmp")
        ) {
          f.delete()
        }
      }
    }
  }

  suspend fun loadBundledDescriptions(): Map<String, String> = withContext(Dispatchers.IO) {
    runCatching {
      appContext.assets.open("tag_catalogs/tag_descriptions.tsv.gz").use { raw ->
        GZIPInputStream(raw, 32 * 1024).use { gz ->
          parseDescriptionsTsv(gz)
        }
      }
    }.getOrDefault(emptyMap())
  }

  internal fun parseDescriptionsTsv(inputStream: InputStream): Map<String, String> {
    val map = HashMap<String, String>(16384)
    BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024).use { reader ->
      while (true) {
        val line = reader.readLine() ?: break
        if (line.isEmpty()) continue
        val tab = line.indexOf('\t')
        if (tab <= 0 || tab >= line.length - 1) continue
        val key = line.substring(0, tab).trim()
        val desc = line.substring(tab + 1).trim()
        if (key.isNotEmpty() && desc.isNotEmpty()) {
          map[key] = desc
        }
      }
    }
    return map
  }

  suspend fun loadBundledAsset(bucket: TagTaxonomyBucket): PersistedSiteTagCache? = withContext(Dispatchers.IO) {
    runCatching {
      appContext.assets.open("tag_catalogs/${bucket.key}_tags.tsv.gz").use { raw ->
        GZIPInputStream(raw, 32 * 1024).use { gz ->
          parseTsv(bucket, gz)
        }
      }
    }.getOrNull()
  }

  suspend fun load(bucket: TagTaxonomyBucket): PersistedSiteTagCache? = withContext(Dispatchers.IO) {
    val file = fileFor(bucket)
    if (!file.exists() || file.length() == 0L) return@withContext null

    runCatching {
      FileInputStream(file).use { fis ->
        parseTsv(bucket, fis)
      }
    }.getOrNull()
  }

  internal fun parseTsv(bucket: TagTaxonomyBucket, inputStream: InputStream): PersistedSiteTagCache? {
    var globalTotal = 0
    var syncedAtMs = 0L
    val tags = ArrayList<GalleryTag>(8192)

    BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024).use { reader ->
      val header = reader.readLine() ?: return null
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

    return PersistedSiteTagCache(
      bucket = bucket,
      globalTotalTagCount = maxOf(globalTotal, tags.size),
      syncedAtMs = syncedAtMs,
      tags = tags,
    )
  }

  suspend fun save(
    bucket: TagTaxonomyBucket,
    globalTotalTagCount: Int,
    syncedAtMs: Long,
    tags: Collection<GalleryTag>,
  ) = withContext(Dispatchers.IO) {
    runCatching {
      val target = fileFor(bucket)
      val tmp = File(dir, "${bucket.key}_tags_v3.tsv.tmp")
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
