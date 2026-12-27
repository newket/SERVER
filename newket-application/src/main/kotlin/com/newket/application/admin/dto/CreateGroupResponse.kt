package com.newket.application.admin.dto

data class CreateGroupResponse(
    val artists: List<ArtistTableDto>,
    val connectedCount: Int,
)
