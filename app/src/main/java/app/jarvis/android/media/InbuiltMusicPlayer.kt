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

    @Volatile var currentTrack: Track? = null
        private set

    @Volatile var isPlaying: Boolean = false
        private set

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
        val track = findOnlineTrack(http, query)
            ?: return Result.failure(IllegalStateException("No online stream found for \"$query\"."))
        return withContext(Dispatchers.Main) {
            playTrack(context.applicationContext, track)
        }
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
        val mp = player ?: return false
        if (!mp.isPlaying) {
            mp.start()
            isPlaying = true
            return true
        }
        return false
    }

    fun stop(): Boolean {
        val hadTrack = currentTrack != null || player != null
        releasePlayer()
        currentTrack = null
        isPlaying = false
        appContext?.let {
            stopForegroundService(it)
            abandonFocus(it)
        }
        return hadTrack
    }

    private suspend fun findOnlineTrack(http: OkHttpClient, query: String): Track? = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val endpoints = listOf(
            "https://saavn.dev/api/search/songs?query=$encoded&limit=5",
            "https://jiosaavn-api-privatecvc2.vercel.app/search/songs?query=$encoded",
        )
        for (url in endpoints) {
            val found = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    parseSaavnTrack(resp.body?.string().orEmpty())
                }
            }.getOrNull()
            if (found != null) return@withContext found
        }

        // iTunes provides previews if both JioSaavn mirrors are unavailable.
        val itunes = runCatching {
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&media=music&limit=3")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return@use null
                var match: Track? = null
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val stream = item.optString("previewUrl")
                    val title = item.optString("trackName")
                    val artist = item.optString("artistName")
                    if (title.isNotEmpty() && stream.startsWith("http")) {
                        if (match == null) match = Track(title = title, artist = artist, streamUrl = stream)
                    }
                }
                match
            }
        }.getOrNull()
        if (itunes != null) return@withContext itunes

        // Deezer is a final artist-independent fallback; its public search accepts title fragments.
        runCatching {
            val req = Request.Builder()
                .url("https://api.deezer.com/search?q=$encoded&limit=5")
                .header("User-Agent", "JARVIS Android")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use null
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val title = item.optString("title")
                    val artist = item.optJSONObject("artist")?.optString("name").orEmpty()
                    val preview = item.optString("preview")
                    if (title.isNotBlank() && preview.startsWith("http")) {
                        return@withContext Track(title, artist, preview)
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun parseSaavnTrack(jsonStr: String): Track? {
        val root = JSONObject(jsonStr)
        val data = root.optJSONObject("data") ?: return null
        val results = data.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val title = item.optString("name").ifEmpty { item.optString("title") }
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .trim()
            val primaryArtists = item.optJSONObject("artists")
                ?.optJSONArray("primary")
                ?.let { arr ->
                    (0 until arr.length())
                        .mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotEmpty() } }
                        .joinToString(", ")
                }
                .orEmpty()
                .ifEmpty { item.optString("primaryArtists") }
            val downloads = item.optJSONArray("downloadUrl") ?: continue
            var bestUrl = ""
            for (j in downloads.length() - 1 downTo 0) {
                val link = downloads.optJSONObject(j)?.optString("url")
                    ?.ifEmpty { downloads.optJSONObject(j)?.optString("link") }
                    .orEmpty()
                if (link.startsWith("http")) {
                    bestUrl = link
                    break
                }
            }
            if (title.isNotEmpty() && bestUrl.isNotEmpty()) {
                return Track(title = title, artist = primaryArtists, streamUrl = bestUrl)
            }
        }
        return null
    }

    private fun playTrack(context: Context, track: Track): Result<Track> = runCatching {
        appContext = context.applicationContext
        releasePlayer()
        requestFocus(context)
        val mp = MediaPlayer().apply {
            setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build(),
            )
            setDataSource(track.streamUrl)
            setOnPreparedListener {
                it.start()
                this@InbuiltMusicPlayer.isPlaying = true
                this@InbuiltMusicPlayer.currentTrack = track
                startForegroundService(context)
                Diag.i("music: playing inbuilt '${track.title}'")
            }
            setOnCompletionListener {
                this@InbuiltMusicPlayer.isPlaying = false
                stopForegroundService(context)
            }
            setOnErrorListener { _, what, extra ->
                Diag.w("music: player error ($what/$extra)")
                this@InbuiltMusicPlayer.isPlaying = false
                stopForegroundService(context)
                true
            }
            prepareAsync()
        }
        player = mp
        currentTrack = track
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
