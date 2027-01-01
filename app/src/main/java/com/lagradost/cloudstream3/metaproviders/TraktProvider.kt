package com.lagradost.cloudstream3.metaproviders

import com.lagradost.cloudstream3.MainAPI

/** The base of StreamPlay's Trakt catalogue. Xstream brings its own catalogue, so this one has no search and no pages. */
open class TraktProvider : MainAPI() {
    override var name = "Trakt"
    override var mainUrl = "https://trakt.tv"
}
