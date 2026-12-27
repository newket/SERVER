package com.newket.application.admin.dto

import com.newket.client.crawling.CrawlArtistRequest

data class CrawlArtistResponse(
    val profiles: List<CrawlArtistRequest>,
    val group: Group?,
) {
    data class Group(
        val artist: GroupArtist,
        val members: List<GroupArtist>,
    )

    data class GroupArtist(
        val crawled: ArtistTableDto,
        val matched: ArtistTableDto?,
        val candidates: List<ArtistTableDto>,
    )
}
