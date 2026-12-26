package com.newket.client.crawling

data class CrawlArtistResult(
    val profiles: List<CrawlArtistRequest>,
    val members: List<CrawlGroupMember>,
)
