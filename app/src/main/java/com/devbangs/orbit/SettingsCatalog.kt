package com.devbangs.orbit

internal data class SettingEntry(
    val id: String,
    val group: String,
    val title: String,
    val keywords: String,
    val destination: String
)

/**
 * The first page of Settings, and everything search can find. A row on the first page is a page with several things on
 * it. One switch is never a row there: it is found by search, which opens the page it is on.
 */
internal object SettingsCatalog {
    val groups = listOf("You", "Privacy", "Orbit on this phone", "Help and rules", "Login")

    val entries = listOf(
        SettingEntry("account", "You", "Account", "account information email username password sign-in delete", "account"),
        SettingEntry("edit_profile", "You", "Edit profile", "edit profile name bio photo", "edit_profile"),
        SettingEntry("share_profile", "You", "Share profile", "share profile", "share_profile"),
        SettingEntry("promote", "You", "Promote a video", "promote take it further launch boost reach more people views", "promote"),
        SettingEntry("standing", "You", "Account standing", "account standing warnings removed appeal rules paused", "standing"),
        SettingEntry("password", "You", "Password", "password change", "account"),
        SettingEntry("sign_in_methods", "You", "Signed in with", "email google sign in", "account"),
        SettingEntry("birthday", "You", "Date of birth", "date of birth birthday age under 18", "birthday"),
        SettingEntry("delete", "You", "Delete account", "delete account leave", "account"),
        SettingEntry("deletion", "You", "How deleting an account works", "delete account data what is kept", "deletion"),
        SettingEntry("privacy", "Privacy", "Privacy and safety", "privacy safety private who can", "privacy"),
        SettingEntry("blocked", "Privacy", "Blocked and muted", "blocked muted accounts people", "blocked"),
        SettingEntry("permissions", "Privacy", "Permissions", "security permissions camera microphone music songs location notifications", "permissions"),
        SettingEntry("private_account", "Privacy", "Private account", "private account followers", "privacy"),
        SettingEntry("who_comment", "Privacy", "Comments", "comments everyone friends no one", "privacy"),
        SettingEntry("who_message", "Privacy", "Messages", "direct messages everyone friends no one", "privacy"),
        SettingEntry("liked_visibility", "Privacy", "Videos you liked", "liked videos everyone only you", "privacy"),
        SettingEntry("location", "Privacy", "Nearby", "location nearby area", "privacy"),
        SettingEntry("notifications", "Orbit on this phone", "Notifications", "notifications alerts phone messages comments lives unread counts badge number", "notifications"),
        SettingEntry("watching", "Orbit on this phone", "Watching", "watching playback videos sound", "watching"),
        SettingEntry("look", "Orbit on this phone", "Look and feel", "display theme light dark system dark mode colours accessibility", "look"),
        SettingEntry("storage", "Orbit on this phone", "Storage", "cache storage free up space clear drafts", "storage"),
        SettingEntry("autoplay", "Orbit on this phone", "Autoplay", "autoplay start muted sound playback", "watching"),
        SettingEntry("captions", "Orbit on this phone", "Captions", "captions subtitles", "watching"),
        SettingEntry("data_saver", "Orbit on this phone", "Data Saver", "data saver mobile", "watching"),
        SettingEntry("discover", "Orbit on this phone", "Tune Discover", "discover topics subjects interests what you see", "discover"),
        SettingEntry("download_mark", "Orbit on this phone", "Orbit mark on saved videos", "videos you save download mark watermark orbit gallery", "watching"),
        SettingEntry("reduce_motion", "Orbit on this phone", "Reduce motion", "accessibility reduce motion animation", "look"),
        SettingEntry("text_size", "Orbit on this phone", "Text size", "accessibility text size font bigger", "look"),
        SettingEntry("review", "Help and rules", "Review reports", "review reports appeals", "review"),
        SettingEntry("help", "Help and rules", "Help Centre", "help support questions contact write", "help"),
        SettingEntry("guidelines", "Help and rules", "Community guidelines", "community rules guidelines allowed not allowed", "guidelines"),
        SettingEntry("child_safety", "Help and rules", "Child safety", "child safety young people under 18 report abuse grooming csae", "child_safety"),
        SettingEntry("privacy_policy", "Help and rules", "Privacy policy", "privacy policy data what orbit keeps", "privacy_policy"),
        SettingEntry("terms", "Help and rules", "Terms", "terms policies conditions", "terms"),
        SettingEntry("logout", "Login", "Log out", "log out sign out", "logout"),
        SettingEntry("signin", "Login", "Log in", "log in sign in", "signin")
    )

    val topLevelIds = setOf(
        "account", "edit_profile", "share_profile", "promote", "standing",
        "privacy", "blocked", "permissions",
        "notifications", "watching", "look", "storage",
        "review", "help", "guidelines", "child_safety", "privacy_policy", "terms",
        "logout", "signin"
    )

    /** These open a page on the web, and their rows say so. */
    val onTheWeb = setOf("privacy_policy", "terms", "deletion", "guidelines", "child_safety")

    fun search(query: String): List<SettingEntry> {
        val q = query.trim()
        if (q.isEmpty()) return entries.filter { it.id in topLevelIds }
        return entries.filter {
            it.title.contains(q, true) || it.keywords.contains(q, true) || it.group.contains(q, true)
        }
    }
}
