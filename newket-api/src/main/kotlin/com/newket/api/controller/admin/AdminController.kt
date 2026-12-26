package com.newket.api.controller.admin

import com.newket.application.admin.AdminService
import com.newket.application.admin.dto.*
import com.newket.client.crawling.CreateMusicalRequest
import com.newket.client.crawling.CreateTicketRequest
import com.newket.infra.jpa.ticket.constant.Genre
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile

@RestController
class AdminController(private val adminService: AdminService) {
    @PostMapping(AdminApi.V1.LOGIN)
    fun login(
        @RequestBody request: AdminLoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse
    ): AdminLoginResponse {
        return adminService.login(request, httpRequest, httpResponse)
    }

    @PostMapping(AdminApi.V1.LOGOUT)
    fun logout(httpRequest: HttpServletRequest, httpResponse: HttpServletResponse) {
        return adminService.logout(httpRequest, httpResponse)
    }

    // 티켓 크롤링
    @PostMapping(AdminApi.V1.TICKET_FETCH)
    suspend fun fetchTicket(@RequestBody request: FetchTicketRequest): CreateTicketRequest {
        return adminService.fetchTicket(request)
    }

    @PostMapping(AdminApi.V1.TICKET_FETCH_MUSICAL)
    suspend fun fetchMusical(@RequestBody request: FetchTicketRequest): CreateMusicalRequest {
        return adminService.fetchMusical(request)
    }

    // 새 티켓 추가
    @PostMapping(AdminApi.V1.TICKET)
    fun createTicketBuffer(@RequestBody createTicketRequest: CreateTicketRequest) {
        return adminService.createTicketBuffer(createTicketRequest)
    }

    @PutMapping(AdminApi.V1.TICKET_DETAIL)
    fun updateTicket(
        @PathVariable ticketId: Long,
        @RequestBody createTicketRequest: CreateTicketRequest,
        @RequestParam(defaultValue = "false") notifySale: Boolean,
        @RequestParam(defaultValue = "false") notifyArtist: Boolean
    ) {
        return adminService.updateTicket(ticketId, createTicketRequest, notifySale, notifyArtist)
    }

    @GetMapping(AdminApi.V1.TICKET_DETAIL)
    fun getTicket(@PathVariable ticketId: Long): CreateTicketRequest {
        return adminService.getTicket(ticketId)
    }

    @PostMapping(AdminApi.V1.TICKET_MUSICAL)
    fun createMusical(@RequestBody createMusicalRequest: CreateMusicalRequest) {
        return adminService.createMusical(createMusicalRequest)
    }

    @PutMapping(AdminApi.V1.TICKET_MUSICAL_DETAIL)
    fun updateMusical(
        @PathVariable ticketId: Long,
        @RequestBody createMusicalRequest: CreateMusicalRequest,
        @RequestParam(defaultValue = "false") notifySale: Boolean,
        @RequestParam(defaultValue = "false") notifyArtist: Boolean
    ) {
        return adminService.updateMusical(ticketId, createMusicalRequest, notifySale, notifyArtist)
    }

    @GetMapping(AdminApi.V1.TICKET_MUSICAL_DETAIL)
    fun getMusical(@PathVariable ticketId: Long): CreateMusicalRequest {
        return adminService.getMusical(ticketId)
    }

    @GetMapping(AdminApi.V1.TICKET_STATUS)
    fun getTickets(
        @PathVariable saleStatus: String,
        @PathVariable genre: Genre,
    ): List<TicketTableResponse> {
        return adminService.getTickets(saleStatus, genre)
    }

    @DeleteMapping(AdminApi.V1.TICKET_DETAIL)
    fun deleteTicket(@PathVariable ticketId: Long) {
        return adminService.deleteTicket(ticketId)
    }

    // 예약된 알림
    @GetMapping(AdminApi.V1.NOTIFICATION)
    fun getReservedNotifications(): List<ReservedNotificationResponse> {
        return adminService.getReservedNotifications()
    }

    @PostMapping(AdminApi.V1.NOTIFICATION_CANCEL)
    fun cancelNotifications(@RequestBody request: List<CancelNotificationRequest>) {
        return adminService.cancelNotifications(request)
    }

    // 아티스트DB
    @GetMapping(AdminApi.V1.ARTIST)
    fun getAllArtists(): List<ArtistTableDto> {
        return adminService.getAllArtist()
    }

    @PutMapping(AdminApi.V1.ARTIST)
    fun putAllArtists(@RequestBody request: List<ArtistTableDto>) {
        return adminService.putAllArtists(request)
    }

    @PostMapping(AdminApi.V1.ARTIST_SEARCH)
    fun searchArtist(@RequestBody request: TextDto): List<CreateTicketRequest.Artist> {
        return adminService.searchArtist(request.text)
    }

    @PostMapping(AdminApi.V1.ARTIST_CRAWLING)
    fun crawlingArtist(@RequestParam query: String): CrawlArtistResponse {
        return adminService.crawlingArtist(query)
    }

    @PostMapping(AdminApi.V1.ARTIST_SUGGEST)
    fun suggestArtist(@RequestBody request: SuggestArtistRequest): SuggestArtistResponse {
        return adminService.suggestArtist(request)
    }

    @PostMapping(AdminApi.V1.ARTIST)
    fun createArtist(@RequestBody request: ArtistTableDto): ArtistTableDto {
        return adminService.createArtist(request)
    }

    // 그룹DB
    @GetMapping(AdminApi.V1.GROUP)
    fun getAllGroups(): List<GroupTableDto> {
        return adminService.getAllGroups()
    }

    @PostMapping(AdminApi.V1.GROUP)
    fun createGroup(@RequestBody request: CreateGroupRequest): CreateGroupResponse {
        return adminService.createGroup(request)
    }

    @PutMapping(AdminApi.V1.GROUP)
    fun putAllGroups(@RequestBody request: List<GroupTableDto>) {
        return adminService.putAllGroups(request)
    }

    // 장소DB
    @GetMapping(AdminApi.V1.PLACE)
    fun getAllPlaces(): List<PlaceTableDto> {
        return adminService.getAllPlaces()
    }

    @PutMapping(AdminApi.V1.PLACE)
    fun putAllPlaces(@RequestBody request: List<PlaceTableDto>) {
        return adminService.putAllPlaces(request)
    }

    @PostMapping(AdminApi.V1.PLACE_SEARCH)
    fun searchPlace(@RequestBody request: TextDto): List<PlaceTableDto> {
        return adminService.searchPlace(request.text)
    }

    @PostMapping(AdminApi.V1.PLACE_SUGGEST)
    fun suggestPlace(@RequestBody request: TextDto): SuggestPlaceResponse {
        return adminService.suggestPlace(request.text)
    }

    @PostMapping(AdminApi.V1.PLACE)
    fun createPlace(@RequestBody request: PlaceTableDto): PlaceTableDto {
        return adminService.createPlace(request)
    }

    //S3
    @PostMapping(AdminApi.V1.S3)
    fun uploadFile(@RequestParam file: MultipartFile): String {
        return adminService.uploadFile(file)
    }
}