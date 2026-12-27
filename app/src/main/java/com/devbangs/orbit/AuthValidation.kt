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
