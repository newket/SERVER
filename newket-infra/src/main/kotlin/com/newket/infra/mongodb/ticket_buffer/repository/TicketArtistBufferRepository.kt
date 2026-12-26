package com.newket.infra.mongodb.ticket_buffer.repository

import com.newket.infra.mongodb.ticket_buffer.entity.TicketArtistBuffer
import org.springframework.data.mongodb.repository.MongoRepository

interface TicketArtistBufferRepository : MongoRepository<TicketArtistBuffer, Long> {
    fun deleteAllByTicketId(ticketId: Long)

    fun deleteAllByTicketIdAndArtistId(ticketId: Long, artistId: Long): Long

    fun deleteAllByTicketIdAndArtistIdNotIn(ticketId: Long, artistIds: List<Long>)
}