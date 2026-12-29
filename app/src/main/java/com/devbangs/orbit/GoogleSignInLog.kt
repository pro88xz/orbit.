package com.devbangs.orbit

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/** Last Google sign-in attempts, kept on the phone so a Play install can show what failed. */
internal object GoogleSignInLog {
    const val TAG = "OrbitAuth"
    private const val PREFS = "orbit_google_log"
    private const val KEY = "attempts"
    private const val KEEP = 8
    private val SECRET_KEYS = listOf(
        "id_token", "access_token", "refresh_token", "provider_token", "provider_refresh_token", "password"
    )

    fun begin(c: Context): Attempt = Attempt(c.applicationContext).also { it.writeDiagnostics(c) }

    fun text(c: Context): String {
        val stored = prefs(c).getString(KEY, null).orEmpty()
        if (stored.isBlank()) return "No Google sign-in attempts recorded yet."
        return runCatching {
            val list = JSONArray(stored)
            (0 until list.length()).joinToString("\n\n") { list.getString(it) }
        }.getOrDefault(stored)
    }

    fun hostContext(c: Context): Context {
        var ctx = c
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext ?: break
        }
        return c
    }

    /** Credential Manager reports some setup failures as a cancel. Only a real dismiss stays silent. */
    fun isUserCancel(e: GetCredentialCancellationException): Boolean = isUserCancel(e.message ?: e.errorMessage?.toString())

    fun isUserCancel(message: String?): Boolean {
        val m = message.orEmpty().lowercase()
        if (m.isBlank()) return true
        if (looksLikeSetupFailure(m)) return false
        return listOf(
            "cancelled by the user", "canceled by the user", "cancelled by user", "canceled by user",
            "activity is cancelled", "activity is canceled", "user cancelled", "user canceled"
        ).any { it in m }
    }

    fun looksLikeSetupFailure(message: String): Boolean {
        val m = message.lowercase()
        return listOf("reauth", "developer_error", "developer error", "[10]", "12500", "oauth", "sha-1", "sha1", "not authorized").any { it in m }
    }

    fun userMessage(e: Throwable): String =
        "Google sign-in failed (${e.javaClass.simpleName}: ${e.message?.take(120) ?: "no detail"}). Use email instead."

    fun describe(e: Throwable): String = buildString {
        appendLine("exception: ${e.javaClass.name}")
        if (e is GetCredentialException) {
            appendLine("GetCredentialException type: ${e.type}")
            e.errorMessage?.let { appendLine("errorMessage: $it") }
        }
        appendLine("message: ${e.message ?: "none"}")
        var cause = e.cause
        var depth = 0
        while (cause != null && depth < 8) {
            appendLine("cause: ${cause.javaClass.name}: ${cause.message ?: "none"}")
            if (cause is GetCredentialException) appendLine("cause type: ${cause.type}")
            cause = cause.cause
            depth++
        }
        append(e.stackTraceToString().take(4000))
    }

    fun fingerprint(bytes: ByteArray, algorithm: String): String =
        MessageDigest.getInstance(algorithm).digest(bytes).joinToString(":") { "%02X".format(it) }

    fun redactSecrets(text: String): String {
        val trimmed = text.trim()
        if (trimmed.startsWith("{")) {
            runCatching {
                val json = JSONObject(trimmed)
                SECRET_KEYS.forEach { key -> if (json.has(key) && json.optString(key).isNotBlank()) json.put(key, "[redacted]") }
                json.optJSONObject("user")?.let { user ->
                    SECRET_KEYS.forEach { key -> if (user.has(key)) user.put(key, "[redacted]") }
                }
                return json.toString()
            }
        }
        var out = text
        SECRET_KEYS.forEach { key ->
            out = out.replace(Regex("\"$key\"\\s*:\\s*\"[^\"]*\""), "\"$key\":\"[redacted]\"")
        }
        return out.take(4000)
    }

    fun idTokenClaims(token: String): String {
        val parts = token.split('.')
        if (parts.size < 2) return "id token is not a JWT (length ${token.length})"
        return runCatching {
            val payload = String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
            val json = JSONObject(payload)
            "aud=${json.optString("aud")} azp=${json.optString("azp")} iss=${json.optString("iss")} exp=${json.optLong("exp")} nonce_present=${json.optString("nonce").isNotBlank()}"
        }.getOrElse { "id token payload could not be read: ${it.javaClass.simpleName}" }
    }

    fun signingReport(c: Context): String = buildString {
        val pm = c.packageManager
        val pkg = c.packageName
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val info = if (Build.VERSION.SDK_INT >= 33) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signing = info.signingInfo
                if (signing == null) {
                    appendLine("signingInfo: none")
                    return@buildString
                }
                appendLine("hasMultipleSigners: ${signing.hasMultipleSigners()}")
                appendLine("apkContentsSigners:")
                signing.apkContentsSigners.orEmpty().forEachIndexed { i, sig -> append(certLines("  current[$i]", sig)) }
                if (!signing.hasMultipleSigners()) {
                    appendLine("signingCertificateHistory (oldest to newest):")
                    signing.signingCertificateHistory.orEmpty().forEachIndexed { i, sig -> append(certLines("  history[$i]", sig)) }
                }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                appendLine("GET_SIGNATURES:")
                @Suppress("DEPRECATION")
                info.signatures.orEmpty().forEachIndexed { i, sig -> append(certLines("  signer[$i]", sig)) }
            }
        } catch (e: Exception) {
            appendLine("signing certificates could not be read: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun certLines(label: String, signature: Signature): String {
        val bytes = signature.toByteArray()
        return "$label SHA-1 ${fingerprint(bytes, "SHA-1")}\n$label SHA-256 ${fingerprint(bytes, "SHA-256")}\n"
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun remember(c: Context, attempt: String) {
        val next = JSONArray()
        val previous = runCatching { JSONArray(prefs(c).getString(KEY, "[]")) }.getOrDefault(JSONArray())
        val start = (previous.length() - (KEEP - 1)).coerceAtLeast(0)
        for (i in start until previous.length()) next.put(previous.getString(i))
        next.put(attempt)
        prefs(c).edit().putString(KEY, next.toString()).apply()
        Log.e(TAG, attempt)
    }

    internal class Attempt(private val app: Context) {
        private val lines = mutableListOf<String>()
        private val started = stamp()

        fun step(line: String) { lines += line }

        fun writeDiagnostics(c: Context) {
            val host = hostContext(c)
            val pm = c.packageManager
            val pkg = c.packageName
            val version = runCatching {
                if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
            }.getOrNull()
            val versionCode = version?.let {
                if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else {
                    @Suppress("DEPRECATION")
                    it.versionCode.toLong()
                }
            }
            step("attempt started $started")
            step("package: $pkg")
            step("versionName: ${version?.versionName ?: BuildConfig.VERSION_NAME}  versionCode: ${versionCode ?: BuildConfig.VERSION_CODE}")
            step("BUILD: ${BuildConfig.BUILD.ifBlank { "none" }}")
            step("installer: ${installer(c)}")
            step("GOOGLE_CLIENT_ID: ${BuildConfig.GOOGLE_CLIENT_ID.ifBlank { "(blank)" }}")
            step("context: ${c.javaClass.name}")
            step("host: ${host.javaClass.name} activity=${host is Activity}")
            step("device: Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT} ${Build.MANUFACTURER} ${Build.MODEL}")
            signingReport(c).trimEnd().lines().forEach { step(it) }
        }

        fun fail(e: Throwable) {
            step("FAILED")
            describe(e).trimEnd().lines().forEach { step(it) }
        }

        fun fail(reason: String) {
            step("FAILED")
            step(reason)
        }

        fun ok() { step("signed in") }

        fun save() { remember(app, lines.joinToString("\n")) }

        private fun installer(c: Context): String = runCatching {
            if (Build.VERSION.SDK_INT >= 30) c.packageManager.getInstallSourceInfo(c.packageName).installingPackageName ?: "unknown"
            else {
                @Suppress("DEPRECATION")
                c.packageManager.getInstallerPackageName(c.packageName) ?: "unknown"
            }
        }.getOrDefault("unknown")
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
}

@Composable
internal fun GoogleSignInDetailsLink(onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        "Show details",
        color = c.ink,
        style = OrbitText.label,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.noRippleClickable(onClickLabel = "Show details", onClick = onOpen).padding(vertical = OrbitSpace.sm)
    )
}

@Composable
internal fun GoogleSignInLogSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val log = GoogleSignInLog.text(context)
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OrbitIconButton(Ph.ArrowLeftBold, "Back", Modifier.padding(end = OrbitSpace.xs), onClick = onClose)
            Text("Google sign-in details", color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f))
        }
        Text(
            "Copy this and send it if Google sign-in fails on this phone.",
            color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs, bottom = OrbitSpace.md)
        )
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            SelectionContainer {
                Text(log, color = c.ink, style = OrbitText.meta, fontFamily = FontFamily.Monospace)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = OrbitSpace.md),
            horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
        ) {
            OrbitButton("Copy", Modifier.weight(1f), ButtonRole.Solid, ButtonSize.Large) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Google sign-in details", log))
                Notice.show("Copied")
            }
            OrbitButton("Share", Modifier.weight(1f), ButtonRole.Quiet, ButtonSize.Large) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, log)
                }
                context.startActivity(Intent.createChooser(send, "Share sign-in details"))
            }
        }
    }
}
