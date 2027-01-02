package com.devbangs.orbit

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class LiveNextKind { Held, Stage, TopQuestion, FirstQuestion, Poll, Share }

/** One thing a host could do now. [id] is what it is about. */
internal data class LiveNext(val kind: LiveNextKind, val text: String, val button: String, val id: String = "")

/** Everything the suggestion depends on. */
internal data class LiveMoment(
    val now: Long, val elapsedMs: Long, val viewers: Int, val waiting: Int = 0, val asking: List<LiveGuest> = emptyList(), val answering: Boolean = false,
    val top: LiveAsk? = null, val line: Int = 0, val pollRunning: Boolean = false, val plan: LivePlan = LivePlan(), val used: Set<LiveNextKind> = emptySet(), val hiddenUntil: Map<LiveNextKind, Long> = emptyMap()
)

/** What to do next. Never more than one suggestion, people who are waiting before anything else. */
internal object LiveNextLogic {
    const val HIDE_MS = 5 * 60_000L
    private const val SETTLED_MS = 20_000L
    private const val WARM_MS = 120_000L
    private const val FEW = 8

    /** Nothing while a poll runs: that is what everyone is looking at. */
    fun pick(m: LiveMoment): LiveNext? = if (m.pollRunning) null else ideas(m).firstOrNull { (m.hiddenUntil[it.kind] ?: 0L) <= m.now }

    private fun ideas(m: LiveMoment): List<LiveNext> = buildList {
        m.asking.firstOrNull()?.let { add(LiveNext(LiveNextKind.Stage, if (m.asking.size == 1) "${it.userHandle} wants to join you" else "${m.asking.size} people want to join you", "Review", it.id)) }
        if (m.waiting > 0) add(LiveNext(LiveNextKind.Held, if (m.waiting == 1) "1 comment held back" else "${m.waiting} comments held back", "Check"))
        // While one is being answered, the next can wait.
        if (!m.answering && m.top != null) add(LiveNext(LiveNextKind.TopQuestion, if (m.line <= 1) "1 question waiting" else "${m.line} questions waiting", "Answer top", m.top.id))
        if (!m.answering && m.top == null && m.plan.question.isNotBlank() && LiveNextKind.FirstQuestion !in m.used && m.viewers > 0 && m.elapsedMs > SETTLED_MS)
            add(LiveNext(LiveNextKind.FirstQuestion, "Your first question is ready", "Show"))
        if (!m.answering && m.plan.hasPoll && LiveNextKind.Poll !in m.used && m.viewers > 1 && m.elapsedMs > WARM_MS) add(LiveNext(LiveNextKind.Poll, "Your poll is ready", "Start"))
        // Last, because whoever is here comes before whoever could be.
        if (!m.answering && LiveNextKind.Share !in m.used && m.viewers < FEW && m.elapsedMs > SETTLED_MS)
            add(LiveNext(LiveNextKind.Share, if (m.viewers == 0) "Nobody is here yet. Invite people" else "Bring more people in", "Share"))
    }
}

/** Where this person's own question is. Tapping it opens the line. */
@Composable
internal fun LivePlace(text: String, modifier: Modifier = Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector = Ph.QuestionBold, onOpen: () -> Unit) {
    Row(
        modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).border(1.5.dp, OrbitSignal, RoundedCornerShape(OrbitRadius.pill)).noRippleClickable(role = Role.Button, onClick = onOpen).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(icon, null, tint = OrbitSignal, modifier = Modifier.size(OrbitSpace.md))
        Text(text, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, style = OrbitType.tabular)
    }
}

/** The next useful step, with the one lime button under the top. Only a host sees it. */
@Composable
internal fun LiveNextBar(next: LiveNext, onDo: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid.copy(alpha = OrbitAlpha.cover)).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), RoundedCornerShape(OrbitRadius.input)).padding(start = 13.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(next.text, color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        LiveButton(next.button, Modifier.padding(start = OrbitSpace.xs), onClick = onDo)
        Box(Modifier.size(44.dp).noRippleClickable(role = Role.Button, onClick = onHide), contentAlignment = Alignment.Center) {
            Icon(Ph.XBold, "Not now", tint = OrbitBone.copy(alpha = OrbitAlpha.muted), modifier = Modifier.size(14.dp))
        }
    }
}
