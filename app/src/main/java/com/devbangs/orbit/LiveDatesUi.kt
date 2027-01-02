package com.devbangs.orbit

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.TimeZone

private val Quiet = OrbitBone.copy(alpha = 0.60f)

@Composable
private fun DateRule() = Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))

/** One planned live under Starting soon. */
@Composable
internal fun LiveSoonRow(d: LiveDate, now: Long, busy: Boolean, onHost: () -> Unit, onAct: () -> Unit) {
    val context = LocalContext.current
    Column {
        DateRule()
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).noRippleClickable(role = Role.Button, onClickLabel = if (d.mine) "Change it" else "Open their profile", onClick = onHost), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                LivePhoto(d.host)
                Column {
                    Text(d.title, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val who = if (d.mine) "You" else d.host
                    val open = LiveAudience.of(d.visibility).let { if (it == LiveAudience.Public) "" else ", ${it.label.lowercase()}" }
                    Text("$who$open, ${liveDateLabel(context, d.at, now)}", color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
                    if (d.mine && d.asked != null) Text(LiveDateLogic.asked(d.asked), color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
                }
            }
            LiveButton(if (d.mine) "Cancel" else if (d.reminded) "Reminder on" else "Remind me", quiet = d.mine || d.reminded, enabled = !busy, onClick = onAct)
        }
    }
}

/** Calling off a live that people may be waiting for is worth a second look. */
@Composable
internal fun LiveDropPlan(d: LiveDate, onYes: () -> Unit, onNo: () -> Unit) =
    LiveConfirm("Cancel this live?", if ((d.asked ?: 0) > 0) "${LiveDateLogic.asked(d.asked ?: 0)}. They won't hear anything." else "It goes from Starting soon.", yes = "Cancel it", no = "Keep it", destructive = true, onYes = onYes, onNo = onNo)

/** When the next live is. The three times of the prototype take one tap, and any other half hour in two weeks takes two. */
@Composable
internal fun LiveDateSheet(plan: LiveDate?, title: String, busy: Boolean, onTitle: (String) -> Unit, onSet: (Long) -> Unit, onDrop: () -> Unit, onClose: () -> Unit, now: Long = System.currentTimeMillis()) = LiveSheet("Schedule", onClose) {
    val context = LocalContext.current; val zone = remember { TimeZone.getDefault() }; val h24 = remember { DateFormat.is24HourFormat(context) }
    val quick = remember(now) { LiveDateLogic.suggestions(now, zone) }
    var at by remember { mutableLongStateOf(plan?.at?.takeIf { it >= now + LiveDateLogic.SOONEST } ?: quick.first()) }
    Text(
        if (plan == null) "It shows under Starting soon, and people can ask to be told. Orbit reminds you 15 minutes before." else "Planned for ${liveDateLabel(context, plan.at, now)}. ${LiveDateLogic.asked(plan.asked ?: 0)}.",
        color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm)
    )
    LiveField(title, "What is it about?", 80, Modifier.fillMaxWidth(), onValue = onTitle)
    Spacer(Modifier.height(OrbitSpace.sm))
    quick.forEach { q ->
        Column(Modifier.noRippleClickable(role = Role.RadioButton) { at = q }.semantics { selected = q == at }) {
            DateRule()
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(LiveDateLogic.label(q, now, zone, h24), color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, modifier = Modifier.weight(1f))
                if (q == at) Icon(Ph.CheckBold, null, tint = OrbitSignal, modifier = Modifier.size(21.dp))
            }
        }
    }
    DateRule()
    Text("Another time", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xs))
    val days = remember(now) { LiveDateLogic.days(now, zone) }
    val day = LiveDateLogic.startOf(at, zone)
    LiveChips(days.map { LiveDateLogic.dayName(it, now, zone, short = true) }, LiveDateLogic.dayName(day, now, zone, short = true), onSelect = { name -> at = LiveDateLogic.moved(at, days.first { LiveDateLogic.dayName(it, now, zone, short = true) == name }, now, zone) })
    Spacer(Modifier.height(OrbitSpace.xs))
    val times = remember(now, day) { LiveDateLogic.times(day, now, zone) }
    val shown = androidx.compose.foundation.lazy.rememberLazyListState()
    // The chosen time is in view, with a bit of what comes before it.
    LaunchedEffect(day, at) { shown.scrollToItem((times.indexOfLast { it <= at } - 1).coerceAtLeast(0)) }
    LiveChips(times.map { LiveDateLogic.time(it, zone, h24) }, LiveDateLogic.time(at, zone, h24), onSelect = { t -> times.firstOrNull { LiveDateLogic.time(it, zone, h24) == t }?.let { at = it } }, state = shown)
    Spacer(Modifier.height(OrbitSpace.md))
    val ready = title.isNotBlank() && !busy
    LiveButton(if (title.isBlank()) "Add a title first" else if (plan?.at == at) "Save" else "${if (plan == null) "Schedule for" else "Change to"} ${LiveDateLogic.label(at, now, zone, h24)}", Modifier.fillMaxWidth(), enabled = ready) { onSet(at) }
    if (plan != null) { Spacer(Modifier.height(10.dp)); LiveButton("Cancel this schedule", Modifier.fillMaxWidth(), quiet = true, enabled = !busy, onClick = onDrop) }
}

/** Everything around [LiveDateSheet]: what is planned already, saving and calling off. [draft] is what they set up last. */
@Composable
internal fun LivePlanner(dates: LiveDates, draft: LiveStudioDraft, onTitle: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var tries by remember { mutableStateOf(0) }
    LaunchedEffect(tries) { dates.load() }
    val known = dates.list
    var title by remember(known == null) { mutableStateOf(dates.mine?.title ?: draft.title) }
    var dropping by remember { mutableStateOf(false) }
    // One each. Saving without knowing about the one there is would replace it unseen.
    if (known == null) LiveSheet("Schedule", onClose) {
        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { if (dates.failed) ErrorState("Couldn't load your plan", "Check your connection and try again.", onRetry = { tries++ }) else OrbitLoader() }
    } else LiveDateSheet(
        dates.mine, title, dates.busy, onTitle = { title = it },
        onSet = { at -> dates.set(title, draft.topic, draft.visibility, at) { onTitle(title.trim()); Notice.show("Scheduled for ${liveDateLabel(context, at)}"); onClose() } },
        onDrop = { dropping = true }, onClose = onClose
    )
    val mine = dates.mine
    if (dropping && mine != null) LiveDropPlan(mine, onYes = { dropping = false; dates.drop { Notice.show("Schedule cancelled"); onClose() } }, onNo = { dropping = false })
}
