package com.newket.client.crawling

import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.Jsoup
import org.springframework.stereotype.Component

@Component
class PlaceCrawlingClient {
    fun searchPlaces(query: String): List<CrawlPlaceResponse> {
        val document = Jsoup.connect("https://search.naver.com/search.naver")
            .data("where", "nexearch")
            .data("query", query)
            .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36")
            .maxBodySize(0)
            .get()

        return document.select("script")
            .flatMap { it.data().split(PLACE_DATA_PREFIX).drop(1) }
            .flatMap { ObjectMapper().readTree(it).toList() }
            .filter { it.hasNonNull("id") && it.hasNonNull("name") && it.hasNonNull("category") && it.hasNonNull("roadAddress") }
            .distinctBy { it["id"].asText() }
            .map {
                CrawlPlaceResponse(
                    name = Jsoup.parse(it["name"].asText()).text(),
                    category = it["category"].asText(),
                    address = (it["fullAddress"] ?: it["roadAddress"]).asText(),
                    url = "https://map.naver.com/p/entry/place/${it["id"].asText()}"
                )
            }
    }

    companion object {
        private const val PLACE_DATA_PREFIX = "__APOLLO_STATE__ = "
    }
}
