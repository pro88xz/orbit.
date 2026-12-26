package com.orbit.social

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
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Spacer(Modifier.weight(1f))
        Icon(icon, null, tint = c.ink, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(24.dp))
        Text(line.removeSuffix("."), color = c.ink, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onLogin,
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Log in or sign up", fontWeight = FontWeight.Bold) }
        if (title == "Friends") {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Join me on Orbit: https://github.com/pro88xz/orbit./releases/download/v0.1.0-debug/orbit-release.apk")
                    }
                    context.startActivity(Intent.createChooser(send, "Invite friends"))
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.tile, contentColor = c.ink),
                border = androidx.compose.foundation.BorderStroke(1.dp, c.ink.copy(alpha = .4f)),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Invite friends", fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.weight(1.4f))
    }
}
