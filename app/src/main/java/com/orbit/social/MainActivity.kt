package com.orbit.social

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF101116)
private val Muted = Color(0xFF9699A6)
private val Violet = Color(0xFF8B6CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { OrbitApp() }
    }
}

@Composable
private fun OrbitApp() {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFeed by remember { mutableIntStateOf(0) }

    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(
                Modifier.fillMaxSize().navigationBarsPadding().padding(top = 18.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("orbit", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.Search, "Search", tint = Color.White, modifier = Modifier.size(25.dp))
                    Spacer(Modifier.width(20.dp))
                    Icon(Icons.Default.Tune, "Preferences", tint = Color.White, modifier = Modifier.size(23.dp))
                }
                Spacer(Modifier.height(22.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    listOf("For you", "Following", "Discover").forEachIndexed { index, label ->
                        Text(
                            label,
                            color = if (selectedFeed == index) Color.White else Muted,
                            fontWeight = if (selectedFeed == index) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 16.sp,
                            modifier = Modifier.clickable { selectedFeed = index }
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(26.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF35315B), Color(0xFF171A2B), Color(0xFF4B315C))))
                        ) {
                            Column(Modifier.align(Alignment.BottomStart).padding(22.dp)) {
                                Text("YOUR WORLD, IN MOTION", color = Color(0xFFD9D0FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Spacer(Modifier.height(8.dp))
                                Text("A new point\nof view.", color = Color.White, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.height(8.dp))
                                Text("The conversation starts here.", color = Color.White.copy(alpha = .75f), fontSize = 13.sp)
                            }
                            Column(
                                Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(22.dp)
                            ) {
                                Engagement(Icons.Default.FavoriteBorder, "2.4k")
                                Engagement(Icons.Default.ChatBubbleOutline, "186")
                                Engagement(Icons.Default.Send, "Share")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(Violet, Color(0xFF4CC8C2))))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("orbit.community", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("A place for every perspective", color = Muted, fontSize = 11.sp)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "Follow", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF292632)).clickable { }.padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF17181F)).padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NavItem(Icons.Default.Home, "Home", selectedTab == 0) { selectedTab = 0 }
                    NavItem(Icons.Default.Search, "Explore", selectedTab == 1) { selectedTab = 1 }
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Violet, Color(0xFF6549D8))))
                            .clickable { selectedTab = 4 },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Add, "Create", tint = Color.White, modifier = Modifier.size(27.dp)) }
                    NavItem(Icons.Default.ChatBubbleOutline, "Inbox", selectedTab == 2) { selectedTab = 2 }
                    NavItem(Icons.Default.PersonOutline, "Profile", selectedTab == 3) { selectedTab = 3 }
                }
            }
        }
    }
}

@Composable
private fun Engagement(icon: ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(25.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) Violet else Muted, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (selected) Color.White else Muted, fontSize = 9.sp)
    }
}
