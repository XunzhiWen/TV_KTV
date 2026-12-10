package com.tvlyric.stage.lyrics

import android.content.Context
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class SongBundle(
    val info: SongInfo,
    val lyrics: Lyrics
)

class LyricRepository(context: Context) {
    private val cacheDir = File(context.filesDir, "lyrics_cache").apply { mkdirs() }
    private val memoryCache = LruCache<String, SongBundle>(64)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun fetchSongAndLyrics(
        title: String,
        artist: String,
        albumHint: String
    ): SongBundle = withContext(Dispatchers.IO) {
        val key = "${title.trim().lowercase()}|${artist.trim().lowercase()}"
        memoryCache.get(key)?.let { return@withContext it }
        readDiskCache(key)?.let {
            memoryCache.put(key, it)
            return@withContext it
        }

        val cleanedTitle = stripParentheticalSuffix(title)
        val queries = buildList {
            add(title.trim() to artist.trim())
            if (cleanedTitle.isNotBlank() && cleanedTitle != title.trim()) {
                add(cleanedTitle to artist.trim())
            }
        }

        var bestHit: SearchHit? = null
        for ((qTitle, qArtist) in queries) {
            val kw = listOf(qTitle, qArtist).filter { it.isNotBlank() }.joinToString(" ")
            val hits = searchSongs(kw)
            bestHit = pickBestHit(hits, qTitle, qArtist)
            if (bestHit != null) break
        }

        var coverUrl: String? = null
        var albumName = albumHint
        var durationMs = 0L
        var hash: String? = null

        if (bestHit != null) {
            hash = bestHit.hash
            durationMs = bestHit.durationSec * 1000L
            if (albumName.isBlank() && bestHit.albumName.isNotBlank()) {
                albumName = bestHit.albumName
            }
            val songDetail = fetchSongInfo(bestHit.hash)
            if (songDetail != null) {
                coverUrl = songDetail.albumImg?.takeIf { it.isNotBlank() }
                    ?: songDetail.imgUrl?.takeIf { it.isNotBlank() }
                if (albumName.isBlank() && !songDetail.albumName.isNullOrBlank()) {
                    albumName = songDetail.albumName
                }
            }
        }

        if (coverUrl.isNullOrBlank()) {
            val itunes = fetchItunesFallback(cleanedTitle.ifBlank { title }, artist)
            if (itunes != null) {
                coverUrl = itunes.first
                if (albumName.isBlank()) albumName = itunes.second.orEmpty()
            }
        }

        // Try KRC word-by-word lyrics
        var lyrics = Lyrics.EMPTY
        for ((qTitle, qArtist) in queries) {
            val kw = listOf(qArtist, qTitle).filter { it.isNotBlank() }.joinToString(" - ")
            val krc = fetchKrcLyrics(kw, durationMs, hash)
            if (krc != null && krc.lines.isNotEmpty()) {
                lyrics = krc
                break
            }
        }

        // Fallback to LRCLIB
        if (lyrics.lines.isEmpty()) {
            for ((qTitle, qArtist) in queries) {
                val lrc = fetchLrclib(qTitle, qArtist, durationMs / 1000L)
                if (lrc != null && lrc.lines.isNotEmpty()) {
                    lyrics = lrc
                    break
                }
            }
        }

        val info = SongInfo(
            title = title,
            artist = artist,
            albumName = albumName,
            coverUrl = coverUrl,
            hash = hash,
            durationMs = durationMs
        )
        val bundle = SongBundle(info = info, lyrics = lyrics)
        memoryCache.put(key, bundle)
        if (lyrics.lines.isNotEmpty() || !coverUrl.isNullOrBlank()) {
            writeDiskCache(key, bundle)
        }
        bundle
    }

    private data class SearchHit(
        val songName: String,
        val singerName: String,
        val albumName: String,
        val hash: String,
        val durationSec: Long
    )

    private fun searchSongs(keyword: String): List<SearchHit> {
        val url = "http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=" +
            "${enc(keyword)}&page=1&pagesize=10&showtype=1"
        val body = getString(url) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(body).optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val h = o.optString("hash", "")
                    if (h.isBlank()) continue
                    add(
                        SearchHit(
                            songName = o.optString("songname", ""),
                            singerName = o.optString("singername", ""),
                            albumName = o.optString("album_name", ""),
                            hash = h,
                            durationSec = o.optLong("duration", 0L)
                        )
                    )
                }
            }
        }.getOrElse {
            Log.w(TAG, "searchSongs parse error: ${it.message}")
            emptyList()
        }
    }

    private fun pickBestHit(hits: List<SearchHit>, title: String, artist: String): SearchHit? {
        if (hits.isEmpty()) return null
        val tNorm = normalize(title)
        val aNorm = normalize(artist)
        var best: SearchHit? = null
        var bestScore = -1
        for (hit in hits) {
            val ht = normalize(hit.songName)
            val ha = normalize(hit.singerName)
            var score = 0
            if (ht == tNorm) score += 60
            else if (ht.contains(tNorm) || tNorm.contains(ht)) score += 30
            if (aNorm.isNotBlank()) {
                if (ha == aNorm) score += 40
                else if (ha.contains(aNorm) || aNorm.contains(ha)) score += 20
            }
            if (score > bestScore) {
                bestScore = score
                best = hit
            }
        }
        return best ?: hits.first()
    }

    private data class SongInfoDetail(
        val albumImg: String?,
        val imgUrl: String?,
        val albumName: String?
    )

    private fun fetchSongInfo(hash: String): SongInfoDetail? {
        val url = "http://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=${enc(hash)}"
        val body = getString(url) ?: return null
        return runCatching {
            val o = JSONObject(body)
            val albumImg = o.optString("album_img", "").replace("{size}", "480").takeIf { it.isNotBlank() }
            val imgUrl = o.optString("imgUrl", "").replace("{size}", "480").takeIf { it.isNotBlank() }
            val albumName = o.optString("album_name", "").takeIf { it.isNotBlank() }
            SongInfoDetail(albumImg, imgUrl, albumName)
        }.getOrNull()
    }

    private fun fetchKrcLyrics(keyword: String, durationMs: Long, hash: String?): Lyrics? {
        val durParam = if (durationMs > 0) "&duration=$durationMs" else ""
        val hashParam = if (!hash.isNullOrBlank()) "&hash=${enc(hash)}" else ""
        val searchUrl = "http://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${enc(keyword)}$durParam$hashParam"
        val searchBody = getString(searchUrl) ?: return null
        val candidate = runCatching {
            val arr = JSONObject(searchBody).optJSONArray("candidates") ?: return null
            if (arr.length() == 0) return null
            arr.optJSONObject(0)
        }.getOrNull() ?: return null

        val id = candidate.optString("id", "")
        val accesskey = candidate.optString("accesskey", "")
        if (id.isBlank() || accesskey.isBlank()) return null

        val dlUrl = "http://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(id)}&accesskey=${enc(accesskey)}&fmt=krc&charset=utf8"
        val dlBody = getString(dlUrl) ?: return null
        val b64 = runCatching { JSONObject(dlBody).optString("content", "") }.getOrNull()
        if (b64.isNullOrBlank()) return null

        return runCatching {
            Krc.parse(Krc.decrypt(b64))
        }.onFailure {
            Log.w(TAG, "KRC decrypt/parse failed: ${it.message}")
        }.getOrNull()
    }

    private fun fetchLrclib(title: String, artist: String, durationSec: Long): Lyrics? {
        val durParam = if (durationSec > 0) "&duration=$durationSec" else ""
        val url = "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}$durParam"
        val body = getString(url) ?: return null
        val synced = runCatching { JSONObject(body).optString("syncedLyrics", "") }.getOrNull()
        if (synced.isNullOrBlank()) return null
        return runCatching { LrcParser.parse(synced) }.getOrNull()
    }

    private fun fetchItunesFallback(title: String, artist: String): Pair<String, String?>? {
        val term = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        for (country in listOf("us", "cn")) {
            val url = "https://itunes.apple.com/search?term=${enc(term)}&entity=song&country=$country&limit=1"
            val body = getString(url) ?: continue
            val hit = runCatching {
                val results = JSONObject(body).optJSONArray("results") ?: return@runCatching null
                if (results.length() == 0) return@runCatching null
                val first = results.optJSONObject(0) ?: return@runCatching null
                val art = first.optString("artworkUrl100", "").replace("100x100", "600x600")
                if (art.isBlank()) return@runCatching null
                val col = first.optString("collectionName", "").takeIf { it.isNotBlank() }
                art to col
            }.getOrNull()
            if (hit != null) return hit
        }
        return null
    }

    private fun getString(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        }.onFailure {
            Log.d(TAG, "HTTP failed ($url): ${it.message}")
        }.getOrNull()
    }

    private fun cacheFile(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
        return File(cacheDir, "$hex.json")
    }

    private fun readDiskCache(key: String): SongBundle? {
        val f = cacheFile(key)
        if (!f.exists()) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val infoObj = o.getJSONObject("info")
            val info = SongInfo(
                title = infoObj.optString("title", ""),
                artist = infoObj.optString("artist", ""),
                albumName = infoObj.optString("albumName", ""),
                coverUrl = infoObj.optString("coverUrl", "").takeIf { it.isNotBlank() },
                hash = infoObj.optString("hash", "").takeIf { it.isNotBlank() },
                durationMs = infoObj.optLong("durationMs", 0L)
            )
            val lyrObj = o.getJSONObject("lyrics")
            val linesArr = lyrObj.optJSONArray("lines") ?: JSONArray()
            val lines = List(linesArr.length()) { i ->
                val lo = linesArr.getJSONObject(i)
                val wArr = lo.getJSONArray("words")
                val words = List(wArr.length()) { j ->
                    val wo = wArr.getJSONObject(j)
                    LyricWord(wo.getLong("s"), wo.getLong("d"), wo.getString("t"))
                }
                LyricLine(
                    startMs = lo.getLong("s"),
                    durationMs = lo.getLong("d"),
                    words = words,
                    translation = lo.optString("tr", "").takeIf { it.isNotBlank() }
                )
            }
            SongBundle(
                info = info,
                lyrics = Lyrics(
                    title = lyrObj.optString("title", ""),
                    artist = lyrObj.optString("artist", ""),
                    album = lyrObj.optString("album", ""),
                    lines = lines,
                    source = lyrObj.optString("source", "")
                )
            )
        }.getOrNull()
    }

    private fun writeDiskCache(key: String, bundle: SongBundle) {
        runCatching {
            val infoObj = JSONObject().apply {
                put("title", bundle.info.title)
                put("artist", bundle.info.artist)
                put("albumName", bundle.info.albumName)
                put("coverUrl", bundle.info.coverUrl.orEmpty())
                put("hash", bundle.info.hash.orEmpty())
                put("durationMs", bundle.info.durationMs)
            }
            val linesArr = JSONArray().apply {
                for (l in bundle.lyrics.lines) {
                    val wArr = JSONArray().apply {
                        for (w in l.words) {
                            put(JSONObject().apply {
                                put("s", w.startMs)
                                put("d", w.durationMs)
                                put("t", w.text)
                            })
                        }
                    }
                    put(JSONObject().apply {
                        put("s", l.startMs)
                        put("d", l.durationMs)
                        put("words", wArr)
                        put("tr", l.translation.orEmpty())
                    })
                }
            }
            val lyrObj = JSONObject().apply {
                put("title", bundle.lyrics.title)
                put("artist", bundle.lyrics.artist)
                put("album", bundle.lyrics.album)
                put("source", bundle.lyrics.source)
                put("lines", linesArr)
            }
            val root = JSONObject().apply {
                put("info", infoObj)
                put("lyrics", lyrObj)
            }
            cacheFile(key).writeText(root.toString())
        }
    }

    companion object {
        private const val TAG = "KTV-LyricRepo"

        fun stripParentheticalSuffix(title: String): String {
            return title
                .replace(Regex("""\s*[\(（][^)）]*[\)）]\s*$"""), "")
                .trim()
        }

        private fun normalize(s: String): String {
            return stripParentheticalSuffix(s)
                .lowercase()
                .replace(Regex("""[\s\-_.·'"]+"""), "")
        }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
