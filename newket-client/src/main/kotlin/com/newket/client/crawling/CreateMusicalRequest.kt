package com.newket.client.crawling

import com.newket.infra.jpa.ticket.constant.Genre
import java.time.LocalDate

data class CreateMusicalRequest(
    val genre: Genre,
    val artists: List<Artist>,
    val place: String?,
    val title: String,
    val imageUrl: String,
    val ticketEventSchedule: List<CreateTicketRequest.TicketEventSchedule>,
    val ticketSaleUrls: List<CreateTicketRequest.TicketSaleUrl>,
    val lineupImage: String?,
    val price: List<CreateTicketRequest.Price>,
    val unmatchedArtists: List<CreateTicketRequest.UnmatchedArtist> = emptyList(),
    val datesWithoutTime: List<LocalDate> = emptyList(),
    val noticePlace: String? = null,
    val isOnSale: Boolean = false
) {
    data class Artist(
        val artistId: Long,
        val name: String,
        val role: String,
        val imageUrl: String? = null,
        val order: Int? = null,
    )
}
