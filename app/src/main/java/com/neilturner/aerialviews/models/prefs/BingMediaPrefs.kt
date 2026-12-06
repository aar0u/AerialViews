package com.neilturner.aerialviews.models.prefs

import com.chibatching.kotpref.KotprefModel

object BingMediaPrefs : KotprefModel() {
    override val kotprefName = "${context.packageName}_preferences"
    var enabled by booleanPref(false, "bing_photos_enabled")
}
