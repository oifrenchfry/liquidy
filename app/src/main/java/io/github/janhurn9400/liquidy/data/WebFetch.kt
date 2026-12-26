package io.github.janhurn9400.liquidy.data

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** No answer the widgets or the assistant read is anywhere near this. */
private const val MAX_ANSWER_BYTES = 4_000_000

/** The stream as text, or null past [max] bytes: a server that never stops sending must not take the launcher down. */
internal fun InputStream.readTextCapped(max: Int = MAX_ANSWER_BYTES): String? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toString("UTF-8")
        if (out.size() + n > max) return null
        out.write(buffer, 0, n)
    }
}

/** One GET for the widgets that read from the web; null on any error. Blocking, call it off the main thread. */
internal fun httpGet(url: String): String? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8000; c.readTimeout = 8000
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Liquidy")
    c.inputStream.use { it.readTextCapped() }
}.getOrNull()
