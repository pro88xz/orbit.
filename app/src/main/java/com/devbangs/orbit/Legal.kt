package com.devbangs.orbit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The pages people agree to. They are files in the app, so they open without a connection, and the same files are what the web shows. */
internal enum class LegalDoc(val title: String, val file: String) {
    Terms("Terms", "terms.md"), Rules("Community rules", "rules.md"), Privacy("Privacy", "privacy.md")
}

internal object Legal {
    /** The page that is open over everything else, signed in or not. */
    var open by mutableStateOf<LegalDoc?>(null)

    fun read(c: Context, doc: LegalDoc): List<LegalLine> = lines(c.assets.open("legal/${doc.file}").bufferedReader().use { it.readText() })

    /** The three things these files use: headings, points and plain paragraphs. */
    fun lines(text: String): List<LegalLine> = text.trim().split(Regex("\\n\\s*\\n")).flatMap { block ->
        val rows = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        when {
            rows.firstOrNull()?.startsWith("#") == true -> rows.map { LegalLine(it.trimStart('#').trim(), if (it.startsWith("##")) LegalKind.Heading else LegalKind.Title) }
            rows.firstOrNull()?.startsWith("- ") == true -> rows.map { LegalLine(it.removePrefix("- "), LegalKind.Point) }
            else -> listOf(LegalLine(rows.joinToString(" "), LegalKind.Words))
        }
    }.filter { it.text.isNotEmpty() }
}

internal enum class LegalKind { Title, Heading, Point, Words }
internal data class LegalLine(val text: String, val kind: LegalKind)

@Composable
internal fun LegalScreen(doc: LegalDoc, onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg).noRippleClickable {}.statusBarsPadding().navigationBarsPadding()) {
        TrustPage(doc.title, onBack) { LegalText(remember(doc) { Legal.read(context, doc) }) }
    }
}

@Composable
internal fun LegalText(lines: List<LegalLine>) {
    val c = OrbitTheme.colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = OrbitSpace.gutter, end = OrbitSpace.gutter, bottom = OrbitSpace.xxl)) {
        items(lines) { line ->
            when (line.kind) {
                // The page already carries its name.
                LegalKind.Title -> Unit
                LegalKind.Heading -> Text(line.text, color = c.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() }.padding(top = OrbitSpace.xl, bottom = OrbitSpace.xs))
                LegalKind.Point -> Row(Modifier.padding(vertical = OrbitSpace.xxs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                    Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(c.muted))
                    Text(withAddress(line.text), color = c.ink, fontSize = OrbitType.body, lineHeight = 22.sp)
                }
                LegalKind.Words -> Text(withAddress(line.text), color = c.ink, fontSize = OrbitType.body, lineHeight = 22.sp, modifier = Modifier.padding(vertical = OrbitSpace.xxs))
            }
        }
    }
}

private val ADDRESS = Regex("[A-Za-z0-9._-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")

/** An email address in a page opens the phone's mail app. */
@Composable
private fun withAddress(text: String) = buildAnnotatedString {
    val c = OrbitTheme.colors
    val at = ADDRESS.find(text) ?: return@buildAnnotatedString append(text)
    append(text.substring(0, at.range.first))
    withLink(LinkAnnotation.Url("mailto:${at.value}", TextLinkStyles(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)))) { append(at.value) }
    append(text.substring(at.range.last + 1))
}

/** What going on means, with each page one tap away. */
@Composable
internal fun AgreeLine(modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val c = OrbitTheme.colors
    Text(
        buildAnnotatedString {
            fun to(doc: LegalDoc, words: String) = withLink(
                LinkAnnotation.Clickable(doc.name, TextLinkStyles(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { Legal.open = doc }
            ) { append(words) }
            append("By going on you agree to the "); to(LegalDoc.Terms, "Terms"); append(" and the "); to(LegalDoc.Rules, "Community rules")
            append(". "); to(LegalDoc.Privacy, "Privacy"); append(" says what Orbit keeps and why.")
        },
        color = c.muted, fontSize = OrbitType.label, lineHeight = 20.sp, textAlign = align, modifier = modifier
    )
}
