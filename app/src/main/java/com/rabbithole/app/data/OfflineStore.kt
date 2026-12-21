package com.rabbithole.app.data

import android.content.Context
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Stable file name for a key (article id or image URL). */
private fun hashName(key: String): String =
    MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }

/** Same canonical form as the reader uses: spaces, not underscores. */
private fun canonical(id: String) = id.replace('_', ' ')

/**
 * The text (HTML) of every article ever opened, kept forever in the app's private files.
 * Only the newest version is kept: each successful load overwrites the previous copy.
 * Images are not part of this; they live in [ImageCache] for a limited time.
 *
 * Files, not Room: a long article is several hundred KB of HTML, and Room's cursor window
 * (2 MB) would fail on the longest ones. Gzip brings a typical article to ~60-120 KB.
 */
class ArticleTextStore(context: Context) {
    private val dir = File(context.filesDir, "article-text").apply { mkdirs() }

    private fun fileFor(articleId: String) = File(dir, hashName(canonical(articleId)) + ".json.gz")

    data class Saved(val content: ArticleContent, val savedAt: Long)

    suspend fun save(articleId: String, content: ArticleContent, now: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            runCatching {
                val s = content.summary
                val json = JSONObject()
                    .put("id", canonical(articleId))
                    .put("lang", s.lang)
                    .put("title", s.title)
                    .put("displayTitle", s.displayTitle)
                    .put("description", s.description)
                    .put("extract", s.extract)
                    .put("thumbnailUrl", s.thumbnailUrl)
                    .put("baseUrl", content.baseUrl)
                    .put("wordCount", content.wordCount)
                    .put("savedAt", now)
                    .put("html", content.html)
                // Write to a temp file and rename, so a kill mid-write never leaves a broken copy.
                val target = fileFor(articleId)
                val tmp = File(dir, target.name + ".tmp")
                GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { it.write(json.toString()) }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    tmp.renameTo(target)
                }
            }
        }

    suspend fun load(articleId: String): Saved? = withContext(Dispatchers.IO) {
        val f = fileFor(articleId)
        if (!f.exists()) return@withContext null
        runCatching {
            val o = JSONObject(GZIPInputStream(f.inputStream()).bufferedReader().use { it.readText() })
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k)
            Saved(
                content = ArticleContent(
                    summary = ArticleSummary(
                        title = o.getString("title"),
                        displayTitle = o.getString("displayTitle"),
                        description = str("description"),
                        extract = str("extract"),
                        thumbnailUrl = str("thumbnailUrl"),
                        lang = o.getString("lang"),
                    ),
                    html = o.getString("html"),
                    baseUrl = o.getString("baseUrl"),
                    // Recounted: copies saved earlier carry a count that included the references.
                    wordCount = ProseLength.ofHtml(o.getString("html")),
                ),
                savedAt = o.optLong("savedAt"),
            )
        }.getOrNull()
    }

    /** Canonical ids of every article with a saved text copy. */
    suspend fun savedIds(ids: Collection<String>): Set<String> = withContext(Dispatchers.IO) {
        val names = dir.list()?.toHashSet() ?: return@withContext emptySet()
        ids.filter { hashName(canonical(it)) + ".json.gz" in names }.toSet()
    }
}

/**
 * Images shown inside articles, cached on disk for [MAX_AGE_MS] and then dropped. Lives in
 * the cache directory, so Android may also clear it earlier when storage runs low; that is
 * fine, an image is simply fetched again (or missing while offline).
 */
class ImageCache(context: Context, private val http: OkHttpClient) {
    private val dir = File(context.cacheDir, "article-images").apply { mkdirs() }

    data class Hit(val bytes: ByteArray, val mime: String)

    /** Serves [url] from disk, fetching and storing it first if needed. Null if unavailable. */
    fun get(url: String): Hit? {
        val f = File(dir, hashName(url))
        val meta = File(dir, hashName(url) + ".type")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE_MS) {
            return runCatching { Hit(f.readBytes(), meta.takeIf { it.exists() }?.readText() ?: guessMime(url)) }.getOrNull()
        }
        return runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                val bytes = body.bytes()
                val mime = body.contentType()?.let { "${it.type}/${it.subtype}" } ?: guessMime(url)
                val tmp = File(dir, f.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(f)
                meta.writeText(mime)
                Hit(bytes, mime)
            }
        }.getOrElse {
            // Offline: an expired copy is still better than nothing until pruning removes it.
            if (f.exists()) runCatching { Hit(f.readBytes(), guessMime(url)) }.getOrNull() else null
        }
    }

    /** Deletes images older than [MAX_AGE_MS]. Called once per app start. */
    suspend fun prune() = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }

    private fun guessMime(url: String): String = when (url.substringAfterLast('.').substringBefore('?').lowercase()) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    companion object {
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
