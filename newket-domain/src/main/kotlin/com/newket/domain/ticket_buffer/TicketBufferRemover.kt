package com.newket.domain.ticket_buffer

import com.newket.infra.mongodb.ticket_buffer.entity.TicketArtistBuffer
import com.newket.infra.mongodb.ticket_buffer.entity.TicketSaleBuffer
import com.newket.infra.mongodb.ticket_buffer.repository.TicketArtistBufferRepository
import com.newket.infra.mongodb.ticket_buffer.repository.TicketBufferRepository
import com.newket.infra.mongodb.ticket_buffer.repository.TicketSaleBufferRepository
import org.springframework.stereotype.Service
import java.time.LocalDateTime

@Service
class TicketBufferRemover(
    private val ticketBufferRepository: TicketBufferRepository,
    private val ticketSaleBufferRepository: TicketSaleBufferRepository,
    private val ticketArtistBufferRepository: TicketArtistBufferRepository
) {
    fun deleteAllTicketBuffer() = ticketBufferRepository.deleteAll()

    fun deleteByTicketId(ticketId: Long) = ticketBufferRepository.deleteByTicketId(ticketId)

    fun deleteAllTicketSaleBuffer(ticketSaleBuffers: List<TicketSaleBuffer>) =
        ticketSaleBufferRepository.deleteAll(ticketSaleBuffers)

    fun deleteAllTicketArtistBuffer(ticketArtistBuffers: List<TicketArtistBuffer>) =
        ticketArtistBufferRepository.deleteAll(ticketArtistBuffers)

    fun deleteNotificationBufferByTicketId(ticketId: Long) {
        ticketSaleBufferRepository.deleteAllByTicketId(ticketId)
        ticketArtistBufferRepository.deleteAllByTicketId(ticketId)
    }

    fun deleteTicketSaleBuffer(ticketId: Long) = ticketSaleBufferRepository.deleteAllByTicketId(ticketId)

    fun deleteTicketArtistBuffer(ticketId: Long, artistId: Long) =
        ticketArtistBufferRepository.deleteAllByTicketIdAndArtistId(ticketId, artistId)

    fun deleteTicketSaleBufferNotIn(ticketId: Long, dateTimes: List<LocalDateTime>) =
        ticketSaleBufferRepository.deleteAllByTicketIdAndDateTimeNotIn(ticketId, dateTimes)

    fun deleteTicketArtistBufferNotIn(ticketId: Long, artistIds: List<Long>) =
        ticketArtistBufferRepository.deleteAllByTicketIdAndArtistIdNotIn(ticketId, artistIds)
}