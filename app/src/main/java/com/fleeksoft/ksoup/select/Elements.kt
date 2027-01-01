package com.fleeksoft.ksoup.select

import com.fleeksoft.ksoup.nodes.Element

class Elements(list: List<Element>) : ArrayList<Element>(list) {
    fun attr(attributeKey: String): String = firstOrNull { it.attr(attributeKey).isNotEmpty() }?.attr(attributeKey).orEmpty()
    fun text(): String = joinToString(" ") { it.text() }
}
