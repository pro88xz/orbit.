package com.devbangs.orbit

import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What Friends, Inbox and Profile show until there is an account. */
@Composable
internal fun SignedOutScreen(title: String, line: String, icon: ImageVector, onLogin: () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    // Friends draws edge to edge, so the screen keeps itself clear of the status bar.
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The same title in the same place as when somebody is signed in.
        OrbitTopBar(title, null)
        Spacer(Modifier.weight(1f))
        OrbitEmblem(icon, diameter = 112.dp)
        Spacer(Modifier.height(OrbitSpace.xl))
        Text(line.removeSuffix("."), color = c.ink, style = OrbitText.title, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = OrbitSpace.xxl).column(OrbitFrame.buttonMax))
        Spacer(Modifier.height(OrbitSpace.xl))
        OrbitButton("Log in or sign up", Modifier.padding(horizontal = OrbitSpace.xxl).column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large, onClick = onLogin)
        if (title == "Friends") {
            Spacer(Modifier.height(OrbitSpace.xs))
            OrbitButton("Invite friends", Modifier.padding(horizontal = OrbitSpace.xxl).column(OrbitFrame.buttonMax), ButtonRole.Quiet, ButtonSize.Large) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Join me on Orbit: https://github.com/pro88xz/orbit./releases/download/v0.1.0-debug/orbit-release.apk")
                }
                context.startActivity(Intent.createChooser(send, "Invite friends"))
            }
        }
        Spacer(Modifier.weight(1.4f))
    }
}
