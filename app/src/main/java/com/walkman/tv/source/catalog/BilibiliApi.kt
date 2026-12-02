package com.walkman.tv.source.catalog

import com.walkman.tv.data.model.Quality
import com.walkman.tv.data.model.SourceID
import com.walkman.tv.data.model.Track
import org.json.JSONObject

class BilibiliApi(private val http: CatalogHttp) {
    private var cookie: String? = null
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private suspend fun cookie(): String {
        cookie?.let { return it }
        val c = runCatching {
            val j = JSONObject(http.getText("https://api.bilibili.com/x/frontend/finger/spi", mapOf("User-Agent" to ua)))
            val d = j.optJSONObject("data")
            "buvid3=${d?.optString("b_3").orEmpty()}; buvid4=${d?.optString("b_4").orEmpty()}"
        }.getOrDefault("")
        cookie = c; return c
    }
    private fun headers(referer: String): Map<String, String> = mapOf(
        "User-Agent" to ua, "Referer" to referer, "Origin" to "https://www.bilibili.com",
        "Cookie" to (cookie ?: ""),
    )
    suspend fun headersWithCookie(referer: String): Map<String, String> { cookie(); return headers(referer) }

    suspend fun search(keyword: String, page: Int): List<Track> {
        BV_REGEX.find(keyword)?.value?.let { bv -> return videoTracks(bv) }
        cookie()
        val url = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=${java.net.URLEncoder.encode(keyword,"UTF-8")}&page=$page"
        val j = JSONObject(http.getText(url, headers("https://search.bilibili.com/")))
        val result = j.optJSONObject("data")?.optJSONArray("result") ?: return emptyList()
        val out = mutableListOf<Track>()
        for (i in 0 until result.length()) {
            val d = result.optJSONObject(i) ?: continue
            val bvid = d.optString("bvid"); if (bvid.isEmpty()) continue
            val title = d.optString("title").replace(Regex("<[^>]+>"), "").decodeHtmlEntities()
            val pic = d.optString("pic").let { if (it.startsWith("//")) "https:$it" else it }
            val extras = mutableMapOf("bvid" to bvid, "mvId" to bvid)
            d.optString("aid").takeIf { it.isNotEmpty() }?.let { extras["aid"] = it }
            out.add(Track(id=Track.makeID(SourceID.BI,bvid), name=title, singer=d.optString("author"),
                albumName=null, source=SourceID.BI, songmid=bvid,
                duration=parseDuration(d.optString("duration")), picURL=pic.ifEmpty{null},
                qualities=listOf(Quality.K128,Quality.K320), extras=extras))
        }
        return out
    }

    suspend fun audioUrl(track: Track): String {
        cookie()
        val bvid = track.extras["bvid"] ?: track.songmid
        var cid = track.extras["cid"]
        if (cid.isNullOrEmpty()) {
            val v = JSONObject(http.getText("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", headers("https://www.bilibili.com/")))
            cid = v.optJSONObject("data")?.optString("cid")
        }
        if (cid.isNullOrEmpty()) throw IllegalStateException("无法获取 B站视频 cid")
        val p = JSONObject(http.getText("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&fnval=16", headers("https://www.bilibili.com/")))
        val audios = p.optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("audio") ?: throw IllegalStateException("B站未返回音频流")
        if (audios.length() == 0) throw IllegalStateException("B站音频流为空")
        var best: JSONObject? = null; var bestBw = -1L
        for (i in 0 until audios.length()) { val a = audios.optJSONObject(i) ?: continue; val bw = a.optLong("bandwidth",0); if (bw > bestBw) { bestBw=bw; best=a } }
        val url = best?.optString("baseUrl") ?: throw IllegalStateException("B站音频地址为空")
        if (url.isEmpty()) throw IllegalStateException("B站音频地址为空")
        return url
    }

    private fun parseDuration(s: String): Int? {
        if (s.isEmpty()) return null
        val parts = s.split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) { 2 -> parts[0]*60+parts[1]; 3 -> parts[0]*3600+parts[1]*60+parts[2]; else -> null }
    }

    suspend fun videoTrack(bvid: String): Track? = videoTracks(bvid).firstOrNull()

    suspend fun videoTracks(bvid: String): List<Track> {
        cookie()
        val d = runCatching { JSONObject(http.getText("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", headers("https://www.bilibili.com/"))).optJSONObject("data") }.getOrNull() ?: return emptyList()
        val owner = d.optJSONObject("owner")?.optString("name").orEmpty()
        val pic = d.optString("pic").ifEmpty { null }
        val pages = d.optJSONArray("pages"); val out = mutableListOf<Track>()
        if (pages != null && pages.length() > 0) {
            for (i in 0 until pages.length()) {
                val pg = pages.optJSONObject(i) ?: continue
                val cid = pg.optString("cid"); if (cid.isEmpty()) continue
                val part = pg.optString("part").ifEmpty { d.optString("title") }
                out.add(Track(id=Track.makeID(SourceID.BI,"${bvid}_p${pg.optInt("page",i+1)}"), name=part, singer=owner,
                    albumName=d.optString("title"), source=SourceID.BI, songmid=bvid,
                    duration=pg.optInt("duration").takeIf{it>0}, picURL=pic,
                    qualities=listOf(Quality.K128,Quality.K320), extras=mutableMapOf("bvid" to bvid,"cid" to cid,"mvId" to bvid)))
            }
        }
        if (out.isEmpty()) {
            val cid = d.optString("cid"); val extras = mutableMapOf("bvid" to bvid, "mvId" to bvid)
            if (cid.isNotEmpty()) extras["cid"] = cid
            out.add(Track(id=Track.makeID(SourceID.BI,bvid), name=d.optString("title"), singer=owner,
                albumName=null, source=SourceID.BI, songmid=bvid,
                duration=d.optInt("duration").takeIf{it>0}, picURL=pic,
                qualities=listOf(Quality.K128,Quality.K320), extras=extras))
        }
        return out
    }

    suspend fun videoUrl(track: Track): String? {
        cookie()
        val bvid = track.extras["bvid"] ?: track.songmid
        val cid = track.extras["cid"] ?: runCatching { JSONObject(http.getText("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", headers("https://www.bilibili.com/"))).optJSONObject("data")?.optString("cid") }.getOrNull() ?: return null
        val p = runCatching { JSONObject(http.getText("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=64&fnval=1", headers("https://www.bilibili.com/"))) }.getOrNull() ?: return null
        val durl = p.optJSONObject("data")?.optJSONArray("durl") ?: return null
        if (durl.length() == 0) return null
        return durl.optJSONObject(0)?.optString("url")?.takeIf { it.isNotEmpty() }
    }

    companion object { val BV_REGEX = Regex("BV[0-9A-Za-z]{10}") }
}

class BilibiliSearch(private val http: CatalogHttp) : SongCatalog {
    override val source = SourceID.BI
    private val api = BilibiliApi(http)
    override suspend fun search(keyword: String, page: Int): List<Track> = api.search(keyword, page)
}
