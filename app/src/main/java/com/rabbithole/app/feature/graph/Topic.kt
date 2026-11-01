package com.rabbithole.app.feature.graph

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType

/**
 * Coarse article topic, classified offline from the Wikipedia short description we
 * already store per article. The set of topics follows Wikimedia's own ORES
 * "articletopic" taxonomy (Culture / Geography / History & Society / STEM and their
 * mid-level topics), condensed to 15 + Other. Colors are fixed so the graph reads
 * the same in both themes.
 */
enum class Topic(val label: String, val colorArgb: Long) {
    People("People", 0xFFFFB35C),           // Culture.Biography
    History("History", 0xFFE07A5F),         // History_and_Society.History
    Military("Military", 0xFFC75D6A),       // History_and_Society.Military and warfare
    Places("Geography", 0xFFC9A0DC),        // Geography (label differs from Kind.Places on purpose)
    Science("Science", 0xFF7BB8E8),         // STEM.Physics/Chemistry/Space/Earth
    Nature("Nature", 0xFF7FCB8F),           // STEM.Biology, Earth and environment
    Health("Health", 0xFFF08CA8),           // STEM.Medicine & Health
    Technology("Technology", 0xFF6ED3CF),   // STEM.Computing/Engineering/Technology
    Mathematics("Mathematics", 0xFF9FA8F0), // STEM.Mathematics
    Society("Society", 0xFFA8BAC8),         // History_and_Society.Politics/Society/Education
    Business("Business", 0xFFE6C84C),       // History_and_Society.Business and economics
    Sports("Sports", 0xFFA9D653),           // Culture.Sports
    Arts("Arts & Media", 0xFFD97BD3),       // Culture.Media/Visual arts/Performing arts
    Literature("Literature", 0xFF8B7BE8),   // Culture.Literature/Linguistics
    Belief("Belief", 0xFFC7A76E),           // Culture.Philosophy and religion
    Other("Other", 0xFF8E8A98),
}

private val PEOPLE = listOf(
    "born ", "-born", "physicist", "politician", "actor", "actress", "singer",
    "footballer", "philosopher", "mathematician", "scientist", "artist",
    "composer", "musician", "king of", "queen of", "president", "emperor",
    "economist", "poet", "painter", "film director", "inventor", "monarch", "activist",
    "journalist", "chemist", "biologist", "astronomer", "engineer and", "player",
    "military leader", "revolutionary", "explorer", "psychologist", "historian",
    "entrepreneur", "businessman", "businesswoman", "comedian", "rapper", "chef",
    "author", "writer", "screenwriter", "athlete", "coach", "model", "dancer",
)
private val HISTORY = listOf(
    "empire", "dynasty", "revolution", "ancient", "medieval", "century", "kingdom",
    "treaty", "historical", "civilization", "era of", "prehistoric", "archaeological",
    "uprising", "colonial", "expedition", "reign", "middle ages", "antiquity",
    "renaissance", "historic",
)
private val MILITARY = listOf(
    "war", "battle", "siege", "military", "army", "navy", "air force", "regiment",
    "invasion", "campaign", "conflict", "crusade", "massacre", "genocide", "warfare",
    "operation", "front", "offensive", "armistice", "occupation", "troops",
)
private val PLACES = listOf(
    "city", "country", "river", "mountain", "capital", "island", "region", "province",
    "lake", "sea", "ocean", "continent", "town", "village", "municipality", "district",
    "state in", "state of", "county", "borough", "territory", "peninsula", "valley",
    "neighborhood", "suburb", "desert", "archipelago", "strait", "bay of", "landmark",
)
private val SCIENCE = listOf(
    "physics", "chemistry", "theory of", "quantum", "planet", "star", "galaxy",
    "element", "molecule", "scientific", "astronomy", "chemical", "constellation",
    "particle", "nebula", "asteroid", "comet", "experiment", "phenomenon", "isotope",
    "crystal", "radiation", "spacecraft", "space station", "telescope", "universe",
    "relativity", "thermodynamics",
)
private val NATURE = listOf(
    "species", "genus", "family of", "animal", "plant", "bird", "fish", "insect",
    "mammal", "reptile", "tree", "flower", "fungus", "organism", "bacteria",
    "ecosystem", "habitat", "wildlife", "forest", "extinct", "dinosaur", "breed",
    "climate", "weather", "mineral", "geology", "volcano", "earthquake", "glacier",
    "conservation",
)
private val HEALTH = listOf(
    "disease", "medicine", "medical", "anatomy", "syndrome", "disorder", "virus",
    "infection", "cancer", "therapy", "drug", "vaccine", "surgery", "symptom",
    "psychiatric", "diagnosis", "epidemic", "pandemic", "protein", "gene", "organ",
    "hormone", "diet", "nutrition", "mental health", "hospital",
)
private val TECHNOLOGY = listOf(
    "software", "computer", "programming", "internet", "aircraft", "engine", "vehicle",
    "device", "technology", "machine", "protocol", "smartphone", "weapon system",
    "rocket", "satellite", "electronics", "automobile", "robot", "operating system",
    "website", "app", "processor", "network", "encryption", "database", "browser",
    "console", "railway", "bridge", "engineering", "manufacturing", "energy",
    "artificial intelligence",
)
private val MATHEMATICS = listOf(
    "mathematics", "theorem", "algebra", "geometry", "calculus", "equation",
    "mathematical", "conjecture", "topology", "statistics", "probability",
    "number theory", "integer", "polynomial", "algorithm", "matrix", "fractal",
    "logic", "set theory",
)
private val SOCIETY = listOf(
    "politics", "political", "law", "election", "government", "parliament",
    "constitution", "court", "rights", "policy", "police", "education", "university",
    "school of", "ideology", "movement", "referendum", "legislation", "ministry",
    "diplomacy", "sociology", "community", "protest",
)
private val BUSINESS = listOf(
    "economics", "economy", "currency", "company", "corporation", "brand",
    "industry", "market", "finance", "financial", "bank", "stock", "trade",
    "retailer", "manufacturer", "airline", "startup", "conglomerate", "investment",
    "monopoly", "tax", "inflation",
)
private val SPORTS = listOf(
    "football", "soccer", "basketball", "tennis", "hockey", "olympic", "championship",
    "tournament", "league", "athletics", "cricket", "rugby", "golf", "boxing",
    "racing", "motorsport", "cycling", "swimming", "skiing", "chess", "esports",
    "world cup", "stadium", "grand prix", "marathon", "wrestling",
)
private val ARTS = listOf(
    "film", "album", "song", "band", "television", "series", "video game",
    "painting", "opera", "sculpture", "symphony", "anime", "genre", "dance",
    "musical", "artwork", "photography", "theatre", "comic", "cartoon", "manga",
    "architecture", "museum", "fashion", "sitcom", "franchise", "concert",
    "orchestra", "podcast",
)
private val LITERATURE = listOf(
    "novel", "book", "poem", "poetry", "literature", "literary", "author of",
    "language", "linguistics", "dialect", "alphabet", "grammar", "word", "phrase",
    "fairy tale", "epic", "essay", "manuscript", "publishing", "encyclopedia",
    "dictionary", "magazine", "newspaper",
)
private val BELIEF = listOf(
    "religion", "religious", "mythology", "deity", "god of", "goddess", "church",
    "temple", "mosque", "philosophy", "philosophical", "theology", "saint",
    "bible", "quran", "buddhis", "hindu", "myth", "ritual", "monastery", "ethics",
    "belief", "spiritual", "pope", "prophet", "sect", "meditation",
)

private val KEYWORDS: Map<Topic, List<String>> = mapOf(
    Topic.People to PEOPLE,
    Topic.History to HISTORY,
    Topic.Military to MILITARY,
    Topic.Places to PLACES,
    Topic.Science to SCIENCE,
    Topic.Nature to NATURE,
    Topic.Health to HEALTH,
    Topic.Technology to TECHNOLOGY,
    Topic.Mathematics to MATHEMATICS,
    Topic.Society to SOCIETY,
    Topic.Business to BUSINESS,
    Topic.Sports to SPORTS,
    Topic.Arts to ARTS,
    Topic.Literature to LITERATURE,
    Topic.Belief to BELIEF,
)

fun classifyTopic(title: String, description: String?): Topic {
    val text = "${title.lowercase()} ${(description ?: "").lowercase()}"
    val best = KEYWORDS.entries
        .map { (topic, keys) -> topic to keys.count { it in text } }
        .maxByOrNull { it.second }
    return if (best == null || best.second == 0) Topic.Other else best.first
}

// ---- Wikipedia's own topic labels (preferred; the keyword rules above are the fallback) ----

/** Broad labels that only say "science"/"media"/"somewhere"; a specific runner-up wins over them. */
private fun isGenericWikiTopic(t: String) =
    t == "STEM.STEM*" || t == "Culture.Media.Media*" || t.startsWith("Geography.Regions")

private fun wikiTopicToTopic(t: String): Topic = when {
    t.startsWith("Culture.Biography") -> Topic.People
    t == "History_and_Society.Military_and_warfare" -> Topic.Military
    t == "History_and_Society.History" -> Topic.History
    t.startsWith("Geography") -> Topic.Places
    t == "STEM.Biology" || t == "STEM.Earth_and_environment" -> Topic.Nature
    t == "STEM.Medicine_&_Health" -> Topic.Health
    t in setOf("STEM.Computing", "STEM.Engineering", "STEM.Technology",
        "History_and_Society.Transportation", "STEM.Libraries_&_Information") -> Topic.Technology
    t == "STEM.Mathematics" -> Topic.Mathematics
    t.startsWith("STEM") -> Topic.Science
    t in setOf("History_and_Society.Politics_and_government", "History_and_Society.Society",
        "History_and_Society.Education", "Culture.Food_and_drink") -> Topic.Society
    t == "History_and_Society.Business_and_economics" -> Topic.Business
    t == "Culture.Sports" -> Topic.Sports
    t == "Culture.Literature" || t == "Culture.Linguistics" -> Topic.Literature
    t == "Culture.Philosophy_and_religion" -> Topic.Belief
    t.startsWith("Culture") -> Topic.Arts
    else -> Topic.Other
}

/**
 * Picks a category from Wikipedia's topic scores (best first): the top label, unless it
 * is a generic one and a specific label scores at least 35% as high - so Lightning stays
 * Science, but Kidney stone disease ("STEM", then "Medicine & Health") becomes Health.
 */
fun topicFromWiki(scores: List<Pair<String, Double>>): Topic? = chosenWikiLabel(scores)?.let(::wikiTopicToTopic)

/** The Wikipedia label that decided the category (see [topicFromWiki]). */
private fun chosenWikiLabel(scores: List<Pair<String, Double>>): String? {
    val (top, topScore) = scores.firstOrNull() ?: return null
    return if (isGenericWikiTopic(top)) {
        scores.drop(1).firstOrNull { (t, s) -> !isGenericWikiTopic(t) && s >= 0.35 * topScore }?.first ?: top
    } else top
}

/** Categories that are a single Wikipedia label, so they split by where it happened instead. */
private val SPLIT_BY_REGION = setOf(Topic.History, Topic.Military, Topic.Sports)

/** Serialized form stored in the event log: "topic=score;topic=score". */
fun encodeWikiTopics(scores: List<Pair<String, Double>>): String =
    scores.joinToString(";") { (t, s) -> "$t=${"%.3f".format(java.util.Locale.ROOT, s)}" }

fun decodeWikiTopics(text: String?): List<Pair<String, Double>> =
    text.orEmpty().split(';').mapNotNull { part ->
        val i = part.lastIndexOf('=')
        if (i <= 0) null else part.substring(0, i) to (part.substring(i + 1).toDoubleOrNull() ?: 0.0)
    }

/** What sort of article it is (level 2 in "subject > kind"), from Wikidata's "instance of". */
enum class Kind(val label: String, val colorArgb: Long) {
    People("People", 0xFFFFB35C),
    Events("Events", 0xFFE07A5F),
    Places("Places", 0xFFC9A0DC),
    Organisations("Organisations", 0xFFE6C84C),
    Works("Works", 0xFFD97BD3),
    Things("Things & ideas", 0xFF7BB8E8),
}

private val KIND_WORDS: List<Pair<Kind, List<String>>> = listOf(
    Kind.People to listOf("fictional character", "mythological", "deity", "individual animal"),
    Kind.Events to listOf(
        "battle", "war", "accident", "incident", "crash", "flood", "disaster", "expedition", "election",
        "revolt", "rebellion", "debate", "eclipse", "spaceflight", "siege", "hijack", "attack", "shootdown",
        "conflict", "revolution", "massacre", "terrorism", "campaign", "occurrence", "event",
        "historical period", "crisis",
    ),
    Kind.Places to listOf(
        "city", "capital", "island", "country", "region", "municipality", "territory", "state", "archipelago",
        "castle", "site", "building", "palace", "observatory", "airport", "river", "mountain", "town", "village",
        "atoll", "commune", "province", "settlement", "district", "metropolis", "megacity", "statue",
    ),
    Kind.Organisations to listOf(
        "government", "political faction", "business", "company", "club", "organization", "organisation",
        "brand", "band", "registry", "enterprise",
    ),
    Kind.Works to listOf(
        "literary work", "written work", "film", "album", "song", "series", "podcast", "painting", "novel",
        "poem", "musical work", "graphic novel", "video game", "comic", "biography of", "website",
    ),
)

/** Kind from Wikidata class labels; anything unrecognised is a thing or idea. */
fun kindFromClasses(classes: List<String>): Kind {
    if ("human" in classes || "fictional human" in classes) return Kind.People
    if (classes.any { "disambiguation" in it }) return Kind.Things
    val lower = classes.map { it.lowercase() }
    return KIND_WORDS.firstOrNull { (_, words) -> lower.any { c -> words.any { it in c } } }?.first ?: Kind.Things
}

/**
 * Everything the app knows about an article's place in the categories, from the latest
 * Wikipedia topic and Wikidata class events, with keyword rules as the fallback for
 * articles not fetched yet (or offline).
 *
 * - subject (level 1): what it is about. A person's subject is their field, never
 *   "biography" and never just where they lived: Gauss is Mathematics.
 * - kind: person, event, place, organisation, work, or thing/idea.
 * - region: where it is or happened, as a tag.
 * - field: a finer label inside the subject (Physics, Music).
 */
class TopicResolver(events: List<EventEntity>) {
    private val wiki: Map<String, List<Pair<String, Double>>> =
        events.filter { it.type == EventType.WIKI_TOPICS && it.articleId != null }
            .associate { it.articleId!!.replace('_', ' ') to decodeWikiTopics(it.text) }
    private val classes: Map<String, List<String>> =
        events.filter { it.type == EventType.WIKIDATA_CLASSES && it.articleId != null }
            .associate { e -> e.articleId!!.replace('_', ' ') to e.text.orEmpty().split('|').filter { it.isNotBlank() } }

    private fun key(a: ArticleEntity) = a.id.replace('_', ' ')

    fun hasWiki(articleId: String) = articleId.replace('_', ' ') in wiki

    fun kindOf(article: ArticleEntity?): Kind =
        article?.let { classes[key(it)] }?.let(::kindFromClasses) ?: Kind.Things

    /** The scores that decide the subject: no "biography" label, and for people no regions. */
    private fun subjectScores(article: ArticleEntity): List<Pair<String, Double>>? {
        val scores = wiki[key(article)] ?: return null
        val person = kindOf(article) == Kind.People
        return scores.filter { (t, _) ->
            !t.startsWith("Culture.Biography") && !(person && t.startsWith("Geography"))
        }
    }

    /** Level-1 subject. Same as [subjectOf]; kept as the name the rest of the app uses. */
    fun topicOf(article: ArticleEntity?): Topic = subjectOf(article)

    fun subjectOf(article: ArticleEntity?): Topic {
        if (article == null) return Topic.Other
        val scores = subjectScores(article)
            ?: return classifyTopic(article.displayTitle, article.description).let { if (it == Topic.People) Topic.Other else it }
        val t = topicFromWiki(scores) ?: return Topic.Other
        return if (t == Topic.People) Topic.Other else t
    }

    /** Most specific region Wikipedia gives ("Southern Europe" over "Europe"), or null. */
    fun regionOf(article: ArticleEntity): String? =
        wiki[key(article)].orEmpty().map { it.first }.filter { it.startsWith("Geography") }
            .minByOrNull { if (it.endsWith("*")) 1 else 0 }?.let(::prettyWikiLabel)

    /**
     * Finer field inside the subject, never the label that decided the subject itself:
     * a region for Geography, History, Military and Sports (single-label subjects), a
     * more specific label in the subject otherwise ("Physics"), then the next field.
     */
    fun fieldOf(article: ArticleEntity): String {
        val scores = subjectScores(article) ?: return NOT_LABELLED
        val subject = subjectOf(article)
        val main = chosenWikiLabel(scores)
        val labels = (wiki[key(article)].orEmpty()).map { it.first }.filter {
            it != main && it != "STEM.STEM*" && it != "Culture.Media.Media*" && !it.startsWith("Culture.Biography")
        }
        val regions = labels.filter { it.startsWith("Geography") }.sortedBy { if (it.endsWith("*")) 1 else 0 }
        val fields = labels.filter { !it.startsWith("Geography") }
        val pick = when (subject) {
            Topic.Places -> (listOfNotNull(main) + regions).filter { it.startsWith("Geography") }
                .minByOrNull { if (it.endsWith("*")) 1 else 0 }
            in SPLIT_BY_REGION -> regions.firstOrNull() ?: fields.firstOrNull()
            else -> fields.firstOrNull { wikiTopicToTopic(it) == subject }
                ?: fields.firstOrNull() ?: regions.firstOrNull()
        }
        return pick?.let(::prettyWikiLabel) ?: "General"
    }

    companion object {
        const val NOT_LABELLED = "Not labelled yet"
    }
}

/** "Geography.Regions.Europe.Western_Europe" -> "Western Europe", "STEM.Medicine_&_Health" -> "Medicine & Health". */
fun prettyWikiLabel(label: String): String =
    label.substringAfterLast('.').removeSuffix("*").replace('_', ' ')
