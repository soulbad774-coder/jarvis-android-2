package app.jarvis.android.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * One-shot text answers from Gemini with the user's own API key (the same key the voice
 * assistant uses; nothing goes through any other server). With [search], Gemini looks things
 * up on Google itself and returns the pages it used, so no browser has to open.
 */
object GeminiText {
    data class Source(val title: String, val url: String)
    data class Reply(val text: String, val sources: List<Source>)

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    const val MODEL = "gemini-2.5-flash"
    private const val FALLBACK_MODEL = "gemini-2.0-flash"

    /** Throws [IOException] on network trouble or any non-success answer (message has the HTTP code only). */
    fun generate(
        http: OkHttpClient,
        key: String,
        system: String,
        user: String,
        search: Boolean = false,
        temperature: Double = 0.4,
        maxTokens: Int = 4096,
    ): Reply {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", JSONObject().put("temperature", temperature).put("maxOutputTokens", maxTokens))
        if (search) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        return try {
            generate(http, key, body, MODEL)
        } catch (_: IOException) {
            generate(http, key, body, FALLBACK_MODEL)
        }
    }

    private fun generate(http: OkHttpClient, key: String, body: JSONObject, model: String): Reply {
        val request = Request.Builder()
            .url("$ENDPOINT/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return parse(response.body?.string().orEmpty())
        }
    }

    /** Pulls the answer text and the web pages Gemini used out of a generateContent reply. */
    fun parse(json: String): Reply {
        val root = runCatching { JSONObject(json) }.getOrElse { throw IOException("bad JSON") }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: throw IOException("no answer")
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val text = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text")?.takeIf { t -> t.isNotBlank() } }.joinToString("")
        val chunks = candidate.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks") ?: JSONArray()
        val sources = (0 until chunks.length()).mapNotNull { i ->
            val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: return@mapNotNull null
            val url = web.optString("uri").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            Source(web.optString("title").ifBlank { url }, url)
        }.distinctBy { it.url }
        if (text.isBlank()) throw IOException("empty answer")
        return Reply(text.trim(), sources)
    }
}
