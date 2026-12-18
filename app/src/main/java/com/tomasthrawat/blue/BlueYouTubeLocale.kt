package com.tomasthrawat.blue

import com.metrolist.innertubex.models.YouTubeLocale
import java.util.Locale

internal object BlueYouTubeLocale {
    fun current(): YouTubeLocale {
        val systemLocale = Locale.getDefault()
        val language = systemLocale.language
            .lowercase(Locale.ROOT)
            .takeIf { it.matches(Regex("[a-z]{2,3}")) }
            ?: "en"
        val country = systemLocale.country
            .uppercase(Locale.ROOT)
            .takeIf { it.matches(Regex("[A-Z]{2}")) }
            ?: "US"
        return YouTubeLocale(gl = country, hl = language)
    }
}
