package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SiteTagIndexStore
import com.example.data.local.TagDictionary
import com.example.data.remote.source.HitomiProvider
import com.example.model.GallerySource
import com.example.model.GalleryTag
import com.example.model.TagTaxonomyBucket
import com.example.model.TagType
import com.example.model.parseSearchQueryToChips
import com.example.ui.components.SearchNamespaceTab
import java.io.File
import java.io.FileInputStream
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TagAutocompleteTest {

  @Test
  fun `source namespace tabs match each site taxonomy 1-to-1`() {
    val nhTabs = SearchNamespaceTab.forSource(GallerySource.NHENTAI)
    assertTrue(SearchNamespaceTab.CATEGORY in nhTabs)
    assertFalse(SearchNamespaceTab.FEMALE in nhTabs)

    val ehTabs = SearchNamespaceTab.forSource(GallerySource.EHENTAI)
    assertTrue(SearchNamespaceTab.LOCATION in ehTabs)
    assertTrue(SearchNamespaceTab.RECLASS in ehTabs)
    assertTrue(SearchNamespaceTab.FEMALE in ehTabs)

    val hitomiTabs = SearchNamespaceTab.forSource(GallerySource.HITOMI)
    assertTrue(SearchNamespaceTab.SERIES in hitomiTabs)
    assertTrue(SearchNamespaceTab.TYPE in hitomiTabs)
    assertFalse(SearchNamespaceTab.MIXED in hitomiTabs)
  }

  @Test
  fun `normalizeTypedNamespace handles shorthands per site`() {
    assertEquals("category", TagDictionary.normalizeTypedNamespace("cat", TagTaxonomyBucket.NHENTAI))
    assertEquals("uploaded", TagDictionary.normalizeTypedNamespace("uploaded", TagTaxonomyBucket.NHENTAI))
    assertNull(TagDictionary.normalizeTypedNamespace("female", TagTaxonomyBucket.NHENTAI))

    assertEquals("female", TagDictionary.normalizeTypedNamespace("f", TagTaxonomyBucket.EHENTAI))
    assertEquals("location", TagDictionary.normalizeTypedNamespace("loc", TagTaxonomyBucket.EHENTAI))
    assertEquals("reclass", TagDictionary.normalizeTypedNamespace("r", TagTaxonomyBucket.EHENTAI))
    assertEquals("uploader", TagDictionary.normalizeTypedNamespace("uploader", TagTaxonomyBucket.EHENTAI))

    assertEquals("series", TagDictionary.normalizeTypedNamespace("p", TagTaxonomyBucket.HITOMI))
    assertEquals("type", TagDictionary.normalizeTypedNamespace("cat", TagTaxonomyBucket.HITOMI))
    assertNull(TagDictionary.normalizeTypedNamespace("mixed", TagTaxonomyBucket.HITOMI))
  }

  @Test
  fun `synced catalog suppresses unindexed seed tags while keeping alias matching`() {
    val synced = (1..120).map { i ->
      GalleryTag(id = i, type = TagType.TAG, name = "female:synced tag $i", count = 500 - i)
    } + listOf(
      GalleryTag(id = 9001, type = TagType.TAG, name = "female:chinese dress", count = 12345),
      GalleryTag(id = 9002, type = TagType.PARODY, name = "fate grand order", count = 9999),
    )

    val aliasHit = TagDictionary.suggest(
      rawInput = "cheongsam",
      activeSource = GallerySource.EHENTAI,
      indexedTags = synced,
    )
    assertTrue(aliasHit.any { it.name == "female:chinese dress" && it.count == 12345 })

    val parodyAliasHit = TagDictionary.suggest(
      rawInput = "fgo",
      activeSource = GallerySource.EHENTAI,
      indexedTags = synced,
    )
    assertTrue(parodyAliasHit.any { it.name == "fate grand order" && it.count == 9999 })

    val unindexedSeed = TagDictionary.suggest(
      rawInput = "nakadashi",
      activeSource = GallerySource.EHENTAI,
      indexedTags = synced,
    )
    assertTrue(unindexedSeed.none { it.name == "female:nakadashi" })
  }

  @Test
  fun `reclass and location round-trip through parseSearchQueryToChips`() {
    assertEquals(TagType.CATEGORY, TagType.fromApi("reclass"))
    val parsed = parseSearchQueryToChips("location:onsen reclass:doujinshi")
    assertEquals(2, parsed.chips.size)
    assertEquals("location:onsen", parsed.chips[0].name)
    assertEquals(TagType.TAG, parsed.chips[0].type)
    assertEquals("reclass:doujinshi", parsed.chips[1].name)
    assertEquals(TagType.CATEGORY, parsed.chips[1].type)
  }

  @Test
  fun `parseHitomiTagIndexJson parses native trie array accurately`() {
    val json = """
      [
        ["big breasts", 479403, "female"],
        ["sole male", 402224, "male"],
        ["full color", 120000, "tag"],
        ["original", 368777, "series"],
        ["doujinshi", 706973, "type"],
        ["english", 178457, "language"]
      ]
    """.trimIndent()
    val tags = HitomiProvider.parseHitomiTagIndexJson(json)
    assertEquals(6, tags.size)
    assertEquals("female:big breasts", tags[0].name)
    assertEquals(479403, tags[0].count)
    assertEquals("male:sole male", tags[1].name)
    assertEquals("full color", tags[2].name)
    assertEquals(TagType.PARODY, tags[3].type)
    assertEquals(TagType.CATEGORY, tags[4].type)
    assertEquals(TagType.LANGUAGE, tags[5].type)
  }

  @Test
  fun `empty query and popularDiscoveryTags rank strictly by host count with zero filtering`() {
    val indexed = listOf(
      GalleryTag(id = 1, type = TagType.TAG, name = "female:loli", count = 200814),
      GalleryTag(id = 2, type = TagType.TAG, name = "female:big breasts", count = 479403),
      GalleryTag(id = 3, type = TagType.TAG, name = "male:sole male", count = 402224),
    ) + (4..85).map { i ->
      GalleryTag(id = i, type = TagType.TAG, name = "tag $i", count = 1000 - i)
    }

    val emptyQuerySuggestions = TagDictionary.suggest(
      rawInput = "",
      activeSource = GallerySource.HITOMI,
      indexedTags = indexed,
    )
    assertEquals(80, emptyQuerySuggestions.size)
    val nonOp = emptyQuerySuggestions.filterNot { it.isOperator }
    assertEquals("female:big breasts", nonOp[0].name)
    assertEquals("male:sole male", nonOp[1].name)
    assertEquals("female:loli", nonOp[2].name)

    val discovery = TagDictionary.popularDiscoveryTags(GallerySource.HITOMI, indexed)
    assertEquals(20, discovery.size)
    assertEquals("female:big breasts", discovery[0].name)
    assertEquals("male:sole male", discovery[1].name)
    assertEquals("female:loli", discovery[2].name)
  }

  @Test
  fun `bundled tag catalogs load 100 percent unfiltered authentic tags for all 3 sites`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = SiteTagIndexStore(context)

    suspend fun loadOrFile(bucket: TagTaxonomyBucket): com.example.data.local.PersistedSiteTagCache {
      store.loadBundledAsset(bucket)?.let { return it }
      val file = listOf(
        File("src/main/assets/tag_catalogs/${bucket.key}_tags.tsv.gz"),
        File("app/src/main/assets/tag_catalogs/${bucket.key}_tags.tsv.gz"),
      ).first { it.exists() }
      return GZIPInputStream(FileInputStream(file)).use { gz ->
        store.parseTsv(bucket, gz)!!
      }
    }

    val nh = loadOrFile(TagTaxonomyBucket.NHENTAI)
    assertTrue("Expected >10000 nhentai tags, got ${nh.tags.size}", nh.tags.size > 10_000)
    assertTrue(nh.tags.any { it.name == "lolicon" && it.type == TagType.TAG })
    assertTrue(nh.tags.any { it.name == "big breasts" && it.type == TagType.TAG })
    assertTrue(nh.tags.any { it.name == "english" && it.type == TagType.LANGUAGE })
    assertTrue(nh.tags.any { it.name == "doujinshi" && it.type == TagType.CATEGORY })
    val nhLoli = TagDictionary.suggest("loli", GallerySource.NHENTAI, nh.tags)
    assertTrue(nhLoli.any { it.name == "lolicon" })

    val eh = loadOrFile(TagTaxonomyBucket.EHENTAI)
    assertTrue("Expected >40000 ehentai tags, got ${eh.tags.size}", eh.tags.size > 40_000)
    assertTrue(eh.tags.any { it.name == "female:big breasts" && it.type == TagType.TAG })
    assertTrue(eh.tags.any { it.name == "male:shotacon" && it.type == TagType.TAG })
    assertTrue(eh.tags.any { it.name == "location:onsen" && it.type == TagType.TAG })
    assertTrue(eh.tags.any { it.name == "reclass:doujinshi" && it.type == TagType.CATEGORY })
    assertTrue(eh.tags.any { it.name == "other:full color" && it.type == TagType.TAG })
    val ehCheongsam = TagDictionary.suggest("cheongsam", GallerySource.EHENTAI, eh.tags)
    assertTrue(ehCheongsam.any { it.name == "female:chinese dress" })

    val hitomi = loadOrFile(TagTaxonomyBucket.HITOMI)
    assertTrue("Expected >20000 hitomi tags, got ${hitomi.tags.size}", hitomi.tags.size > 20_000)
    assertTrue(hitomi.tags.any { it.name == "female:loli" && it.count > 0 })
    assertTrue(hitomi.tags.any { it.name == "female:big breasts" && it.count > 0 })
    assertTrue(hitomi.tags.any { it.name == "original" && it.type == TagType.PARODY && it.count > 0 })
    assertTrue(hitomi.tags.any { it.name == "doujinshi" && it.type == TagType.CATEGORY && it.count > 0 })
    assertTrue(hitomi.tags.any { it.name == "english" && it.type == TagType.LANGUAGE && it.count > 0 })
  }

  @Test
  fun `non-empty query orders matching tags strictly from largest post pool to smallest`() {
    val tags = listOf(
      GalleryTag(id = 1, type = TagType.TAG, name = "female:breast feeding", count = 30_000),
      GalleryTag(id = 2, type = TagType.TAG, name = "female:big breasts", count = 479_403),
      GalleryTag(id = 3, type = TagType.TAG, name = "female:small breasts", count = 143_000),
      GalleryTag(id = 4, type = TagType.TAG, name = "female:breastless", count = 5),
    )
    val results = TagDictionary.suggest("breast", GallerySource.HITOMI, tags)
      .filterNot { it.isOperator }
    assertEquals(4, results.size)
    assertEquals("female:big breasts", results[0].name)
    assertEquals("female:small breasts", results[1].name)
    assertEquals("female:breast feeding", results[2].name)
    assertEquals("female:breastless", results[3].name)
  }

  @Test
  fun `bundled tag descriptions load and provide real definitions`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = SiteTagIndexStore(context)
    val loaded = store.loadBundledDescriptions().ifEmpty {
      val file = listOf(
        File("src/main/assets/tag_catalogs/tag_descriptions.tsv.gz"),
        File("app/src/main/assets/tag_catalogs/tag_descriptions.tsv.gz"),
      ).first { it.exists() }
      GZIPInputStream(FileInputStream(file)).use { gz ->
        store.parseDescriptionsTsv(gz)
      }
    }
    assertTrue("Expected >8000 descriptions, got ${loaded.size}", loaded.size > 8_000)
    TagDictionary.installDescriptions(loaded)

    assertFalse(TagDictionary.lookupDefinition(GallerySource.HITOMI, TagType.TAG, "female:big breasts").startsWith("Female tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.NHENTAI, TagType.TAG, "lolicon").startsWith("Tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.HITOMI, TagType.TAG, "female:loli").startsWith("Female tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.EHENTAI, TagType.TAG, "female:nakadashi").startsWith("Female tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.EHENTAI, TagType.TAG, "location:onsen").startsWith("Location tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.EHENTAI, TagType.TAG, "other:full color").startsWith("Format/metadata tag on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.NHENTAI, TagType.CATEGORY, "doujinshi").startsWith("Gallery category on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.HITOMI, TagType.LANGUAGE, "english").startsWith("Language filter on"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.NHENTAI, TagType.PARODY, "touhou project").startsWith("Parody"))
    assertFalse(TagDictionary.lookupDefinition(GallerySource.NHENTAI, TagType.CHARACTER, "reimu hakurei").startsWith("Character on"))
  }
}
