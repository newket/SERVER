package com.newket.scheduler.cache

import com.newket.domain.ticket.TicketReader
import com.newket.domain.ticket_artist.TicketArtistReader
import com.newket.domain.ticket_buffer.TicketBufferReader
import com.newket.domain.ticket_buffer.TicketBufferRemover
import com.newket.domain.ticket_cache.TicketCacheAppender
import com.newket.domain.ticket_cache.TicketCacheReader
import com.newket.domain.ticket_cache.TicketCacheRemover
import com.newket.infra.mongodb.ticket_cache.entity.TicketCache
import com.newket.scheduler.fcm.NotificationManager
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Component
class TicketCacheManager(
    private val notificationManager: NotificationManager,
    private val ticketArtistReader: TicketArtistReader,
    private val ticketCacheAppender: TicketCacheAppender,
    private val ticketCacheReader: TicketCacheReader,
    private val ticketBufferReader: TicketBufferReader,
    private val ticketBufferRemover: TicketBufferRemover,
    private val ticketCacheRemover: TicketCacheRemover,
    private val ticketReader: TicketReader,
) {
    @Transactional
    fun createTicketCacheAndSendArtistNotification() {
        val ticketBuffers = ticketBufferReader.findAllTicketBuffer()

        // save
        val ticketCaches = ticketBuffers.map { ticket ->
            TicketCache(
                ticketId = ticket.ticketId,
                genre = ticket.genre,
                imageUrl = ticket.imageUrl,
                title = ticket.title,
                customDate = ticket.customDate,
                ticketEventSchedules = ticket.ticketEventSchedules,
                ticketSaleSchedules = ticket.ticketSaleSchedules,
                artists = ticket.artists
            )
        }
        ticketCacheAppender.saveAllTicketCache(ticketCaches)

        // sendFcm
        ticketBuffers.forEach { ticketBuffer ->
            val ticketArtists = ticketArtistReader.findTicketArtistByTicketId(ticketBuffer.ticketId)
            notificationManager.sendTicketNotification(ticketArtists)
        }

        // deleteAllBuffer
        ticketBufferRemover.deleteAllTicketBuffer()
    }

    @Transactional
    fun updateTicketSaleAndSendArtistNotification() {
        ticketBufferReader.findAllTicketSaleBuffer().groupBy { it.ticketId }
            .filterKeys { ticketCacheReader.findByTicketId(it) != null }
            .forEach { (ticketId, ticketSaleBuffers) ->
                val dateTimes = ticketSaleBuffers.map { it.dateTime }.filter { it.isAfter(LocalDateTime.now()) }
                ticketReader.findAllTicketSaleScheduleByTicketId(ticketId)
                    .filter { LocalDateTime.of(it.day, it.time) in dateTimes }
                    .minByOrNull { LocalDateTime.of(it.day, it.time) }
                    ?.let {
                        notificationManager.sendTicketSaleNotification(
                            ticketArtistReader.findTicketArtistByTicketId(ticketId), it
                        )
                    }
            }

        // deleteAllBuffer
        ticketBufferRemover.deleteAllTicketSaleBuffer()
    }

    @Transactional
    fun updateTicketArtistAndSendArtistNotification() {
        ticketBufferReader.findAllTicketArtistBuffer().groupBy { it.ticketId }
            .filterKeys { ticketCacheReader.findByTicketId(it) != null }
            .forEach { (ticketId, ticketArtistBuffers) ->
                val artistIds = ticketArtistBuffers.map { it.artistId }
                notificationManager.sendTicketArtistNotification(
                    ticketArtistReader.findTicketArtistByTicketId(ticketId).filter { it.artist.id in artistIds }
                )
            }

        // deleteAllBuffer
        ticketBufferRemover.deleteAllTicketArtistBuffer()
    }

    @Transactional
    fun deleteAllAfterSaleTicketCache() {
        ticketCacheRemover.deleteAllAfterSaleTicketCache()
    }
}