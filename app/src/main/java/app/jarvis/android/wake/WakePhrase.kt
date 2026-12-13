package app.jarvis.android.wake

/**
 * The assistant's name as people say it before a command ("hey jarvis, go back"). There is no
 * wake word any more: listening starts only from the mic button, the orb on Home or typing.
 * This only helps strip the name from what was heard.
 */
object WakePhrase {
    /** How people address JARVIS. */
    const val PHRASE = "Hey Jarvis"

    private val NAME = PHRASE.lowercase().split(" ").last()

    /** Openers people use before the name ("hey/hi/ok jarvis"). */
    private val OPENERS = setOf("hey", "hi", "hay", "a", "ok", "okay", "he")

    /** True if [text] (what the command recogniser heard) is nothing but the name, with nothing asked. */
    fun onlyThePhrase(text: String): Boolean {
        val words = text.lowercase().replace(Regex("[^a-z ]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.isNotEmpty() && words.size <= 3 && words.all { it in OPENERS || it.startsWith(NAME.take(4)) }
    }
}
