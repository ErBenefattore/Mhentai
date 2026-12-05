package com.example.data.local

import com.example.model.TagTaxonomyBucket
import com.example.model.TagType

internal data class SiteOperatorEntry(
  val name: String,
  val type: TagType,
  val definition: String,
  val aliases: List<String> = emptyList(),
  val popularity: Int = 90,
  val insertTemplate: String = name,
)

/**
 * Site-native search operators and lightweight query-time shorthand aliases.
 * Contains zero hardcoded tag lists; all tags come from the authentic per-site
 * bundled catalogs and live host-site syncing.
 */
internal object SiteTagCatalogs {

  private val nhentaiOperators: List<SiteOperatorEntry> = listOf(
    SiteOperatorEntry("pages:>20", TagType.TAG, "Only show nhentai galleries longer than 20 pages.", listOf("pages", "long", "min pages"), 98, "pages:>20"),
    SiteOperatorEntry("pages:<30", TagType.TAG, "Only show shorter nhentai works under 30 pages.", listOf("pages", "short", "max pages"), 90, "pages:<30"),
    SiteOperatorEntry("uploaded:7d", TagType.TAG, "Filter nhentai by upload recency (e.g. uploaded:7d).", listOf("recent", "date"), 87, "uploaded:7d"),
    SiteOperatorEntry("artist:", TagType.ARTIST, "Filter nhentai strictly by artist name (e.g. artist:alp).", listOf("author", "creator"), 95, "artist:"),
    SiteOperatorEntry("parody:", TagType.PARODY, "Filter nhentai by franchise/parody (e.g. parody:original).", listOf("series", "franchise"), 94, "parody:"),
    SiteOperatorEntry("character:", TagType.CHARACTER, "Filter nhentai by specific character name.", listOf("char", "chara"), 92, "character:"),
    SiteOperatorEntry("group:", TagType.GROUP, "Filter nhentai by doujinshi circle / group.", listOf("circle", "studio"), 88, "group:"),
    SiteOperatorEntry("language:", TagType.LANGUAGE, "Filter nhentai language (english, japanese, chinese, translated).", listOf("lang", "tl"), 96, "language:"),
    SiteOperatorEntry("category:", TagType.CATEGORY, "Filter nhentai by category (doujinshi, manga, artistcg, gamecg, western, imageset, misc).", listOf("cat"), 93, "category:"),
    SiteOperatorEntry("-tag:", TagType.TAG, "Exclude a specific nhentai tag from search results.", listOf("exclude", "not", "minus"), 91, "-tag:"),
  )

  private val ehentaiOperators: List<SiteOperatorEntry> = listOf(
    SiteOperatorEntry("female:", TagType.TAG, "Filter E-Hentai / ExHentai female-namespace tags (e.g. female:\"big breasts$\").", listOf("f:"), 98, "female:"),
    SiteOperatorEntry("male:", TagType.TAG, "Filter E-Hentai / ExHentai male-namespace tags (e.g. male:\"sole male$\").", listOf("m:"), 97, "male:"),
    SiteOperatorEntry("mixed:", TagType.TAG, "Filter E-Hentai / ExHentai mixed-namespace tags (e.g. mixed:\"ffm threesome$\").", listOf("x:"), 93, "mixed:"),
    SiteOperatorEntry("other:", TagType.TAG, "Filter E-Hentai / ExHentai other-namespace tags (e.g. other:\"full color$\").", listOf("o:"), 94, "other:"),
    SiteOperatorEntry("location:", TagType.TAG, "Filter E-Hentai / ExHentai location-namespace tags (e.g. location:onsen).", listOf("loc:"), 90, "location:"),
    SiteOperatorEntry("artist:", TagType.ARTIST, "Filter E-Hentai / ExHentai by artist namespace.", listOf("a:", "author"), 95, "artist:"),
    SiteOperatorEntry("cosplayer:", TagType.ARTIST, "Filter E-Hentai / ExHentai by cosplayer namespace.", listOf("cos:"), 88, "cosplayer:"),
    SiteOperatorEntry("parody:", TagType.PARODY, "Filter E-Hentai / ExHentai by parody namespace.", listOf("p:", "series"), 94, "parody:"),
    SiteOperatorEntry("character:", TagType.CHARACTER, "Filter E-Hentai / ExHentai by character namespace.", listOf("c:", "char"), 91, "character:"),
    SiteOperatorEntry("group:", TagType.GROUP, "Filter E-Hentai / ExHentai by circle/group namespace.", listOf("g:", "circle"), 89, "group:"),
    SiteOperatorEntry("language:", TagType.LANGUAGE, "Filter E-Hentai / ExHentai by language namespace.", listOf("l:", "lang"), 96, "language:"),
    SiteOperatorEntry("reclass:", TagType.CATEGORY, "Filter E-Hentai / ExHentai by reclass namespace.", listOf("r:"), 87, "reclass:"),
    SiteOperatorEntry("temp:", TagType.TAG, "Filter E-Hentai / ExHentai temporary/unclassified tags.", listOf("t:"), 82, "temp:"),
    SiteOperatorEntry("uploader:", TagType.TAG, "Filter E-Hentai / ExHentai by exact uploader username.", listOf("up:"), 85, "uploader:"),
  )

  private val hitomiOperators: List<SiteOperatorEntry> = listOf(
    SiteOperatorEntry("female:", TagType.TAG, "Filter Hitomi.la female tag index (e.g. female:\"big breasts\").", listOf("f:", "girl"), 98, "female:"),
    SiteOperatorEntry("male:", TagType.TAG, "Filter Hitomi.la male tag index (e.g. male:\"sole male\").", listOf("m:", "boy"), 97, "male:"),
    SiteOperatorEntry("tag:", TagType.TAG, "Filter Hitomi.la ungendered general tags (e.g. tag:\"full color\").", listOf("general"), 96, "tag:"),
    SiteOperatorEntry("series:", TagType.PARODY, "Filter Hitomi.la series/franchise index (Hitomi uses series:).", listOf("parody", "franchise"), 95, "series:"),
    SiteOperatorEntry("type:", TagType.CATEGORY, "Filter Hitomi.la type index (doujinshi, manga, artistcg, gamecg, imageset, anime).", listOf("category", "cat"), 94, "type:"),
    SiteOperatorEntry("artist:", TagType.ARTIST, "Filter Hitomi.la by artist .nozomi index.", listOf("author", "creator"), 93, "artist:"),
    SiteOperatorEntry("group:", TagType.GROUP, "Filter Hitomi.la by circle/group .nozomi index.", listOf("circle"), 90, "group:"),
    SiteOperatorEntry("character:", TagType.CHARACTER, "Filter Hitomi.la by character .nozomi index.", listOf("char"), 91, "character:"),
    SiteOperatorEntry("language:", TagType.LANGUAGE, "Filter Hitomi.la language index (english, japanese, chinese, korean…).", listOf("lang"), 96, "language:"),
  )

  private val sharedQueryAliases: Map<String, List<String>> = mapOf(
    "fgo" to listOf("fate grand order"),
    "ntr" to listOf("netorare"),
    "ba" to listOf("blue archive"),
    "cheongsam" to listOf("chinese dress"),
    "kancolle" to listOf("kantai collection"),
    "2hu" to listOf("touhou project"),
    "touhou" to listOf("touhou project"),
    "evangelion" to listOf("neon genesis evangelion"),
    "eva" to listOf("neon genesis evangelion"),
    "mha" to listOf("boku no hero academia"),
    "my hero academia" to listOf("boku no hero academia"),
    "demon slayer" to listOf("kimetsu no yaiba"),
    "frieren" to listOf("sousou no frieren"),
    "nikke" to listOf("goddess of victory nikke"),
    "konosuba" to listOf("kono subarashii sekai ni syukufuku o"),
    "re zero" to listOf("re zero kara hajimeru isekai seikatsu"),
    "hsr" to listOf("honkai star rail"),
    "zzz" to listOf("zenless zone zero"),
    "wuwa" to listOf("wuthering waves"),
    "creampie" to listOf("nakadashi"),
    "oppai" to listOf("big breasts"),
    "seifuku" to listOf("schoolgirl uniform"),
    "sukumizu" to listOf("school swimsuit"),
    "megane" to listOf("glasses"),
    "fellatio" to listOf("blowjob"),
    "titjob" to listOf("paizuri"),
    "tights" to listOf("pantyhose"),
    "buruma" to listOf("bloomers"),
    "kitsune" to listOf("fox girl"),
    "nekomimi" to listOf("catgirl"),
    "vanilla" to listOf("sole female"),
    "en" to listOf("english"),
    "jp" to listOf("japanese"),
    "cn" to listOf("chinese"),
    "kr" to listOf("korean"),
    "oc" to listOf("original"),
    "shota" to listOf("shotacon"),
    "yuri" to listOf("yuri", "females only"),
    "yaoi" to listOf("yaoi", "males only"),
  )

  private val nhentaiAndEhentaiQueryAliases: Map<String, List<String>> = sharedQueryAliases + mapOf(
    "loli" to listOf("lolicon"),
  )

  private val hitomiQueryAliases: Map<String, List<String>> = sharedQueryAliases + mapOf(
    "lolicon" to listOf("loli"),
  )

  fun operatorsFor(bucket: TagTaxonomyBucket): List<SiteOperatorEntry> = when (bucket) {
    TagTaxonomyBucket.NHENTAI -> nhentaiOperators
    TagTaxonomyBucket.EHENTAI -> ehentaiOperators
    TagTaxonomyBucket.HITOMI -> hitomiOperators
  }

  fun queryAliasesFor(bucket: TagTaxonomyBucket): Map<String, List<String>> = when (bucket) {
    TagTaxonomyBucket.NHENTAI, TagTaxonomyBucket.EHENTAI -> nhentaiAndEhentaiQueryAliases
    TagTaxonomyBucket.HITOMI -> hitomiQueryAliases
  }
}
