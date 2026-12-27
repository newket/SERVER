package com.newket.application.admin.dto

data class CancelNotificationRequest(
    val ticketId: Long,
    val artistId: Long?,
)
