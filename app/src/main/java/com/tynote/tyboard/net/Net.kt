package com.tynote.tyboard.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Tiny HTTP helper. Used ONLY by the opt-in online features (translation, GIF search) and only
 * after the user has explicitly enabled them in settings. Ordinary typing never touches the network.
 */
object Http {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun <T> async(work: () -> T, done: (Result<T>) -> Unit) {
        pool.execute {
            val r = runCatching(work)
            main.post { done(r) }
        }
    }

    /** Hard limit on any single response, so a hostile server cannot exhaust memory or storage. */
    const val MAX_BYTES = 6 * 1024 * 1024

    /** Opens a connection ONLY for https URLs. Plain http is refused so typed text can never leave unencrypted. */
    fun open(url: String): HttpURLConnection {
        val u = URL(url)
        require(u.protocol.equals("https", ignoreCase = true)) { "Only https:// connections are allowed" }
        val c = u.openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        return c
    }

    fun get(url: String, timeoutMs: Int = 10000): String {
        val c = open(url)
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.requestMethod = "GET"
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Tyboard/1.0")
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { readAll(it) }.toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    fun postJson(url: String, body: JSONObject, timeoutMs: Int = 15000): String {
        val c = open(url)
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Tyboard/1.0")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { readAll(it) }.toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    fun download(url: String, target: File, timeoutMs: Int = 20000) {
        val c = open(url)
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", "Tyboard/1.0")
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            target.parentFile?.mkdirs()
            c.inputStream.use { input -> target.outputStream().use { out -> copyLimited(input, out) } }
        } finally {
            c.disconnect()
        }
    }

    fun bytes(url: String, timeoutMs: Int = 12000): ByteArray {
        val c = open(url)
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", "Tyboard/1.0")
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { readAll(it) }
        } finally {
            c.disconnect()
        }
    }

    private fun readAll(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        copyLimited(input, out)
        return out.toByteArray()
    }

    private fun copyLimited(input: InputStream, out: java.io.OutputStream) {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw java.io.IOException("Response too large")
            out.write(buf, 0, n)
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/** Image thumbnails with a small in-memory cache. */
object ImageCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(url: String, done: (Bitmap?) -> Unit) {
        cache.get(url)?.let {
            done(it)
            return
        }
        Http.async({
            val data = Http.bytes(url)
            BitmapFactory.decodeByteArray(data, 0, data.size)
        }) { r ->
            val bmp = r.getOrNull()
            if (bmp != null) cache.put(url, bmp)
            done(bmp)
        }
    }
}

object Translator {
    /** Languages supported by the picker (code, label). */
    private const val MYMEMORY = "https://api.mymemory.translated.net/get"

    /** MyMemory accepts at most ~500 bytes per request, so long text is split on whitespace. */
    fun chunk(text: String, maxLen: Int = 450): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val out = ArrayList<String>()
        var rest = text
        while (rest.length > maxLen) {
            var cut = rest.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), maxLen)
            if (cut < maxLen / 3) cut = rest.lastIndexOf(' ', maxLen)
            if (cut < maxLen / 3) cut = maxLen - 1
            out.add(rest.substring(0, cut + 1))
            rest = rest.substring(cut + 1)
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    private fun myMemoryCode(code: String): String = when (code) {
        "zh" -> "zh-CN"
        "auto" -> "Autodetect"
        else -> code
    }

    private fun unescape(s: String): String =
        androidx.core.text.HtmlCompat.fromHtml(s, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY).toString()

    /** Turns an exception into text a user can act on. */
    fun userMessage(e: Throwable): String = when {
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "No internet connection"
        e is java.net.SocketTimeoutException -> "The translation service timed out. Try again"
        e is IllegalStateException -> e.message ?: "Translation is not set up"
        e.message?.contains("429") == true || e.message?.contains("LIMIT", ignoreCase = true) == true ->
            "Daily free translation limit reached. Try later or use your own LibreTranslate server"
        else -> e.message ?: "Network error"
    }

    /** Blocking call: run on a background thread (see [Http.async]). */
    fun translate(settings: Settings, text: String, source: String, target: String): String {
        if (!settings.bool(K.TR_ENABLED)) throw IllegalStateException("Translation is turned off in settings")
        val provider = settings.str(K.TR_PROVIDER)
        if (source == target) throw IllegalStateException("Choose two different languages")
        val sb = StringBuilder()
        for (part in chunk(text)) {
            if (provider == "libre") {
                val base = settings.str(K.TR_LIBRE_URL).trim().trimEnd('/')
                if (base.isEmpty()) throw IllegalStateException("Set your LibreTranslate server URL in settings")
                val body = JSONObject()
                    .put("q", part).put("source", source).put("target", target).put("format", "text")
                val key = settings.str(K.TR_LIBRE_KEY)
                if (key.isNotEmpty()) body.put("api_key", key)
                val resp = JSONObject(Http.postJson("$base/translate", body))
                sb.append(resp.getString("translatedText"))
            } else {
                val pair = myMemoryCode(source) + "|" + myMemoryCode(target)
                val resp = JSONObject(Http.get("$MYMEMORY?q=${Http.enc(part)}&langpair=${Http.enc(pair)}"))
                val status = resp.optInt("responseStatus", 200)
                if (status != 200) throw java.io.IOException(resp.optString("responseDetails", "Translation failed"))
                val out = resp.getJSONObject("responseData").getString("translatedText")
                if (out.startsWith("MYMEMORY WARNING", ignoreCase = true) || out.startsWith("PLEASE SELECT", ignoreCase = true)) {
                    throw java.io.IOException(out)
                }
                sb.append(unescape(out))
            }
        }
        return sb.toString()
    }
}

data class GifResult(val id: String, val previewUrl: String, val fullUrl: String, val pageUrl: String, val width: Int, val height: Int)

object Giphy {
    private const val BASE = "https://api.giphy.com/v1/gifs"

    private fun parse(json: String): List<GifResult> {
        val data = JSONObject(json).getJSONArray("data")
        val out = ArrayList<GifResult>()
        for (i in 0 until data.length()) {
            val o = data.getJSONObject(i)
            val images = o.getJSONObject("images")
            val prev = images.optJSONObject("fixed_height_small") ?: images.optJSONObject("fixed_height") ?: continue
            val full = images.optJSONObject("downsized") ?: images.optJSONObject("fixed_height") ?: prev
            out.add(
                GifResult(
                    o.getString("id"),
                    prev.getString("url"),
                    full.getString("url"),
                    o.optString("url"),
                    prev.optString("width", "100").toIntOrNull() ?: 100,
                    prev.optString("height", "100").toIntOrNull() ?: 100
                )
            )
        }
        return out
    }

    /** Blocking. [query] empty gives trending GIFs. */
    fun fetch(settings: Settings, query: String): List<GifResult> {
        if (!settings.bool(K.GIF_ENABLED)) throw IllegalStateException("GIF search is turned off in settings")
        val key = settings.str(K.GIPHY_KEY).trim()
        if (key.isEmpty()) throw IllegalStateException("Add your Giphy API key in settings")
        val url = if (query.isBlank()) {
            "$BASE/trending?api_key=${Http.enc(key)}&limit=24&rating=g"
        } else {
            "$BASE/search?api_key=${Http.enc(key)}&q=${Http.enc(query)}&limit=24&rating=g"
        }
        return parse(Http.get(url))
    }
}
