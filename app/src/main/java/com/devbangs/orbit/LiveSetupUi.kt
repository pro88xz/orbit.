package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val Quiet = OrbitBone.copy(alpha = 0.60f)

/** The picture people see in the live list, in the shape they see it. */
@Composable
internal fun LiveCoverTile(cover: String, busy: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(OrbitRadius.compact)
    Box(
        Modifier.size(width = OrbitSpace.touch, height = 64.dp).clip(shape).background(OrbitBone.copy(alpha = 0.10f)).border(2.dp, if (cover.isBlank()) OrbitBone.copy(alpha = 0.24f) else OrbitBone, shape)
            .noRippleClickable(enabled = !busy, role = Role.Button, onClickLabel = if (cover.isBlank()) "Add a cover" else "Change the cover", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when {
            busy -> OrbitLoader(diameter = OrbitSpace.xl)
            cover.isNotBlank() -> RemotePicture(LiveCover.url(cover), Modifier.fillMaxSize())
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Ph.ImageBold, null, tint = OrbitBone, modifier = Modifier.size(OrbitSpace.lg))
                Text("Cover", color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = OrbitSpace.xxs))
            }
        }
    }
}

/** How far along the setup is, and the one thing that would help most. */
internal data class LiveReady(val done: Int, val of: Int, val hint: String)

internal object LiveSetupLogic {
    /** Null until the moderators and words have been read, so it never says something is missing that isn't. */
    fun ready(d: LiveStudioDraft, rules: LiveRules?): LiveReady? {
        if (rules == null) return null
        val steps = listOf(
            d.title.isNotBlank() to "Add a title so people know why to join.",
            d.cover.isNotBlank() to "Add a cover so people notice you.",
            rules.mods.isNotEmpty() to "Add a moderator to help with comments.",
            rules.words.isNotEmpty() to "Add words to block."
        )
        return LiveReady(steps.count { it.first }, steps.size, steps.firstOrNull { !it.first }?.second ?: "You're set.")
    }
}

@Composable
internal fun LiveReadyLine(ready: LiveReady?) {
    if (ready == null) return
    Box(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = OrbitBone, fontWeight = FontWeight.Bold)); append("${ready.done} of ${ready.of} ready. "); pop(); append(ready.hint)
        },
        color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.sm)
    )
}

/** Everything a host sets once and finds again next time. */
@Composable
internal fun LiveSettingsSheet(d: LiveStudioDraft, rules: LiveRules?, onChange: (LiveStudioDraft) -> Unit, onOpen: (StudioPanel) -> Unit, onClose: () -> Unit) {
    LiveSheet("Live settings", onClose) {
        LiveSheetRow(Ph.ImageBold, "Cover", "What people see in the list", more = true) { onOpen(StudioPanel.Cover) }
        LiveSheetRow(Ph.FileTextBold, "Rules", d.rules.ifBlank { "People see these once, when they join" }, more = true) { onOpen(StudioPanel.Rules) }
        LiveSheetRow(Ph.ShieldCheckBold, "Moderators", "They can mute, remove and check questions", end = rules?.let { "${it.mods.size} of ${LiveSafetyLogic.MAX_MODS}" }) { onOpen(StudioPanel.Mods) }
        LiveSheetRow(Ph.ChatCircleBold, "Comment safety", "Blocked words and slow mode", end = rules?.let { if (it.words.size == 1) "1 word" else "${it.words.size} words" }) { onOpen(StudioPanel.Comments) }
        LiveSheetRow(Ph.GlobeBold, "Who can watch", end = LiveAudience.of(d.visibility).label) { onOpen(StudioPanel.Audience) }
        LiveSheetRow(Ph.ChartBarBold, "Prepared poll and question", end = "${listOf(d.plan.hasPoll, d.plan.question.isNotBlank()).count { it }} ready") { onOpen(StudioPanel.Plan) }
        LiveToggle("Guests on stage", "People can ask to join, and you can invite", d.allowGuests) { onChange(d.copy(allowGuests = it)) }
        LiveToggle("Tell my followers", "One alert when you go live", d.tellFollowers) { onChange(d.copy(tellFollowers = it)) }
    }
}

@Composable
internal fun LiveAudienceSheet(chosen: String, onPick: (String) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
    LiveSheet("Who can watch", onClose, onBack) {
        LiveAudience.entries.forEach { a ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).noRippleClickable(role = Role.RadioButton) { onPick(a.id) }.padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                    Text(a.hint, color = Quiet, fontSize = OrbitType.label)
                }
                if (a.id == chosen) Icon(Ph.CheckBold, "Chosen", tint = OrbitSignal, modifier = Modifier.size(OrbitSpace.lg))
            }
        }
    }
}

@Composable
internal fun LiveRulesTextSheet(rules: String, onSave: (String) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(rules) }
    LiveSheet("Rules", onClose, onBack) {
        Text("People see these once, when they join.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
        LiveField(text, "Be kind. Ask one thing at a time.", 120) { text = it }
        Spacer(Modifier.height(OrbitSpace.sm))
        LiveButton("Save", Modifier.fillMaxWidth()) { onSave(LiveToolLogic.clean(text, 120)) }
    }
}

@Composable
internal fun LivePlanSheet(plan: LivePlan, onSave: (LivePlan) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
    var question by remember { mutableStateOf(plan.question) }
    var poll by remember { mutableStateOf(plan.pollQuestion) }
    var options by remember { mutableStateOf(plan.pollOptions.let { if (it.size < 2) listOf("", "") else it }) }
    val started = poll.isNotBlank() || options.any { it.isNotBlank() }
    val ready = !started || LiveLogic.validPoll(poll, options)
    LiveSheet("Prepare", onClose, onBack) {
        Text("Ready before you start, one tap during the live.", color = Quiet, fontSize = OrbitType.label)
        PlanHeading("Poll")
        LiveField(poll, "Ask something", 140) { poll = it }
        options.forEachIndexed { i, option ->
            Spacer(Modifier.height(OrbitSpace.xs))
            LiveField(option, "Option ${i + 1}", 40) { typed -> options = options.toMutableList().also { it[i] = typed } }
        }
        if (options.size < 4) LiveButton("Add option", Modifier.padding(top = OrbitSpace.xs), quiet = true) { options = options + "" }
        if (!ready) Text("A poll needs a question and at least two different options.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xs))
        PlanHeading("First question")
        Text("Starts the conversation while people arrive.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.xs))
        LiveField(question, "What is everyone cooking today?", 140) { question = it }
        Spacer(Modifier.height(OrbitSpace.md))
        LiveButton("Save", Modifier.fillMaxWidth(), enabled = ready) {
            onSave(LivePlan(LiveToolLogic.clean(question, 140), LiveToolLogic.clean(poll, 140), if (started) options.map { it.trim() }.filter { it.isNotEmpty() } else emptyList()))
        }
    }
}

@Composable
private fun PlanHeading(text: String) = Text(text, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.lg, bottom = OrbitSpace.xs))

/** Orbit stopped while they were live, and their live is still on. */
@Composable
internal fun LiveLeftDialog(live: LiveStream, onBack: () -> Unit, onEnd: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        LiveConfirm(
            "You're still live", if (live.title.isBlank()) "Orbit stopped, but your live is still on." else "Orbit stopped, but \u201C${live.title}\u201D is still on.",
            yes = "Go back in", no = "End live", onYes = onBack, onNo = onEnd
        )
    }
}
