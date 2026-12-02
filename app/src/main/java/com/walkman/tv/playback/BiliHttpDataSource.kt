package com.walkman.tv.playback

import androidx.media3.datasource.DefaultHttpDataSource

object BiliHttpDataSource {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    fun factory(): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setUserAgent(UA)
        .setDefaultRequestProperties(mutableMapOf("Referer" to "https://www.bilibili.com/"))
}
