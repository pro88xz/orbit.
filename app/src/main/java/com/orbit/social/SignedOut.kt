package com.orbit.social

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

/** What Inbox and Profile show until there is an account. */
@Composable
internal fun SignedOutScreen(title: String, line: String, icon: ImageVector, onLogin: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Spacer(Modifier.weight(1f))
        Icon(icon, null, tint = c.muted, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(20.dp))
        Text(line, color = c.muted, fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        // Same button as "Create a video" on the profile.
        Button(
            onClick = onLogin,
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            shape = CircleShape
        ) { Text("Log in or sign up", fontWeight = FontWeight.Bold) }
        Spacer(Modifier.weight(1.4f))
    }
}
