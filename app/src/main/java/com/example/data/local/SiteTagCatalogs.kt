package com.example.data.local

import com.example.model.TagTaxonomyBucket
import com.example.model.TagType

internal data class SiteTagEntry(
  val name: String,
  val namespaceKey: String,
  val type: TagType,
  val definition: String,
  val aliases: List<String> = emptyList(),
  val popularity: Int = 60,
  val isOperator: Boolean = false,
  val insertTemplate: String? = null,
)

/**
 * Strictly isolated per-website seed tag dictionaries with definitions & aliases.
 * These provide instant definitions and offline coverage for hundreds of core tags in each
 * site's authentic namespace taxonomy, while full-catalog remote sync + live on-type site search
 * index 100% of every remaining tag, artist, parody/series, character, group, and global count.
 */
internal object SiteTagCatalogs {

  private fun nhTag(name: String, def: String, aliases: List<String> = emptyList(), pop: Int = 80) =
    SiteTagEntry(name = name, namespaceKey = "tag", type = TagType.TAG, definition = def, aliases = aliases, popularity = pop)

  private fun ehNs(ns: String, raw: String, type: TagType, def: String, aliases: List<String> = emptyList(), pop: Int = 80): SiteTagEntry {
    val storedName = if (ns in setOf("female", "male", "mixed", "other", "location", "cosplayer", "reclass", "temp")) "$ns:$raw" else raw
    return SiteTagEntry(name = storedName, namespaceKey = ns, type = type, definition = def, aliases = aliases, popularity = pop)
  }

  private fun hitomiNs(ns: String, raw: String, type: TagType, def: String, aliases: List<String> = emptyList(), pop: Int = 80): SiteTagEntry {
    val storedName = if (ns == "female" || ns == "male") "$ns:$raw" else raw
    return SiteTagEntry(name = storedName, namespaceKey = ns, type = type, definition = def, aliases = aliases, popularity = pop)
  }

  private val popularFranchises: List<Triple<String, String, List<String>>> = listOf(
    Triple("original", "Original characters and setting not based on any existing franchise.", listOf("oc", "orig")),
    Triple("blue archive", "Works featuring characters from the mobile RPG Blue Archive.", listOf("ba", "kivotos")),
    Triple("genshin impact", "Works featuring characters from HoYoverse's Genshin Impact.", listOf("genshin", "teyvat")),
    Triple("fate grand order", "Works based on Type-Moon's Fate/Grand Order.", listOf("fgo", "fate")),
    Triple("touhou project", "Fanworks set in ZUN's Touhou Project universe.", listOf("touhou", "2hu")),
    Triple("azur lane", "Works featuring shipgirls from Azur Lane.", listOf("al")),
    Triple("kantai collection", "Works featuring fleet girls from Kantai Collection.", listOf("kancolle")),
    Triple("honkai star rail", "Works featuring characters from Honkai: Star Rail.", listOf("hsr", "star rail")),
    Triple("zenless zone zero", "Works based on Zenless Zone Zero.", listOf("zzz")),
    Triple("goddess of victory nikke", "Works based on Goddess of Victory: NIKKE.", listOf("nikke", "goddess of victory")),
    Triple("hololive", "Fanworks inspired by Hololive VTuber talents.", listOf("vtuber", "holo")),
    Triple("arknights", "Works based on Hypergryph's Arknights.", listOf("ak")),
    Triple("pokemon", "Works set in the Pokémon franchise.", listOf("pkmn", "poke")),
    Triple("chainsaw man", "Works based on Tatsuki Fujimoto's Chainsaw Man.", listOf("csm")),
    Triple("one piece", "Works based on Eiichiro Oda's One Piece.", listOf("op")),
    Triple("naruto", "Works based on Masashi Kishimoto's Naruto.", listOf("boruto")),
    Triple("bleach", "Works based on Tite Kubo's Bleach.", emptyList()),
    Triple("neon genesis evangelion", "Works based on Neon Genesis Evangelion.", listOf("evangelion", "eva", "nge")),
    Triple("persona 5", "Works based on Atlus's Persona 5.", listOf("p5")),
    Triple("granblue fantasy", "Works based on Cygames's Granblue Fantasy.", listOf("gbf")),
    Triple("sousou no frieren", "Works based on Frieren: Beyond Journey's End.", listOf("frieren")),
    Triple("boku no hero academia", "Works based on Boku no Hero Academia.", listOf("my hero academia", "mha", "bnha")),
    Triple("kimetsu no yaiba", "Works based on Kimetsu no Yaiba.", listOf("demon slayer", "kny", "kimetsu")),
    Triple("spy x family", "Works based on Spy × Family.", listOf("sxf")),
    Triple("final fantasy vii", "Works featuring characters from Final Fantasy VII.", listOf("ff7", "ffvii")),
    Triple("nier automata", "Works based on NieR:Automata.", listOf("nier", "2b")),
    Triple("uma musume pretty derby", "Works based on Uma Musume Pretty Derby.", listOf("umamusume", "uma musume")),
    Triple("wuthering waves", "Works based on Wuthering Waves.", listOf("wuwa")),
    Triple("bocchi the rock", "Works based on Bocchi the Rock!.", listOf("btr")),
    Triple("jujutsu kaisen", "Works based on Jujutsu Kaisen.", listOf("jjk")),
    Triple("street fighter", "Works based on Capcom's Street Fighter.", listOf("sf")),
    Triple("dragon ball", "Works based on Dragon Ball.", listOf("dbz")),
    Triple("idolmaster cinderella girls", "Works based on The iDOLM@STER Cinderella Girls.", listOf("imas", "cgss")),
    Triple("princess connect", "Works based on Princess Connect! Re:Dive.", listOf("priconne")),
    Triple("re zero kara hajimeru isekai seikatsu", "Works based on Re:Zero.", listOf("re zero", "rezero")),
    Triple("kono subarashii sekai ni syukufuku o", "Works based on KonoSuba.", listOf("konosuba")),
    Triple("love live", "Works based on the Love Live! idol franchise.", listOf("ll")),
    Triple("sword art online", "Works based on Sword Art Online.", listOf("sao")),
    Triple("overwatch", "Works based on Blizzard's Overwatch.", listOf("ow")),
    Triple("league of legends", "Works based on Riot Games's League of Legends.", listOf("lol")),
    Triple("fire emblem", "Works based on Nintendo's Fire Emblem series.", listOf("fe", "feh")),
  )

  private val genderedFemaleConcepts: List<Triple<String, String, List<String>>> = listOf(
    Triple("big breasts", "Prominently large bust proportions.", listOf("oppai", "busty", "boobs")),
    Triple("sole female", "Features only one central female character throughout the work.", listOf("1f", "vanilla", "single female")),
    Triple("stockings", "Thigh-high socks or garter stockings.", listOf("thigh highs", "zettai ryouiki")),
    Triple("schoolgirl uniform", "Japanese sailor uniform or blazer school attire.", listOf("seifuku", "uniform")),
    Triple("nakadashi", "Internal climax / creampie finish.", listOf("creampie")),
    Triple("blowjob", "Oral stimulation performed on a male partner (fellatio).", listOf("oral", "fellatio", "bj")),
    Triple("paizuri", "Stimulation between the breasts (titjob).", listOf("titjob", "boobjob")),
    Triple("anal", "Focuses on anal intimacy or penetration.", listOf("backdoor")),
    Triple("ahegao", "Exaggerated ecstatic facial expression with rolled eyes.", listOf("o-face")),
    Triple("defloration", "A character's first intimate experience.", listOf("virgin", "first time")),
    Triple("glasses", "Female character wearing eyeglasses (megane).", listOf("megane")),
    Triple("dark skin", "Naturally tanned, brown, or deep-toned complexion.", listOf("tan", "tanned")),
    Triple("milf", "Mature adult woman, often a mother figure.", listOf("mature", "ara ara")),
    Triple("gyaru", "Japanese gal fashion with bleached hair, bold makeup, or tan.", listOf("gal", "kogal")),
    Triple("pantyhose", "Full-length sheer or opaque tights.", listOf("tights", "nylon")),
    Triple("bikini", "Two-piece swimwear.", listOf("swimwear")),
    Triple("micro bikini", "Minimal string bikini swimwear.", listOf("slingshot")),
    Triple("swimsuit", "Bikini, one-piece, or athletic swimwear.", listOf("beach", "pool")),
    Triple("school swimsuit", "Classic navy-blue Japanese one-piece swimsuit (sukumizu).", listOf("sukumizu")),
    Triple("maid", "Classic frilly maid dress and apron costume.", listOf("meido")),
    Triple("bunny girl", "Rabbit ears headband with leotard, cuffs, and bowtie.", listOf("rabbit")),
    Triple("lingerie", "Lace, sheer, or decorative undergarments.", listOf("underwear", "bra")),
    Triple("fishnets", "Diamond-pattern net stockings or bodysuits.", listOf("net stockings")),
    Triple("garter belt", "Waistband straps holding up thigh-high stockings.", listOf("garters")),
    Triple("knee socks", "Socks rising up to the knee.", listOf("socks")),
    Triple("loose socks", "Baggy scrunched Japanese gyaru school socks.", listOf("gyaru socks")),
    Triple("bloomers", "Classic Japanese PE gym shorts (buruma).", listOf("buruma")),
    Triple("gym uniform", "School athletic jersey, tracksuit, or PE shorts.", listOf("tracksuit")),
    Triple("elf", "Pointed-eared fantasy humanoid.", listOf("pointy ears")),
    Triple("dark elf", "Dark-skinned fantasy elf archetype.", listOf("drow")),
    Triple("catgirl", "Character with feline ears and tail (nekomimi).", listOf("neko", "nekomimi")),
    Triple("fox girl", "Character with fox ears and fluffy tail (kitsune).", listOf("kitsune")),
    Triple("wolf girl", "Character with lupine ears and tail.", listOf("ookami")),
    Triple("dog girl", "Character with puppy ears and tail (inumimi).", listOf("inumimi")),
    Triple("cowgirl", "Bovine-eared character or cow-print aesthetic.", listOf("holstein")),
    Triple("dragon girl", "Reptilian horns, wings, or scaled tail character.", listOf("dragon")),
    Triple("kemonomimi", "Human character with animal ears and/or tail traits.", listOf("animal ears")),
    Triple("demon girl", "Horned, winged, or tailed infernal character.", listOf("horns", "demon")),
    Triple("succubus", "Seductive dream demon with wings and spade tail.", listOf("demon girl")),
    Triple("oni", "Japanese horned ogre/demon folklore character.", listOf("ogre")),
    Triple("angel", "Celestial winged character with halo.", listOf("halo")),
    Triple("vampire", "Fanged nocturnal immortal character.", listOf("fangs")),
    Triple("witch", "Spellcaster with pointed hat, staff, or potions.", listOf("mage")),
    Triple("magical girl", "Transforming heroine with frilly costume.", listOf("mahou shoujo")),
    Triple("knight", "Armored warrior or paladin character.", listOf("armor")),
    Triple("princess", "Royal noblewoman or heir to a fantasy kingdom.", listOf("royalty")),
    Triple("kunoichi", "Female ninja warrior in shinobi attire.", listOf("ninja")),
    Triple("slime", "Gelatinous translucent monster or slime girl.", listOf("slime girl")),
    Triple("ghost", "Spectral spirit or haunted supernatural entity.", listOf("phantom")),
    Triple("alien", "Extraterrestrial visitor or sci-fi species.", emptyList()),
    Triple("robot", "Android, cyborg, or mechanical character.", listOf("android")),
    Triple("futanari", "Female-presenting character with both anatomies.", listOf("futa", "dickgirl")),
    Triple("sole dickgirl", "Features a single futanari character.", listOf("futa")),
    Triple("small breasts", "Petite or flat-chested female physique.", listOf("flat", "petite")),
    Triple("huge breasts", "Extremely oversized bust proportions.", listOf("hyper breasts")),
    Triple("big ass", "Curvy, wide hips and prominent backside.", listOf("thick", "thicc", "curvy")),
    Triple("bbw", "Plump, chubby, or plus-size curvy female physique.", listOf("chubby", "plump")),
    Triple("muscle", "Toned, athletic, or muscular physique with visible abs.", listOf("abs", "fit")),
    Triple("tall girl", "Noticeably tall female character.", listOf("amazon", "height difference")),
    Triple("lactation", "Breast milk production and nursing themes.", listOf("milk")),
    Triple("pregnant", "Expectant mother theme.", listOf("maternity")),
    Triple("impregnation", "Conception or pregnancy theme.", listOf("breeding")),
    Triple("stomach deformation", "Exaggerated bulge visible on the abdomen.", listOf("belly bulge")),
    Triple("x-ray", "Translucent cross-section art showing internal view.", listOf("xray", "cross section")),
    Triple("bdsm", "Bondage, discipline, dominance, and submission dynamics.", listOf("sm")),
    Triple("bondage", "Ropes, shibari, cuffs, or restraint themes.", listOf("shibari", "restraint")),
    Triple("blindfold", "Fabric covering the eyes.", emptyList()),
    Triple("leash", "Attached to a collar for petplay or dominance themes.", listOf("petplay")),
    Triple("gag", "Ball gag, tape, or cloth gag preventing speech.", listOf("ballgag")),
    Triple("spanking", "Playful or disciplinary swatting.", emptyList()),
    Triple("tickling", "Playful or restrained tickle teasing.", emptyList()),
    Triple("orgasm denial", "Teasing or edging while preventing climax.", listOf("edging")),
    Triple("femdom", "Female character takes the dominant or assertive role.", listOf("dominant")),
    Triple("mind control", "Hypnosis, magic, or psychic influence.", listOf("hypnosis", "brainwash")),
    Triple("mind break", "Overwhelming mental breakdown or loss of willpower.", listOf("broken")),
    Triple("exhibitionism", "Exposed or intimate in public places.", listOf("public")),
    Triple("prostitution", "Paid escort, brothel, or compensated dating storyline.", listOf("enjo kosai")),
    Triple("cheating", "Infidelity or secret affair outside a relationship.", listOf("affair")),
    Triple("sleeping", "Occurs while a character is asleep.", listOf("sleep")),
    Triple("drunk", "Characters are intoxicated with alcohol.", listOf("alcohol")),
    Triple("drugs", "Aphrodisiacs, potions, or mind-altering substances.", listOf("aphrodisiac")),
    Triple("humiliation", "Embarrassment, teasing, or degradation themes.", listOf("shame")),
    Triple("chikan", "Groping or molestation set on crowded transit.", listOf("groping")),
    Triple("squirting", "Intense female climax spray.", listOf("shiofuki")),
    Triple("masturbation", "Solo self-pleasure scene.", listOf("solo")),
    Triple("cunnilingus", "Oral stimulation performed on a female partner.", listOf("oral")),
    Triple("fingering", "Manual stimulation using fingers.", emptyList()),
    Triple("handjob", "Manual stimulation using hands.", listOf("hj")),
    Triple("footjob", "Stimulation or teasing using feet.", listOf("feet", "fj")),
    Triple("foot licking", "Kissing or licking a partner's feet.", listOf("foot worship")),
    Triple("thighjob", "Stimulation pressed between the thighs (sumata).", listOf("sumata")),
    Triple("assjob", "Stimulation pressed between the buttocks.", listOf("buttjob")),
    Triple("rimjob", "Oral stimulation of the rear (anilingus).", listOf("anilingus")),
    Triple("deepthroat", "Deep oral stimulation reaching the throat.", listOf("throat")),
    Triple("double penetration", "Simultaneous dual penetration (DP).", listOf("dp")),
    Triple("bukkake", "Covered in climax from one or multiple partners.", listOf("facial")),
    Triple("gokkun", "Swallowing fluid after oral climax.", listOf("swallow")),
    Triple("vibrator", "Vibrating massagers or remote eggs.", listOf("rotor", "vibe")),
    Triple("dildo", "Features dildos or strap-on toys.", listOf("strapon")),
    Triple("condom", "Explicitly depicts using protection / condoms.", listOf("safe")),
    Triple("kimono", "Traditional Japanese kimono or summer yukata.", listOf("yukata")),
    Triple("miko", "Traditional red-and-white Japanese shrine maiden outfit.", listOf("shrine maiden")),
    Triple("nun", "Religious habit and veil attire.", listOf("church")),
    Triple("nurse", "Medical clinic uniform and cap.", listOf("hospital")),
    Triple("teacher", "Female educator, professor, or private tutor.", listOf("sensei")),
    Triple("office lady", "Japanese corporate business suit and pencil skirt.", listOf("ol", "secretary")),
    Triple("policewoman", "Law enforcement officer uniform and cap.", listOf("police")),
    Triple("military", "Armed forces, commander, or tactical uniform.", listOf("soldier")),
    Triple("cosplay", "Character dressing up in costume roleplay.", listOf("costume")),
    Triple("chinese dress", "Traditional Chinese slit dress (qipao).", listOf("cheongsam", "qipao", "china dress")),
    Triple("gothic lolita", "Victorian-inspired dark frilly dress fashion.", listOf("goth")),
    Triple("high heels", "Stiletto or platform heeled footwear.", listOf("heels")),
    Triple("gloves", "Opera gloves, fingerless gloves, or leather gloves.", emptyList()),
    Triple("apron", "Kitchen or domestic apron outfit.", listOf("naked apron")),
    Triple("corset", "Laced waist-cinching Victorian or lingerie garment.", emptyList()),
    Triple("leotard", "Skin-tight gymnastic or dance bodysuit.", emptyList()),
    Triple("bodysuit", "Full-body form-fitting plugsuit or spandex suit.", listOf("plugsuit")),
    Triple("latex", "Glossy tight-fitting rubber or shiny outfits.", listOf("shiny")),
    Triple("ponytail", "Hair tied back in a ponytail.", emptyList()),
    Triple("twintails", "Hair styled into symmetrical twin pigtails.", listOf("pigtails")),
    Triple("very long hair", "Waist-length or flowing long hair.", listOf("long hair")),
    Triple("braid", "Hair woven into single or twin braids.", listOf("braided")),
    Triple("pubic hair", "Natural unshaved body hair depicted.", listOf("hairy")),
    Triple("sweating", "Highlighted perspiration from heat or intensity.", listOf("sweat")),
    Triple("piercing", "Body, ear, tongue, or navel piercings.", emptyList()),
    Triple("tattoo", "Decorative ink or body markings.", listOf("ink")),
    Triple("tanlines", "Paler skin patterns left by swimwear.", listOf("tan lines")),
    Triple("heart-shaped pupils", "Heart symbols in eyes indicating infatuation.", listOf("heart eyes")),
    Triple("tomboy", "Energetic, boyish, or athletic female character.", listOf("boyish")),
    Triple("housewife", "Married homemaker character archetype (hitozuma).", listOf("hitozuma")),
    Triple("widow", "Woman whose spouse has passed away.", emptyList()),
    Triple("mother", "Mother character role (okaasan).", listOf("mom")),
    Triple("sister", "Older or younger sister character role (imouto / onee-chan).", listOf("imouto", "onee-chan")),
    Triple("aunt", "Aunt character role.", emptyList()),
    Triple("cousin", "Cousin character role.", emptyList()),
    Triple("armpits", "Highlights exposed underarms.", listOf("armpit")),
    Triple("armpit licking", "Licking or kissing a partner's underarms.", listOf("armpit")),
    Triple("netorare", "Partner is stolen away or unfaithful.", listOf("ntr")),
    Triple("netori", "Protagonist steals another person's partner.", listOf("reverse ntr")),
    Triple("kissing", "Prominent romantic lip-locking or deep kisses.", listOf("kiss")),
    Triple("collar", "Neck choker or pet collar accessory.", listOf("choker")),
    Triple("sex toys", "Uses vibrators, dildos, or adult toys.", listOf("toys")),
    Triple("blackmail", "Coercion using secrets or photos.", listOf("extortion")),
    Triple("rape", "Non-consensual encounter depicted in the story.", listOf("noncon")),
    Triple("tentacles", "Supernatural monsters or plants with tendrils.", listOf("tentacle")),
    Triple("monster girl", "Non-human fantasy species (slime, lamia, harpy…).", listOf("demihuman")),
    Triple("guro", "Extreme graphic horror, injury, or gore theme.", listOf("gore", "grotesque")),
    Triple("ryona", "Depictions of physical violence or harsh abuse.", listOf("abuse", "violence")),
    Triple("scat", "Scatological / fecal fetish theme.", listOf("coprophagia")),
    Triple("snuff", "Fatal violence or death theme.", listOf("death")),
    Triple("vore", "Fantasy theme of swallowing or consuming characters.", listOf("vorarephilia")),
    Triple("unbirth", "Fantasy reverse-birth absorption theme.", emptyList()),
    Triple("amputee", "Character missing one or more limbs.", listOf("limbless")),
    Triple("necrophilia", "Dark horror theme involving corpses.", listOf("corpse")),
    Triple("torture", "Extreme pain, interrogation, or torment theme.", emptyList()),
    Triple("urination", "Urination or watersports fetish theme.", listOf("watersports", "pee", "omorashi")),
    Triple("enema", "Enema insertion or cleansing theme.", emptyList()),
    Triple("fisting", "Full-hand insertion fetish theme.", emptyList()),
    Triple("inflation", "Exaggerated abdominal swelling or inflation theme.", listOf("belly inflation")),
    Triple("birth", "Childbirth or delivery scene.", listOf("childbirth")),
    Triple("parasite", "Parasitic organisms or symbiotic infection theme.", emptyList()),
    Triple("insect", "Insects, bugs, or arachnid creature theme.", listOf("bugs")),
    Triple("eggs", "Oviposition or egg-laying fantasy theme.", listOf("oviposition")),
    Triple("cervix penetration", "Anatomically exaggerated deep internal penetration.", listOf("womb penetration")),
    Triple("all the way through", "Exaggerated full-torso internal penetration trope.", listOf("atwt")),
    Triple("prolapse", "Extreme anatomical prolapse fetish theme.", emptyList()),
    Triple("gaping", "Visibly stretched or open anatomical depiction.", listOf("gape")),
    Triple("asphyxiation", "Choking, strangulation, or breath-play theme.", listOf("choking", "strangling")),
    Triple("slavery", "Captive servitude or ownership dynamic.", listOf("slave")),
    Triple("whip", "Flogging or whipping BDSM implement.", listOf("whipping")),
    Triple("petrification", "Turned to stone or statue transformation theme.", listOf("statue")),
    Triple("urethra insertion", "Sounding or urethral penetration fetish.", listOf("sounding")),
    Triple("nipple fuck", "Exaggerated nipple penetration fantasy trope.", listOf("nipple penetration")),
    Triple("diaper", "Diaper wear or infantilism fetish theme.", listOf("abdl")),
    Triple("vomit", "Emetophilia or vomiting depiction.", listOf("puke")),
    Triple("chloroform", "Sedation or incapacitation using chloroform.", listOf("drugged")),
    Triple("unconscious", "Character is knocked out or unresponsive.", listOf("passed out")),
    Triple("triple penetration", "Simultaneous three-way penetration.", listOf("tp")),
    Triple("body modification", "Extreme piercing, scarring, or surgical alteration.", listOf("bodymod")),
    Triple("electric shocks", "Electro-stimulation BDSM play.", listOf("electro")),
    Triple("cannibalism", "Dark horror flesh-eating theme.", emptyList()),
    Triple("pegging", "Strap-on penetration performed by a female partner.", listOf("strap-on")),
    Triple("dickgirl on male", "Futanari character paired with a male partner.", listOf("futa on male")),
    Triple("dickgirl on dickgirl", "Two futanari characters together.", listOf("futa on futa")),
    Triple("shemale", "Transgender feminine character with male anatomy.", emptyList()),
    Triple("daughter", "Daughter family role archetype.", emptyList()),
    Triple("grandmother", "Elderly grandmother character role.", emptyList()),
    Triple("breast expansion", "Fantasy rapid bust growth transformation.", listOf("be", "growth")),
    Triple("ass expansion", "Fantasy rapid hip or backside growth.", emptyList()),
    Triple("giantess", "Colossal oversized female character.", listOf("macro", "size difference")),
    Triple("human pet", "Petplay conditioning and collar/kennel dynamic.", listOf("petplay")),
    Triple("stuck in wall", "Character trapped in a wall or tight barrier.", listOf("wall", "stuck")),
    Triple("glory hole", "Anonymous partition aperture trope.", listOf("gloryhole")),
    Triple("living clothes", "Sentient garments or symbiote outfits.", emptyList()),
    Triple("pillory", "Wooden stocks restraining head and hands.", listOf("stocks")),
    Triple("wooden horse", "Historical BDSM straddle restraint device.", emptyList()),
    Triple("crotch tattoo", "Decorative tattoo or sigil on the lower abdomen.", listOf("womb tattoo", "inmon")),
    Triple("milking", "Lactation or milking machine fantasy theme.", listOf("breast milking")),
    Triple("reverse rape", "Female aggressor initiating non-consensual encounter.", emptyList()),
    Triple("age progression", "Rapid aging transformation trope.", listOf("ap")),
    Triple("age regression", "De-aging transformation trope.", listOf("ar")),
    Triple("skin suit", "Body-suit disguise or bodyswap fantasy trope.", emptyList()),
    Triple("brain fuck", "Extreme surreal anatomical horror trope.", emptyList()),
    Triple("wax", "Hot candle wax BDSM sensory play.", listOf("wax play")),
    Triple("needle", "Needle-play or medical BDSM theme.", emptyList()),
    Triple("scar", "Visible scars or battle markings.", emptyList()),
    Triple("branding", "Hot-iron marking or ownership brand.", emptyList()),
  )

  private val genderedMaleConcepts: List<Triple<String, String, List<String>>> = listOf(
    Triple("sole male", "Features only one central male character throughout the work.", listOf("1m", "vanilla", "single male")),
    Triple("big penis", "Exaggeratedly large male proportions.", listOf("huge", "size difference")),
    Triple("dilf", "Attractive mature adult male or father figure.", listOf("mature male", "dad")),
    Triple("old man", "Elderly male character (ojisan).", listOf("ojisan", "elderly")),
    Triple("shotacon", "Young-looking male character.", listOf("shota", "boy")),
    Triple("tomgirl", "Feminine-looking male character (otokonoko / femboy).", listOf("femboy", "otokonoko")),
    Triple("crossdressing", "Male character wearing women's clothing.", listOf("josou")),
    Triple("muscle", "Muscular or athletic male physique.", listOf("abs", "bara")),
    Triple("dark skin", "Dark-skinned or tanned male character.", listOf("tan")),
    Triple("glasses", "Male character wearing eyeglasses.", listOf("megane")),
    Triple("tall man", "Very tall male character creating size contrast.", listOf("height difference")),
    Triple("anal", "Male character receiving anal penetration.", listOf("pegging")),
    Triple("blowjob", "Male character performing oral stimulation.", listOf("oral")),
    Triple("bondage", "Restrained male character.", listOf("restraint")),
    Triple("collar", "Male character wearing a collar or leash.", listOf("petplay")),
    Triple("chastity belt", "Male chastity or denial device.", listOf("denial")),
    Triple("orc", "Fantasy orc warrior male character.", listOf("monster")),
    Triple("goblin", "Fantasy goblin monster male character.", listOf("monster")),
    Triple("teacher", "Male teacher or instructor character.", listOf("sensei")),
    Triple("femdom", "Male character in a submissive role to a dominant woman.", listOf("submissive")),
    Triple("bald", "Bald male character.", emptyList()),
    Triple("bbm", "Heavy-set male character.", listOf("fat man", "chubby male")),
    Triple("cbt", "Male BDSM genital discipline or torture theme.", listOf("ballbusting")),
    Triple("pegging", "Male character receiving strap-on penetration.", listOf("strap-on")),
    Triple("netorase", "Consensual partner-sharing or cuckolding theme.", listOf("cuckold")),
    Triple("cuckold", "Partner watches or consents to infidelity.", listOf("netorase")),
    Triple("josou seme", "Crossdressing male in the assertive role.", listOf("femboy top")),
    Triple("father", "Father family role archetype.", listOf("dad")),
    Triple("brother", "Brother family role archetype.", listOf("onii-chan", "otouto")),
    Triple("son", "Son family role archetype.", emptyList()),
    Triple("uncle", "Uncle family role archetype.", listOf("ojisan")),
    Triple("grandfather", "Elderly grandfather character role.", emptyList()),
    Triple("guro", "Extreme graphic horror or gore involving male character.", listOf("gore")),
    Triple("ryona", "Physical violence or harsh abuse involving male character.", listOf("abuse")),
    Triple("scat", "Scatological fetish involving male character.", emptyList()),
    Triple("snuff", "Fatal horror violence involving male character.", emptyList()),
    Triple("vore", "Swallowing or consumption fantasy involving male character.", emptyList()),
    Triple("amputee", "Male character missing one or more limbs.", emptyList()),
    Triple("torture", "Extreme pain or torment involving male character.", emptyList()),
    Triple("urination", "Urination or watersports involving male character.", listOf("watersports")),
    Triple("enema", "Enema theme involving male character.", emptyList()),
    Triple("fisting", "Fisting fetish involving male character.", emptyList()),
    Triple("inflation", "Inflation fetish involving male character.", emptyList()),
    Triple("asphyxiation", "Choking or breath-play involving male character.", listOf("choking")),
    Triple("slavery", "Captive servitude involving male character.", listOf("slave")),
    Triple("urethra insertion", "Sounding fetish involving male character.", listOf("sounding")),
    Triple("diaper", "Diaper fetish involving male character.", emptyList()),
    Triple("smegma", "Unwashed anatomical fetish detail.", emptyList()),
    Triple("rape", "Non-consensual encounter involving male character.", listOf("noncon")),
    Triple("mind break", "Mental breakdown involving male character.", emptyList()),
    Triple("mind control", "Hypnosis or psychic control involving male character.", listOf("hypnosis")),
    Triple("drugs", "Aphrodisiacs or drugs involving male character.", emptyList()),
    Triple("monster", "Non-human monster or creature male character.", emptyList()),
    Triple("dog", "Canine animal theme.", emptyList()),
    Triple("horse", "Equine animal theme.", emptyList()),
    Triple("pig", "Porcine animal theme.", emptyList()),
    Triple("worm", "Worm or tentacle-like creature theme.", emptyList()),
    Triple("tentacles", "Tentacle monster involvement.", emptyList()),
    Triple("dick growth", "Fantasy rapid size enlargement trope.", listOf("hyper")),
    Triple("weight gain", "Body mass enlargement transformation.", emptyList()),
    Triple("shrinking", "Miniature or shrunken size fantasy.", listOf("micro")),
  )

  // ============================================================================================
  // 1. NHENTAI.NET — Flat ungendered tags + native nhentai namespaces & pages:>N operators
  // ============================================================================================
  val nhentaiEntries: List<SiteTagEntry> = buildList {
    add(SiteTagEntry("pages:>20", "op", TagType.TAG, "Only show nhentai galleries longer than 20 pages.", listOf("pages", "long", "min pages"), 98, true, "pages:>20"))
    add(SiteTagEntry("pages:<30", "op", TagType.TAG, "Only show shorter nhentai works under 30 pages.", listOf("pages", "short", "max pages"), 90, true, "pages:<30"))
    add(SiteTagEntry("artist:", "op", TagType.ARTIST, "Filter nhentai strictly by artist name (e.g. artist:alp).", listOf("author", "creator"), 95, true, "artist:"))
    add(SiteTagEntry("parody:", "op", TagType.PARODY, "Filter nhentai by franchise/parody (e.g. parody:original).", listOf("series", "franchise"), 94, true, "parody:"))
    add(SiteTagEntry("character:", "op", TagType.CHARACTER, "Filter nhentai by specific character name.", listOf("char", "chara"), 92, true, "character:"))
    add(SiteTagEntry("group:", "op", TagType.GROUP, "Filter nhentai by doujinshi circle / group.", listOf("circle", "studio"), 88, true, "group:"))
    add(SiteTagEntry("language:", "op", TagType.LANGUAGE, "Filter nhentai language (english, japanese, chinese, translated).", listOf("lang", "tl"), 96, true, "language:"))
    add(SiteTagEntry("category:", "op", TagType.CATEGORY, "Filter nhentai by category (doujinshi, manga, artistcg, gamecg, western, imageset, misc).", listOf("cat"), 93, true, "category:"))
    add(SiteTagEntry("uploaded:", "op", TagType.TAG, "Filter nhentai by upload recency (e.g. uploaded:7d).", listOf("recent", "date"), 87, true, "uploaded:7d"))
    add(SiteTagEntry("-tag:", "op", TagType.TAG, "Exclude a specific nhentai tag from search results.", listOf("exclude", "not", "minus"), 91, true, "-tag:"))

    val nhCats = listOf(
      Triple("doujinshi", "nhentai Doujinshi category.", listOf("doujin")),
      Triple("manga", "nhentai Manga category.", listOf("comic")),
      Triple("artistcg", "nhentai Artist CG category.", listOf("artist cg", "cg")),
      Triple("gamecg", "nhentai Game CG category.", listOf("game cg", "vn")),
      Triple("western", "nhentai Western category.", listOf("west")),
      Triple("imageset", "nhentai Image Set category.", listOf("image set")),
      Triple("misc", "nhentai Miscellaneous category.", emptyList()),
    )
    nhCats.forEachIndexed { idx, (name, def, aliases) ->
      add(SiteTagEntry(name, "category", TagType.CATEGORY, def, aliases, (95 - idx).coerceAtLeast(80)))
    }

    add(SiteTagEntry("english", "language", TagType.LANGUAGE, "Translated into or written in English on nhentai.", listOf("en", "eng"), 100))
    add(SiteTagEntry("japanese", "language", TagType.LANGUAGE, "Original Japanese raw upload on nhentai.", listOf("jp", "jpn", "raw"), 99))
    add(SiteTagEntry("chinese", "language", TagType.LANGUAGE, "Translated into or written in Chinese on nhentai.", listOf("cn", "zh"), 97))
    add(SiteTagEntry("translated", "language", TagType.LANGUAGE, "Fan-translated release on nhentai.", listOf("tl", "scanlated"), 96))
    add(SiteTagEntry("rewrite", "language", TagType.LANGUAGE, "Edited dialogue rewriting the original script.", listOf("edit"), 72))
    add(SiteTagEntry("speechless", "language", TagType.LANGUAGE, "Textless gallery with minimal or no dialogue.", listOf("textless", "no text"), 88))

    val nhFlatExtras = listOf(
      Triple("full color", "Entire gallery is colored rather than monochrome.", listOf("colored", "fc")),
      Triple("uncensored", "Unedited release without mosaic blurring or censor bars.", listOf("no mosaic")),
      Triple("decensored", "Post-processed to remove or reconstruct mosaic censorship.", listOf("uncensored")),
      Triple("mosaic censorship", "Standard Japanese pixelated mosaic censoring.", listOf("mosaic")),
      Triple("full censorship", "Heavy opaque white-out or black-bar censorship.", listOf("heavy censor")),
      Triple("group", "Involves three or more participants in the same scene.", listOf("orgy", "multi")),
      Triple("ffm threesome", "Scene with two female characters and one male character.", listOf("threesome", "2f1m", "3p")),
      Triple("mmf threesome", "Scene with two male characters and one female character.", listOf("threesome", "2m1f", "3p")),
      Triple("females only", "No male characters appear in the gallery.", listOf("yuri", "all female")),
      Triple("males only", "Only male characters appear in the gallery.", listOf("yaoi", "all male")),
      Triple("incest", "Romantic or intimate themes between family relatives.", listOf("family")),
      Triple("harem", "Multiple love interests focused around one protagonist.", listOf("poly")),
      Triple("story arc", "Multi-chapter serialized story with continuous plot.", listOf("plot", "series")),
      Triple("tankoubon", "Complete collected commercial volume with multiple chapters.", listOf("volume", "book")),
      Triple("anthology", "Compilation book featuring short works from multiple artists.", listOf("collection")),
      Triple("multi-work series", "Gallery combining multiple linked chapters or episodes.", listOf("compilation")),
      Triple("webtoon", "Long vertical-strip digital comic.", listOf("manhwa", "strip")),
      Triple("4koma", "Four-panel vertical comic strip format.", listOf("yonkoma")),
      Triple("non-h", "Focuses on story or comedy without explicit scenes.", listOf("sfw")),
      Triple("3d", "Created with 3D CGI rendering.", listOf("cgi")),
      Triple("animated", "Contains animated GIF/WebP sequences.", listOf("gif")),
      Triple("time stop", "Supernatural ability to freeze time.", listOf("timestop")),
      Triple("body swap", "Characters exchange bodies.", listOf("bodyswap")),
      Triple("possession", "Spirit or entity takes control of another body.", emptyList()),
      Triple("transformation", "Physical metamorphosis or bimbofication.", listOf("tf")),
      Triple("gender bender", "Character's physical sex or gender is transformed.", listOf("tsf", "gb")),
      Triple("variant set", "Includes alternate versions of the same illustrations.", listOf("alts")),
      Triple("sketch", "Rough pencil or lineart work-in-progress drawings.", listOf("rough")),
      Triple("incomplete", "Missing pages or preview sample.", listOf("wip", "sample")),
      Triple("watermarked", "Contains site logos or watermarks.", listOf("watermark")),
      Triple("machine translated", "Translated with automated software (MTL).", listOf("mtl")),
      Triple("furry", "Anthropomorphic animal characters (kemono).", listOf("kemono")),
      Triple("voyeurism", "Secretly watching others or peeping.", listOf("peeping")),
      Triple("public use", "Free-use trope in public settings.", listOf("free use")),
      Triple("moral degeneration", "Gradual corruption of inhibitions.", listOf("corruption")),
      Triple("ai generated", "Produced with generative AI models.", listOf("ai")),
      Triple("bestiality", "Non-human animal involvement.", listOf("zoophilia", "animal")),
      Triple("blood", "Visible blood, wounds, or graphic injury.", listOf("bleeding")),
      Triple("kidnapping", "Abduction or captivity storyline.", listOf("abduction")),
      Triple("stalking", "Obsessive following or surveillance trope.", listOf("stalker")),
      Triple("gangbang", "Multiple partners with one central character.", listOf("group", "orgy")),
      Triple("inseki", "Step-family or in-law relationship theme.", listOf("step")),
      Triple("full body tattoo", "Extensive tattoos covering most of the body.", listOf("irezumi")),
      Triple("cutting", "Blade-play or cutting horror/BDSM theme.", emptyList()),
    )

    val seenNh = hashSetOf<String>()
    nhFlatExtras.forEachIndexed { idx, (name, def, aliases) ->
      if (seenNh.add(name)) add(nhTag(name, def, aliases, (99 - idx / 3).coerceAtLeast(72)))
    }
    genderedFemaleConcepts.forEachIndexed { idx, (name, def, aliases) ->
      if (seenNh.add(name)) add(nhTag(name, def, aliases, (98 - idx / 4).coerceAtLeast(66)))
    }
    genderedMaleConcepts.forEachIndexed { idx, (name, def, aliases) ->
      if (seenNh.add(name)) add(nhTag(name, def, aliases, (92 - idx / 2).coerceAtLeast(66)))
    }

    popularFranchises.forEachIndexed { idx, (name, def, aliases) ->
      add(SiteTagEntry(name, "parody", TagType.PARODY, def, aliases, (99 - idx / 2).coerceAtLeast(72)))
    }
  }

  // ============================================================================================
  // 2. E-HENTAI / EXHENTAI — Strictly namespaced female:/male:/mixed:/other:/cosplayer:/reclass:
  // ============================================================================================
  val ehentaiEntries: List<SiteTagEntry> = buildList {
    add(SiteTagEntry("female:", "op", TagType.TAG, "Filter E-Hentai/ExHentai female-namespace tags (e.g. female:\"big breasts\").", listOf("f:", "girl"), 99, true, "female:"))
    add(SiteTagEntry("male:", "op", TagType.TAG, "Filter E-Hentai/ExHentai male-namespace tags (e.g. male:\"sole male\").", listOf("m:", "boy"), 97, true, "male:"))
    add(SiteTagEntry("mixed:", "op", TagType.TAG, "Filter E-Hentai/ExHentai mixed-namespace tags (e.g. mixed:group).", listOf("mix"), 95, true, "mixed:"))
    add(SiteTagEntry("other:", "op", TagType.TAG, "Filter E-Hentai/ExHentai metadata/format tags (e.g. other:\"full color\").", listOf("meta", "format"), 95, true, "other:"))
    add(SiteTagEntry("artist:", "op", TagType.ARTIST, "Filter by E-Hentai/ExHentai artist namespace.", listOf("author", "creator"), 94, true, "artist:"))
    add(SiteTagEntry("cosplayer:", "op", TagType.ARTIST, "Filter by E-Hentai/ExHentai cosplayer namespace.", listOf("cosplay"), 88, true, "cosplayer:"))
    add(SiteTagEntry("parody:", "op", TagType.PARODY, "Filter by E-Hentai/ExHentai parody namespace.", listOf("series"), 93, true, "parody:"))
    add(SiteTagEntry("character:", "op", TagType.CHARACTER, "Filter by E-Hentai/ExHentai character namespace.", listOf("char"), 91, true, "character:"))
    add(SiteTagEntry("group:", "op", TagType.GROUP, "Filter by E-Hentai/ExHentai circle/group namespace.", listOf("circle"), 89, true, "group:"))
    add(SiteTagEntry("language:", "op", TagType.LANGUAGE, "Filter by E-Hentai/ExHentai language namespace.", listOf("lang"), 96, true, "language:"))
    add(SiteTagEntry("location:", "op", TagType.TAG, "Filter by E-Hentai/ExHentai location namespace (e.g. location:onsen).", listOf("loc", "setting"), 86, true, "location:"))
    add(SiteTagEntry("reclass:", "op", TagType.CATEGORY, "Filter by E-Hentai/ExHentai reclass tag.", listOf("category"), 84, true, "reclass:"))
    add(SiteTagEntry("temp:", "op", TagType.TAG, "Filter by E-Hentai/ExHentai temporary/unvetted tag namespace.", listOf("t:"), 80, true, "temp:"))
    add(SiteTagEntry("uploader:", "op", TagType.TAG, "Filter galleries uploaded by a specific E-Hentai username.", listOf("user"), 82, true, "uploader:"))

    add(ehNs("female", "females only", TagType.TAG, "E-Hentai female tag: only female characters appear.", listOf("yuri", "gl", "all female"), 96))
    add(ehNs("male", "males only", TagType.TAG, "E-Hentai male tag: only male characters appear.", listOf("yaoi", "bl", "all male"), 92))

    genderedFemaleConcepts.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("female", raw, TagType.TAG, def, aliases, (99 - idx / 4).coerceAtLeast(66)))
    }
    genderedMaleConcepts.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("male", raw, TagType.TAG, def, aliases, (97 - idx / 2).coerceAtLeast(68)))
    }

    val ehMixed = listOf(
      Triple("ffm threesome", "E-Hentai mixed tag: two females and one male.", listOf("threesome", "2f1m", "3p")),
      Triple("mmf threesome", "E-Hentai mixed tag: two males and one female.", listOf("threesome", "2m1f", "3p")),
      Triple("group", "E-Hentai mixed tag: three or more participants together.", listOf("orgy", "multi")),
      Triple("incest", "E-Hentai mixed tag: intimate themes between relatives.", listOf("family")),
      Triple("inseki", "E-Hentai mixed tag: step-family or in-law relationships.", listOf("step")),
      Triple("harem", "E-Hentai mixed tag: multiple partners around one lead.", listOf("poly")),
      Triple("twins", "E-Hentai mixed tag: twin sibling characters.", listOf("twin")),
      Triple("time stop", "E-Hentai mixed tag: frozen-time supernatural trope.", listOf("timestop")),
      Triple("body swap", "E-Hentai mixed tag: two characters swap bodies.", listOf("bodyswap")),
      Triple("gender bender", "E-Hentai mixed tag: sex or gender transformation.", listOf("tsf", "gb")),
      Triple("bisexual", "E-Hentai mixed tag: participants interact with both sexes.", listOf("bi")),
      Triple("voyeurism", "E-Hentai mixed tag: watching or peeping scenes.", listOf("peeping")),
      Triple("public use", "E-Hentai mixed tag: free-use trope in shared spaces.", listOf("free use")),
      Triple("moral degeneration", "E-Hentai mixed tag: gradual lowering of inhibitions.", listOf("corruption")),
      Triple("bestiality", "E-Hentai mixed tag: non-human animal involvement.", listOf("animal")),
      Triple("shared senses", "E-Hentai mixed tag: linked physical sensations.", emptyList()),
      Triple("possession", "E-Hentai mixed tag: mind or body takeover.", emptyList()),
      Triple("furry", "E-Hentai mixed tag: anthropomorphic animal characters.", listOf("kemono")),
      Triple("transformation", "E-Hentai mixed tag: physical metamorphosis.", listOf("tf")),
    )
    ehMixed.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("mixed", raw, TagType.TAG, def, aliases, (96 - idx).coerceAtLeast(72)))
    }

    val ehOther = listOf(
      Triple("full color", "E-Hentai other tag: entire gallery is colored.", listOf("colored", "fc")),
      Triple("uncensored", "E-Hentai other tag: no mosaic or bar censorship.", listOf("no mosaic")),
      Triple("decensored", "E-Hentai other tag: post-processed to remove mosaics.", listOf("uncensored")),
      Triple("mosaic censorship", "E-Hentai other tag: Japanese pixel mosaic censoring.", listOf("mosaic")),
      Triple("full censorship", "E-Hentai other tag: heavy solid white-out or bar censoring.", listOf("heavy censor")),
      Triple("story arc", "E-Hentai other tag: multi-chapter continuous narrative.", listOf("plot", "series")),
      Triple("tankoubon", "E-Hentai other tag: complete commercial manga volume.", listOf("volume", "book")),
      Triple("anthology", "E-Hentai other tag: multi-artist compilation book.", listOf("collection")),
      Triple("multi-work series", "E-Hentai other tag: linked chapters bundled together.", listOf("compilation")),
      Triple("variant set", "E-Hentai other tag: alternate versions of the same CGs.", listOf("diff", "alts")),
      Triple("webtoon", "E-Hentai other tag: vertical-strip scrolling comic.", listOf("manhwa", "strip")),
      Triple("non-h", "E-Hentai other tag: non-explicit / safe-for-work work.", listOf("sfw")),
      Triple("3d", "E-Hentai other tag: 3D CGI rendered artwork.", listOf("cgi", "koikatsu")),
      Triple("ai generated", "E-Hentai other tag: created with generative AI models.", listOf("ai", "stable diffusion")),
      Triple("incomplete", "E-Hentai other tag: missing pages or unfinished.", listOf("wip")),
      Triple("sample", "E-Hentai other tag: promotional preview pages only.", listOf("preview")),
      Triple("watermarked", "E-Hentai other tag: contains site stamps or watermarks.", listOf("watermark")),
      Triple("sketch", "E-Hentai other tag: rough lineart or uninked drawings.", listOf("rough")),
      Triple("4koma", "E-Hentai other tag: four-panel comic strip format.", listOf("yonkoma")),
      Triple("animated", "E-Hentai other tag: contains animated GIF/WebP frames.", listOf("gif")),
      Triple("rough grammar", "E-Hentai other tag: translation with awkward phrasing.", listOf("mtl")),
      Triple("poor grammar", "E-Hentai other tag: heavily broken or machine translation.", listOf("mtl")),
      Triple("out of order", "E-Hentai other tag: gallery pages are misordered.", emptyList()),
      Triple("extraneous ads", "E-Hentai other tag: includes unrelated ad pages.", listOf("ads")),
      Triple("already uploaded", "E-Hentai other tag: duplicate of an existing gallery.", listOf("dupe")),
      Triple("replaced", "E-Hentai other tag: superseded by a higher-quality version.", emptyList()),
    )
    ehOther.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("other", raw, TagType.TAG, def, aliases, (98 - idx).coerceAtLeast(70)))
    }

    val ehLangs = listOf(
      Triple("english", "English language gallery on E-Hentai / ExHentai.", listOf("en", "eng")),
      Triple("japanese", "Original Japanese release on E-Hentai / ExHentai.", listOf("jp", "raw")),
      Triple("chinese", "Simplified or Traditional Chinese on E-Hentai / ExHentai.", listOf("cn", "zh")),
      Triple("korean", "Korean language gallery on E-Hentai / ExHentai.", listOf("kr")),
      Triple("translated", "Fan-translated from original language.", listOf("tl", "scanlated")),
      Triple("rewrite", "Edited dialogue rewriting the original script.", listOf("edit")),
      Triple("speechless", "Textless gallery readable in any language.", listOf("textless")),
      Triple("text cleaned", "Speech bubbles emptied of text for redraw/translation.", listOf("cleaned")),
      Triple("spanish", "Spanish language gallery.", listOf("es")),
      Triple("french", "French language gallery.", listOf("fr")),
      Triple("russian", "Russian language gallery.", listOf("ru")),
      Triple("german", "German language gallery.", listOf("de")),
      Triple("italian", "Italian language gallery.", listOf("it")),
      Triple("portuguese", "Portuguese language gallery.", listOf("pt", "br")),
      Triple("vietnamese", "Vietnamese language gallery.", listOf("vi", "vn")),
      Triple("indonesian", "Indonesian language gallery.", listOf("id")),
      Triple("thai", "Thai language gallery.", listOf("th")),
      Triple("polish", "Polish language gallery.", listOf("pl")),
    )
    ehLangs.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("language", raw, TagType.LANGUAGE, def, aliases, (100 - idx).coerceAtLeast(70)))
    }

    val ehCats = listOf(
      Triple("doujinshi", "E-Hentai Doujinshi category.", listOf("doujin")),
      Triple("manga", "E-Hentai commercial Manga category.", listOf("comic")),
      Triple("artist cg", "E-Hentai Artist CG sets.", listOf("artistcg", "cg")),
      Triple("game cg", "E-Hentai Game CG extractions.", listOf("gamecg", "vn")),
      Triple("western", "E-Hentai Western comics & art.", listOf("west")),
      Triple("non-h", "E-Hentai safe-for-work Non-H category.", listOf("sfw", "nonh")),
      Triple("image set", "E-Hentai Image Set compilations.", listOf("imageset")),
      Triple("cosplay", "E-Hentai Cosplay photography sets.", listOf("photo")),
      Triple("asian porn", "E-Hentai Asian Porn photography.", emptyList()),
      Triple("misc", "E-Hentai Miscellaneous uploads.", emptyList()),
    )
    ehCats.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("category", raw, TagType.CATEGORY, def, aliases, (94 - idx).coerceAtLeast(75)))
      add(ehNs("reclass", raw, TagType.CATEGORY, "E-Hentai Reclass tag: $raw.", aliases, (88 - idx).coerceAtLeast(72)))
    }

    val ehLocations = listOf(
      Triple("onsen", "E-Hentai location tag: Japanese hot spring bathhouse.", listOf("hot spring")),
      Triple("school", "E-Hentai location tag: school campus or classroom.", emptyList()),
      Triple("beach", "E-Hentai location tag: ocean shoreline setting.", emptyList()),
      Triple("hotel", "E-Hentai location tag: hotel or love hotel setting.", emptyList()),
      Triple("hospital", "E-Hentai location tag: medical clinic or hospital.", emptyList()),
    )
    ehLocations.forEachIndexed { idx, (raw, def, aliases) ->
      add(ehNs("location", raw, TagType.TAG, def, aliases, (88 - idx).coerceAtLeast(74)))
    }

    popularFranchises.forEachIndexed { idx, (name, def, aliases) ->
      add(ehNs("parody", name, TagType.PARODY, def, aliases, (98 - idx / 2).coerceAtLeast(72)))
    }
  }

  // ============================================================================================
  // 3. HITOMI.LA — Authentic .nozomi taxonomy: female:, male:, tag:, series:, type:, language:
  // ============================================================================================
  val hitomiEntries: List<SiteTagEntry> = buildList {
    add(SiteTagEntry("female:", "op", TagType.TAG, "Filter Hitomi.la female tag index (e.g. female:\"big breasts\").", listOf("f:", "girl"), 99, true, "female:"))
    add(SiteTagEntry("male:", "op", TagType.TAG, "Filter Hitomi.la male tag index (e.g. male:\"sole male\").", listOf("m:", "boy"), 97, true, "male:"))
    add(SiteTagEntry("tag:", "op", TagType.TAG, "Filter Hitomi.la ungendered general tags (e.g. tag:\"full color\").", listOf("general"), 96, true, "tag:"))
    add(SiteTagEntry("series:", "op", TagType.PARODY, "Filter Hitomi.la series/franchise index (Hitomi uses series:).", listOf("parody", "franchise"), 95, true, "series:"))
    add(SiteTagEntry("type:", "op", TagType.CATEGORY, "Filter Hitomi.la type index (doujinshi, manga, artistcg, gamecg, imageset, anime).", listOf("category", "cat"), 94, true, "type:"))
    add(SiteTagEntry("artist:", "op", TagType.ARTIST, "Filter Hitomi.la by artist .nozomi index.", listOf("author", "creator"), 93, true, "artist:"))
    add(SiteTagEntry("group:", "op", TagType.GROUP, "Filter Hitomi.la by circle/group .nozomi index.", listOf("circle"), 90, true, "group:"))
    add(SiteTagEntry("character:", "op", TagType.CHARACTER, "Filter Hitomi.la by character .nozomi index.", listOf("char"), 91, true, "character:"))
    add(SiteTagEntry("language:", "op", TagType.LANGUAGE, "Filter Hitomi.la language index (english, japanese, chinese, korean…).", listOf("lang"), 96, true, "language:"))

    genderedFemaleConcepts.forEachIndexed { idx, (raw, def, aliases) ->
      add(hitomiNs("female", raw, TagType.TAG, def, aliases, (99 - idx / 4).coerceAtLeast(66)))
    }
    genderedMaleConcepts.forEachIndexed { idx, (raw, def, aliases) ->
      add(hitomiNs("male", raw, TagType.TAG, def, aliases, (96 - idx / 2).coerceAtLeast(68)))
    }

    val hitomiGeneralTags = listOf(
      Triple("full color", "Hitomi general tag: entire gallery is colored.", listOf("colored", "fc")),
      Triple("uncensored", "Hitomi general tag: unedited release without mosaics.", listOf("no mosaic")),
      Triple("decensored", "Hitomi general tag: mosaic censorship removed.", listOf("uncensored")),
      Triple("mosaic censorship", "Hitomi general tag: pixelated mosaic censoring.", listOf("mosaic")),
      Triple("full censorship", "Hitomi general tag: solid white-out or opaque bars.", listOf("heavy censor")),
      Triple("group", "Hitomi general tag: three or more participants.", listOf("orgy", "multi")),
      Triple("ffm threesome", "Hitomi general tag: two females and one male.", listOf("threesome", "2f1m", "3p")),
      Triple("mmf threesome", "Hitomi general tag: two males and one female.", listOf("threesome", "2m1f", "3p")),
      Triple("females only", "Hitomi general tag: all-female cast.", listOf("yuri", "all female")),
      Triple("males only", "Hitomi general tag: all-male cast.", listOf("yaoi", "all male")),
      Triple("incest", "Hitomi general tag: family relationship theme.", listOf("family")),
      Triple("harem", "Hitomi general tag: multiple partners around one lead.", listOf("poly")),
      Triple("story arc", "Hitomi general tag: continuous multi-chapter plot.", listOf("plot")),
      Triple("tankoubon", "Hitomi general tag: collected commercial volume.", listOf("volume")),
      Triple("anthology", "Hitomi general tag: multi-artist compilation.", listOf("collection")),
      Triple("multi-work series", "Hitomi general tag: bundled linked chapters.", listOf("compilation")),
      Triple("variant set", "Hitomi general tag: alternate versions of the same art.", listOf("alts")),
      Triple("webtoon", "Hitomi general tag: vertical-strip digital comic.", listOf("manhwa", "strip")),
      Triple("non-h", "Hitomi general tag: non-explicit / SFW content.", listOf("sfw")),
      Triple("3d", "Hitomi general tag: 3D CGI rendered artwork.", listOf("cgi")),
      Triple("ai generated", "Hitomi general tag: generated with AI image models.", listOf("ai")),
      Triple("time stop", "Hitomi general tag: frozen-time supernatural trope.", listOf("timestop")),
      Triple("body swap", "Hitomi general tag: characters swap bodies.", listOf("bodyswap")),
      Triple("gender bender", "Hitomi general tag: sex/gender transformation.", listOf("tsf", "gb")),
      Triple("4koma", "Hitomi general tag: four-panel comic strip.", listOf("yonkoma")),
      Triple("animated", "Hitomi general tag: animated WebP/GIF sequences.", listOf("gif")),
      Triple("sketch", "Hitomi general tag: rough pencil or lineart.", listOf("rough")),
      Triple("incomplete", "Hitomi general tag: unfinished or partial upload.", listOf("wip")),
      Triple("watermarked", "Hitomi general tag: contains site watermarks.", listOf("watermark")),
      Triple("twins", "Hitomi general tag: twin characters.", listOf("twin")),
      Triple("voyeurism", "Hitomi general tag: watching or peeping theme.", listOf("peeping")),
      Triple("public use", "Hitomi general tag: free-use fantasy trope.", listOf("free use")),
      Triple("moral degeneration", "Hitomi general tag: gradual lowering of inhibitions.", listOf("corruption")),
      Triple("furry", "Hitomi general tag: anthropomorphic animal characters.", listOf("kemono")),
      Triple("transformation", "Hitomi general tag: physical metamorphosis.", listOf("tf")),
      Triple("possession", "Hitomi general tag: body or mind takeover.", emptyList()),
      Triple("bestiality", "Hitomi general tag: non-human animal involvement.", listOf("animal")),
      Triple("inseki", "Hitomi general tag: step-family or in-law relationships.", listOf("step")),
      Triple("blood", "Hitomi general tag: visible blood or graphic injury.", listOf("gore")),
      Triple("bisexual", "Hitomi general tag: participants interact with both sexes.", listOf("bi")),
      Triple("shared senses", "Hitomi general tag: linked physical sensations.", emptyList()),
    )
    hitomiGeneralTags.forEachIndexed { idx, (raw, def, aliases) ->
      add(hitomiNs("tag", raw, TagType.TAG, def, aliases, (98 - idx).coerceAtLeast(70)))
    }

    popularFranchises.forEachIndexed { idx, (name, def, aliases) ->
      add(hitomiNs("series", name, TagType.PARODY, def, aliases, (98 - idx / 2).coerceAtLeast(72)))
    }

    val hitomiTypes = listOf(
      Triple("doujinshi", "Hitomi type: self-published doujinshi comic.", listOf("doujin")),
      Triple("manga", "Hitomi type: commercial manga chapter or volume.", listOf("comic")),
      Triple("artistcg", "Hitomi type: standalone digital CG set by an artist.", listOf("artist cg", "cg")),
      Triple("gamecg", "Hitomi type: visual novel or video game CG extraction.", listOf("game cg", "vn")),
      Triple("imageset", "Hitomi type: image pack or illustration compilation.", listOf("image set")),
      Triple("anime", "Hitomi type: animated clips or frame-set gallery.", listOf("animation")),
    )
    hitomiTypes.forEachIndexed { idx, (raw, def, aliases) ->
      add(hitomiNs("type", raw, TagType.CATEGORY, def, aliases, (96 - idx).coerceAtLeast(80)))
    }

    val hitomiLangs = listOf(
      Triple("english", "Hitomi English index (index-english.nozomi).", listOf("en", "eng")),
      Triple("japanese", "Hitomi Japanese index (index-japanese.nozomi).", listOf("jp", "raw")),
      Triple("chinese", "Hitomi Chinese index (index-chinese.nozomi).", listOf("cn", "zh")),
      Triple("korean", "Hitomi Korean index (index-korean.nozomi).", listOf("kr", "kor")),
      Triple("spanish", "Hitomi Spanish index.", listOf("es")),
      Triple("french", "Hitomi French index.", listOf("fr")),
      Triple("russian", "Hitomi Russian index.", listOf("ru")),
      Triple("german", "Hitomi German index.", listOf("de")),
      Triple("italian", "Hitomi Italian index.", listOf("it")),
      Triple("portuguese", "Hitomi Portuguese index.", listOf("pt", "br")),
      Triple("vietnamese", "Hitomi Vietnamese index.", listOf("vi", "vn")),
      Triple("indonesian", "Hitomi Indonesian index.", listOf("id")),
      Triple("thai", "Hitomi Thai index.", listOf("th")),
      Triple("polish", "Hitomi Polish index.", listOf("pl")),
      Triple("ukrainian", "Hitomi Ukrainian index.", listOf("uk", "ua")),
      Triple("speechless", "Hitomi textless/speechless index.", listOf("textless")),
      Triple("textless narrative", "Hitomi textless narrative index.", listOf("textless", "speechless")),
    )
    hitomiLangs.forEachIndexed { idx, (raw, def, aliases) ->
      add(hitomiNs("language", raw, TagType.LANGUAGE, def, aliases, (100 - idx).coerceAtLeast(72)))
    }
  }

  fun entriesFor(bucket: TagTaxonomyBucket): List<SiteTagEntry> = when (bucket) {
    TagTaxonomyBucket.NHENTAI -> nhentaiEntries
    TagTaxonomyBucket.EHENTAI -> ehentaiEntries
    TagTaxonomyBucket.HITOMI -> hitomiEntries
  }

  fun popularDiscoveryPicks(bucket: TagTaxonomyBucket): List<Pair<String, String>> = when (bucket) {
    TagTaxonomyBucket.NHENTAI -> listOf(
      "language" to "english",
      "tag" to "full color",
      "tag" to "uncensored",
      "tag" to "sole female",
      "tag" to "sole male",
      "tag" to "big breasts",
      "tag" to "nakadashi",
      "tag" to "stockings",
      "tag" to "story arc",
      "tag" to "ahegao",
      "parody" to "original",
      "tag" to "gyaru",
      "tag" to "tomboy",
      "tag" to "webtoon",
    )
    TagTaxonomyBucket.EHENTAI -> listOf(
      "language" to "english",
      "other" to "other:full color",
      "other" to "other:uncensored",
      "female" to "female:big breasts",
      "female" to "female:sole female",
      "male" to "male:sole male",
      "mixed" to "mixed:ffm threesome",
      "mixed" to "mixed:group",
      "other" to "other:story arc",
      "female" to "female:stockings",
      "female" to "female:gyaru",
      "parody" to "original",
      "other" to "other:webtoon",
      "other" to "other:variant set",
    )
    TagTaxonomyBucket.HITOMI -> listOf(
      "language" to "english",
      "tag" to "full color",
      "tag" to "uncensored",
      "female" to "female:big breasts",
      "female" to "female:sole female",
      "male" to "male:sole male",
      "tag" to "ffm threesome",
      "tag" to "group",
      "series" to "original",
      "type" to "doujinshi",
      "type" to "artistcg",
      "female" to "female:stockings",
      "female" to "female:gyaru",
      "tag" to "webtoon",
    )
  }
}
