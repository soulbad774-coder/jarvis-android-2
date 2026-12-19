package app.jarvis.android.data

import android.content.Context

/** Local privacy preferences for the Community UI. Server enforcement is mandatory for calls. */
class CommunitySettings(context: Context) {
    private val prefs = context.getSharedPreferences("community_preferences", Context.MODE_PRIVATE)

    var username: String
        get() = prefs.getString("username", "").orEmpty()
        set(value) { prefs.edit().putString("username", value).apply() }

    var privacyMode: String
        get() = prefs.getString("privacy_mode", "Everyone") ?: "Everyone"
        set(value) {
            require(value in setOf("Everyone", "Friends / Mutuals", "Specific Contacts", "Nobody"))
            prefs.edit().putString("privacy_mode", value).apply()
        }

    var allowedUsers: Set<String>
        get() = prefs.getStringSet("allowed_users", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("allowed_users", value.toSet()).apply() }

    var blockedUsers: Set<String>
        get() = prefs.getStringSet("blocked_users", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("blocked_users", value.toSet()).apply() }
}
