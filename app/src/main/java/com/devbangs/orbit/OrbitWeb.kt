package com.devbangs.orbit

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.toArgb

/** Orbit's pages on the web. The same addresses are given to Google Play, so they change here and nowhere else. */
internal object OrbitWeb {
    const val PRIVACY = "https://mebs.app/nalipo/privacy"
    const val TERMS = "https://mebs.app/nalipo/terms"
    const val DELETION = "https://mebs.app/nalipo/privacy#account-deletion"
    const val GUIDELINES = "https://mebs.app/nalipo/guidelines"
    const val CHILD_SAFETY = "https://mebs.app/nalipo/guidelines#child-safety"
    /** With a host's name behind it. The app opens these itself, see AndroidManifest.xml. */
    const val LIVE = "https://mebs.app/nalipo/live/"
    const val WRITE_TO = "mebssoftware9@gmail.com"

    /** Opens over Orbit where the browser can do that, so Back returns to where someone was. Any other browser just opens the page. */
    fun open(c: Context, url: String) {
        val over = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
        start(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(over).putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", OrbitVoid.toArgb()), "No browser on this phone. The page is ${url.removePrefix("https://")}")
    }

    /** A letter with what we need to help already in it. People see it before it goes, and can take it out. */
    fun write(c: Context, about: String) {
        val body = "\n\n\nOrbit ${BuildConfig.VERSION_NAME} ${BuildConfig.BUILD}\nAndroid ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}".replace("  ", " ")
        start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$WRITE_TO?subject=${Uri.encode(about)}&body=${Uri.encode(body)}")), "No mail app on this phone. Write to $WRITE_TO")
    }

    private fun start(c: Context, intent: Intent, otherwise: String) {
        try { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { Notice.show(otherwise) }
    }
}
