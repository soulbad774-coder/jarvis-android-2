package app.jarvis.android.tools

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.view.KeyEvent
import app.jarvis.android.Diag
import app.jarvis.android.data.Settings
import app.jarvis.android.media.InbuiltMusicPlayer
import org.json.JSONObject

/**
 * Inbuilt online music playback (works on both unlocked and lock screen without opening
 * external apps or browsers) plus YouTube video search when explicitly requested.
 */
object MediaTools {
    fun all(): List<PhoneTool> = listOf(PlaySong, PlayVideo, MediaControl)

    private object PlaySong : PhoneTool {
        override val name = "play_song"

        override fun declaration() = Schema.function(
            name,
            "Streams a song online directly inside JARVIS, queues matching tracks, advances automatically and repeats the playlist when loop is on. Works even when the phone is locked.",
            Schema.string("query", "Full or partial song title or lyric phrase; artist is optional.", required = true),
            Schema.string("app", "Unused; kept for compatibility."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val query = args.text("query").ifEmpty { return Results.failed("no_query", "Ask which song.") }
            val result = InbuiltMusicPlayer.searchAndPlay(host.context, host.http, query)
            return result.fold(
                onSuccess = { track ->
                    val by = if (track.artist.isNotEmpty()) " by ${track.artist}" else ""
                    Results.done("Playing ${track.title}$by inside JARVIS. ${InbuiltMusicPlayer.playlist.size} tracks are queued; automatic next-track playback is enabled.")
                },
                onFailure = { err ->
                    Diag.w("tool: inbuilt music failed (${err.message})")
                    Results.failed("not_found", "Couldn't stream \"$query\" right now. Try another song name.")
                },
            )
        }
    }

    private object PlayVideo : PhoneTool {
        override val name = "play_video"

        override fun declaration() = Schema.function(
            name,
            "Opens YouTube to play a video (for vlogs, creators, tutorials, trailers, episodes). Don't use for music.",
            Schema.string("query", "What to watch, including the creator's name if given.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val query = args.text("query").ifEmpty { return Results.failed("no_query", "Ask what to watch.") }
            InbuiltMusicPlayer.pause()
            val web = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            val appIntent = Intent(Intent.ACTION_SEARCH).setPackage(YOUTUBE).putExtra("query", query)
            val useApp = host.context.packageManager.resolveActivity(appIntent, 0) != null
            val intent = if (useApp) appIntent else Intent(Intent.ACTION_VIEW, web)
            Diag.i("tool: play_video (${if (useApp) "YouTube app" else "browser"})")
            return host.openApp(intent, "YouTube", "YouTube will open with results for $query. Say so in a few words.")
        }
    }

    private object MediaControl : PhoneTool {
        override val name = "media_control"

        override fun declaration() = Schema.function(
            name,
            "Controls playback (inbuilt JARVIS music or system media): play, pause, stop, next, previous, loop_on or loop_off. Works on lock screen too.",
            Schema.string("action", "Which control.", required = true, choices = ACTIONS.keys.toList() + listOf("loop_on", "loop_off")),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val action = args.text("action")
            if (action == "loop_on" || action == "loop_off") {
                val enabled = action == "loop_on"
                Settings(host.context).musicLoop = enabled
                InbuiltMusicPlayer.setLoop(enabled)
                return Results.done(if (enabled) "Playlist repeat is on." else "Playlist repeat is off.")
            }
            if (InbuiltMusicPlayer.playlist.isNotEmpty()) {
                when (action) {
                    "pause" -> if (InbuiltMusicPlayer.pause()) return Results.done("Paused.")
                    "play" -> if (InbuiltMusicPlayer.resume()) return Results.done("Playing.")
                    "stop" -> if (InbuiltMusicPlayer.stop()) return Results.done("Stopped.")
                    "next" -> if (InbuiltMusicPlayer.next()) return Results.done("Next track.")
                    "previous" -> if (InbuiltMusicPlayer.previous()) return Results.done("Previous track.")
                    "loop_on" -> { InbuiltMusicPlayer.setLoop(true); return Results.done("Playlist repeat is on.") }
                    "loop_off" -> { InbuiltMusicPlayer.setLoop(false); return Results.done("Playlist repeat is off.") }
                }
            }
            val code = ACTIONS[action]
                ?: return Results.failed("bad_action", "Use play, pause, stop, next or previous.")
            val audio = host.context.getSystemService(AudioManager::class.java)
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return Results.done("Sent $action.")
        }

        private val ACTIONS = mapOf(
            "play" to KeyEvent.KEYCODE_MEDIA_PLAY,
            "pause" to KeyEvent.KEYCODE_MEDIA_PAUSE,
            "stop" to KeyEvent.KEYCODE_MEDIA_STOP,
            "next" to KeyEvent.KEYCODE_MEDIA_NEXT,
            "previous" to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        )
    }

    private const val YOUTUBE = "com.google.android.youtube"
}
