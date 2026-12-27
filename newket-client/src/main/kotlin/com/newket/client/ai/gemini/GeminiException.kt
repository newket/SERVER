package com.newket.client.ai.gemini

import com.newket.core.exception.BusinessException
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode

sealed class GeminiException(
    message: String,
    errorCode: Int,
    httpStatusCode: HttpStatusCode,
) : BusinessException(DEFAULT_CODE_PREFIX, errorCode, httpStatusCode, message) {

    class ArtistNotFoundException(message: String = "아티스트가 존재하지 않습니다.") :
        GeminiException(message, 1, HttpStatus.BAD_REQUEST)

    class PlaceNotFoundException(message: String = "장소가 존재하지 않습니다.") :
        GeminiException(message, 2, HttpStatus.BAD_REQUEST)

    class EventScheduleNotFoundException(message: String = "공연 날짜 또는 시간이 존재하지 않습니다.") :
        GeminiException(message, 3, HttpStatus.BAD_REQUEST)

    class RateLimitException(message: String = "Gemini가 잠시 숨을 고르고 있어요. 1분쯤 뒤에 다시 시도해주세요.") :
        GeminiException(message, 4, HttpStatus.TOO_MANY_REQUESTS)

    class QuotaExceededException(message: String = "오늘 준비된 Gemini 사용량을 모두 썼어요. 한국 시간 오후 4~5시에 다시 채워지니 그 이후에 시도해주세요.") :
        GeminiException(message, 5, HttpStatus.TOO_MANY_REQUESTS)

    class OverloadedException(message: String = "지금 전 세계에서 Gemini를 찾는 사람이 많아 응답이 밀리고 있어요. 잠시 후 다시 시도해주세요.") :
        GeminiException(message, 6, HttpStatus.SERVICE_UNAVAILABLE)

    companion object {
        const val DEFAULT_CODE_PREFIX = "GEMINI"
    }
}