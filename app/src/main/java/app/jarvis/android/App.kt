package app.jarvis.android

import android.app.Application

/**
 * Starts the diagnostic log file before any screen, service or receiver runs.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.start(DiagFile(filesDir))
        // Ads and billing (Play build) and statistics: failures here never stop anything else.
        runCatching { app.jarvis.android.store.Store.start(this) }
        runCatching { app.jarvis.android.data.UsageStats.applyConsent(this) }
        runCatching { app.jarvis.android.media.InbuiltMusicPlayer.setLoop(app.jarvis.android.data.Settings(this).musicLoop) }
    }
}
