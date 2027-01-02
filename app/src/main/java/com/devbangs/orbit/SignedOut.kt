package com.devbangs.orbit

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** What Friends, Inbox and Profile show until there is an account. */
@Composable
internal fun SignedOutScreen(title: String, line: String, icon: ImageVector, onLogin: () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val headline = when (title) {
        "Profile" -> stringResource(R.string.signed_out_profile_title)
        "Friends" -> stringResource(R.string.signed_out_friends_title)
        "Inbox" -> stringResource(R.string.signed_out_inbox_title)
        else -> line.removeSuffix(".")
    }
    val body = when (title) {
        "Profile" -> stringResource(R.string.signed_out_profile_body)
        "Friends" -> stringResource(R.string.signed_out_friends_body)
        "Inbox" -> stringResource(R.string.signed_out_inbox_body)
        else -> null
    }
    val glyph = when (icon) {
        Ph.UsersBold -> Ph.UsersFill
        Ph.EnvelopeSimpleBold -> Ph.EnvelopeSimpleFill
        else -> Ph.UserFill
    }
    val placeholder = when (title) {
        "Friends" -> stringResource(R.string.signed_out_friends_placeholder)
        "Inbox" -> stringResource(R.string.signed_out_inbox_placeholder)
        else -> stringResource(R.string.signed_out_profile_placeholder)
    }
    // Friends draws edge to edge, so the screen keeps itself clear of the status bar.
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The same title in the same place as when somebody is signed in.
        OrbitTopBar(title, null)
        Spacer(Modifier.weight(1f))
        SignedOutPlaceholder(glyph, placeholder)
        Spacer(Modifier.height(OrbitSpace.xl))
        Text(
            headline, color = c.ink, style = OrbitText.title, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = OrbitSpace.xl).column(OrbitFrame.buttonMax).semantics { heading() }
        )
        if (body != null) {
            Spacer(Modifier.height(OrbitSpace.sm))
            Text(
                body, color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = OrbitSpace.xl).column(OrbitFrame.buttonMax)
            )
        }
        Spacer(Modifier.height(OrbitSpace.md))
        SignedOutSignalButton(stringResource(R.string.signed_out_login), onLogin)
        if (title == "Friends") {
            Spacer(Modifier.height(OrbitSpace.sm))
            OrbitButton(stringResource(R.string.signed_out_invite), Modifier.padding(horizontal = OrbitSpace.xl).column(OrbitFrame.buttonMax), ButtonRole.Quiet, ButtonSize.Large) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Join me on Orbit: https://github.com/pro88xz/orbit./releases/download/v0.1.0-debug/orbit-release.apk")
                }
                context.startActivity(Intent.createChooser(send, context.getString(R.string.signed_out_invite)))
            }
        }
        Spacer(Modifier.weight(1.4f))
    }
}

@Composable
private fun SignedOutPlaceholder(icon: ImageVector, label: String) {
    val c = OrbitTheme.colors
    val shape = RoundedCornerShape(OrbitRadius.sheet)
    Box(
        Modifier.size(OrbitPhoto.profile).lifted(OrbitRadius.sheet).clip(shape).background(c.raised)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = c.muted, modifier = Modifier.size(OrbitIcon.feed))
    }
}

/** Same 56 dp Signal pill as Continue with Google on the sign-in sheet. */
@Composable
private fun SignedOutSignalButton(label: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    val paint = buttonPaint(ButtonRole.Signal, c)
    val shape = RoundedCornerShape(OrbitRadius.pill)
    Box(
        Modifier.padding(horizontal = OrbitSpace.xl).column(OrbitFrame.buttonMax).heightIn(min = OrbitSpace.touch)
            .noRippleClickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxWidth().height(OrbitFrame.topBar)
                .then(if (paint.lift) Modifier.lifted(OrbitFrame.topBar / 2) else Modifier)
                .clip(shape).background(paint.fill),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = paint.ink, style = OrbitText.name.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Preview(name = "Signed-out Profile", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun SignedOutProfilePreview() {
    Themed(false) { SignedOutScreen("Profile", "Log in to see your profile and videos.", Ph.UserBold) {} }
}
