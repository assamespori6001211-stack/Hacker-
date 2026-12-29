package com.maya.jarvis.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiClient {
    private val http = OkHttpClient.Builder()
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun availableModels(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL/models?key=${encode(apiKey)}")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, body)
            val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
            buildList {
                for (i in 0 until models.length()) {
                    val model = models.optJSONObject(i) ?: continue
                    val methods = model.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) {
                        model.optString("name").removePrefix("models/").takeIf(String::isNotBlank)?.let(::add)
                    }
                }
            }.sorted()
        }
    }

    suspend fun generate(
        apiKey: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        prompt: String
    ): String = withContext(Dispatchers.IO) {
        val contents = JSONArray()
        history.takeLast(12).forEach { message ->
            if (message.role == "user" || message.role == "model") {
                contents.put(JSONObject()
                    .put("role", message.role)
                    .put("parts", JSONArray().put(JSONObject().put("text", message.text))))
            }
        }
        contents.put(JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", prompt))))

        val payload = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.65).put("maxOutputTokens", 1024))

        val request = Request.Builder()
            .url("$BASE_URL/models/${encode(model)}:generateContent?key=${encode(apiKey)}")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, body)
            val candidates = JSONObject(body).optJSONArray("candidates")
                ?: throw IOException("Gemini returned no response. Check model availability and API status.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IOException("Gemini returned an empty response.")
            val answer = buildString {
                for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }.trim()
            answer.ifBlank { throw IOException("Gemini returned an empty response.") }
        }
    }

    private fun apiError(code: Int, body: String): IOException {
        val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
            .getOrNull().orEmpty().take(240)
        val hint = when (code) {
            401, 403 -> "Check that the API key is valid and Gemini API access is enabled."
            429 -> "Gemini quota or rate limit reached. Try another key or wait before retrying."
            else -> "Gemini request failed (HTTP $code)."
        }
        return IOException(if (detail.isBlank()) hint else "$hint $detail")
    }

    private fun encode(value: String) = java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
