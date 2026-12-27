package com.devbangs.orbit

import org.json.JSONObject

/** Columns `anon` and `authenticated` may SELECT on `orbit_profiles`. */
internal const val ORBIT_PROFILE_SELECT =
    "id,username,display_name,bio,link,avatar_url,cover_url,pinned,username_claimed"

/**
 * PostgREST `Prefer: return=representation` becomes `RETURNING *` unless `select=` is set.
 * `*` includes nearby_geohash, nearby_region and updated_at, which authenticated cannot SELECT.
 */
internal fun orbitProfilePatchPath(userId: String): String =
    "rest/v1/orbit_profiles?id=eq.$userId&select=id"

internal fun orbitProfileByIdPath(userId: String): String =
    "rest/v1/orbit_profiles?id=eq.$userId&select=$ORBIT_PROFILE_SELECT"

internal fun orbitProfileByUsernamePath(encodedUsername: String): String =
    "rest/v1/orbit_profiles?username=eq.$encodedUsername&select=$ORBIT_PROFILE_SELECT"

private val PROFILE_LINK = Regex("^https?://[^ ]+\\.[^ ]+$", RegexOption.IGNORE_CASE)

/** Blank stays blank. Bare hosts get an `https://` prefix so they match `profiles_details_ck`. */
internal fun normalizedProfileLink(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
    } else {
        "https://$trimmed"
    }
}

internal fun profileLinkLooksValid(link: String): Boolean {
    if (link.isBlank()) return true
    return link.length <= 100 && PROFILE_LINK.matches(link)
}

/**
 * Edit Profile PATCH body that satisfies `profiles_details_ck`:
 * display_name NULL or ≤ 30, bio NULL or ≤ 150, link NULL or a matching http(s) URL ≤ 100.
 * Blank fields are JSON null, never empty strings.
 */
internal fun profileDetailsPayload(name: String, bio: String, link: String): JSONObject {
    val displayName = name.trim().take(30)
    val about = bio.trim().take(150)
    val website = normalizedProfileLink(link).take(100)
    return JSONObject()
        .put("display_name", if (displayName.isEmpty()) JSONObject.NULL else displayName)
        .put("bio", if (about.isEmpty()) JSONObject.NULL else about)
        .put("link", if (website.isEmpty()) JSONObject.NULL else website)
}
