package com.rabbithole.app.feature.graph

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
    Places("Places", 0xFFC9A0DC),           // Geography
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
