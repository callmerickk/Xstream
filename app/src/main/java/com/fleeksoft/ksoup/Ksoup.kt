package com.fleeksoft.ksoup

import com.fleeksoft.ksoup.nodes.Document

/** StreamPlay reads pages through this name: handed on to jsoup, which the app already has. */
object Ksoup { fun parse(html: String, baseUri: String = ""): Document = Document(org.jsoup.Jsoup.parse(html, baseUri)) }
