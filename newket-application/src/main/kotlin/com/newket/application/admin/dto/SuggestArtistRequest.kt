package com.newket.application.admin.dto

import com.newket.infra.jpa.ticket.constant.Genre

data class SuggestArtistRequest(
    val genre: Genre,
    val name: String,
    val query: String? = null,
)
