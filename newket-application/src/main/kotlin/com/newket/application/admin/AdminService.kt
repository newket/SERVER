package com.newket.application.admin

import com.amazonaws.services.s3.AmazonS3Client
import com.amazonaws.services.s3.model.ObjectMetadata
import com.newket.application.admin.dto.*
import com.newket.client.ai.TicketAiClient
import com.newket.client.crawling.*
import com.newket.client.s3.S3Properties
import com.newket.core.auth.admin.AdminSessionAuthService
import com.newket.core.util.DateUtil
import com.newket.domain.artist.ArtistAppender
import com.newket.domain.artist.ArtistReader
import com.newket.domain.artist.ArtistRemover
import com.newket.domain.ticket.*
import com.newket.domain.ticket.exception.TicketException
import com.newket.domain.ticket_artist.TicketArtistAppender
import com.newket.domain.ticket_artist.TicketArtistReader
import com.newket.domain.ticket_buffer.TicketBufferAppender
import com.newket.domain.ticket_buffer.TicketBufferReader
import com.newket.domain.ticket_buffer.TicketBufferRemover
import com.newket.domain.ticket_cache.TicketCacheAppender
import com.newket.domain.ticket_cache.TicketCacheReader
import com.newket.domain.ticket_cache.TicketCacheRemover
import com.newket.infra.jpa.artist.entity.GroupMember
import com.newket.infra.jpa.ticket.constant.Genre
import com.newket.infra.jpa.ticket.entity.*
import com.newket.infra.jpa.ticket_artist.entity.MusicalArtist
import com.newket.infra.jpa.ticket_artist.entity.TicketArtist
import com.newket.infra.jpa.ticket_artist.entity.TicketLineup
import com.newket.infra.mongodb.ticket_buffer.entity.TicketArtistBuffer
import com.newket.infra.mongodb.ticket_buffer.entity.TicketBuffer
import com.newket.infra.mongodb.ticket_buffer.entity.TicketSaleBuffer
import com.newket.infra.mongodb.ticket_cache.entity.Artist
import com.newket.infra.mongodb.ticket_cache.entity.TicketCache
import com.newket.infra.mongodb.ticket_cache.entity.TicketEventSchedule
import com.newket.infra.mongodb.ticket_cache.entity.TicketSaleSchedule
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import kotlinx.coroutines.*
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.*
import kotlin.time.Duration.Companion.milliseconds

@Service
@Transactional(readOnly = true)
class AdminService(
    private val ticketCrawlingClient: TicketCrawlingClient,
    private val artistReader: ArtistReader,
    private val placeReader: PlaceReader,
    private val ticketAiClient: TicketAiClient,
    private val ticketAppender: TicketAppender,
    private val ticketBufferAppender: TicketBufferAppender,
    private val ticketBufferRemover: TicketBufferRemover,
    private val ticketRemover: TicketRemover,
    private val ticketCacheRemover: TicketCacheRemover,
    private val ticketReader: TicketReader,
    private val ticketCacheAppender: TicketCacheAppender,
    private val ticketBufferReader: TicketBufferReader,
    private val artistRemover: ArtistRemover,
    private val artistAppender: ArtistAppender,
    private val placeAppender: PlaceAppender,
    private val ticketArtistAppender: TicketArtistAppender,
    private val ticketCacheReader: TicketCacheReader,
    private val amazonS3Client: AmazonS3Client,
    private val s3Properties: S3Properties,
    private val ticketArtistReader: TicketArtistReader,
    private val placeRemover: PlaceRemover,
    private val artistCrawlingClient: ArtistCrawlingClient,
    private val placeCrawlingClient: PlaceCrawlingClient,
    private val adminSessionAuthService: AdminSessionAuthService,
) {
    @Transactional
    fun login(
        request: AdminLoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse
    ): AdminLoginResponse {
        val adminUserInfo = adminSessionAuthService.login(
            username = request.username,
            password = request.password,
            request = httpRequest,
            response = httpResponse
        )
        return AdminLoginResponse(
            name = adminUserInfo.name
        )
    }

    fun logout(httpRequest: HttpServletRequest, httpResponse: HttpServletResponse) {
        adminSessionAuthService.logout(httpRequest, httpResponse)
    }

    suspend fun fetchTicket(request: FetchTicketRequest): CreateTicketRequest = withContext(Dispatchers.IO) {
        val (ticketInfo, ticketRaw, artistList, placeList) = fetchTicketData(request)

        val extractedInfo = withTimeout((4 * 60 * 1000).milliseconds) {
            ticketAiClient.extractInfo(
                info = ticketRaw,
                artistList = artistList,
                placeList = placeList,
                additionalInfo = request.additionalInfo,
                ticketSaleUrls = ticketInfo.ticketSaleUrls
            )
        }

        ticketInfo.copy(
            artists = extractedInfo.artists,
            place = extractedInfo.place,
            ticketEventSchedule = extractedInfo.ticketEventSchedule,
            ticketSaleUrls = extractedInfo.ticketSaleUrls,
            price = extractedInfo.price,
            unmatchedArtists = extractedInfo.unmatchedArtists,
            datesWithoutTime = extractedInfo.datesWithoutTime,
            noticePlace = extractedInfo.noticePlace
        )
    }

    suspend fun fetchMusical(request: FetchTicketRequest): CreateMusicalRequest = withContext(Dispatchers.IO) {
        val (ticketInfo, ticketRaw, artistList, placeList) = fetchTicketData(request)

        val extractedInfo = withTimeout((4 * 60 * 1000).milliseconds) {
            ticketAiClient.extractMusicalInfo(
                info = ticketRaw,
                artistList = artistList,
                placeList = placeList,
                additionalInfo = request.additionalInfo,
                ticketSaleUrls = ticketInfo.ticketSaleUrls
            )
        }

        CreateMusicalRequest(
            genre = Genre.MUSICAL,
            artists = extractedInfo.artists,
            place = extractedInfo.place,
            title = ticketInfo.title,
            imageUrl = ticketInfo.imageUrl,
            ticketEventSchedule = extractedInfo.ticketEventSchedule,
            ticketSaleUrls = extractedInfo.ticketSaleUrls,
            lineupImage = ticketInfo.lineupImage,
            price = extractedInfo.price,
            unmatchedArtists = extractedInfo.unmatchedArtists,
            datesWithoutTime = extractedInfo.datesWithoutTime,
            noticePlace = extractedInfo.noticePlace
        )
    }

    private suspend fun fetchTicketData(request: FetchTicketRequest): FetchTicketDataResult = coroutineScope {
        val ticketInfoDeferred = async { ticketCrawlingClient.fetchTicketInfo(request.url) }
        val ticketRawDeferred = async { ticketCrawlingClient.fetchTicketRaw(request.url) }
        val artistsDeferred = async { artistReader.findAll() }
        val placeDeferred = async {
            placeReader.findAll().map { it.placeName }.toString()
        }

        val ticketInfo = withTimeout((2 * 60 * 1000).milliseconds) { ticketInfoDeferred.await() }
        val ticketRaw = withTimeout((2 * 60 * 1000).milliseconds) { ticketRawDeferred.await() }
        val info = "공연명: ${ticketInfo.title}\n$ticketRaw"
        val artistList = findMentionedArtists(artistsDeferred.await(), "$info ${request.additionalInfo ?: ""}")
            .map { "${it.id} ${it.name} ${it.subName ?: ""} ${it.nickname ?: ""}" }.toString()
        val place = placeDeferred.await()

        FetchTicketDataResult(ticketInfo, info, artistList, place)
    }

    private fun findMentionedArtists(
        artists: List<com.newket.infra.jpa.artist.entity.Artist>,
        text: String
    ): List<com.newket.infra.jpa.artist.entity.Artist> {
        val normalize = { value: String -> value.filter { it.isLetterOrDigit() }.lowercase() }
        val toKeywords = { value: String -> value.split(",", "/", "(", ")").map(normalize).filter { it.isNotBlank() } }
        val normalizedText = normalize(text)
        val sharedNicknames = artists.flatMap { artist -> toKeywords(artist.nickname ?: "").distinct() }
            .groupingBy { it }.eachCount()
            .filterValues { it > 1 }.keys

        return artists.filter { artist ->
            val keywords = listOfNotNull(artist.name, artist.subName).flatMap(toKeywords) +
                    (toKeywords(artist.nickname ?: "") - sharedNicknames)
            keywords.any { it in normalizedText }
        }
    }

    private data class FetchTicketDataResult(
        val ticketInfo: CreateTicketRequest,
        val ticketRaw: String,
        val artistList: String,
        val placeList: String
    )

    //티켓 추가
    @Transactional
    fun createTicketBuffer(request: CreateTicketRequest) {
        val ticket = Ticket(
            place = placeReader.findByPlaceName(request.place!!),
            title = request.title,
            imageUrl = request.imageUrl,
            genre = request.genre
        )
        val savedTicket = saveTicket(ticket, request)
        saveTicketBuffer(ticket, savedTicket.eventSchedules, savedTicket.ticketSaleSchedules, savedTicket.ticketArtists)
    }

    @Transactional
    fun updateTicket(ticketId: Long, request: CreateTicketRequest, notifySale: Boolean, notifyArtist: Boolean) {
        val ticket = ticketReader.findTicketById(ticketId)

        // 기존 데이터 삭제
        ticketRemover.deleteInfoByTicketId(ticketId)

        // 티켓 기본 정보 업데이트
        ticket.apply {
            place = placeReader.findByPlaceName(request.place!!)
            title = request.title
            imageUrl = request.imageUrl
        }
        val savedTicket = saveTicket(ticket, request)

        // TicketCache에 해당 ticketId가 있는지 확인하고 있으면 삭제 후 추가
        val existingCache = ticketCacheReader.findByTicketId(ticket.id)
        if (existingCache != null) {
            ticketCacheRemover.deleteByTicketId(ticket.id)
            saveTicketCache(
                ticket,
                savedTicket.eventSchedules,
                savedTicket.ticketSaleSchedules,
                savedTicket.ticketArtists
            )
            saveNotificationBuffer(existingCache, savedTicket, notifySale, notifyArtist)
        }

        // TicketBuffer에 해당 ticketId가 있는지 확인하고 있으면 삭제 후 추가
        val existingBuffer = ticketBufferReader.findByTicketId(ticket.id)
        if (existingBuffer != null) {
            ticketBufferRemover.deleteByTicketId(ticket.id)
            saveTicketBuffer(
                ticket,
                savedTicket.eventSchedules,
                savedTicket.ticketSaleSchedules,
                savedTicket.ticketArtists
            )
        }
    }

    fun getTicket(ticketId: Long): CreateTicketRequest {
        val ticket = ticketReader.findTicketById(ticketId)
        val eventSchedules =
            ticketReader.findAllEventScheduleByTicketId(ticketId).sortedBy { it.time }.sortedBy { it.day }
        val ticketSaleSchedules =
            ticketReader.findAllTicketSaleScheduleByTicketId(ticketId).groupBy { it.ticketSaleUrl }

        return CreateTicketRequest(
            genre = ticket.genre,
            artists = ticketArtistReader.findTicketArtistByTicketId(ticketId).map {
                CreateTicketRequest.Artist(
                    artistId = it.artist.id,
                    name = it.artist.name,
                    imageUrl = it.artist.imageUrl,
                )
            },
            place = ticket.place.placeName,
            title = ticket.title,
            imageUrl = ticket.imageUrl,
            ticketEventSchedule = eventSchedules.map {
                CreateTicketRequest.TicketEventSchedule(
                    day = it.day,
                    time = it.time,
                )
            },
            ticketSaleUrls = ticketSaleSchedules.map {
                CreateTicketRequest.TicketSaleUrl(
                    ticketProvider = it.key.ticketProvider,
                    url = it.key.url,
                    isDirectUrl = false,
                    ticketSaleSchedules = it.value.map { schedule ->
                        CreateTicketRequest.TicketSaleSchedule(
                            day = schedule.day,
                            time = schedule.time,
                            type = schedule.type
                        )
                    }

                )
            },
            lineupImage = ticketArtistReader.findLineUpByTicketId(ticketId)?.imageUrl,
            price = ticketReader.findAllPricesByTicketId(ticketId)
                .map { CreateTicketRequest.Price(type = it.type, price = it.price) },
            isOnSale = isOnSale(ticketId)
        )
    }

    private fun isOnSale(ticketId: Long): Boolean =
        ticketCacheReader.findByTicketId(ticketId)
            ?.ticketEventSchedules.orEmpty()
            .any { it.dateTime.isAfter(LocalDateTime.now()) }

    @Transactional
    fun createMusical(request: CreateMusicalRequest) {
        val ticket = Ticket(
            place = placeReader.findByPlaceName(request.place!!),
            title = request.title,
            imageUrl = request.imageUrl,
            genre = Genre.MUSICAL
        )
        val savedTicket = saveMusical(ticket, request)
        saveTicketBuffer(ticket, savedTicket.eventSchedules, savedTicket.ticketSaleSchedules, savedTicket.ticketArtists)
    }

    @Transactional
    fun updateMusical(ticketId: Long, request: CreateMusicalRequest, notifySale: Boolean, notifyArtist: Boolean) {
        val ticket = ticketReader.findTicketById(ticketId)

        // 기존 데이터 삭제
        ticketRemover.deleteInfoByTicketId(ticketId)

        // 티켓 기본 정보 업데이트
        ticket.apply {
            place = placeReader.findByPlaceName(request.place!!)
            title = request.title
            imageUrl = request.imageUrl
        }
        val musicalTicket = saveMusical(ticket, request)

        // TicketCache에 해당 ticketId가 있는지 확인하고 있으면 삭제 후 추가
        val existingCache = ticketCacheReader.findByTicketId(ticket.id)
        if (existingCache != null) {
            ticketCacheRemover.deleteByTicketId(ticket.id)
            saveTicketCache(
                ticket,
                musicalTicket.eventSchedules,
                musicalTicket.ticketSaleSchedules,
                musicalTicket.ticketArtists
            )
            saveNotificationBuffer(existingCache, musicalTicket, notifySale, notifyArtist)
        }

        // TicketBuffer에 해당 ticketId가 있는지 확인하고 있으면 삭제 후 추가
        val existingBuffer = ticketBufferReader.findByTicketId(ticket.id)
        if (existingBuffer != null) {
            ticketBufferRemover.deleteByTicketId(ticket.id)
            saveTicketBuffer(
                ticket,
                musicalTicket.eventSchedules,
                musicalTicket.ticketSaleSchedules,
                musicalTicket.ticketArtists
            )
        }
    }

    fun getMusical(ticketId: Long): CreateMusicalRequest {
        val ticket = ticketReader.findTicketById(ticketId)
        val eventSchedules =
            ticketReader.findAllEventScheduleByTicketId(ticketId).sortedBy { it.time }.sortedBy { it.day }
        val ticketSaleSchedules =
            ticketReader.findAllTicketSaleScheduleByTicketId(ticketId).groupBy { it.ticketSaleUrl }

        return CreateMusicalRequest(
            genre = ticket.genre,
            artists = ticketArtistReader.findTicketArtistByTicketId(ticketId).map {
                CreateMusicalRequest.Artist(
                    artistId = it.artist.id,
                    name = it.artist.name,
                    role = ticketArtistReader.findMusicalArtistByTicketArtistId(it.id)!!.role,
                    imageUrl = it.artist.imageUrl
                )
            },
            place = ticket.place.placeName,
            title = ticket.title,
            imageUrl = ticket.imageUrl,
            ticketEventSchedule = eventSchedules.map {
                CreateTicketRequest.TicketEventSchedule(
                    day = it.day,
                    time = it.time,
                )
            },
            ticketSaleUrls = ticketSaleSchedules.map {
                CreateTicketRequest.TicketSaleUrl(
                    ticketProvider = it.key.ticketProvider,
                    url = it.key.url,
                    isDirectUrl = false,
                    ticketSaleSchedules = it.value.map { schedule ->
                        CreateTicketRequest.TicketSaleSchedule(
                            day = schedule.day,
                            time = schedule.time,
                            type = schedule.type
                        )
                    }

                )
            },
            lineupImage = ticketArtistReader.findLineUpByTicketId(ticketId)?.imageUrl,
            price = ticketReader.findAllPricesByTicketId(ticketId)
                .map { CreateTicketRequest.Price(type = it.type, price = it.price) },
            isOnSale = isOnSale(ticketId)
        )
    }

    private fun saveTicket(ticket: Ticket, request: CreateTicketRequest): TicketResponse {
        ticketAppender.saveTicket(ticket)
        val artists = request.artists.map {
            artistReader.findById(it.artistId)
        }
        val ticketArtists = artists.map { artist -> TicketArtist(artist = artist, ticket = ticket) }
        ticketAppender.saveAllTicketArtist(ticketArtists)
        val eventSchedules = request.ticketEventSchedule.map {
            ticketAppender.saveTicketEventSchedule(
                TicketEventSchedule(ticket = ticket, day = it.day, time = it.time)
            )
        }.sortedBy { it.time }.sortedBy { it.day }
        val ticketSaleScheduleList = request.ticketSaleUrls.flatMap {
            val ticketSaleUrl = ticketAppender.saveTicketSaleUrl(
                TicketSaleUrl(
                    ticket = ticket, ticketProvider = it.ticketProvider, url = it.url, isDirectUrl = it.isDirectUrl
                )
            )
            it.ticketSaleSchedules.map { schedule ->
                ticketAppender.saveTicketSaleSchedule(
                    TicketSaleSchedule(
                        ticketSaleUrl = ticketSaleUrl, day = schedule.day, time = schedule.time, type = schedule.type
                    )
                )
            }
        }
        request.lineupImage?.let {
            ticketAppender.saveLineupImage(TicketLineup(ticket = ticket, imageUrl = it))
        }
        request.price.forEach {
            ticketAppender.saveTicketPrice(TicketPrice(ticket = ticket, type = it.type, price = it.price))
        }

        val ticketSaleSchedules =
            ticketSaleScheduleList.sortedBy { it.time }.sortedBy { it.day }.map { Triple(it.type, it.day, it.time) }
                .distinct()
        return TicketResponse(eventSchedules, ticketSaleSchedules, ticketArtists)
    }

    private fun saveMusical(ticket: Ticket, request: CreateMusicalRequest): TicketResponse {
        ticketAppender.saveTicket(ticket)
        val artists = request.artists.map { artistReader.findById(it.artistId) }
        val ticketArtists = artists.map { artist -> TicketArtist(artist = artist, ticket = ticket) }
        val savedTicketArtists = ticketAppender.saveAllTicketArtist(ticketArtists)
        val musicalArtists = savedTicketArtists.mapIndexed { index, ticketArtist ->
            val requestArtist = request.artists[index]
            MusicalArtist(
                ticketArtistId = ticketArtist.id,
                role = requestArtist.role
            )
        }
        ticketArtistAppender.saveAllMusicalArtists(musicalArtists)

        if (!request.lineupImage.isNullOrEmpty()) {
            ticketAppender.saveLineupImage(TicketLineup(ticket = ticket, imageUrl = request.lineupImage!!))
        }

        request.price.forEach {
            ticketAppender.saveTicketPrice(TicketPrice(ticket = ticket, type = it.type, price = it.price))
        }

        val eventSchedules = request.ticketEventSchedule.map {
            ticketAppender.saveTicketEventSchedule(
                TicketEventSchedule(ticket = ticket, day = it.day, time = it.time)
            )
        }.sortedBy { it.time }.sortedBy { it.day }
        val ticketSaleScheduleList = request.ticketSaleUrls.flatMap {
            val ticketSaleUrl = ticketAppender.saveTicketSaleUrl(
                TicketSaleUrl(
                    ticket = ticket, ticketProvider = it.ticketProvider, url = it.url, isDirectUrl = it.isDirectUrl
                )
            )
            it.ticketSaleSchedules.map { schedule ->
                ticketAppender.saveTicketSaleSchedule(
                    TicketSaleSchedule(
                        ticketSaleUrl = ticketSaleUrl, day = schedule.day, time = schedule.time, type = schedule.type
                    )
                )
            }
        }

        val ticketSaleSchedules =
            ticketSaleScheduleList.sortedBy { it.time }.sortedBy { it.day }.map { Triple(it.type, it.day, it.time) }
                .distinct()

        return TicketResponse(eventSchedules, ticketSaleSchedules, ticketArtists)
    }

    private data class TicketResponse(
        val eventSchedules: List<com.newket.infra.jpa.ticket.entity.TicketEventSchedule>,
        val ticketSaleSchedules: List<Triple<String, LocalDate, LocalTime>>,
        val ticketArtists: List<TicketArtist>
    )


    private fun saveTicketBuffer(
        ticket: Ticket,
        eventSchedules: List<com.newket.infra.jpa.ticket.entity.TicketEventSchedule>,
        ticketSaleSchedules: List<Triple<String, LocalDate, LocalTime>>,
        ticketArtists: List<TicketArtist>
    ) {
        val ticketBuffer = TicketBuffer(
            ticketId = ticket.id,
            genre = ticket.genre,
            imageUrl = ticket.imageUrl,
            title = ticket.title,
            customDate = DateUtil.dateToString(eventSchedules.map { it.day }),
            ticketEventSchedules = eventSchedules.map {
                TicketEventSchedule(
                    dateTime = LocalDateTime.of(it.day, it.time),
                    customDateTime = DateUtil.dateTimeToString(it.day, it.time),
                )
            },
            ticketSaleSchedules = ticketSaleSchedules.map { ticketSaleSchedule ->
                TicketSaleSchedule(
                    type = ticketSaleSchedule.first,
                    dateTime = LocalDateTime.of(ticketSaleSchedule.second, ticketSaleSchedule.third),
                )
            },
            artists = ticketArtists.map { ticketArtist ->
                Artist(
                    artistId = ticketArtist.artist.id,
                    name = ticketArtist.artist.name,
                    subName = ticketArtist.artist.subName,
                    nickname = ticketArtist.artist.nickname,
                )
            }
        )

        ticketBufferAppender.saveTicketBuffer(ticketBuffer)
    }

    private fun saveTicketCache(
        ticket: Ticket,
        eventSchedules: List<com.newket.infra.jpa.ticket.entity.TicketEventSchedule>,
        ticketSaleSchedules: List<Triple<String, LocalDate, LocalTime>>,
        ticketArtists: List<TicketArtist>,
    ) {
        val ticketCache = TicketCache(
            ticketId = ticket.id,
            genre = ticket.genre,
            imageUrl = ticket.imageUrl,
            title = ticket.title,
            customDate = DateUtil.dateToString(eventSchedules.map { it.day }),
            ticketEventSchedules = eventSchedules.map {
                TicketEventSchedule(
                    dateTime = LocalDateTime.of(it.day, it.time),
                    customDateTime = DateUtil.dateTimeToString(it.day, it.time),
                )
            },
            ticketSaleSchedules = ticketSaleSchedules.map { ticketSaleSchedule ->
                TicketSaleSchedule(
                    type = ticketSaleSchedule.first,
                    dateTime = LocalDateTime.of(ticketSaleSchedule.second, ticketSaleSchedule.third),
                )
            },
            artists = ticketArtists.map { ticketArtist ->
                Artist(
                    artistId = ticketArtist.artist.id,
                    name = ticketArtist.artist.name,
                    subName = ticketArtist.artist.subName,
                    nickname = ticketArtist.artist.nickname,
                )
            }
        )

        ticketCacheAppender.saveTicketCache(ticketCache)
    }

    private fun saveNotificationBuffer(
        previous: TicketCache,
        savedTicket: TicketResponse,
        notifySale: Boolean,
        notifyArtist: Boolean
    ) {
        val saleDateTimes = savedTicket.ticketSaleSchedules
            .map { (_, day, time) -> LocalDateTime.of(day, time) }.distinct()
        val artistIds = savedTicket.ticketArtists.map { it.artist.id }

        ticketBufferRemover.deleteTicketSaleBufferNotIn(previous.ticketId, saleDateTimes)
        ticketBufferRemover.deleteTicketArtistBufferNotIn(previous.ticketId, artistIds)

        if (notifySale) {
            (saleDateTimes - previous.ticketSaleSchedules.map { it.dateTime }.toSet()).forEach {
                ticketBufferAppender.saveTicketSaleBuffer(TicketSaleBuffer(ticketId = previous.ticketId, dateTime = it))
            }
        }
        if (notifyArtist) {
            (artistIds - previous.artists.map { it.artistId }.toSet()).forEach {
                ticketBufferAppender.saveTicketArtistBuffer(
                    TicketArtistBuffer(ticketId = previous.ticketId, artistId = it)
                )
            }
        }
    }

    fun getTickets(status: String, genre: Genre): List<TicketTableResponse> {
        val ticketIds = when (status) {
            "before-sale" -> ticketBufferReader.findAllTicketBufferByGenre(genre).map { it.ticketId }
            "on-sale" -> ticketCacheReader.findAllByGenre(genre).map { it.ticketId }
            else -> return createTicketTableResponse(ticketReader.findAllAfterSaleTicketByGenre(genre))
        }

        val ticketById = ticketReader.findAllTicketsById(ticketIds).associateBy { it.id }
        val tickets = ticketIds.mapNotNull(ticketById::get)
        return createTicketTableResponse(tickets)
    }

    private fun createTicketTableResponse(
        tickets: List<Ticket>
    ): List<TicketTableResponse> {

        val ticketIds = tickets.map { it.id }

        val allEventSchedules = ticketReader.findAllEventSchedulesByTicketIds(ticketIds)
        val allTicketSaleSchedules = ticketReader.findAllTicketSaleSchedulesByTicketIds(ticketIds)
        val allPrices = ticketReader.findAllPricesByTicketIds(ticketIds)
        val allArtists = ticketArtistReader.findAllTicketArtistsByTicketIds(ticketIds)

        return tickets.map { ticket ->
            val eventSchedules = allEventSchedules.filter { it.ticket.id == ticket.id }
            val ticketSaleSchedules = allTicketSaleSchedules.filter { it.ticketSaleUrl.ticket.id == ticket.id }
            val prices = allPrices.filter { it.ticket.id == ticket.id }
            val artists = allArtists.filter { it.ticket.id == ticket.id }

            val groupedSaleSchedules: Map<Triple<String, LocalDate, LocalTime>, List<String>> =
                ticketSaleSchedules.groupBy(
                    keySelector = { Triple(it.type, it.day, it.time) },
                    valueTransform = { it.ticketSaleUrl.ticketProvider.name }
                )

            val saleScheduleDtos = groupedSaleSchedules.map { (key, providers) ->
                TicketTableResponse.TicketSaleScheduleDto(
                    type = key.first,
                    date = DateUtil.dateTimeToString(key.second, key.third),
                    ticketProviders = providers
                )
            }

            val priceDtos = prices.map {
                TicketTableResponse.PriceDto(
                    type = it.type,
                    price = it.price
                )
            }

            val artistNames = artists.map { it.artist.name }

            TicketTableResponse(
                ticketId = ticket.id,
                title = ticket.title,
                place = ticket.place.placeName,
                dateList = DateUtil.dateTimeToString(eventSchedules.map { Pair(it.day, it.time) }),
                ticketSaleSchedules = saleScheduleDtos,
                prices = priceDtos,
                artists = artistNames
            )

        }
    }

    @Transactional
    fun deleteTicket(ticketId: Long) {
        ticketBufferRemover.deleteByTicketId(ticketId)
        ticketBufferRemover.deleteNotificationBufferByTicketId(ticketId)
        ticketCacheRemover.deleteByTicketId(ticketId)
        ticketRemover.deleteByTicketId(ticketId)
    }

    // 예약된 알림
    fun getReservedNotifications(): List<ReservedNotificationResponse> {
        val now = LocalDateTime.now()
        val saleNotifications = ticketBufferReader.findAllTicketSaleBuffer().groupBy { it.ticketId }
            .mapNotNull { (ticketId, ticketSaleBuffers) ->
                val ticket = ticketCacheReader.findByTicketId(ticketId) ?: return@mapNotNull null
                val dateTimes = ticketSaleBuffers.map { it.dateTime }.filter { it.isAfter(now) }

                ReservedNotificationResponse(
                    ticketId = ticketId,
                    artistId = null,
                    title = ticket.title,
                    contents = ticket.ticketSaleSchedules.filter { it.dateTime in dateTimes }
                        .sortedBy { it.dateTime }
                        .map {
                            val openDate =
                                DateUtil.dateTimeToString(it.dateTime.toLocalDate(), it.dateTime.toLocalTime())
                            "${it.type}: $openDate"
                        }.distinct()
                )
            }.filter { it.contents.isNotEmpty() }
        val artistNotifications = ticketBufferReader.findAllTicketArtistBuffer().mapNotNull { ticketArtistBuffer ->
            val ticket = ticketCacheReader.findByTicketId(ticketArtistBuffer.ticketId) ?: return@mapNotNull null
            val artist = ticket.artists.find { it.artistId == ticketArtistBuffer.artistId } ?: return@mapNotNull null

            ReservedNotificationResponse(
                ticketId = ticket.ticketId,
                artistId = artist.artistId,
                title = ticket.title,
                contents = listOf(artist.name)
            )
        }
        return saleNotifications + artistNotifications
    }

    fun cancelNotifications(requests: List<CancelNotificationRequest>) {
        val deletedCounts = requests.map { (ticketId, artistId) ->
            if (artistId == null) ticketBufferRemover.deleteTicketSaleBuffer(ticketId)
            else ticketBufferRemover.deleteTicketArtistBuffer(ticketId, artistId)
        }
        if (deletedCounts.any { it == 0L }) throw TicketException.ReservedNotificationNotFoundException()
    }

    // 아티스트DB
    fun getAllArtist(): List<ArtistTableDto> {
        return artistReader.findAll().map {
            ArtistTableDto(
                artistId = it.id,
                name = it.name,
                subName = it.subName,
                nickname = it.nickname,
                imageUrl = it.imageUrl
            )
        }.sortedByDescending { it.artistId }
    }

    @Transactional
    fun putAllArtists(artistList: List<ArtistTableDto>) {
        val existingArtists = artistReader.findAll().associateBy { it.id }
        val incomingIds = artistList.mapNotNull { it.artistId.takeIf { id -> id != 0L } }.toSet()

        val artistsToSave = artistList.map { dto ->
            if (dto.artistId != 0L && existingArtists.containsKey(dto.artistId)) {
                existingArtists[dto.artistId]!!.apply {
                    name = dto.name
                    subName = dto.subName
                    nickname = dto.nickname
                    imageUrl = dto.imageUrl
                }
            } else {
                com.newket.infra.jpa.artist.entity.Artist(
                    name = dto.name,
                    subName = dto.subName,
                    nickname = dto.nickname,
                    imageUrl = dto.imageUrl
                )
            }
        }

        val artistsToDelete = existingArtists.filterKeys { !incomingIds.contains(it) }
        artistRemover.deleteAll(artistsToDelete.values.toList())

        artistAppender.saveAll(artistsToSave)
    }

    fun searchArtist(keyword: String): List<CreateTicketRequest.Artist> {
        return artistReader.autocompleteByKeyword(keyword).map { artist ->
            CreateTicketRequest.Artist(
                artistId = artist.id,
                name = "**${artist.name}** ${artist.subName ?: ""} ${artist.nickname ?: ""}",
                imageUrl = artist.imageUrl,
            )
        }
    }

    fun crawlingArtist(query: String): CrawlArtistResponse {
        val (profiles, members) = artistCrawlingClient.crawling(query)
        val group = profiles.firstOrNull()?.takeIf { members.isNotEmpty() }?.let { matchGroup(it, members) }

        return CrawlArtistResponse(profiles = profiles, group = group)
    }

    private fun matchGroup(profile: CrawlArtistRequest, members: List<CrawlGroupMember>): CrawlArtistResponse.Group {
        val artists = artistReader.findAll()
        val groupMembers = artistReader.findAllGroups()
        val groupIds = groupMembers.map { it.groupId }.toSet()
        val group = matchArtist(
            crawled = ArtistTableDto(
                artistId = 0,
                name = profile.name,
                subName = profile.subName.ifBlank { null },
                nickname = profile.nickname.ifBlank { null },
                imageUrl = profile.imageUrl.ifBlank { null }
            ),
            artists = artists
        ) { it.id in groupIds }

        val memberIds = groupMembers.filter { it.groupId == group.matched?.artistId }.map { it.memberId }.toSet()
        val groupNames =
            (listOf(profile.name) + profile.subName.split(",")).map { it.trim() }.filter { it.isNotBlank() }
        val groupNamePattern =
            Regex(
                """(?<![\p{L}\p{N}])(${groupNames.joinToString("|") { Regex.escape(it) }})(?![\p{L}\p{N}])""",
                RegexOption.IGNORE_CASE
            )
        val matchMember = { member: CrawlGroupMember ->
            matchArtist(
                crawled = ArtistTableDto(
                    artistId = 0,
                    name = member.name,
                    subName = member.subName.ifBlank { null },
                    nickname = "${profile.name} ${profile.subName}".trim(),
                    imageUrl = member.imageUrl.ifBlank { null }
                ),
                artists = artists
            ) { it.id in memberIds || groupNamePattern.containsMatchIn(it.nickname ?: "") }
        }

        var crawlable = true
        return CrawlArtistResponse.Group(
            artist = group,
            members = members.map { member ->
                val matchedMember = matchMember(member)
                if (matchedMember.matched != null || !crawlable) return@map matchedMember

                try {
                    matchMember(artistCrawlingClient.memberCrawling(member))
                } catch (_: IOException) {
                    crawlable = false
                    matchedMember
                }
            }
        )
    }

    private fun matchArtist(
        crawled: ArtistTableDto,
        artists: List<com.newket.infra.jpa.artist.entity.Artist>,
        isSameArtist: (com.newket.infra.jpa.artist.entity.Artist) -> Boolean
    ): CrawlArtistResponse.GroupArtist {
        val toNames = { name: String, subName: String? ->
            "$name,${subName ?: ""}".split(",", "/", "(", ")")
                .map { value -> value.filter { it.isLetterOrDigit() }.lowercase() }
                .filter { it.isNotBlank() }
        }
        val toImageFile = { imageUrl: String? -> imageUrl?.substringAfterLast("%2F")?.substringAfterLast("/") }
        val crawledNames = toNames(crawled.name, crawled.subName).toSet()
        val sameNameArtists =
            artists.filter { artist -> toNames(artist.name, artist.subName).any { it in crawledNames } }
        val matched = sameNameArtists.find(isSameArtist)
            ?: sameNameArtists.find { crawled.imageUrl != null && toImageFile(it.imageUrl) == toImageFile(crawled.imageUrl) }

        return CrawlArtistResponse.GroupArtist(
            crawled = crawled,
            matched = matched?.let { toArtistTableDto(it) },
            candidates = if (matched == null) sameNameArtists.map { toArtistTableDto(it) } else emptyList()
        )
    }

    fun suggestArtist(request: SuggestArtistRequest): SuggestArtistResponse {
        val queries = when {
            !request.query.isNullOrBlank() -> listOf(request.query)
            request.genre == Genre.MUSICAL -> listOf("${request.name} 뮤지컬배우", request.name)
            else -> listOf(request.name)
        }
        val crawled = try {
            queries.firstNotNullOfOrNull { query ->
                artistCrawlingClient.profileCrawling(query).takeIf { it.isNotEmpty() }
            } ?: emptyList()
        } catch (exception: IOException) {
            emptyList()
        }
        val profile = crawled.firstOrNull()
        val keywords = listOfNotNull(request.name, request.name.replace(" ", ""), profile?.name, profile?.subName)
            .filter { it.isNotBlank() }
            .distinct()
        val candidates =
            (artistReader.findAllByName(request.name) + keywords.flatMap { artistReader.searchByKeyword(it) })
                .distinctBy { it.id }

        return SuggestArtistResponse(
            candidates = candidates.map { toArtistTableDto(it) },
            crawled = crawled
        )
    }

    @Transactional
    fun createArtist(request: ArtistTableDto): ArtistTableDto {
        val existingArtist = request.imageUrl?.let { imageUrl ->
            artistReader.findAllByName(request.name).find { it.imageUrl == imageUrl }
        }
        val artist = existingArtist ?: artistAppender.saveAll(
            listOf(
                com.newket.infra.jpa.artist.entity.Artist(
                    name = request.name,
                    subName = request.subName,
                    nickname = request.nickname,
                    imageUrl = request.imageUrl
                )
            )
        ).first()

        return toArtistTableDto(artist)
    }

    private fun toArtistTableDto(artist: com.newket.infra.jpa.artist.entity.Artist) = ArtistTableDto(
        artistId = artist.id,
        name = artist.name,
        subName = artist.subName,
        nickname = artist.nickname,
        imageUrl = artist.imageUrl
    )

    fun getAllGroups(): List<GroupTableDto> {
        return artistReader.findAllGroups().map {
            GroupTableDto(
                id = it.id,
                groupId = it.groupId,
                memberId = it.memberId,
            )
        }.sortedByDescending { it.id }
    }

    @Transactional
    fun createGroup(request: CreateGroupRequest): CreateGroupResponse {
        val group = findOrCreateArtist(request.group)
        val members = request.members.map { findOrCreateArtist(it) }.distinctBy { it.artistId }
        val connectedIds = artistReader.findAllMembersByGroupId(group.artistId).map { it.id }.toSet()
        val newMembers = members.filter { it.artistId !in connectedIds }

        artistAppender.saveAllGroups(newMembers.map { GroupMember(groupId = group.artistId, memberId = it.artistId) })

        return CreateGroupResponse(artists = listOf(group) + members, connectedCount = newMembers.size)
    }

    private fun findOrCreateArtist(artist: ArtistTableDto): ArtistTableDto =
        if (artist.artistId == 0L) createArtist(artist) else toArtistTableDto(artistReader.findById(artist.artistId))

    @Transactional
    fun putAllGroups(groupList: List<GroupTableDto>) {
        val existingGroups = artistReader.findAllGroups().associateBy { it.id }
        val incomingIds = groupList.mapNotNull { it.id.takeIf { id -> id != 0L } }.toSet()

        val groupsToSave = groupList.map { dto ->
            if (dto.id != 0L && existingGroups.containsKey(dto.id)) {
                existingGroups[dto.id]!!.apply {
                    groupId = dto.groupId
                    memberId = dto.memberId
                }
            } else {
                GroupMember(
                    groupId = dto.groupId,
                    memberId = dto.memberId
                )
            }
        }

        val groupsToDelete = existingGroups.filterKeys { !incomingIds.contains(it) }
        artistRemover.deleteAllGroups(groupsToDelete.values.toList())

        artistAppender.saveAllGroups(groupsToSave)
    }

    // 장소DB
    fun getAllPlaces(): List<PlaceTableDto> {
        return placeReader.findAll().map {
            PlaceTableDto(
                id = it.id,
                placeName = it.placeName,
                url = it.url
            )
        }.sortedByDescending { it.id }
    }

    @Transactional
    fun putAllPlaces(placeList: List<PlaceTableDto>) {
        val existingPlaces = placeReader.findAll().associateBy { it.id }
        val incomingIds = placeList.mapNotNull { it.id.takeIf { id -> id != 0L } }.toSet()
        val placesToSave = placeList.map { dto ->
            if (dto.id != 0L && existingPlaces.containsKey(dto.id)) {
                existingPlaces[dto.id]!!.apply {
                    placeName = dto.placeName
                    url = dto.url
                }
            } else {
                Place(
                    placeName = dto.placeName,
                    url = dto.url
                )
            }
        }
        val placesToDelete = existingPlaces.filterKeys { !incomingIds.contains(it) }
        placeRemover.deletePlaces(placesToDelete.values.toList())
        placeAppender.saveAll(placesToSave)
    }

    fun searchPlace(keyword: String): List<PlaceTableDto> {
        return placeReader.findByPlaceNameContaining(keyword).map {
            PlaceTableDto(
                id = it.id,
                placeName = it.placeName,
                url = it.url
            )
        }
    }

    fun suggestPlace(name: String): SuggestPlaceResponse {
        val nameWithoutNote = name.replace(Regex("""\(.*?\)"""), "").trim()
        val crawled = try {
            listOf(name, nameWithoutNote).filter { it.isNotBlank() }.distinct()
                .firstNotNullOfOrNull { query -> placeCrawlingClient.searchPlaces(query).takeIf { it.isNotEmpty() } }
                ?: emptyList()
        } catch (exception: IOException) {
            emptyList()
        }
        val candidates =
            buildList {
                addAll(listOf(name, nameWithoutNote))
                crawled.mapTo(this) { it.name }
                add(nameWithoutNote.substringBefore(" "))
            }
                .filter { it.isNotBlank() }
                .distinct()
                .flatMap { placeReader.findByPlaceNameContaining(it) }
                .distinctBy { it.id }

        return SuggestPlaceResponse(
            candidates = candidates.take(5).map { PlaceTableDto(id = it.id, placeName = it.placeName, url = it.url) },
            crawled = crawled.take(5)
        )
    }

    @Transactional
    fun createPlace(request: PlaceTableDto): PlaceTableDto {
        val place = placeReader.findByPlaceNameContaining(request.placeName)
            .find { it.placeName.equals(request.placeName, ignoreCase = true) }
            ?: placeAppender.save(Place(placeName = request.placeName, url = request.url))

        return PlaceTableDto(id = place.id, placeName = place.placeName, url = place.url)
    }

    // s3
    fun uploadFile(file: MultipartFile): String {
        val uuid = UUID.randomUUID().toString()
        val fileName = "lineup/${uuid}_${file.originalFilename}"
        val metadata = ObjectMetadata().apply {
            contentType = file.contentType
            contentLength = file.size
        }

        amazonS3Client.putObject(
            s3Properties.bucket,
            fileName,
            file.inputStream,
            metadata
        )

        return amazonS3Client.getUrl(s3Properties.bucket, fileName).toString()
    }
}