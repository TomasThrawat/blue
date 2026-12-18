package com.tomasthrawat.blue.playback

import okhttp3.OkHttpClient

internal object BluePoTokenHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
