package com.newket.application.admin.dto

import com.newket.client.crawling.CrawlPlaceResponse

data class SuggestPlaceResponse(
    val candidates: List<PlaceTableDto>,
    val crawled: List<CrawlPlaceResponse>,
)
