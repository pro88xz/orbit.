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
    Column(Modifier.fillMaxSize().background(c.bg), horizontalAlignment = Alignment.CenterHorizontally) {
        // The same green stage as a profile: the icon is the planet everything circles.
        SignalStage(Modifier.weight(1f)) {
            Text(title, color = OrbitVoid, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp))
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(128.dp).background(OrbitVoid, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = OrbitSignal, modifier = Modifier.size(60.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(line.removeSuffix("."), color = OrbitVoid, fontSize = 28.sp, lineHeight = 33.sp, letterSpacing = (-.8).sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp)) {
        Button(
            onClick = onLogin,
            colors = ButtonDefaults.buttonColors(containerColor = OrbitSignal, contentColor = OrbitVoid),
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(54.dp)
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
                colors = ButtonDefaults.buttonColors(containerColor = c.bg, contentColor = c.ink),
                border = androidx.compose.foundation.BorderStroke(1.dp, c.ink.copy(alpha = .4f)),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Invite friends", fontWeight = FontWeight.Bold) }
        }
        }
    }
}
