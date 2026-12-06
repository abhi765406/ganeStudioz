package com.gameforge.editor

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One call to an AI provider. kind = claude | openai (also DeepSeek, OpenRouter...) | gemini */
object Net {
    private fun post(url: String, headers: Map<String, String>, body: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 30000; c.readTimeout = 600000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (code !in 200..299) throw IOException(when (code) {
            401, 403 -> "The provider rejected your API key (HTTP $code). Check Settings."
            404 -> "Model or address not found (HTTP 404). Check the model name in Settings."
            429 -> "Rate limit or no credit left (HTTP 429)."
            else -> "HTTP $code: " + text.take(300)
        })
        return text
    }

    fun call(kind: String, base: String, key: String, model: String, system: String, messages: JSONArray, maxTokens: Int): String = when (kind) {
        "claude" -> {
            val b = JSONObject().put("model", model).put("max_tokens", maxTokens).put("system", system).put("messages", messages)
            val r = JSONObject(post("https://api.anthropic.com/v1/messages", mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), b.toString()))
            val a = r.getJSONArray("content"); val sb = StringBuilder()
            for (i in 0 until a.length()) a.getJSONObject(i).optString("text").let { sb.append(it) }
            sb.toString()
        }
        "gemini" -> {
            val contents = JSONArray()
            for (i in 0 until messages.length()) {
                val m = messages.getJSONObject(i)
                contents.put(JSONObject().put("role", if (m.getString("role") == "assistant") "model" else "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.getString("content")))))
            }
            val b = JSONObject().put("contents", contents)
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens))
            val r = JSONObject(post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key", emptyMap(), b.toString()))
            val parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts"); val sb = StringBuilder()
            for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
            sb.toString()
        }
        else -> {
            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            for (i in 0 until messages.length()) msgs.put(messages.getJSONObject(i))
            val b = JSONObject().put("model", model).put("messages", msgs)
            val url = base.trim().trimEnd('/').ifEmpty { "https://api.openai.com/v1" } + "/chat/completions"
            val r = JSONObject(post(url, mapOf("Authorization" to "Bearer $key"), b.toString()))
            r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        }
    }
}
