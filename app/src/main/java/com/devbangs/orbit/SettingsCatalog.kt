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
        SettingEntry("account", "Account", "Account", "account information email username password sign-in delete", "account"),
        SettingEntry("edit_profile", "Account", "Edit profile", "edit profile name bio photo", "edit_profile"),
        SettingEntry("share_profile", "Account", "Share profile", "share profile", "share_profile"),
        SettingEntry("security", "Account", "Security and permissions", "security permissions camera microphone location", "security"),
        SettingEntry("standing", "Account", "Account standing", "account standing warnings removed appeal rules paused", "standing"),
        SettingEntry("password", "Account", "Password", "password change", "account"),
        SettingEntry("sign_in_methods", "Account", "Signed in with", "email google sign in", "account"),
        SettingEntry("birthday", "Account", "Date of birth", "date of birth birthday age under 18", "birthday"),
        SettingEntry("delete", "Account", "Delete account", "delete account", "account"),
        SettingEntry("private_account", "Visibility", "Private account", "private account", "private_account"),
        SettingEntry("blocked", "Visibility", "Blocked accounts", "blocked muted accounts", "blocked"),
        SettingEntry("who_comment", "Interactions", "Comments", "comments everyone friends no one", "who_comment"),
        SettingEntry("who_message", "Interactions", "Direct messages", "direct messages everyone friends no one", "who_message"),
        SettingEntry("liked_visibility", "Interactions", "Liked videos", "liked videos everyone only you", "liked_visibility"),
        SettingEntry("notifications", "Content & display", "Notifications", "notifications alerts phone messages comments lives unread counts badge number", "notifications"),
        SettingEntry("playback", "Content & display", "Playback", "playback autoplay muted sound captions subtitles", "playback"),
        SettingEntry("download_mark", "Content & display", "Videos you save", "videos you save download mark watermark orbit gallery", "download_mark"),
        SettingEntry("display", "Content & display", "Display", "display theme light dark system dark mode", "display"),
        SettingEntry("accessibility", "Content & display", "Accessibility", "accessibility reduce motion text size", "accessibility"),
        SettingEntry("location", "Content & display", "Location", "location nearby area", "location"),
        SettingEntry("storage", "Cache & mobile", "Free up space", "cache storage free up space", "storage"),
        SettingEntry("data_saver", "Cache & mobile", "Data Saver", "data saver mobile", "data_saver"),
        SettingEntry("review", "Support & about", "Review reports", "review reports appeals", "review"),
        SettingEntry("help", "Support & about", "Help Centre", "help support", "help"),
        SettingEntry("rules", "Support & about", "Community rules", "community rules guidelines allowed not allowed", "rules"),
        SettingEntry("privacy_policy", "Support & about", "Privacy", "privacy centre policy data what orbit keeps", "privacy_policy"),
        SettingEntry("terms", "Support & about", "Terms", "terms policies conditions", "terms"),
        SettingEntry("logout", "Login", "Log out", "log out sign out", "logout"),
        SettingEntry("signin", "Login", "Log in", "log in sign in", "signin")
    )

    val topLevelIds = setOf(
        "account", "edit_profile", "share_profile", "security", "standing",
        "private_account", "blocked",
        "who_comment", "who_message", "liked_visibility",
        "notifications", "playback", "download_mark", "display", "accessibility", "location",
        "storage", "data_saver",
        "review", "help", "rules", "privacy_policy", "terms",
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
