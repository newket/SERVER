package com.newket.client.ai

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.newket.client.ai.gemini.GeminiClient
import com.newket.client.ai.gemini.GeminiException
import com.newket.client.crawling.CreateMusicalRequest
import com.newket.client.crawling.CreateTicketRequest
import com.newket.domain.artist.ArtistReader
import com.newket.domain.ticket.PlaceReader
import com.newket.infra.jpa.artist.entity.Artist
import com.newket.infra.jpa.ticket.constant.Genre
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.time.LocalTime

@Component
class TicketAiClient(
    private val aiClient: GeminiClient,
    private val artistReader: ArtistReader,
    private val placeReader: PlaceReader
) {
    fun extractInfo(
        info: String,
        artistList: String,
        placeList: String,
        additionalInfo: String?,
        ticketSaleUrls: List<CreateTicketRequest.TicketSaleUrl>
    ): CreateTicketRequest {
        try {
            val prompt =
                """
당신은 공연 티켓 공지에서 정보를 추출하는 정보 추출기입니다.

아래 공연 공지와 아티스트 목록, 장소 목록을 참고하여 공연 정보를 추출하세요.

## 규칙

1. 반드시 제공된 내용만을 근거로 판단하세요.
2. 내용을 추측하거나 지어내지 마세요.
3. 결과는 JSON 하나만 출력하세요.
4. ```json, 설명, 주석, 마크다운 등을 절대 출력하지 마세요.
5. 값이 없는 경우에는 빈 배열([]) 또는 null을 사용하세요.

------------------------------------

## artists

공연에 출연하는 아티스트를 찾아주세요.

아래 아티스트 목록에서 공연에 출연하는 아티스트를 찾아
artistId와 name을 그대로 사용하세요.

- 반드시 제공된 artistList 안에서만 선택하세요.
- 공연명에 이름이 들어 있는 아티스트도 출연자입니다.
- 순서는 공연 공지에 등장하는 순서를 따르세요.
- 중복은 제거하세요.

출력 형식

[
  {
    "artistId": 1,
    "name": "홍길동"
  }
]

------------------------------------

$unmatchedArtistsPrompt

------------------------------------

## place

공연 장소를 찾아주세요.

- placeList에서 공연 장소와 같은 장소를 찾아 그대로 작성하세요.
- 표기만 다른 같은 장소는 선택하고, 같은 장소가 없으면 비슷한 장소를 고르지 말고 null로 작성하세요.

## noticePlace

placeList와 관계없이 자료에 적힌 공연 장소 이름을 그대로 작성하세요. 적혀 있지 않으면 null로 작성하세요.

------------------------------------

## ticketEventSchedule

해당 링크의 공연 정보를 기반으로 공연 일시를 day와 time의 리스트 형태로 json 형태로 출력해줘.

[판단 원칙]
텍스트에 명시된 내용만 근거로 판단한다. 추론하거나 지어내지 않는다.

[대상 날짜 범위 결정]
- 공연 제목에 "n차" 표기가 있으면, 본문에서 동일한 n차 티켓오픈에 딸린 "오픈 회차" 날짜 범위만 대상으로 한다. 다른 차수의 오픈 회차는 무시한다.
- "오픈 회차" 날짜 범위가 별도로 명시되어 있으면 (예: 오픈 회차: 2026.9.5~2026.9.20), 그 범위만 대상으로 한다.
- "오픈 회차"가 없으면 "공연 기간" 전체를 대상으로 한다.

$ticketEventPeriodsPrompt

------------------------------------

## price

공연 가격을 추출하세요.

규칙

- type은 R석, VIP석 등 그대로 작성
- price는 "143,000원" 형식 그대로 작성
- 가격 정보가 없으면 빈 배열 반환

예시

[
  {
    "type": "R석",
    "price": "143,000원"
  }
]

------------------------------------

최종 출력은 아래 JSON 형식 하나만 출력하세요.

{
  "artists": [
    {
      "artistId": 0,
      "name": ""
    }
  ],
  "unmatchedArtists": [
    {
      "name": "",
      "role": ""
    }
  ],
  "place": "",
  "noticePlace": "",
  "ticketEventSchedule": [
    {
      "day": "2026-01-01",
      "time": "19:00"
    }
  ],
  "ticketEventPeriods": [
    {
      "startDay": "2026-01-01",
      "endDay": "2026-01-31",
      "weeklyTimes": [
        {
          "days": ["화"],
          "times": ["19:00"]
        }
      ],
      "excludedDays": []
    }
  ],
  "price": [
    {
      "type": "",
      "price": ""
    }
  ]
}

=========================
공연 공지
=========================

${info.replace("\"", "\\\"").replace("{", "").replace("}", "").replace("[", "").replace("]", "")}

=========================
artistList
=========================

$artistList

=========================
placeList
=========================

$placeList

${additionalInfoPrompt(additionalInfo)}

반드시 JSON 하나만 출력하세요.
                """.trimIndent()

            val json =
                aiClient.generateContent(prompt)?.replace("`", "")?.replace("json", "")
            val objectMapper = ObjectMapper()
            val node = objectMapper.readTree(json)

            val foundArtists = findArtistsInOrder(node, info)
            val artistOrders = foundArtists.keys.withIndex().associate { (index, artistNode) -> artistNode to index }

            val artists = foundArtists.mapNotNull { (artistNode, artist) ->
                if (artist == null) return@mapNotNull null

                CreateTicketRequest.Artist(
                    artistId = artist.id,
                    name = "**${artist.name}** ${artist.subName ?: ""} ${artist.nickname ?: ""}",
                    imageUrl = artist.imageUrl,
                    order = artistOrders[artistNode]
                )
            }.distinctBy { it.artistId }

            val prices = mergePrices(node["price"], node["additionalPrice"])

            val schedules = toEventSchedules(node)
            val placeNode = node["additionalPlace"]?.takeIf { it.textOrNull("noticePlace") != null } ?: node

            return CreateTicketRequest(
                genre = Genre.CONCERT,
                artists = artists,
                place = findPlaceName(placeNode),
                title = "",
                imageUrl = "",
                ticketEventSchedule = toTicketEventSchedules(schedules),
                ticketSaleUrls = mergeTicketSaleSchedules(ticketSaleUrls, node["ticketSaleSchedules"]),
                lineupImage = null,
                price = prices,
                unmatchedArtists = toUnmatchedArtists(artistOrders.filterKeys { foundArtists[it] == null }),
                datesWithoutTime = schedules.filter { it.second == null }.map { it.first },
                noticePlace = placeNode.textOrNull("noticePlace") ?: placeNode.textOrNull("place")
            )
        } catch (exception: GeminiException) {
            throw exception
        } catch (exception: Exception) {
            return CreateTicketRequest(
                genre = Genre.CONCERT,
                artists = emptyList(),
                place = "",
                title = "",
                imageUrl = "",
                ticketEventSchedule = emptyList(),
                ticketSaleUrls = ticketSaleUrls,
                lineupImage = null,
                price = emptyList()
            )
        }
    }

    fun extractMusicalInfo(
        info: String,
        artistList: String,
        placeList: String,
        additionalInfo: String?,
        ticketSaleUrls: List<CreateTicketRequest.TicketSaleUrl>
    ): CreateMusicalRequest {
        try {
            val prompt =
                """
당신은 공연 티켓 공지에서 정보를 추출하는 정보 추출기입니다.

아래 공연 공지와 아티스트 목록, 장소 목록을 참고하여 공연 정보를 추출하세요.

## 규칙

1. 반드시 제공된 내용만을 근거로 판단하세요.
2. 내용을 추측하거나 지어내지 마세요.
3. 결과는 JSON 하나만 출력하세요.
4. ```json, 설명, 주석, 마크다운 등을 절대 출력하지 마세요.
5. 값이 없는 경우에는 빈 배열([]) 또는 null을 사용하세요.

------------------------------------

## artists

공연에 출연하는 아티스트와 역할를 찾아주세요.

아래 아티스트 목록에서 공연에 출연하는 아티스트를 찾아
artistId와 name을 그대로 사용하세요.

- 반드시 제공된 artistList 안에서만 선택하세요.
- 공연명에 이름이 들어 있는 아티스트도 출연자입니다.
- 순서는 공연 공지에 등장하는 순서를 따르세요.
- 중복은 제거하세요.

출력 형식

[
  {
    "artistId": 1,
    "name": "홍길동",
    "role": "엘리자벳"
  }
]

------------------------------------

$unmatchedArtistsPrompt

------------------------------------

## place

공연 장소를 찾아주세요.

- placeList에서 공연 장소와 같은 장소를 찾아 그대로 작성하세요.
- 표기만 다른 같은 장소는 선택하고, 같은 장소가 없으면 비슷한 장소를 고르지 말고 null로 작성하세요.

## noticePlace

placeList와 관계없이 자료에 적힌 공연 장소 이름을 그대로 작성하세요. 적혀 있지 않으면 null로 작성하세요.

------------------------------------

## ticketEventSchedule

해당 링크의 공연 정보를 기반으로 공연 일시를 day와 time의 리스트 형태로 json 형태로 출력해줘.

[판단 원칙]
텍스트에 명시된 내용만 근거로 판단한다. 추론하거나 지어내지 않는다.

[대상 날짜 범위 결정]
- 공연 제목에 "n차" 표기가 있으면, 본문에서 동일한 n차 티켓오픈에 딸린 "오픈 회차" 날짜 범위만 대상으로 한다. 다른 차수의 오픈 회차는 무시한다.
- "오픈 회차" 날짜 범위가 별도로 명시되어 있으면 (예: 오픈 회차: 2026.9.5~2026.9.20), 그 범위만 대상으로 한다.
- "오픈 회차"가 없으면 "공연 기간" 전체를 대상으로 한다.

$ticketEventPeriodsPrompt

------------------------------------

## price

공연 가격을 추출하세요.

규칙

- type은 R석, VIP석 등 그대로 작성
- price는 "143,000원" 형식 그대로 작성
- 가격 정보가 없으면 빈 배열 반환

예시

[
  {
    "type": "R석",
    "price": "143,000원"
  }
]

------------------------------------

최종 출력은 아래 JSON 형식 하나만 출력하세요.

{
  "artists": [
    {
      "artistId": 0,
      "name": "",
      "role": ""
    }
  ],
  "unmatchedArtists": [
    {
      "name": "",
      "role": ""
    }
  ],
  "place": "",
  "noticePlace": "",
  "ticketEventSchedule": [
    {
      "day": "2026-01-01",
      "time": "19:00"
    }
  ],
  "ticketEventPeriods": [
    {
      "startDay": "2026-01-01",
      "endDay": "2026-01-31",
      "weeklyTimes": [
        {
          "days": ["화"],
          "times": ["19:00"]
        }
      ],
      "excludedDays": []
    }
  ],
  "price": [
    {
      "type": "",
      "price": ""
    }
  ]
}

=========================
공연 공지
=========================

${info.replace("\"", "\\\"").replace("{", "").replace("}", "").replace("[", "").replace("]", "")}
                ""${'"'}.trimIndent()

=========================
artistList
=========================

${artistList}

=========================
placeList
=========================

${placeList}

${additionalInfoPrompt(additionalInfo)}

반드시 JSON 하나만 출력하세요.
                """.trimIndent()

            val json =
                aiClient.generateContent(prompt)?.replace("`", "")?.replace("json", "")
            val objectMapper = ObjectMapper()
            val node = objectMapper.readTree(json)

            val foundArtists = findArtistsInOrder(node, info)
            val artistOrders = foundArtists.keys.withIndex().associate { (index, artistNode) -> artistNode to index }

            val artists = foundArtists.mapNotNull { (artistNode, artist) ->
                if (artist == null) return@mapNotNull null

                CreateMusicalRequest.Artist(
                    artistId = artist.id,
                    name = "**${artist.name}** ${artist.subName ?: ""} ${artist.nickname ?: ""}",
                    role = artistNode["role"]?.asText() ?: "",
                    imageUrl = artist.imageUrl,
                    order = artistOrders[artistNode]
                )
            }.distinctBy { it.artistId }

            val prices = mergePrices(node["price"], node["additionalPrice"])

            val schedules = toEventSchedules(node)
            val placeNode = node["additionalPlace"]?.takeIf { it.textOrNull("noticePlace") != null } ?: node

            return CreateMusicalRequest(
                genre = Genre.MUSICAL,
                artists = artists,
                place = findPlaceName(placeNode),
                title = "",
                imageUrl = "",
                ticketEventSchedule = toTicketEventSchedules(schedules),
                ticketSaleUrls = mergeTicketSaleSchedules(ticketSaleUrls, node["ticketSaleSchedules"]),
                lineupImage = null,
                price = prices,
                unmatchedArtists = toUnmatchedArtists(artistOrders.filterKeys { foundArtists[it] == null }),
                datesWithoutTime = schedules.filter { it.second == null }.map { it.first },
                noticePlace = placeNode.textOrNull("noticePlace") ?: placeNode.textOrNull("place")
            )
        } catch (exception: GeminiException) {
            throw exception
        } catch (exception: Exception) {
            return CreateMusicalRequest(
                genre = Genre.MUSICAL,
                artists = emptyList(),
                place = "",
                title = "",
                imageUrl = "",
                ticketEventSchedule = emptyList(),
                ticketSaleUrls = ticketSaleUrls,
                lineupImage = null,
                price = emptyList()
            )
        }
    }

    private val unmatchedArtistsPrompt = """
## unmatchedArtists

공연 공지나 추가 정보에 출연자로 적혀 있지만 artistList에 없는 아티스트를 찾아주세요.

- name은 자료에 적힌 이름만 작성하세요. 이름과 역할이 붙어 있으면 분리하세요.
- role은 역할이 적혀 있을 때만 작성하고, 없으면 빈 문자열("")로 작성하세요.
- 공연명에 이름이 들어 있는 아티스트도 출연자입니다 (예: "2027 홍길동 콘서트" → 홍길동). artists에 없으면 반드시 포함하세요.
- 실제 출연자만 포함하세요. 역할 이름, 제작진, 기획사는 제외하세요.
- 그룹이 이미 artists에 있으면 그 멤버는 제외하세요.
- 없으면 빈 배열을 반환하세요.

출력 형식

[
  {
    "name": "홍길동",
    "role": "엘리자벳"
  }
]
    """.trim()

    private val ticketEventPeriodsPrompt = """
[날짜가 하나씩 적혀 있는 경우]
- ticketEventSchedule에 날짜마다 하나의 항목으로 작성한다. 하루에 시간대가 2개 이상이면 각각 별도 객체로 분리한다.
- 시간은 24시간 "HH:MM" 형식으로 변환한다 (예: 오후 7시 → "19:00").
- 날짜는 적혀 있지만 공연 시간이 적혀 있지 않으면 시간을 추측하지 말고 time을 null로 작성한다.

"ticketEventSchedule": [
  {
    "day": "2026-08-20",
    "time": "19:30"
  }
]

[기간으로 적혀 있는 경우]
- "2026.9.5 ~ 2026.9.20"처럼 기간으로 적혀 있으면 날짜를 하나씩 나열하지 말고 ticketEventPeriods에 기간과 요일별 시간을 작성한다.
- 요일별 시간표(예: 화,목 5시 / 수,토 2시,7시 / 금 3시,8시 / 일 3시)를 weeklyTimes로 작성한다. days는 월, 화, 수, 목, 금, 토, 일만 사용한다.
- 요일 구분 없이 시간만 적혀 있으면 days에 모든 요일을 작성한다.
- 공연 시간이 적혀 있지 않으면 시간을 추측하지 말고 weeklyTimes를 빈 배열로 작성한다.
- 기간 안에서 공연이 없는 날짜는 excludedDays에 작성한다.
- 공휴일처럼 요일별 시간과 다른 날짜는 그 날짜의 모든 시간을 ticketEventSchedule에 따로 작성한다.

"ticketEventPeriods": [
  {
    "startDay": "2026-09-05",
    "endDay": "2026-09-20",
    "weeklyTimes": [
      {
        "days": ["화", "목"],
        "times": ["17:00"]
      },
      {
        "days": ["수", "토"],
        "times": ["14:00", "19:00"]
      }
    ],
    "excludedDays": ["2026-09-10"]
  }
]
    """.trim()

    private fun findArtist(node: JsonNode): Artist? {
        val artist = runCatching { artistReader.findById(node["artistId"].asLong()) }.getOrNull()
        val name = artist?.name ?: node["name"]?.asText()?.trim() ?: ""

        return artistReader.findAllByName(name).singleOrNull()
    }

    private fun findArtistsInOrder(node: JsonNode, info: String): Map<JsonNode, Artist?> {
        val nodesOf = { field: String -> node[field]?.toList() ?: emptyList() }
        val foundArtists = listOf("additionalArtists", "artists", "unmatchedArtists").flatMap(nodesOf)
            .associateWith { findArtist(it) }
        val positions = foundArtists.mapValues { (artistNode, artist) ->
            listOfNotNull(artistNode.textOrNull("name"), artist?.subName?.takeIf { it.isNotBlank() })
                .firstNotNullOfOrNull { findNamePosition(info, it) }
        }

        val noticeArtists = nodesOf("artists").toMutableList()
        nodesOf("unmatchedArtists").forEach { unmatchedArtist ->
            val position = positions[unmatchedArtist] ?: Int.MAX_VALUE
            val index = noticeArtists.indexOfFirst { (positions[it] ?: -1) > position }
            noticeArtists.add(if (index < 0) noticeArtists.size else index, unmatchedArtist)
        }

        return (nodesOf("additionalArtists") + noticeArtists).associateWith { foundArtists[it] }
    }

    private fun findNamePosition(info: String, name: String): Int? {
        val pattern = Regex.escape(name)

        return listOf("(?<![\\p{L}\\p{N}])$pattern(?![\\p{L}\\p{N}])", pattern)
            .firstNotNullOfOrNull { Regex(it, RegexOption.IGNORE_CASE).find(info)?.range?.first }
    }

    private fun findPlaceName(node: JsonNode): String? =
        node.textOrNull("place")?.let { runCatching { placeReader.findByPlaceName(it).placeName }.getOrNull() }

    private fun toEventSchedules(node: JsonNode): List<Pair<LocalDate, LocalTime?>> {
        val listedSchedules = node["ticketEventSchedule"]?.mapNotNull {
            runCatching {
                LocalDate.parse(it["day"].asText()) to runCatching { LocalTime.parse(it["time"].asText()) }.getOrNull()
            }.getOrNull()
        } ?: emptyList()
        val listedDays = listedSchedules.filter { it.second != null }.map { it.first }.toSet()
        val periodSchedules = node["ticketEventPeriods"]
            ?.flatMap { runCatching { expandPeriod(it) }.getOrDefault(emptyList()) }
            ?.filter { it.first !in listedDays }
            ?: emptyList()
        val schedules = (listedSchedules + periodSchedules).distinct()
        val daysWithTime = schedules.filter { it.second != null }.map { it.first }.toSet()

        return schedules
            .filter { it.second != null || it.first !in daysWithTime }
            .sortedWith(compareBy({ it.first }, { it.second }))
    }

    private fun expandPeriod(node: JsonNode): List<Pair<LocalDate, LocalTime?>> {
        val weeklyTimes = node["weeklyTimes"]?.flatMap { weekly ->
            weekly["days"].flatMap { day -> weekly["times"].map { day.asText() to LocalTime.parse(it.asText()) } }
        } ?: emptyList()
        val excludedDays = node["excludedDays"]?.map { it.asText() } ?: emptyList()

        return LocalDate.parse(node["startDay"].asText())
            .datesUntil(LocalDate.parse(node["endDay"].asText()).plusDays(1))
            .limit(MAX_PERIOD_DAYS)
            .toList()
            .filter { it.toString() !in excludedDays }
            .flatMap { day ->
                if (weeklyTimes.isEmpty()) {
                    listOf(day to null)
                } else {
                    val dayOfWeek = "월화수목금토일"[day.dayOfWeek.ordinal].toString()
                    weeklyTimes.filter { it.first == dayOfWeek }.map { day to it.second }
                }
            }
    }

    private fun toTicketEventSchedules(schedules: List<Pair<LocalDate, LocalTime?>>) =
        schedules.mapNotNull { (day, time) -> time?.let { CreateTicketRequest.TicketEventSchedule(day = day, time = it) } }

    private fun JsonNode.textOrNull(field: String): String? =
        this[field]?.takeUnless { it.isNull }?.asText()?.trim()?.takeIf { it.isNotBlank() }

    private fun toUnmatchedArtists(orders: Map<JsonNode, Int>): List<CreateTicketRequest.UnmatchedArtist> =
        orders.map { (node, order) ->
            CreateTicketRequest.UnmatchedArtist(
                name = node["name"]?.asText()?.trim() ?: "",
                role = node["role"]?.asText()?.trim() ?: "",
                order = order
            )
        }.filter { it.name.isNotBlank() }.distinctBy { it.name.replace(" ", "") }

    private fun additionalInfoPrompt(additionalInfo: String?): String {
        if (additionalInfo.isNullOrBlank()) return ""

        return """
=========================
추가 정보
=========================

$additionalInfo

------------------------------------

## 추가 정보 규칙

- 추가 정보는 관리자가 직접 입력한 내용입니다. 공연 공지와 함께 위의 모든 항목을 추출하는 근거로 사용하세요.
- 출연 아티스트와 역할, 공연 일시, 예매 일정, 티켓 가격, 장소가 자유롭게 적혀 있습니다. "[공연일시]"처럼 제목이 있으면 그 항목으로 보고, 없으면 내용을 보고 판단하세요.
- 공연 공지와 추가 정보가 서로 다르면 추가 정보를 우선하고, 추가 정보에 없는 항목은 공연 공지에서 추출하세요.
- 추가 정보에 공연 시간이나 요일별 시간만 있으면 공연 공지의 날짜나 기간과 합쳐서 작성하세요.
- 가격이 "16만 5천원"처럼 적혀 있어도 "165,000원" 형식으로 작성하세요.
- 연도가 없으면 공연 공지의 날짜와 오늘 날짜(${LocalDate.now()})를 기준으로 판단하세요.
- "홍길동엘리자벳"처럼 이름과 역할이 붙어 있으면 artistList를 참고하여 이름과 역할을 분리하세요.

## additionalArtists

최종 출력 JSON에 additionalArtists를 추가하여 추가 정보에 적힌 출연자를 모두 작성하세요. 추가 정보에 출연자가 있어도 artists와 unmatchedArtists에는 공연명과 공연 공지에 있는 출연자를 빠짐없이 작성하세요.

- artistList에 있으면 artistId와 name을 그대로 사용하고, 없으면 artistId를 null로 작성하세요.
- role은 역할이 적혀 있을 때만 작성하고, 없으면 빈 문자열("")로 작성하세요.
- 추가 정보에 출연자가 없으면 빈 배열을 반환하세요.

"additionalArtists": [
  {
    "artistId": null,
    "name": "홍길동",
    "role": "엘리자벳"
  }
]

## additionalPlace

최종 출력 JSON에 additionalPlace를 추가하여 추가 정보에 적힌 공연 장소를 작성하세요. 추가 정보에 장소가 없으면 null로 작성하세요.

- noticePlace에는 추가 정보에 적힌 이름을 그대로, place에는 placeList에 있는 같은 장소를 작성하세요. 같은 장소가 없으면 place는 null로 작성하세요.

"additionalPlace": {
  "place": null,
  "noticePlace": "올림픽공원 올림픽홀"
}

## additionalPrice

최종 출력 JSON에 additionalPrice를 추가하여 추가 정보에 적힌 티켓 가격을 작성하세요. price에는 공연 공지에 적힌 가격을 작성하세요.

- 공연 공지에 같은 좌석이 있으면 type을 공연 공지와 똑같이 작성하세요 (예: "VIP" → "VIP석").
- 추가 정보에 가격이 없으면 빈 배열을 반환하세요.

"additionalPrice": [
  {
    "type": "VIP석",
    "price": "165,000원"
  }
]

## ticketSaleSchedules

최종 출력 JSON에 ticketSaleSchedules를 추가하여 추가 정보에 적힌 티켓 오픈(예매 시작) 일정을 작성하세요.

- 공연 공지에만 있는 일정은 포함하지 마세요. 추가 정보에 티켓 오픈 일정이 없으면 빈 배열을 반환하세요.
- type은 "선예매" 또는 "일반예매"만 사용하세요. 선예매나 일반예매라고 적혀 있으면 일정이 하나뿐이어도 적힌 그대로 작성하세요.
- 선예매/일반예매 구분 없이 일정이 여러 개면 마지막만 "일반예매", 나머지는 "선예매"로 작성하세요.

"ticketSaleSchedules": [
  {
    "day": "2026-08-01",
    "time": "20:00",
    "type": "일반예매"
  }
]
        """.trim()
    }

    private fun mergePrices(price: JsonNode?, additionalPrice: JsonNode?): List<CreateTicketRequest.Price> =
        ((price?.toList() ?: emptyList()) + (additionalPrice?.toList() ?: emptyList()))
            .associate { it["type"].asText() to it["price"].asText() }
            .map { (type, price) -> CreateTicketRequest.Price(type = type, price = price) }

    private fun mergeTicketSaleSchedules(
        ticketSaleUrls: List<CreateTicketRequest.TicketSaleUrl>,
        node: JsonNode?
    ): List<CreateTicketRequest.TicketSaleUrl> {
        val schedules = node?.mapNotNull {
            runCatching {
                CreateTicketRequest.TicketSaleSchedule(
                    day = LocalDate.parse(it["day"].asText()),
                    time = LocalTime.parse(it["time"].asText()),
                    type = it["type"].asText()
                )
            }.getOrNull()
        } ?: emptyList()
        val types = schedules.map { it.type }

        return ticketSaleUrls.map { ticketSaleUrl ->
            ticketSaleUrl.copy(
                ticketSaleSchedules = (ticketSaleUrl.ticketSaleSchedules.filter { it.type !in types } + schedules)
                    .sortedWith(compareBy({ it.day }, { it.time }))
            )
        }
    }

    companion object {
        private const val MAX_PERIOD_DAYS = 366L
    }
}
