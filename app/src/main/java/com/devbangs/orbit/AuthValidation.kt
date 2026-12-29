package com.devbangs.orbit

internal data class AuthFieldErrors(
    val username: String? = null,
    val email: String? = null,
    val password: String? = null
) {
    val any: Boolean get() = username != null || email != null || password != null
}

internal object AuthValidation {
    fun validate(create: Boolean, email: String, password: String, username: String): AuthFieldErrors {
        val userError = if (create && !usernameOk(username)) "Use 3–24 letters, numbers, dots or underscores." else null
        val emailError = if (!emailOk(email)) "Enter a valid email address." else null
        val passwordError = if (password.length < 6) "Use at least 6 characters." else null
        return AuthFieldErrors(userError, emailError, passwordError)
    }

    fun usernameOk(username: String): Boolean =
        username.length in 3..24 && username.matches(Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$")) && ".." !in username

    fun emailOk(email: String): Boolean {
        val at = email.indexOf('@')
        return at > 0 && at < email.lastIndex && '.' in email.substring(at + 1)
    }
}

/** What the sign-in service said, in words that help. Its own are for developers. */
internal object AuthWords {
    const val TAKEN = "There's already an account with this email. Sign in instead, or continue with Google if you signed up that way."
    const val CONFIRM = "Check your email to confirm your account, then sign in."

    /** Null when it worked, otherwise what to tell the person. */
    fun problem(reply: Pair<Int, String>): String? = when (reply.first) {
        in 200..299 -> null
        0 -> "Can't reach Orbit. Check your connection."
        else -> refusal(runCatching { org.json.JSONObject(reply.second) }.getOrDefault(org.json.JSONObject()))
    }

    fun refusal(answer: org.json.JSONObject): String {
        val said = listOf("msg", "error_description", "message").map { answer.optString(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
        return when (answer.optString("error_code").ifBlank { answer.optString("error") }) {
            "user_already_exists", "email_exists" -> TAKEN
            "invalid_credentials", "invalid_grant" -> "That email and password don't match. If you signed up with Google, continue with Google."
            "email_not_confirmed" -> CONFIRM
            "otp_expired" -> "That code doesn't work. It may be old or mistyped. Try again, or ask for a new one."
            "same_password" -> "That is the password you already have. Choose a new one."
            "weak_password" -> "That password is too easy to guess. Try a longer one."
            "email_address_invalid", "email_address_not_authorized" -> "That email address doesn't work. Check it for typos."
            "over_request_rate_limit", "over_email_send_rate_limit" -> "Too many tries. Wait a few minutes and try again."
            "user_banned" -> "This account can't sign in."
            else -> if ("Database error" in said) "Orbit couldn't set up your account. Try another username, or try again later." else "That didn't work. Try again."
        }
    }

    /**
     * An account was made but nobody is signed in. While emails have to be confirmed, the service answers exactly like this
     * for an email that is already taken too, and sends nothing. Only the empty list of ways to sign in gives it away.
     */
    fun notSignedIn(answer: org.json.JSONObject): String {
        val ways = answer.optJSONArray("identities") ?: answer.optJSONObject("user")?.optJSONArray("identities")
        return if (ways != null && ways.length() == 0) TAKEN else CONFIRM
    }
}
