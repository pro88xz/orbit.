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
import androidx.compose.ui.graphics.Color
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
        val card = if (c.isDark) c.panel else Color.White
        Box(Modifier.size(112.dp).liftedProfile(CircleShape, 56.dp, 28.dp, 10.dp, 0.14f, fill = card), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.ink, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(32.dp))
        Text(line.removeSuffix("."), color = c.ink, fontSize = 24.sp, lineHeight = 31.sp, letterSpacing = (-.3).sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(36.dp))
        Box(
            Modifier.fillMaxWidth().height(54.dp).liftedProfile(CircleShape, 27.dp, 20.dp, 8.dp, 0.16f, fill = OrbitSignal, hairline = false)
                .noRippleClickable(onClick = onLogin),
            contentAlignment = Alignment.Center
        ) { Text("Log in or sign up", color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        if (title == "Friends") {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(54.dp).liftedProfile(CircleShape, 27.dp, 20.dp, 8.dp, 0.12f, fill = card)
                    .noRippleClickable {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Join me on Orbit: https://github.com/pro88xz/orbit./releases/download/v0.1.0-debug/orbit-release.apk")
                        }
                        context.startActivity(Intent.createChooser(send, "Invite friends"))
                    },
                contentAlignment = Alignment.Center
            ) { Text("Invite friends", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.weight(1.4f))
    }
}
