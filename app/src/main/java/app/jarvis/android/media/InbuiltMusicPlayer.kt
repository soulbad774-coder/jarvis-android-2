package app.jarvis.android.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import app.jarvis.android.Branding
import app.jarvis.android.Diag
import app.jarvis.android.MainActivity
import app.jarvis.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Inbuilt background online music streamer. Plays inside JARVIS with a foreground
 * service so it works even on the lock screen, without opening any app or browser.
 */
object InbuiltMusicPlayer {
    data class Track(val title: String, val artist: String, val streamUrl: String)
    enum class RepeatMode { Off, All, One }

    @Volatile var currentTrack: Track? = null
        private set
    @Volatile var playlist: List<Track> = emptyList()
        private set
    @Volatile var currentIndex: Int = -1
        private set
    @Volatile var repeatMode: RepeatMode = RepeatMode.All
        private set
    @Volatile var isPlaying: Boolean = false
        private set

    fun setLoop(enabled: Boolean) {
        repeatMode = if (enabled) RepeatMode.All else RepeatMode.Off
    }

    private var player: MediaPlayer? = null
    private var appContext: Context? = null
    private var focusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.2f, 0.2f)
            AudioManager.AUDIOFOCUS_GAIN -> player?.setVolume(1.0f, 1.0f)
        }
    }

    suspend fun searchAndPlay(context: Context, http: OkHttpClient, query: String): Result<Track> {
        appContext = context.applicationContext
        val tracks = findOnlineTracks(http, query).distinctBy { it.streamUrl }.take(20)
        if (tracks.isEmpty()) return Result.failure(IllegalStateException("No online stream found for the requested song."))
        playlist = tracks
        currentIndex = 0
        return withContext(Dispatchers.Main) { playTrackAt(context.applicationContext, 0) }
    }

    fun pause(): Boolean {
        val mp = player ?: return false
        if (mp.isPlaying) {
            mp.pause()
            isPlaying = false
            return true
        }
        return false
    }

    fun resume(): Boolean {
        val mp = player
        if (mp != null) {
            if (!mp.isPlaying) {
                runCatching { mp.start() }.onFailure { return false }
                isPlaying = true
                return true
            }
            return false
        }
        if (playlist.isNotEmpty()) {
            val restartAt = if (currentIndex >= playlist.lastIndex) 0 else currentIndex.coerceAtLeast(0)
            appContext?.let { playTrackAt(it, restartAt) }
            return true
        }
        return false
    }

    fun next(): Boolean {
        if (playlist.isEmpty()) return false
        val nextIndex = currentIndex + 1
        if (nextIndex >= playlist.size && repeatMode != RepeatMode.All) return false
        val target = if (nextIndex >= playlist.size) 0 else nextIndex
        appContext?.let { playTrackAt(it, target) }
        return true
    }

    fun previous(): Boolean {
        if (playlist.isEmpty()) return false
        val target = if (currentIndex <= 0) playlist.lastIndex else currentIndex - 1
        appContext?.let { playTrackAt(it, target) }
        return true
    }

    private fun advanceAfterCompletion() {
        when (repeatMode) {
            RepeatMode.One -> appContext?.let { playTrackAt(it, currentIndex) }
            RepeatMode.All -> next()
            RepeatMode.Off -> if (currentIndex < playlist.lastIndex) next() else {
                isPlaying = false
                currentTrack = null
                releasePlayer()
                appContext?.let {
                    stopForegroundService(it)
                    abandonFocus(it)
                }
            }
        }
    }

    fun stop(): Boolean {
        val hadTrack = currentTrack != null || player != null
        releasePlayer()
        playlist = emptyList()
        currentIndex = -1
        currentTrack = null
        isPlaying = false
        appContext?.let {
            stopForegroundService(it)
            abandonFocus(it)
        }
        return hadTrack
    }

    private suspend fun findOnlineTracks(http: OkHttpClient, query: String): List<Track> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val endpoints = listOf(
            "https://saavn.dev/api/search/songs?query=$encoded&limit=20",
            "https://jiosaavn-api-privatecvc2.vercel.app/search/songs?query=$encoded&limit=20",
        )
        for (url in endpoints) {
            val found = runCatching {
                val req = Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36").build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) parseSaavnTracks(resp.body?.string().orEmpty()) else emptyList()
                }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return@withContext found
        }

        val itunes = runCatching {
            val req = Request.Builder().url("https://itunes.apple.com/search?term=$encoded&media=music&limit=20")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList() else {
                    val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
                    (0 until (results?.length() ?: 0)).mapNotNull { i ->
                        val item = results?.optJSONObject(i) ?: return@mapNotNull null
                        val stream = item.optString("previewUrl")
                        val title = item.optString("trackName")
                        if (title.isBlank() || !stream.startsWith("http")) null
                        else Track(title, item.optString("artistName"), stream)
                    }
                }
            }
        }.getOrDefault(emptyList())
        if (itunes.isNotEmpty()) return@withContext itunes

        runCatching {
            val req = Request.Builder().url("https://api.deezer.com/search?q=$encoded&limit=20")
                .header("User-Agent", "JARVIS Android").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList() else {
                    val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                    (0 until (results?.length() ?: 0)).mapNotNull { i ->
                        val item = results?.optJSONObject(i) ?: return@mapNotNull null
                        val title = item.optString("title")
                        val preview = item.optString("preview")
                        if (title.isBlank() || !preview.startsWith("http")) null
                        else Track(title, item.optJSONObject("artist")?.optString("name").orEmpty(), preview)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseSaavnTracks(jsonStr: String): List<Track> {
        val data = JSONObject(jsonStr).optJSONObject("data") ?: return emptyList()
        val results = data.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val item = results.optJSONObject(i) ?: return@mapNotNull null
            val title = item.optString("name").ifEmpty { item.optString("title") }
                .replace("&quot;", "\"").replace("&amp;", "&").trim()
            val artist = item.optJSONObject("artists")?.optJSONArray("primary")?.let { arr ->
                (0 until arr.length()).mapNotNull { j ->
                    arr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotEmpty() }
                }.joinToString(", ")
            }.orEmpty().ifEmpty { item.optString("primaryArtists") }
            val downloads = item.optJSONArray("downloadUrl") ?: return@mapNotNull null
            val stream = (downloads.length() - 1 downTo 0).firstNotNullOfOrNull { j ->
                downloads.optJSONObject(j)?.let { it.optString("url").ifEmpty { it.optString("link") } }
                    ?.takeIf { it.startsWith("http") }
            }.orEmpty()
            if (title.isBlank() || stream.isBlank()) null else Track(title, artist, stream)
        }
    }

    private fun playTrackAt(context: Context, index: Int): Result<Track> = runCatching {
        val track = playlist.getOrNull(index) ?: error("Track not found in playlist.")
        appContext = context.applicationContext
        currentIndex = index
        currentTrack = track
        isPlaying = false
        releasePlayer()
        requestFocus(context)
        val mp = MediaPlayer().apply {
            setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA).build(),
            )
            setDataSource(track.streamUrl)
            setOnPreparedListener {
                it.start()
                this@InbuiltMusicPlayer.isPlaying = true
                this@InbuiltMusicPlayer.currentTrack = track
                startForegroundService(context)
                Diag.i("music: playing queue ${index + 1}/${playlist.size} '${track.title}'")
            }
            setOnCompletionListener { advanceAfterCompletion() }
            setOnErrorListener { _, what, extra ->
                Diag.w("music: player error ($what/$extra), skipping track")
                this@InbuiltMusicPlayer.isPlaying = false
                if (index < playlist.lastIndex || repeatMode == RepeatMode.All) next()
                else stopForegroundService(context)
                true
            }
            prepareAsync()
        }
        player = mp
        track
    }

    private fun releasePlayer() {
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    private fun requestFocus(context: Context) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus(context: Context) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    private fun startForegroundService(context: Context) {
        val intent = Intent(context, MusicService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun stopForegroundService(context: Context) {
        runCatching { context.stopService(Intent(context, MusicService::class.java)) }
    }

    class MusicService : Service() {
        override fun onBind(intent: Intent?): IBinder? = null

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            val nm = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(CHANNEL_ID, "JARVIS Music", NotificationManager.IMPORTANCE_LOW)
                nm.createNotificationChannel(ch)
            }
            val track = currentTrack
            val openIntent = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(track?.title ?: "${Branding.ASSISTANT_NAME} Music")
                .setContentText(track?.artist?.ifEmpty { "Playing online" } ?: "Playing online")
                .setContentIntent(openIntent)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            return START_NOT_STICKY
        }

        override fun onDestroy() {
            stopForeground(STOP_FOREGROUND_REMOVE)
            super.onDestroy()
        }

        companion object {
            private const val CHANNEL_ID = "jarvis_music"
            private const val NOTIF_ID = 4201
        }
    }
}
