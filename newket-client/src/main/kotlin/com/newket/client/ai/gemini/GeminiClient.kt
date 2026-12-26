package com.newket.client.ai.gemini

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.StringHttpMessageConverter
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestTemplate
import java.nio.charset.StandardCharsets

@Component
class GeminiClient(private val geminiProperties: GeminiProperties) {

    private val url = "https://generativelanguage.googleapis.com/v1beta/interactions"

    fun generateContent(prompt: String): String? {
        val apiKey = geminiProperties.apiKey
        val restTemplate = RestTemplate().apply {
            messageConverters.add(0, StringHttpMessageConverter(StandardCharsets.UTF_8))
        }

        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            set("x-goog-api-key", apiKey)
            set("Api-Revision", "2026-05-20")
        }

        val objectMapper = ObjectMapper()

        val exceptions = mutableListOf<GeminiException>()
        for (modelName in listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite")) {
            try {
                callGemini(prompt, modelName, restTemplate, headers, objectMapper)?.let { return it }
            } catch (exception: GeminiException) {
                exceptions.add(exception)
            }
        }

        val exception = exceptions.lastOrNull { it !is GeminiException.QuotaExceededException }
            ?: exceptions.lastOrNull()
        exception?.let { throw it }

        return null
    }

    private fun callGemini(
        prompt: String,
        modelName: String,
        restTemplate: RestTemplate,
        headers: HttpHeaders,
        objectMapper: ObjectMapper
    ): String? {
        val requestBodyMap = mapOf(
            "model" to modelName,
            "input" to prompt
        )

        return try {
            val requestBodyJson = objectMapper.writeValueAsString(requestBodyMap)
            val entity = HttpEntity(requestBodyJson, headers)

            val response = restTemplate.exchange(url, HttpMethod.POST, entity, String::class.java)
            val root = objectMapper.readTree(response.body)

            root["steps"]?.let { steps ->
                for (step in steps) {
                    if (step["type"]?.asText() == "model_output") {
                        val contentArray = step["content"]
                        if (contentArray != null && contentArray.isArray) {
                            for (content in contentArray) {
                                if (content["type"]?.asText() == "text") {
                                    return content["text"]?.asText()
                                }
                            }
                        }
                    }
                }
            }
            null
        } catch (e: Exception) {
            println("Gemini API Error [$modelName]: ${e.message}")
            if (e is HttpStatusCodeException) {
                toGeminiException(e, objectMapper)?.let { throw it }
            }
            null
        }
    }

    private fun toGeminiException(e: HttpStatusCodeException, objectMapper: ObjectMapper): GeminiException? {
        val error = runCatching { objectMapper.readTree(e.responseBodyAsString)["error"] }.getOrNull()

        return when {
            e.statusCode == HttpStatus.SERVICE_UNAVAILABLE -> GeminiException.OverloadedException()
            e.statusCode != HttpStatus.TOO_MANY_REQUESTS -> null
            error?.get("code")?.asText() == "quota_exceeded" -> GeminiException.QuotaExceededException()
            else -> Regex("""retry in (\d+)""").find(error?.get("message")?.asText() ?: "")
                ?.let { GeminiException.RateLimitException("Gemini가 잠시 숨을 고르고 있어요. ${it.groupValues[1].toInt() + 1}초 뒤에 다시 시도해주세요.") }
                ?: GeminiException.RateLimitException()
        }
    }
}
