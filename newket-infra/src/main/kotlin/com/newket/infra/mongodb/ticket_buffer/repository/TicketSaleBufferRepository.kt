package com.newket.infra.mongodb.ticket_buffer.repository

import com.newket.infra.mongodb.ticket_buffer.entity.TicketSaleBuffer
import org.springframework.data.mongodb.repository.MongoRepository
import java.time.LocalDateTime

interface TicketSaleBufferRepository : MongoRepository<TicketSaleBuffer, Long> {
    fun deleteAllByTicketId(ticketId: Long): Long

    fun deleteAllByTicketIdAndDateTimeNotIn(ticketId: Long, dateTimes: List<LocalDateTime>)
}