package com.newket.application.admin.dto

data class CreateGroupRequest(
    val group: ArtistTableDto,
    val members: List<ArtistTableDto>,
)
