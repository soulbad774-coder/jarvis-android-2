package app.jarvis.android.tools

import android.content.ClipData
import android.content.ClipboardManager
import app.jarvis.android.Diag
import app.jarvis.android.data.GeminiText
import app.jarvis.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Things JARVIS does inside the app with the user's own Gemini key, no browser and no other
 * server: researching the web, writing code into a project file, and writing prompts. Web
 * text and generated code are data: nothing in them is ever run or followed.
 */
object StudioTools {
    fun all(): List<PhoneTool> = listOf(WebResearch, WriteCode, WritePrompt)

    private fun key(host: ToolHost) = KeyVault(host.context).read(KeyVault.GEMINI_KEY)

    private fun noKey() = Results.failed("no_key", "This needs the Gemini key. The user adds it in JARVIS settings.")

    private fun failed(e: IOException, what: String): JSONObject {
        Diag.w("studio: $what failed (${e.message?.take(20)})")
        return Results.failed("studio_failed", "$what didn't work (no internet, or the key's limit is used up). Say so and offer to try again.")
    }

    private object WebResearch : PhoneTool {
        override val name = "web_research"

        override fun declaration() = Schema.function(
            name,
            "Searches the web itself and returns a short answer with the pages it used, without opening a browser. " +
                "Use for live news, current weather, place/location questions, prices, scores, facts and anything recent. " +
                "It searches and answers inside JARVIS without opening a browser; say the answer and name the sources.",
            Schema.string("query", "What to find out, as a full question.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val query = args.text("query").take(400).ifEmpty { return Results.failed("no_query", "Ask what to look up.") }
            val key = key(host) ?: return noKey()
            return try {
                val reply = withContext(Dispatchers.IO) { GeminiText.generate(host.http, key, ResearchRules.SEARCH_SYSTEM, query, search = true, temperature = 0.2, maxTokens = 1500) }
                Results.done(ResearchRules.research(reply.text, reply.sources.map { it.title to it.url }))
            } catch (e: IOException) {
                failed(e, "The web search")
            }
        }
    }

    private object WriteCode : PhoneTool {
        override val name = "write_code"

        override fun declaration() = Schema.function(
            name,
            "Writes code for a task and saves it as a file in JARVIS's projects folder (also copied to the clipboard). " +
                "Never read code aloud: say what it does in one sentence and where it is saved.",
            Schema.string("task", "What the code should do, in detail.", required = true),
            Schema.string("language", "Programming language, e.g. python, kotlin, html. Empty: you choose."),
            Schema.string("filename", "Optional file name, e.g. calculator.py."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val task = args.text("task").take(2000).ifEmpty { return Results.failed("no_task", "Ask what the code should do.") }
            val key = key(host) ?: return noKey()
            val language = args.text("language")
            val ask = if (language.isEmpty()) task else "Language: $language\nTask: $task"
            return try {
                val reply = withContext(Dispatchers.IO) { GeminiText.generate(host.http, key, ResearchRules.CODE_SYSTEM, ask, temperature = 0.2, maxTokens = 8192) }
                val code = ResearchRules.extractCode(reply.text)
                if (code.code.isBlank()) return Results.failed("studio_failed", "No code came back. Say so and offer to try again.")
                val name = ResearchRules.fileName(args.text("filename"), task, code.language.ifEmpty { language })
                val file = save(host, "projects", name, code.code)
                copy(host, code.code)
                Diag.i("studio: code written (${code.code.lines().size} lines)")
                Results.done(
                    "Saved ${code.code.lines().size} lines as $name in JARVIS's projects folder and copied it to the clipboard. " +
                        "Say that, and in one sentence what it does: ${code.note.take(300).ifEmpty { "(describe it briefly)" }}. Don't read the code out.",
                ).put("file", file.name)
            } catch (e: IOException) {
                failed(e, "Writing the code")
            }
        }
    }

    private object WritePrompt : PhoneTool {
        override val name = "write_prompt"

        override fun declaration() = Schema.function(
            name,
            "Turns a rough goal into one polished prompt for an AI assistant, saved to the projects folder and copied to the clipboard.",
            Schema.string("goal", "The rough goal or idea, in the user's words.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val goal = args.text("goal").take(2000).ifEmpty { return Results.failed("no_goal", "Ask what the prompt is for.") }
            val key = key(host) ?: return noKey()
            return try {
                val reply = withContext(Dispatchers.IO) { GeminiText.generate(host.http, key, ResearchRules.PROMPT_SYSTEM, goal, temperature = 0.5, maxTokens = 2048) }
                val name = ResearchRules.fileName("", goal, "md")
                save(host, "prompts", name, reply.text)
                copy(host, reply.text)
                Results.done("The prompt is written, saved as $name and copied to the clipboard. Read out its first two lines only: ${reply.text.take(220)}")
            } catch (e: IOException) {
                failed(e, "Writing the prompt")
            }
        }
    }

    /** Inside the app's private folder only; [ResearchRules.fileName] has already removed any path. */
    private fun save(host: ToolHost, folder: String, name: String, text: String): File {
        val dir = File(host.context.filesDir, folder).apply { mkdirs() }
        return File(dir, name).also { it.writeText(text) }
    }

    private fun copy(host: ToolHost, text: String) {
        runCatching {
            host.context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("JARVIS", text))
        }
    }
}
