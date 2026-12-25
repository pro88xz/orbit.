package com.orbit.social

internal data class SettingEntry(
    val id: String,
    val group: String,
    val title: String,
    val description: String
)

/** Named settings groups from the v2.2 blueprint. Search matches title, description and group. */
internal object SettingsCatalog {
    val groups = listOf(
        "Account", "Privacy", "Safety", "Notifications", "Playback", "Accessibility", "Data & Storage", "About"
    )

    val entries = listOf(
        SettingEntry("edit_profile", "Account", "Edit profile", "Name, bio, photo and website."),
        SettingEntry("account_info", "Account", "Account information", "Email and username on this account."),
        SettingEntry("password", "Account", "Password", "Change the password for this account."),
        SettingEntry("sessions", "Account", "Active sessions", "This phone is the session Orbit can see."),
        SettingEntry("sign_in_methods", "Account", "Sign-in methods", "Email and Google, when Google is set up."),
        SettingEntry("private_account", "Privacy", "Private account", "Only approved followers see your videos."),
        SettingEntry("who_message", "Privacy", "Who can message", "Everyone, Friends, or no one can start a chat."),
        SettingEntry("who_comment", "Privacy", "Who can comment", "Everyone, Friends, or no one can comment."),
        SettingEntry("liked_visibility", "Privacy", "Liked videos", "Hide the videos you liked from other people."),
        SettingEntry("activity_status", "Privacy", "Activity status", "Show when you were last active. Off by default."),
        SettingEntry("location", "Privacy", "Location sharing", "Nearby stays off until you turn it on. Coarse area only."),
        SettingEntry("blocked", "Safety", "Blocked accounts", "Review and undo blocks and mutes on this phone."),
        SettingEntry("report_problem", "Safety", "Report a problem", "Tell us about a safety or product issue."),
        SettingEntry("push", "Notifications", "Push notifications", "Likes, comments, follows and messages."),
        SettingEntry("comment_alerts", "Notifications", "Comment alerts", "Notify when someone comments on your video."),
        SettingEntry("follow_alerts", "Notifications", "New follower alerts", "Notify when someone follows you."),
        SettingEntry("theme", "Playback", "Theme", "Light, Dark, or follow the system."),
        SettingEntry("autoplay", "Playback", "Autoplay", "Play the next video when one ends."),
        SettingEntry("data_saver", "Playback", "Data Saver", "Prefer a smaller stream on mobile data."),
        SettingEntry("reduce_motion", "Accessibility", "Reduce motion", "Use fades instead of spatial transitions."),
        SettingEntry("captions", "Accessibility", "Captions", "Show captions when a video provides them."),
        SettingEntry("text_size", "Accessibility", "Text size", "Orbit follows the system font size."),
        SettingEntry("storage", "Data & Storage", "Storage", "Clear cached thumbnails on this phone."),
        SettingEntry("downloads", "Data & Storage", "Downloads", "Videos you saved to this phone."),
        SettingEntry("help", "About", "Help", "How Orbit works and how to get support."),
        SettingEntry("privacy_policy", "About", "Privacy", "What Orbit stores and why."),
        SettingEntry("terms", "About", "Terms", "The rules for posting and using Orbit."),
        SettingEntry("version", "About", "Version", "The build installed on this phone.")
    )

    fun search(query: String): List<SettingEntry> {
        val q = query.trim()
        if (q.isEmpty()) return entries
        return entries.filter {
            it.title.contains(q, true) || it.description.contains(q, true) || it.group.contains(q, true)
        }
    }
}
