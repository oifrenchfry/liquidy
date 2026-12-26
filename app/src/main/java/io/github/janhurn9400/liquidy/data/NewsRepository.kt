package io.github.janhurn9400.liquidy.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Stories for the News widget. The default is Global Voices, whose text is free to reuse with credit (CC BY), in the
 * device's language where it has an edition; a widget can also show any RSS or Atom feed the user enters.
 */
object NewsRepository {
    data class Story(val title: String, val source: String, val link: String, val published: Long, val image: String = "", val topic: String = "")

    const val DEFAULT_SITE = "https://globalvoices.org/"
    const val DEFAULT_NAME = "Global Voices"
    private const val DEFAULT_CREDIT = "$DEFAULT_NAME · CC BY"
    private const val ENGLISH = "https://globalvoices.org/feed/"
    private val EDITIONS = setOf("ar", "de", "es", "fr", "it", "pt", "ru")

    // by widget setting: "" is the default feed
    private val feeds = mutableStateMapOf<String, List<Story>>()
    private val fetched = HashMap<String, Long>()
    private val lock = Mutex()
    private val pictures = mutableStateMapOf<String, ImageBitmap>()
    private const val PICTURE_MAX_BYTES = 1_500_000
    private const val PICTURE_PX = 400

    fun picture(story: Story): ImageBitmap? = pictures[story.image]

    fun stories(config: String?): List<Story> = feeds[key(config)].orEmpty()

    private fun key(config: String?) = config?.let { feedAddress(it) }.orEmpty()

    fun defaultUrl(locale: Locale = Locale.getDefault()): String =
        if (locale.language in EDITIONS) "https://${locale.language}.globalvoices.org/feed/" else ENGLISH

    /** What the user typed as a feed address, or null if it is not one. Only https is fetched. */
    fun feedAddress(typed: String): String? {
        val t = typed.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val url = when {
            t.startsWith("https://", true) -> "https://" + t.substring(8)
            "://" in t -> return null
            else -> "https://$t"
        }
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return null
        return url.takeIf { '.' in host }
    }

    suspend fun refresh(context: Context, config: String? = null, maxAgeMs: Long = 30 * 60_000L) = lock.withLock {
        val prefs = context.applicationContext.getSharedPreferences("news", Context.MODE_PRIVATE)
        val key = key(config)
        val url = key.ifEmpty { defaultUrl() }
        val credit = if (key.isEmpty()) DEFAULT_CREDIT else null
        if (key !in feeds) prefs.getString(url, null)?.let { feeds[key] = withContext(Dispatchers.Default) { parse(it, credit) } }
        if (System.currentTimeMillis() - (fetched[url] ?: 0L) < maxAgeMs) return@withLock
        var body = withContext(Dispatchers.IO) { httpGet(url) }
        var new = body?.let { withContext(Dispatchers.Default) { parse(it, credit) } }.orEmpty()
        // a language edition that doesn't answer: the English one
        if (new.isEmpty() && key.isEmpty() && url != ENGLISH) {
            body = withContext(Dispatchers.IO) { httpGet(ENGLISH) }
            new = body?.let { withContext(Dispatchers.Default) { parse(it, credit) } }.orEmpty()
        }
        if (new.isEmpty()) return@withLock
        feeds[key] = new; fetched[url] = System.currentTimeMillis()
        prefs.edit().putString(url, body).apply()
    }

    /**
     * A story's picture is only loaded from the site the feed itself comes from, so reading a feed never contacts another
     * server. A redirect is followed only if it stays there.
     */
    fun sameSite(image: String, feed: String): Boolean {
        fun host(url: String) = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull()
        val from = host(feed)?.removePrefix("www.")?.removePrefix("feeds.") ?: return false
        // the language editions of the default feed share their pictures
        val site = if (from.endsWith(".globalvoices.org")) "globalvoices.org" else from
        val to = host(image) ?: return false
        return image.startsWith("https://") && (to == site || to.endsWith(".$site"))
    }

    /** Loads the pictures of the first [count] stories, from the app's cache where it has them. */
    suspend fun loadPictures(context: Context, config: String?, count: Int) = withContext(Dispatchers.IO) {
        val feed = key(config).ifEmpty { defaultUrl() }
        val folder = File(context.cacheDir, "news").apply { mkdirs() }
        stories(config).take(count).filter { it.image !in pictures && sameSite(it.image, feed) }.forEach { story ->
            runCatching {
                val file = File(folder, Integer.toHexString(story.image.hashCode()))
                val bytes = if (file.exists()) file.readBytes() else download(story.image, feed)?.also { file.writeBytes(it) } ?: return@runCatching
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / PICTURE_PX) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let { pictures[story.image] = it.asImageBitmap() }
            }
        }
        folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(40)?.forEach { it.delete() }
    }

    /** Redirects are followed by hand, and only while they stay on the feed's site. */
    private fun download(url: String, feed: String, hops: Int = 3): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Liquidy")
        return try {
            val code = c.responseCode
            if (code in 300..399) {
                val next = c.getHeaderField("Location")?.let { URL(URL(url), it).toString() }
                if (hops > 0 && next != null && sameSite(next, feed)) download(next, feed, hops - 1) else null
            } else if (code != 200) null
            else c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                while (out.size() <= PICTURE_MAX_BYTES) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
                out.toByteArray().takeIf { it.size <= PICTURE_MAX_BYTES }
            }
        } finally { c.disconnect() }
    }

    /** RSS or Atom. [credit] names the source of every story; without it the story's own source or the feed's title. */
    fun parse(body: String, credit: String? = null, limit: Int = 12): List<Story> = runCatching {
        // a feed has no use for its own entities, and nested ones expand until the memory is gone
        if ("<!ENTITY" in body) return emptyList()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(body.byteInputStream())
        var items = document.getElementsByTagName("item")
        if (items.length == 0) items = document.getElementsByTagName("entry")
        val feedTitle = document.getElementsByTagName("title").item(0)?.textContent?.trim().orEmpty()
        (0 until minOf(items.length, limit)).mapNotNull { i ->
            val item = items.item(i) as Element
            fun text(tag: String) = item.getElementsByTagName(tag).item(0)?.textContent?.trim().orEmpty()
            val own = text("source").takeIf { item.tagName == "item" }.orEmpty()
            // aggregators append " - Source" to every headline
            val title = if (own.isEmpty()) text("title") else text("title").removeSuffix(" - $own")
            val author = text("dc:creator")
            val source = when {
                credit != null -> listOf(credit, author).filter { it.isNotEmpty() }.joinToString(" · ")
                else -> own.ifEmpty { feedTitle }
            }
            val link = text("link").ifEmpty { atomLink(item) }
            val date = text("pubDate")
            val time = runCatching {
                if (date.isNotEmpty()) ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                else ZonedDateTime.parse(text("updated"), DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
            }.getOrDefault(0L)
            if (title.isBlank() || !link.startsWith("https://")) null else Story(title, source, link, time, pictureLink(item), topicOf(item))
        }
    }.getOrDefault(emptyList())

    /** The first category a feed files a story under: text in RSS, the "label" or "term" attribute in Atom. */
    private fun topicOf(item: Element): String {
        val e = item.getElementsByTagName("category").item(0) as? Element ?: return ""
        return e.textContent.trim().ifEmpty { e.getAttribute("label").ifEmpty { e.getAttribute("term") } }
            .takeUnless { it.equals("Uncategorized", true) || "://" in it }.orEmpty()
    }

    /** The picture a feed gives for a story: Media RSS or an image enclosure. */
    private fun pictureLink(item: Element): String {
        for (tag in listOf("media:thumbnail", "media:content", "enclosure")) {
            val found = item.getElementsByTagName(tag)
            for (i in 0 until found.length) {
                val e = found.item(i) as Element
                val type = e.getAttribute("type") + e.getAttribute("medium")
                val url = e.getAttribute("url")
                if (url.isNotEmpty() && (tag == "media:thumbnail" || "image" in type || (tag == "media:content" && type.isEmpty()))) return url
            }
        }
        return ""
    }

    private fun atomLink(entry: Element): String {
        val links = entry.getElementsByTagName("link")
        return (0 until links.length).map { links.item(it) as Element }
            .firstOrNull { it.getAttribute("rel").let { rel -> rel.isEmpty() || rel == "alternate" } }?.getAttribute("href").orEmpty()
    }
}
