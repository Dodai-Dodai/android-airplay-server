package io.github.jqssun.airplay.audio

import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

/**
 * Time-synced lyrics from LRCLIB. AirPlay senders don't transmit lyrics, so they are looked up
 * by title, artist, album and duration.
 */
object Lyrics {
    private const val TAG = "Lyrics"
    private const val BASE = "https://lrclib.net/api"
    private const val USER_AGENT = "android-airplay-server (https://github.com/jqssun/android-airplay-server)"
    private const val TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 2_000_000
    // versions of a song differ in length: a larger gap means different timing
    private const val MAX_DURATION_GAP_S = 3.0
    // shorter instrumental gaps aren't worth a line of their own
    private const val MIN_GAP_MS = 5_000L

    private val cache = LruCache<String, List<LyricLine>>(50)

    /** Empty when there are no synced lyrics for the track. */
    suspend fun find(track: TrackInfo): List<LyricLine> {
        if (track.title.isBlank() || track.artist.isBlank()) return emptyList()
        val key = listOf(track.title, track.artist, track.album, track.durationMs / 1000).joinToString("\u0000")
        cache.get(key)?.let { return it }
        repeat(2) { attempt ->
            try {
                val found = withContext(Dispatchers.IO) { _lookup(track) }
                Log.i(TAG, "synced lines: ${found.size}")
                cache.put(key, found)
                return found
            } catch (e: IOException) {
                Log.w(TAG, "lookup failed (attempt ${attempt + 1}): ${e.javaClass.simpleName}")
                delay(3_000)
            }
        }
        return emptyList()
    }

    private fun _lookup(track: TrackInfo): List<LyricLine> {
        val seconds = track.durationMs / 1000.0
        if (seconds > 0) {
            _get("/get", "track_name" to track.title, "artist_name" to track.artist,
                "album_name" to track.album, "duration" to Math.round(seconds).toString())
                ?.let { parse(JSONObject(it).optSynced()) }
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        for (title in listOf(track.title, _plain(track.title)).distinct()) {
            _best(_get("/search", "track_name" to title, "artist_name" to track.artist), track)?.let { return it }
        }
        // stores localize artist names (Oasis is オアシス in Japan): match by album instead
        if (track.album.isNotBlank()) {
            _best(_get("/search", "track_name" to _plain(track.title), "album_name" to _plain(track.album)), track)
                ?.let { return it }
        }
        return emptyList()
    }

    private fun _best(body: String?, track: TrackInfo): List<LyricLine>? {
        val hits = JSONArray(body ?: return null)
        val seconds = track.durationMs / 1000.0
        val title = _normalize(track.title)
        return (0 until hits.length()).map { hits.getJSONObject(it) }
            .filter { it.optSynced().isNotEmpty() && _normalize(it.optString("trackName")) == title }
            .map { it to if (seconds > 0) abs(it.optDouble("duration", 0.0) - seconds) else 0.0 }
            .filter { it.second <= MAX_DURATION_GAP_S }
            .sortedBy { it.second }
            .firstNotNullOfOrNull { (hit, _) -> parse(hit.optSynced()).takeIf { it.isNotEmpty() } }
    }

    private fun JSONObject.optSynced() = if (isNull("syncedLyrics")) "" else optString("syncedLyrics")

    private val SUFFIX = Regex("""(?<=\S)\s*[(\[（【][^)\]）】]*[)\]）】]\s*$""")

    // "Song (feat. X) - Remastered 2011" -> "Song"; leading brackets are part of the name
    private fun _plain(name: String): String {
        var s = name.replace(Regex("""\s+-\s+.*$"""), "")
        while (true) {
            val t = SUFFIX.replace(s, "")
            if (t == s) return s.trim().ifEmpty { name }
            s = t
        }
    }

    private fun _normalize(title: String): String {
        val folded = Normalizer.normalize(_plain(title), Normalizer.Form.NFKC).lowercase()
        return folded.filter { it.isLetterOrDigit() }.ifEmpty { folded }
    }

    /** null when not found; throws on failures worth retrying. */
    private fun _get(path: String, vararg params: Pair<String, String>): String? {
        val query = params.filter { it.second.isNotBlank() }
            .joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
        val conn = URL("$BASE$path?$query").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            val code = conn.responseCode
            if (code in 400..499 && code != 429) return null
            if (code != 200) throw IOException("HTTP $code")
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16_384)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("response too large")
                }
            }
            return out.toString("UTF-8")
        } finally {
            conn.disconnect()
        }
    }

    private val STAMP = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    /** Parses LRC; an empty text marks an instrumental gap. */
    fun parse(lrc: String): List<LyricLine> {
        val lines = lrc.lineSequence().flatMap { raw ->
            val stamps = generateSequence(STAMP.matchAt(raw, 0)) { STAMP.matchAt(raw, it.range.last + 1) }.toList()
            val text = stamps.lastOrNull()?.let { raw.substring(it.range.last + 1).trim() }.orEmpty()
            stamps.asSequence().map { m ->
                val (min, sec, frac) = m.destructured
                LyricLine(min.toLong() * 60_000 + sec.toLong() * 1000 + frac.padEnd(3, '0').toLong(), text)
            }
        }.sortedBy { it.timeMs }.toList()
        if (lines.none { it.text.isNotEmpty() }) return emptyList()
        return lines.filterIndexed { i, l ->
            l.text.isNotEmpty() || (i < lines.lastIndex && lines[i + 1].text.isNotEmpty() &&
                lines[i + 1].timeMs - l.timeMs >= MIN_GAP_MS)
        }
    }
}
