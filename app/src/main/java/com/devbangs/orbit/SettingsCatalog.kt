package com.devbangs.orbit

internal data class SettingEntry(
    val id: String,
    val group: String,
    val title: String,
    val keywords: String,
    val destination: String
)

/** Top-level Settings rows plus searchable sub-items. Descriptions stay off the main list. */
internal object SettingsCatalog {
    val groups = listOf(
        "Account", "Visibility", "Interactions", "Content & display", "Cache & mobile", "Support & about", "Login"
    )

    val entries = listOf(
        SettingEntry("account", "Account", "Account", "account information email username password sessions sign-in delete", "account"),
        SettingEntry("edit_profile", "Account", "Edit profile", "edit profile name bio photo", "edit_profile"),
        SettingEntry("share_profile", "Account", "Share profile", "share profile", "share_profile"),
        SettingEntry("security", "Account", "Security and permissions", "security permissions camera microphone location", "security"),
        SettingEntry("standing", "Account", "Account standing", "account standing warnings removed appeal rules paused", "standing"),
        SettingEntry("password", "Account", "Password", "password change", "account"),
        SettingEntry("sessions", "Account", "Active sessions", "sessions this phone", "account"),
        SettingEntry("sign_in_methods", "Account", "Sign-in methods", "email google sign in", "account"),
        SettingEntry("delete", "Account", "Delete account", "delete account", "account"),
        SettingEntry("private_account", "Visibility", "Private account", "private account", "private_account"),
        SettingEntry("activity_status", "Visibility", "Activity status", "activity status last active", "activity_status"),
        SettingEntry("blocked", "Visibility", "Blocked accounts", "blocked muted accounts", "blocked"),
        SettingEntry("who_comment", "Interactions", "Comments", "comments everyone friends no one", "who_comment"),
        SettingEntry("who_message", "Interactions", "Direct messages", "direct messages everyone friends no one", "who_message"),
        SettingEntry("downloads", "Interactions", "Downloads & watermark", "downloads watermark original", "downloads"),
        SettingEntry("liked_visibility", "Interactions", "Liked videos", "liked videos everyone only you", "liked_visibility"),
        SettingEntry("notifications", "Content & display", "Notifications", "notifications push comments followers", "notifications"),
        SettingEntry("playback", "Content & display", "Playback", "playback autoplay captions muted", "playback"),
        SettingEntry("display", "Content & display", "Display", "display theme light dark system dark mode", "display"),
        SettingEntry("accessibility", "Content & display", "Accessibility", "accessibility reduced motion captions text size", "accessibility"),
        SettingEntry("location", "Content & display", "Contacts and location", "location nearby contacts", "location"),
        SettingEntry("storage", "Cache & mobile", "Free up space", "cache storage free up space", "storage"),
        SettingEntry("data_saver", "Cache & mobile", "Data Saver", "data saver mobile", "data_saver"),
        SettingEntry("review", "Support & about", "Review reports", "review reports appeals", "review"),
        SettingEntry("help", "Support & about", "Help Centre", "help support", "help"),
        SettingEntry("privacy_policy", "Support & about", "Privacy Centre", "privacy centre policy", "privacy_policy"),
        SettingEntry("terms", "Support & about", "Terms and policies", "terms policies", "terms"),
        SettingEntry("logout", "Login", "Log out", "log out sign out", "logout"),
        SettingEntry("signin", "Login", "Log in", "log in sign in", "signin")
    )

    val topLevelIds = setOf(
        "account", "edit_profile", "share_profile", "security", "standing",
        "private_account", "activity_status", "blocked",
        "who_comment", "who_message", "downloads", "liked_visibility",
        "notifications", "playback", "display", "accessibility", "location",
        "storage", "data_saver",
        "review", "help", "privacy_policy", "terms",
        "logout", "signin"
    )

    fun search(query: String): List<SettingEntry> {
        val q = query.trim()
        if (q.isEmpty()) return entries.filter { it.id in topLevelIds }
        return entries.filter {
            it.title.contains(q, true) || it.keywords.contains(q, true) || it.group.contains(q, true)
        }
    }
}
