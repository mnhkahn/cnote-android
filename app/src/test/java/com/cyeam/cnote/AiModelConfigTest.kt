package com.cyeam.cnote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiModelConfigTest {
    @Test
    fun normalizeBaseUrlTrimsSlashAndValidatesScheme() {
        assertEquals("https://api.openai.com/v1", AiModelConfig.normalizeBaseUrl("  https://api.openai.com/v1/ "))
        assertEquals("http://127.0.0.1:8080/v1", AiModelConfig.normalizeBaseUrl("http://127.0.0.1:8080/v1///"))
        assertThrows(IllegalArgumentException::class.java) { AiModelConfig.normalizeBaseUrl("") }
        assertThrows(IllegalArgumentException::class.java) { AiModelConfig.normalizeBaseUrl("ftp://example.com/v1") }
    }

    @Test
    fun modelsEndpointStripsChatCompletionsSuffix() {
        assertEquals("https://api.openai.com/v1/models", AiModelConfig.modelsEndpoint("https://api.openai.com/v1"))
        assertEquals("https://api.openai.com/v1/models", AiModelConfig.modelsEndpoint("https://api.openai.com/v1/chat/completions"))
        assertEquals("https://api.openai.com/v1/models", AiModelConfig.modelsEndpoint("https://api.openai.com/v1/chat/completions/"))
    }

    @Test
    fun parseModelsResponseSortsAndDeduplicatesIds() {
        val raw = """{"data":[{"id":"gpt-4o"},{"id":"claude-3-5-sonnet"},{"id":"gpt-4o"},{"id":"  "}]}"""
        assertEquals(listOf("claude-3-5-sonnet", "gpt-4o"), AiModelConfig.parseModelsResponse(raw))
    }

    @Test
    fun parseModelsResponseRejectsEmptyOrMalformedPayload() {
        assertThrows(IllegalArgumentException::class.java) { AiModelConfig.parseModelsResponse("{}") }
        assertThrows(IllegalArgumentException::class.java) { AiModelConfig.parseModelsResponse("""{"data":[]}""") }
    }

    @Test
    fun extractErrorDetailPrefersNestedErrorMessage() {
        assertEquals("invalid api key", AiModelConfig.extractErrorDetail("""{"error":{"message":"invalid api key"}}"""))
        assertEquals("unauthorized", AiModelConfig.extractErrorDetail("""{"message":"unauthorized"}"""))
    }
}
