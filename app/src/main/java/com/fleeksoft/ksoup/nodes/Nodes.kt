package com.fleeksoft.ksoup.nodes

import com.fleeksoft.ksoup.select.Elements

open class Element(internal val e: org.jsoup.nodes.Element) {
    fun select(cssQuery: String): Elements = Elements(e.select(cssQuery).map { Element(it) })
    fun selectFirst(cssQuery: String): Element? = e.selectFirst(cssQuery)?.let { Element(it) }
    fun attr(attributeKey: String): String = e.attr(attributeKey)
    fun text(): String = e.text()
    fun html(): String = e.html()
    fun nextElementSibling(): Element? = e.nextElementSibling()?.let { Element(it) }
}
class Document(d: org.jsoup.nodes.Document) : Element(d)
