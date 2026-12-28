package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Orbit's own short message: words only. Android's toast always adds the app icon. */
internal object Notice {
    private class Message(val text: String, val action: String? = null, val onAction: () -> Unit = {})
    private var current by mutableStateOf<Message?>(null)

    fun show(text: String) { current = Message(text) }

    /** With one thing to tap, such as Undo. It stays long enough to be read and reached. */
    fun show(text: String, action: String, onAction: () -> Unit) { current = Message(text, action, onAction) }

    @Composable
    fun Host() {
        val message = current ?: return
        LaunchedEffect(message) {
            delay(if (message.action != null) 6000 else if (message.text.length > 30) 3500 else 1800)
            current = null
        }
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 32.dp, end = 32.dp, bottom = 120.dp), contentAlignment = Alignment.BottomCenter) {
            val card = Modifier.clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = OrbitAlpha.cover)).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.line), RoundedCornerShape(OrbitRadius.sheet))
            if (message.action == null) Text(
                message.text, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = card.padding(horizontal = 20.dp, vertical = 12.dp)
            ) else Row(card.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message.text, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false).padding(vertical = 12.dp))
                Box(
                    Modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button) { current = null; message.onAction() }.padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) { Text(message.action, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline) }
            }
        }
    }
}
