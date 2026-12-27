package com.newket.application.admin.dto

import com.newket.client.crawling.CrawlArtistRequest

data class SuggestArtistResponse(
    val candidates: List<ArtistTableDto>,
    val crawled: List<CrawlArtistRequest>,
)
