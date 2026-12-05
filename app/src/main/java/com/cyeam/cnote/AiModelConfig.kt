package com.cyeam.cnote

import android.content.Context
import com.cyeam.cnote.sdk.SecureVault
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class AiModelSettings(val url: String, val token: String, val model: String)

/**
 * Reads and writes the exact `homework-ai` JSON credential used by Rust `cnote_core::homework`.
 */
object AiModelConfig {
    const val KEY = "homework-ai"
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "请填写模型接口 URL" }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            throw IllegalArgumentException("模型接口 URL 格式无效")
        }
        val scheme = uri.scheme?.lowercase()
        require((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
            "模型接口 URL 必须以 http:// 或 https:// 开头"
        }
        return trimmed
    }

    fun modelsEndpoint(base: String): String {
        val trimmed = base.trimEnd('/')
        val root = trimmed.removeSuffix("/chat/completions")
        return "$root/models"
    }

    fun parseModelsResponse(body: String): List<String> {
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw IllegalArgumentException("模型列表返回格式错误")
        }
        val data = json.optJSONArray("data")
            ?: throw IllegalArgumentException("模型列表缺少 data 字段")
        val models = sortedSetOf<String>()
        for (i in 0 until data.length()) {
            val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
            if (id.isNotEmpty()) models.add(id)
        }
        require(models.isNotEmpty()) { "接口未返回任何可用模型" }
        return models.toList()
    }

    fun extractErrorDetail(body: String): String {
        return try {
            val json = JSONObject(body)
            json.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optString("error").takeIf { it.isNotBlank() }
                ?: "服务返回错误"
        } catch (_: Exception) {
            "服务返回错误"
        }
    }

    fun load(context: Context): AiModelSettings? {
        val raw = SecureVault(context).get(KEY) ?: return null
        val json = JSONObject(raw)
        return AiModelSettings(
            url = json.optString("url"),
            token = json.optString("token"),
            model = json.optString("model"),
        )
    }

    fun save(context: Context, url: String, token: String, model: String): AiModelSettings {
        val normalizedUrl = normalizeBaseUrl(url)
        val trimmedModel = model.trim()
        require(trimmedModel.isNotEmpty() && trimmedModel.length <= 200) { "请填写有效的模型名称" }
        val trimmedToken = token.trim()
        val finalToken = if (trimmedToken.isEmpty()) {
            load(context)?.token?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("请填写 API Token")
        } else {
            require(trimmedToken.length <= 2048) { "API Token 过长" }
            trimmedToken
        }
        val payload = JSONObject()
            .put("url", normalizedUrl)
            .put("token", finalToken)
            .put("model", trimmedModel)
            .toString()
        SecureVault(context).set(KEY, payload)
        return AiModelSettings(normalizedUrl, finalToken, trimmedModel)
    }

    fun clear(context: Context) {
        SecureVault(context).set(KEY, null)
    }

    fun fetchModels(url: String, token: String, fallbackToken: String = ""): List<String> {
        val base = normalizeBaseUrl(url)
        val finalToken = token.trim().ifEmpty { fallbackToken.trim() }
        val endpoint = modelsEndpoint(base)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            if (finalToken.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $finalToken")
            }
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readBoundedUtf8(it) }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException("拉取模型失败（HTTP $status）：${extractErrorDetail(body)}")
            }
            return parseModelsResponse(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_RESPONSE_BYTES) { "模型列表响应过大" }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }
}
