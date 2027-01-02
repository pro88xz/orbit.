package com.devbangs.orbit

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
            append(". The "); to("Privacy policy", OrbitWeb.PRIVACY); append(" says what Nalipo keeps and why.")
        },
        color = c.muted, fontSize = OrbitType.label, lineHeight = 20.sp, textAlign = align, modifier = modifier
    )
}

/** The sign-in sheet's line, with Terms of Service and Privacy Policy one tap away. */
@Composable
internal fun LoginAgreeLine(modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val terms = stringResource(R.string.login_terms)
    val privacy = stringResource(R.string.login_privacy)
    val line = stringResource(R.string.login_legal, terms, privacy)
    Text(
        buildAnnotatedString {
            fun to(words: String, page: String) = withLink(
                LinkAnnotation.Clickable(words, TextLinkStyles(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { OrbitWeb.open(context, page) }
            ) { append(words) }
            val termsAt = line.indexOf(terms)
            val privacyAt = line.indexOf(privacy)
            if (termsAt < 0 || privacyAt < 0) {
                append(line)
            } else if (termsAt < privacyAt) {
                append(line.substring(0, termsAt)); to(terms, OrbitWeb.TERMS)
                append(line.substring(termsAt + terms.length, privacyAt)); to(privacy, OrbitWeb.PRIVACY)
                append(line.substring(privacyAt + privacy.length))
            } else {
                append(line.substring(0, privacyAt)); to(privacy, OrbitWeb.PRIVACY)
                append(line.substring(privacyAt + privacy.length, termsAt)); to(terms, OrbitWeb.TERMS)
                append(line.substring(termsAt + terms.length))
            }
        },
        color = c.muted, style = OrbitText.meta, textAlign = align, modifier = modifier
    )
}
