package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.SharedPreferences

/**
 * 0.9.36: the settings store some plugins ask for by this name (phisher98's Cloudflare session keeps its cookies in it).
 * Our own small version: the same store CloudStreamApp.getKey / setKey use. Without it those plugins failed with
 * NoClassDefFoundError inside a network call, and Android closed the whole app.
 */
object DataStore {
    fun getFolderName(folder: String, path: String): String = "$folder/$path"
    fun Context.getSharedPrefs(): SharedPreferences = getSharedPreferences("cs_keys", Context.MODE_PRIVATE)
}
