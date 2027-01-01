package com.devbangs.orbit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * Orbit's launch screen: Void, with the locked-in wordmark in the centre.
 * The mark is drawn at the same 288dp size and place as the system launch screen's icon,
 * so the hand-off between the two doesn't jump. The wordmark is the icon itself, so it
 * is not repeated at the bottom.
 */
@Composable
internal fun LaunchScreen() {
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        Image(
            painter = painterResource(R.drawable.ic_splash_icon),
            contentDescription = "DeenBites",
            modifier = Modifier.align(Alignment.Center).size(288.dp)
        )
    }
}
