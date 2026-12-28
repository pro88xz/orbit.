package com.devbangs.orbit

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.sp

/** What going on means, with each page one tap away. The pages themselves are on the web, see [OrbitWeb]. */
@Composable
internal fun AgreeLine(modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    Text(
        buildAnnotatedString {
            fun to(words: String, page: String) = withLink(
                LinkAnnotation.Clickable(words, TextLinkStyles(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { OrbitWeb.open(context, page) }
            ) { append(words) }
            append("By going on you agree to the "); to("Terms", OrbitWeb.TERMS); append(" and the "); to("Community guidelines", OrbitWeb.GUIDELINES)
            append(". "); to("Privacy", OrbitWeb.PRIVACY); append(" says what Orbit keeps and why.")
        },
        color = c.muted, fontSize = OrbitType.label, lineHeight = 20.sp, textAlign = align, modifier = modifier
    )
}
