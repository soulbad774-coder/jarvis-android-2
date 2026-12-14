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
 * Inbuilt background online music streamer. Searches online audio streams directly and
 * plays inside JARVIS with a foreground service so it works even when the screen is locked,
 * without opening any external app or browser.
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
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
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
                    val body = resp.body?.string().orEmpty()
                    parseTrack(body)
                }
            }.getOrNull()
            if (found != null) return@withContext found
        }
        null
    }

    private fun parseTrack(jsonStr: String): Track? {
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
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotEmpty() } }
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
                isPlaying = true
                currentTrack = track
                startForegroundService(context)
                Diag.i("music: playing inbuilt '${track.title}'")
            }
            setOnCompletionListener {
                isPlaying = false
                stopForegroundService(context)
            }
            setOnErrorListener { _, what, extra ->
                Diag.w("music: player error ($what/$extra)")
                isPlaying = false
                stopForegroundService(context)
                true
            }
            prepareAsync()
        }
        player = mp
        currentTrack = track
        isPlaying = true
        startForegroundService(context)
        track
    }

    fun pause(): Boolean {
        val mp = player ?: return false
        return runCatching {
            if (mp.isPlaying) mp.pause()
            isPlaying = false
            appContext?.let { startForegroundService(it) }
            true
        }.getOrDefault(false)
    }

    fun resume(): Boolean {
        val mp = player ?: return false
        return runCatching {
            appContext?.let { requestFocus(it) }
            mp.start()
            isPlaying = true
            appContext?.let { startForegroundService(it) }
            true
        }.getOrDefault(false)
    }

    fun stop(): Boolean {
        val had = player != null || currentTrack != null
        releasePlayer()
        currentTrack = null
        isPlaying = false
        appContext?.let { stopForegroundService(it) }
        return had
    }

    private fun releasePlayer() {
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    private fun requestFocus(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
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
            audio.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun startForegroundService(context: Context) {
        val intent = Intent(context, MusicPlaybackService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private fun stopForegroundService(context: Context) {
        runCatching { context.stopService(Intent(context, MusicPlaybackService::class.java)) }
    }
}

class MusicPlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> InbuiltMusicPlayer.pause()
            ACTION_RESUME -> InbuiltMusicPlayer.resume()
            ACTION_STOP -> {
                InbuiltMusicPlayer.stop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val track = InbuiltMusicPlayer.currentTrack
        if (track == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleIntent = Intent(this, MusicPlaybackService::class.java).setAction(
            if (InbuiltMusicPlayer.isPlaying) ACTION_PAUSE else ACTION_RESUME,
        )
        val togglePi = PendingIntent.getService(
            this,
            1,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPi = PendingIntent.getService(
            this,
            2,
            Intent(this, MusicPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(track.title)
            .setContentText(track.artist.ifEmpty { "${Branding.ASSISTANT_NAME} Music" })
            .setContentIntent(openApp)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(InbuiltMusicPlayer.isPlaying)
            .addAction(
                0,
                if (InbuiltMusicPlayer.isPlaying) "Pause" else "Play",
                togglePi,
            )
            .addAction(0, "Stop", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "${Branding.ASSISTANT_NAME} Music", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            },
        )
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_music_playback"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_PAUSE = "app.jarvis.android.MUSIC_PAUSE"
        const val ACTION_RESUME = "app.jarvis.android.MUSIC_RESUME"
        const val ACTION_STOP = "app.jarvis.android.MUSIC_STOP"
    }
}
