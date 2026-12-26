package com.newket.application.admin.dto

import com.fasterxml.jackson.annotation.JsonAlias

data class FetchTicketRequest(
    @JsonAlias("text")
    val url: String,
    val additionalInfo: String? = null,
)
