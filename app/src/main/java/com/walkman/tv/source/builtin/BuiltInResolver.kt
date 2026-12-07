package com.walkman.tv.source.builtin

import com.walkman.tv.data.model.Quality
import com.walkman.tv.data.model.SourceID
import com.walkman.tv.data.model.Track
import com.walkman.tv.source.catalog.BilibiliApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Direct platform endpoints used as a last-resort fallback (iOS `BuiltInResolver`).
 * Supports: Bilibili (BI), Kuwo (KW), NetEase (WY), QQ Music (TX).
 */
class BuiltInResolver(client: OkHttpClient, private val qqCookieProvider: () -> String = { "" }) {

    data class ResolvedURL(val url: String, val warning: String? = null)
    class ResolveException(message: String) : Exception(message)

    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val bilibili = BilibiliApi(com.walkman.tv.source.catalog.CatalogHttp(client))

    suspend fun resolve(track: Track, quality: Quality): ResolvedURL = withContext(Dispatchers.IO) {
        when (track.source) {
            SourceID.BI -> ResolvedURL(bilibili.audioUrl(track))
            SourceID.KW -> resolveKuwo(track.songmid, quality)
            SourceID.WY -> ResolvedURL(resolveNetEase(track.songmid))
            SourceID.TX -> ResolvedURL(resolveQQ(track, quality))
            else -> throw ResolveException("内置直连暂不支持 ${track.source.displayName}")
        }
    }

    // MARK: Kuwo

    private fun kuwoBR(q: Quality) = when (q) {
        Quality.K128 -> "128kmp3"
        Quality.K320 -> "320kmp3"
        Quality.FLAC -> "2000kflac"
        // Extended tiers (hires/atmos/atmos_plus/master) — Kuwo's anti.s convert_url path
        // only knows up to 4000khires. Anything fancier maps to the same Hi-Res request and
        // gets de-facto downgraded to 4000khires by the backend.
        Quality.FLAC24, Quality.HIRES, Quality.ATMOS, Quality.ATMOS_PLUS, Quality.MASTER -> "4000khires"
    }

    private fun resolveKuwo(songmid: String, quality: Quality): ResolvedURL {
        val preferred = kuwoBR(quality)
        var lastDRM: String? = null
        for (br in orderedKuwoBRs(preferred)) {
            runCatching { kuwoConvertURL3(songmid, br) }.getOrNull()?.let { u ->
                if (isKuwoDRMPlaceholder(u)) lastDRM = u else return ResolvedURL(u)
            }
        }
        runCatching { kuwoConvertURLLegacy(songmid, preferred) }.getOrNull()?.let { u ->
            if (isKuwoDRMPlaceholder(u)) lastDRM = u else return ResolvedURL(u)
        }
        lastDRM?.let {
            return ResolvedURL(it, "酷我对未授权请求只返回 DRM 占位音频。需要能解析真实 URL 的 v4 脚本才能听到原曲。")
        }
        throw ResolveException("该曲目可能是 VIP 或受限歌曲")
    }

    private fun orderedKuwoBRs(br: String): List<String> {
        val cascade = listOf("4000khires", "2000kflac", "320kmp3", "128kmp3")
        val idx = cascade.indexOf(br)
        return if (idx < 0) listOf(br) + cascade else cascade.subList(idx, cascade.size) + cascade.subList(0, idx)
    }

    private fun kuwoConvertURL3(songmid: String, br: String): String? {
        val url = "http://antiserver.kuwo.cn/anti.s?type=convert_url3&format=mp3&response=url&rid=$songmid&br=$br"
        val body = get(url) ?: return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (json.optInt("code", 200) != 200) return null
        return json.optString("url").ifEmpty { null }
    }

    private fun kuwoConvertURLLegacy(songmid: String, br: String): String? {
        val url = "http://antiserver.kuwo.cn/anti.s?format=mp3&rid=$songmid&type=convert_url&response=url&br=$br"
        val text = get(url)?.trim() ?: return null
        return if (text.startsWith("http")) text else null
    }

    private fun isKuwoDRMPlaceholder(url: String): Boolean =
        url.substringAfterLast('/').substringBefore('?') in KUWO_DRM_PLACEHOLDERS

    // MARK: NetEase

    private fun resolveNetEase(songmid: String): String {
        val req = Request.Builder()
            .url("https://music.163.com/song/media/outer/url?id=$songmid.mp3")
            .header("User-Agent", UA)
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code !in listOf(301, 302, 303)) throw ResolveException("HTTP ${resp.code}")
            val location = resp.header("Location") ?: throw ResolveException("未返回播放地址")
            if (location.contains("/404")) throw ResolveException("该曲目可能是 VIP 或受限歌曲")
            return location
        }
    }

    // MARK: QQ Music

    private fun qqFileType(q: Quality) = when (q) {
        Quality.K128 -> "M500"
        Quality.K320 -> "M800"
        Quality.FLAC -> "F000"
        Quality.FLAC24, Quality.HIRES -> "RS01"
        else -> "M500"
    }

    private fun resolveQQ(track: Track, quality: Quality): String {
        val mediaMid = track.extras["strMediaMid"] ?: track.songmid
        if (mediaMid.isEmpty()) throw ResolveException("QQ 歌曲缺少 media_mid")

        val fileType = qqFileType(quality)
        val fileName = "$fileType$mediaMid.${if (fileType == "F000" || fileType == "RS01") "flac" else "mp3"}"

        val payload = JSONObject()
            .put("req_0", JSONObject()
                .put("module", "vkey.GetVkeyServer")
                .put("method", "CgiGetVkey")
                .put("param", JSONObject()
                    .put("guid", "1234567890")
                    .put("songmid", org.json.JSONArray().put(track.songmid))
                    .put("songtype", org.json.JSONArray().put(0))
                    .put("uin", "0")
                    .put("loginflag", 1)
                    .put("platform", "20")
                    .put("filename", org.json.JSONArray().put(fileName))
                )
            )
            .put("comm", JSONObject()
                .put("uin", 0)
                .put("format", "json")
                .put("ct", 20)
                .put("cv", 0)
            )

        val cookie = qqCookieProvider()
        val reqBuilder = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("User-Agent", UA)
            .header("Referer", "https://y.qq.com/")
            .header("Content-Type", "application/json")
            .post(okhttp3.RequestBody.create("application/json".toMediaType(), payload.toString()))

        if (cookie.isNotEmpty()) {
            reqBuilder.header("Cookie", cookie)
        }

        val req = reqBuilder.build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ResolveException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw ResolveException("空响应")
            val json = JSONObject(body)
            val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: throw ResolveException("无效响应")
            val sip = data.optJSONArray("sip") ?: throw ResolveException("无服务器地址")
            val midurlinfo = data.optJSONArray("midurlinfo") ?: throw ResolveException("无 URL 信息")
            val info = midurlinfo.optJSONObject(0) ?: throw ResolveException("无歌曲 URL")
            val purl = info.optString("purl")
            if (purl.isEmpty()) throw ResolveException("该曲目可能是 VIP 或受限歌曲，无法获取播放地址")

            // Try each SIP server until one works
            for (i in 0 until sip.length()) {
                val server = sip.optString(i)
                if (server.isNotEmpty()) {
                    val url = "$server$purl"
                    // Verify URL is accessible with a HEAD request
                    val headReq = Request.Builder().url(url).head().header("User-Agent", UA).build()
                    client.newCall(headReq).execute().use { headResp ->
                        if (headResp.isSuccessful || headResp.code == 206) return url
                    }
                }
            }
            // Fallback: return first server URL even if HEAD failed
            val firstServer = sip.optString(0)
            if (firstServer.isNotEmpty()) return "$firstServer$purl"
            throw ResolveException("无法获取播放地址")
        }
    }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()
        }
    }

    private companion object {
        const val UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)"
        val KUWO_DRM_PLACEHOLDERS = setOf("588957081.mp3")
    }
}
