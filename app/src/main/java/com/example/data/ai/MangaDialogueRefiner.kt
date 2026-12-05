package com.example.data.ai

import com.google.mlkit.nl.translate.TranslateLanguage

/**
 * Contract for refining raw OCR manga bubble text before translation and polishing translated
 * English output into natural, conversational manga dialogue.
 *
 * Currently backed by [OnDeviceMangaDialogueRefiner] (100% offline, no cloud dependency).
 */
interface NaturalDialogueRefiner {
  fun prepareSourceBubble(raw: String, sourceLangCode: String): PreparedBubble
  fun lookupColloquialShortcut(prepared: PreparedBubble, sourceLangCode: String): String?
  fun polishEnglishOutput(rawTranslated: String, prepared: PreparedBubble): String
}

data class PreparedBubble(
  val normalizedSource: String,
  val hasHeart: Boolean = false,
  val hasMusicNote: Boolean = false,
  val endsWithQuestion: Boolean = false,
  val endsWithExclamation: Boolean = false,
  val endsWithEllipsis: Boolean = false,
)

/**
 * Manga-aware linguistic pre- and post-processor designed specifically to overcome the literal,
 * formal limitations of small on-device NMT models on Japanese/Chinese/Korean comic dialogue.
 *
 * Key upgrades:
 * - Normalizes Japanese manga vowel elongations (e.g., "待ってぇぇ" -> "待って", "だめぇ" -> "だめ")
 *   and trailing glottal stops ("やめてっ！" -> "やめて！") that otherwise break NMT tokenizers.
 * - Preserves expressive manga symbols (♡, ♥, ♪) and emotional punctuation (!, ?, ...) across translation.
 * - Resolves common short colloquial manga interjections that literal NMT frequently mangles.
 * - Converts stiff textbook English into natural spoken contractions ("I do not" -> "I don't", etc.).
 */
class OnDeviceMangaDialogueRefiner : NaturalDialogueRefiner {

  companion object {
    private const val KANA_CLASS = """[\u3040-\u309F\u30A0-\u30FF]"""
    private val VERTICAL_BAR_BETWEEN_KANA = Regex("($KANA_CLASS)[|｜丨Il1一]($KANA_CLASS)")
    private val TRAILING_VERTICAL_BAR_AFTER_KANA = Regex("($KANA_CLASS)[|｜丨](?=[\\s!?！？。、…~〜]|$)")
    private val MULTI_ELLIPSIS = Regex("""([.。・･…]{2,})""")
    private val MULTI_PROLONG = Regex("""ー{2,}""")
    private val MULTI_WAVE = Regex("""[~〜～]{2,}""")

    // Vowel-matched small hiragana elongations used in manga dialogue (safe: never touches katakana digraphs)
    private val ELONGATED_A = Regex("""([あかさたなはまやらわがざだばぱゃ])ぁ+""")
    private val ELONGATED_I = Regex("""([いきしちにひみりぎじぢびぴ])ぃ+""")
    private val ELONGATED_U = Regex("""([うくすつぬふむゆるぐずづぶぷゅ])ぅ+""")
    private val ELONGATED_E = Regex("""([えけせてねへめれげぜでべぺ])ぇ+""")
    private val ELONGATED_O = Regex("""([おこそとのほもよろをごぞどぼぽょ])ぉ+""")
    private val REPEATED_SMALL_VOWEL = Regex("""[ぁぃぅぇぉ]{2,}""")
    // Trailing manga glottal stops (っ/ッ before punctuation or end of phrase, never mid-word gemination)
    private val TRAILING_GLOTTAL_STOP = Regex("""[っッ]+(?=[！？!?。、…〜~ー\s]|$)""")
    private val REPEATED_GLOTTAL_STOP = Regex("""[っッ]{2,}""")
    private val TRAILING_PROLONG_AFTER_HIRAGANA = Regex("""([\u3040-\u309F])ー+(?=[！？!?。、…〜~\s]|$)""")
    private val CJK_INNER_SPACES = Regex("""(?<=[\u3040-\u30FF\u4E00-\u9FFF])\s+(?=[\u3040-\u30FF\u4E00-\u9FFF])""")

    private val DUPLICATE_WORD_REGEX = Regex("""\b([A-Za-z]{2,})\s+\1\b""", RegexOption.IGNORE_CASE)
    private val SPACE_BEFORE_PUNCT = Regex("""\s+([,.;:!?])""")
    private val SENTENCE_START_REGEX = Regex("""([.!?]\s+)([a-z])""")

    // Spoken English contraction rules to turn formal NMT output into natural manga dialogue
    private val CONTRACTION_RULES: List<Pair<Regex, String>> = listOf(
      Regex("""\bI am\b""") to "I'm",
      Regex("""\bI have\b""") to "I've",
      Regex("""\bI will\b""") to "I'll",
      Regex("""\bI would\b""") to "I'd",
      Regex("""\b(you|You) are\b""") to "$1're",
      Regex("""\b(you|You) have\b""") to "$1've",
      Regex("""\b(you|You) will\b""") to "$1'll",
      Regex("""\b(you|You) would\b""") to "$1'd",
      Regex("""\b(we|We) are\b""") to "$1're",
      Regex("""\b(we|We) have\b""") to "$1've",
      Regex("""\b(we|We) will\b""") to "$1'll",
      Regex("""\b(they|They) are\b""") to "$1're",
      Regex("""\b(they|They) have\b""") to "$1've",
      Regex("""\b(they|They) will\b""") to "$1'll",
      Regex("""\b(he|He|she|She|it|It|that|That|there|There|what|What|who|Who|where|Where) is\b""") to "$1's",
      Regex("""\b(do|Do) not\b""") to "$1n't",
      Regex("""\b(does|Does) not\b""") to "$1n't",
      Regex("""\b(did|Did) not\b""") to "$1n't",
      Regex("""\b(is|Is) not\b""") to "$1n't",
      Regex("""\b(are|Are) not\b""") to "$1n't",
      Regex("""\b(was|Was) not\b""") to "$1n't",
      Regex("""\b(were|Were) not\b""") to "$1n't",
      Regex("""\b(have|Have) not\b""") to "$1n't",
      Regex("""\b(has|Has) not\b""") to "$1n't",
      Regex("""\b(had|Had) not\b""") to "$1n't",
      Regex("""\b(would|Would) not\b""") to "$1n't",
      Regex("""\b(could|Could) not\b""") to "$1n't",
      Regex("""\b(should|Should) not\b""") to "$1n't",
      Regex("""\b(will|Will) not\b""") to "won't",
      Regex("""\b(can|Can)not\b""") to "$1't",
      Regex("""\b(can|Can) not\b""") to "$1't",
      Regex("""\b(let|Let) us\b""") to "$1's",
    )

    // Short standalone Japanese manga phrases that literal NMT frequently mistranslates
    private val JAPANESE_SHORT_EXPRESSIONS: Map<String, Pair<String, String>> = mapOf(
      // key -> (neutral/default English, question-form English)
      "だめ" to ("No, don't" to "I shouldn't?"),
      "ダメ" to ("No, don't" to "I shouldn't?"),
      "だめよ" to ("No, don't" to "Isn't that bad?"),
      "ダメよ" to ("No, don't" to "Isn't that bad?"),
      "やめて" to ("Stop it" to "Stop?"),
      "やめてよ" to ("Hey, stop it" to "Stop?"),
      "やだ" to ("No way" to "No?"),
      "いやだ" to ("No, I don't want to" to "No?"),
      "イヤだ" to ("No, I don't want to" to "No?"),
      "いや" to ("No" to "No?"),
      "うそ" to ("No way" to "No way?"),
      "ウソ" to ("No way" to "No way?"),
      "嘘" to ("No way" to "No way?"),
      "うそでしょ" to ("You've got to be kidding" to "Are you kidding me?"),
      "嘘でしょ" to ("You've got to be kidding" to "Are you kidding me?"),
      "まじ" to ("Seriously" to "Seriously?"),
      "マジ" to ("Seriously" to "Seriously?"),
      "まじで" to ("For real" to "For real?"),
      "マジで" to ("For real" to "For real?"),
      "やばい" to ("This is bad" to "Is this bad?"),
      "ヤバい" to ("This is bad" to "Is this bad?"),
      "ヤバイ" to ("This is bad" to "Is this bad?"),
      "ちょっと" to ("Hey, wait" to "Wait a sec?"),
      "ちょっと待って" to ("Wait a second" to "Wait a second?"),
      "ちょっとまって" to ("Wait a second" to "Wait a second?"),
      "待って" to ("Wait" to "Wait?"),
      "まって" to ("Wait" to "Wait?"),
      "え" to ("Huh" to "Huh?"),
      "ええ" to ("Wha—" to "Huh?"),
      "は" to ("Hah" to "Huh?"),
      "はあ" to ("Hah" to "Huh?"),
      "あ" to ("Ah" to "Ah?"),
      "ああ" to ("Ahh" to "Ah?"),
      "ん" to ("Mmh" to "Mmh?"),
      "んん" to ("Mmh" to "Mmh?"),
      "く" to ("Ugh" to "Ugh?"),
      "ぐ" to ("Ugh" to "Ugh?"),
      "バカ" to ("Idiot" to "Are you crazy?"),
      "ばか" to ("Idiot" to "Are you crazy?"),
      "馬鹿" to ("Idiot" to "Are you crazy?"),
      "変態" to ("Pervert" to "Pervert?"),
      "へんたい" to ("Pervert" to "Pervert?"),
      "すごい" to ("Incredible" to "Really?"),
      "すっごい" to ("So incredible" to "Really?"),
      "スゴい" to ("Incredible" to "Really?"),
      "気持ちいい" to ("That feels so good" to "Does it feel good?"),
      "きもちいい" to ("That feels so good" to "Does it feel good?"),
      "気持ちい" to ("That feels so good" to "Does it feel good?"),
      "お願い" to ("Please" to "Please?"),
      "おねがい" to ("Please" to "Please?"),
      "ごめん" to ("I'm sorry" to "Sorry?"),
      "ごめんなさい" to ("I'm really sorry" to "Sorry?"),
      "ありがとう" to ("Thank you" to "Thanks?"),
      "大丈夫" to ("It's okay" to "Are you okay?"),
      "だいじょうぶ" to ("It's okay" to "Are you okay?"),
      "本当" to ("Really" to "Really?"),
      "ほんと" to ("Really" to "Really?"),
      "ほんとう" to ("Really" to "Really?"),
      "なに" to ("What" to "What is it?"),
      "何" to ("What" to "What is it?"),
      "なによ" to ("What's your deal" to "What do you want?"),
      "どうして" to ("Why" to "Why?"),
      "なんで" to ("Why" to "Why?"),
      "誰" to ("Who" to "Who's there?"),
      "だれ" to ("Who" to "Who's there?"),
      "先輩" to ("Senpai" to "Senpai?"),
      "せんぱい" to ("Senpai" to "Senpai?"),
      "好き" to ("I love you" to "Do you like it?"),
      "すき" to ("I love you" to "Do you like it?"),
      "大好き" to ("I love you so much" to "Love it?"),
    )
  }

  override fun prepareSourceBubble(raw: String, sourceLangCode: String): PreparedBubble {
    val hasHeart = raw.contains('♡') || raw.contains('♥') || raw.contains('❤')
    val hasMusicNote = raw.contains('♪') || raw.contains('♫')

    var text = raw.trim()
      .replace('\u3000', ' ')
      .replace("『", "「")
      .replace("』", "」")
      .replace("♡", "")
      .replace("♥", "")
      .replace("❤", "")
      .replace("♪", "")
      .replace("♫", "")
      .trim()

    val endsWithQuestion = text.endsWith("?") || text.endsWith("？") || text.endsWith("!?") || text.endsWith("！？")
    val endsWithExclamation = text.endsWith("!") || text.endsWith("！") || text.endsWith("?!") || text.endsWith("？！")
    val endsWithEllipsis = text.endsWith("…") || text.endsWith("...") || text.endsWith("・・・")

    if (sourceLangCode == TranslateLanguage.JAPANESE) {
      // Fix vertical elongation mark 'ー' frequently misread by OCR between kana
      text = VERTICAL_BAR_BETWEEN_KANA.replace(text, "$1ー$2")
      text = TRAILING_VERTICAL_BAR_AFTER_KANA.replace(text, "$1ー")

      // Normalize manga punctuation
      text = MULTI_ELLIPSIS.replace(text, "…")
      text = MULTI_PROLONG.replace(text, "ー")
      text = MULTI_WAVE.replace(text, "〜")
      text = text
        .replace("?!", "！？")
        .replace("!?", "！？")
        .replace("・・・", "…")
        .replace("・・", "…")
        .replace("。。", "。")
        .replace("、、", "、")
      text = CJK_INNER_SPACES.replace(text, "")

      // Normalize elongated manga hiragana vowels & trailing glottal stops so NMT recognizes root words
      text = ELONGATED_A.replace(text, "$1")
      text = ELONGATED_I.replace(text, "$1")
      text = ELONGATED_U.replace(text, "$1")
      text = ELONGATED_E.replace(text, "$1")
      text = ELONGATED_O.replace(text, "$1")
      text = REPEATED_SMALL_VOWEL.replace(text, "")
      text = REPEATED_GLOTTAL_STOP.replace(text, "っ")
      text = TRAILING_GLOTTAL_STOP.replace(text, "")
      text = TRAILING_PROLONG_AFTER_HIRAGANA.replace(text, "$1")
    } else if (sourceLangCode == TranslateLanguage.CHINESE) {
      text = MULTI_ELLIPSIS.replace(text, "…")
      text = CJK_INNER_SPACES.replace(text, "")
    }

    return PreparedBubble(
      normalizedSource = text.replace(Regex("""\s+"""), " ").trim(),
      hasHeart = hasHeart,
      hasMusicNote = hasMusicNote,
      endsWithQuestion = endsWithQuestion,
      endsWithExclamation = endsWithExclamation,
      endsWithEllipsis = endsWithEllipsis,
    )
  }

  override fun lookupColloquialShortcut(prepared: PreparedBubble, sourceLangCode: String): String? {
    if (sourceLangCode != TranslateLanguage.JAPANESE) return null
    val core = prepared.normalizedSource
      .trim(' ', '。', '、', '！', '？', '!', '?', '…', '.', '〜', '~', 'ー', '「', '」')
    val match = JAPANESE_SHORT_EXPRESSIONS[core] ?: return null
    val base = if (prepared.endsWithQuestion && !prepared.endsWithExclamation) match.second else match.first
    return applyTrailingTone(base, prepared)
  }

  override fun polishEnglishOutput(rawTranslated: String, prepared: PreparedBubble): String {
    var text = rawTranslated.trim()
      .replace("「", "\"")
      .replace("」", "\"")
      .replace("『", "\"")
      .replace("』", "\"")
      .replace("。", ".")
      .replace("、", ", ")
      .replace("！", "!")
      .replace("？", "?")
      .replace("〜", "~")
      .replace("～", "~")
      .replace("…", "...")
      .replace(Regex("""\.{4,}"""), "...")
      .replace(Regex("""\.\s+\.\s+\."""), "...")
      .replace(Regex("""!\s+\?"""), "!?")
      .replace(Regex("""\?\s+!"""), "?!")

    text = SPACE_BEFORE_PUNCT.replace(text, "$1")
    text = DUPLICATE_WORD_REGEX.replace(text, "$1")

    // Convert stiff formal NMT phrasing into natural spoken contractions
    for ((pattern, replacement) in CONTRACTION_RULES) {
      text = pattern.replace(text, replacement)
    }
    // Fix lowercase "won't" capitalization if it began a sentence with "Will not"
    if (rawTranslated.startsWith("Will not", ignoreCase = false) && text.startsWith("won't")) {
      text = "Won't" + text.removePrefix("won't")
    }

    // Smooth a few frequent overly-literal Japanese->English manga phrasing quirks
    text = text
      .replace(Regex("""^It's no good([!.]*)$""", RegexOption.IGNORE_CASE), "No, don't$1")
      .replace(Regex("""^Please stop it([!.]*)$""", RegexOption.IGNORE_CASE), "Please, stop$1")
      .replace(Regex("""^A little([!.]*)$""", RegexOption.IGNORE_CASE), "Hold on$1")

    text = text.replace(Regex("""\s+"""), " ").trim()

    // Remove lone unbalanced quotation marks from OCR fragments
    if (text.count { it == '"' } == 1) {
      text = text.replace("\"", "").trim()
    }

    // Capitalize first letter and sentence starts
    if (text.isNotEmpty() && text[0].isLowerCase()) {
      text = text[0].uppercaseChar() + text.substring(1)
    }
    text = SENTENCE_START_REGEX.replace(text) { match ->
      match.groupValues[1] + match.groupValues[2].uppercase()
    }

    return applyTrailingTone(text, prepared)
  }

  private fun applyTrailingTone(text: String, prepared: PreparedBubble): String {
    var result = text.trim()
    if (result.isEmpty()) return result

    val hasTerminal = result.endsWith("!") || result.endsWith("?") || result.endsWith("...")
    if (!hasTerminal) {
      result = result.trimEnd('.')
      result += when {
        prepared.endsWithQuestion && prepared.endsWithExclamation -> "!?"
        prepared.endsWithQuestion -> "?"
        prepared.endsWithExclamation -> "!"
        prepared.endsWithEllipsis -> "..."
        else -> ""
      }
    }

    if (prepared.hasHeart && !result.contains('♡') && !result.contains('♥')) {
      result = "$result ♡"
    } else if (prepared.hasMusicNote && !result.contains('♪')) {
      result = "$result ♪"
    }

    return result
  }
}
