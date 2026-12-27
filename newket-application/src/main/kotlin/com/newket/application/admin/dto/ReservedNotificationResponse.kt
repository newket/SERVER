package com.newket.application.admin.dto

data class ReservedNotificationResponse(
    val ticketId: Long,
    val artistId: Long?,
    val title: String,
    val contents: List<String>,
)
