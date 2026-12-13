package app.jarvis.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

sealed interface KeyCheckResult {
    data object Ok : KeyCheckResult
    data class Problem(val message: String) : KeyCheckResult
}

/**
 * Asks Gemini which models this key can use, before the key is saved. This also picks the
 * newest live-voice model for it ([LiveModels]).
 */
suspend fun checkGeminiKey(http: OkHttpClient, key: String): KeyCheckResult =
    withContext(Dispatchers.IO) {
        when (val listed = LiveModels.refresh(http, key)) {
            is LiveModels.Listed.Ok ->
                if (listed.models.isEmpty()) KeyCheckResult.Problem("This key works, but not for live voice.") else KeyCheckResult.Ok
            is LiveModels.Listed.Http -> when (listed.code) {
                429 -> KeyCheckResult.Problem("Gemini rate limit reached. Try again in a minute.")
                in 400..403 -> KeyCheckResult.Problem("Gemini rejected this key. Check it and try again.")
                else -> KeyCheckResult.Problem("Gemini didn't answer (${listed.code}). Try again.")
            }
            LiveModels.Listed.Offline -> KeyCheckResult.Problem("No connection to Gemini. Check the internet and try again.")
        }
    }

/**
 * The key as pasted, cleaned: spaces, line breaks and invisible characters (zero-width spaces
 * from copying in a browser or chat app) are removed, and a key inside longer pasted text is
 * picked out. Null when what is left can't be a key (non-ASCII letters). Pure, so it is unit-tested.
 */
fun cleanGeminiKey(pasted: String): String? {
    KEY_SHAPE.find(pasted)?.let { return it.value }
    val cleaned = pasted.filterNot { it.isWhitespace() || it.isISOControl() || it in INVISIBLE }
    if (cleaned.isEmpty()) return ""
    return cleaned.takeIf { key -> key.all { it in '!'..'~' } }
}

private val KEY_SHAPE = Regex("AIza[0-9A-Za-z_\\-]{35}(?![0-9A-Za-z_\\-])")
private val INVISIBLE = setOf('\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF', '\u00A0', '\u00AD')

