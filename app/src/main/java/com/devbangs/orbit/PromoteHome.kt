package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PromoteTab { Create, Dashboard, Mine }
private enum class PromoteSheet { Creatives, Destination, Cta, Audience, Budget, Info, Preview, Confirm }
private enum class CheckState { Idle, Checking, Passed }

private val DETAILS = mapOf(
    "about" to ("About Promote" to "Choose a goal and the videos you want to promote, then decide where people should go when they tap your button. Orbit reviews each promotion before it appears in the feed. No payment is taken in this build."),
    "check" to ("Content check" to "Check your selected videos against Orbit's advertising rules before you pay. Changing your selected videos resets this check."),
    "audience" to ("Define your audience" to "Orbit can choose an audience for your goal, or you can choose the gender, ages, interests and location of the people who see your videos."),
    "budget" to ("Set budget and duration" to "Your promotion cost is your daily budget multiplied by the number of days. Results are estimates and are not guaranteed."),
    "preview" to ("Preview" to "See how your promoted video will appear in the Orbit feed, with your chosen button."),
    "deductions" to ("Price deductions" to "Your available Promote balance is taken off the cost of this promotion before you pay."),
    "programme" to ("Orbit Promote Programme" to "Promote shows your videos to more people in Discover. Promoted videos are labelled, reviewed by Orbit, and can be stopped at any time."),
    "payment" to ("Orbit payment terms" to "You pay the daily budget for the duration you choose, less any Promote balance applied. Review the price details before confirming payment."),
    "advertising" to ("Orbit Advertising Policy" to "Promoted videos must follow Orbit's community rules and must not mislead viewers about the product, service or destination."),
    "politics" to ("Orbit Politics and Elections Policy" to "Orbit does not allow paid political advertising or promotions by political figures and entities. Promoted content must not interfere with elections."),
)

@Composable
internal fun PromoteHome(state: OrbitState, startTab: Int, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val videos = remember(state.yourOrbitPosts) { sendable(state.yourOrbitPosts) }
    val prefs = remember { context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE) }
    val bioLink = prefs.getString("profile_link", "").orEmpty()
    val handle = prefs.getString("handle", "").orEmpty()
    var tab by remember { mutableStateOf(if (startTab == 1) PromoteTab.Dashboard else PromoteTab.Create) }
    var goal by remember { mutableStateOf(PromoteGoal.Sales) }
    var objectiveOn by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(videos.map { it.key }) {
        if (selected.isEmpty() && videos.isNotEmpty()) selected = videos.take(4).map { it.key }
        selected = selected.filter { key -> videos.any { it.key == key } }
    }
    var sheet by remember { mutableStateOf<PromoteSheet?>(null) }
    var dest by remember { mutableStateOf(if (bioLink.isBlank()) PromoteDest.Profile else PromoteDest.Bio) }
    var url by remember { mutableStateOf("") }
    var draftDest by remember { mutableStateOf(dest) }
    var draftUrl by remember { mutableStateOf("") }
    var cta by remember { mutableStateOf(PromoteForm.ctas.first()) }
    var custom by remember { mutableStateOf(false) }
    var gender by remember { mutableStateOf("Everyone") }
    var ages by remember { mutableStateOf(listOf("18–24", "25–34")) }
    var interests by remember { mutableStateOf(listOf("Music")) }
    var location by remember { mutableStateOf("Everywhere") }
    var customDaily by remember { mutableDoubleStateOf(9.0) }
    var customDays by remember { mutableIntStateOf(1) }
    var packMode by remember { mutableStateOf(false) }
    var packId by remember { mutableIntStateOf(0) }
    var check by remember { mutableStateOf(CheckState.Idle) }
    var infoKey by remember { mutableStateOf("about") }
    var budgetDraft by remember { mutableStateOf("9.00") }
    var audienceBefore by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableIntStateOf(0) }
    var prices by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val daily = PromoteForm.daily(packMode, packId, customDaily)
    val days = PromoteForm.days(packMode, packId, customDays)
    val subtotal = PromoteForm.subtotal(daily, days)
    val deduction = PromoteForm.deduction(subtotal)
    val total = PromoteForm.total(subtotal)
    val valid = PromoteForm.valid(objectiveOn, selected.size, dest, url, custom, ages, bioLink)
    val picked = videos.filter { it.key in selected }

    LaunchedEffect(check, selected) {
        if (check != CheckState.Checking) return@LaunchedEffect
        delay(1_200)
        check = CheckState.Passed
    }

    fun closeSheet() {
        if (sheet == PromoteSheet.Audience && ages.isEmpty()) {
            ages = listOf("18–24", "25–34")
            custom = audienceBefore
        }
        sheet = null
    }
    fun showInfo(key: String) { infoKey = key; sheet = PromoteSheet.Info }
    fun go(next: PromoteTab) { tab = next; sheet = null; prices = false }
    fun toggle(key: String) {
        selected = if (key in selected) selected - key else selected + key
        check = CheckState.Idle
    }
    fun pay() {
        if (!valid || paying) return
        paying = true
        scope.launch {
            val planDays = PromoteForm.launchDays(days)
            var launched = false
            var problem: String? = null
            for (post in picked) {
                val got = LaunchApi.start(context, post, LaunchPlan(planDays, location == "Everywhere", goal.launch))
                if (got.got != null) launched = true else problem = got.refusal ?: problem
            }
            Launches.refresh(context)
            paying = false
            sheet = null
            prices = false
            if (launched) success = true
            else Notice.show(problem ?: "Couldn't send. Try again.")
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            PromoteHeader(onBack) { showInfo("about") }
            PromoteTabs(tab, ::go)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    tab == PromoteTab.Dashboard -> PromoteDashboard(Modifier.fillMaxSize())
                    tab == PromoteTab.Mine -> PromoteMine(Modifier.fillMaxSize(), onOpen)
                    success -> PromoteSuccess(selected.size, goal, daily, days, total, onMine = { success = false; go(PromoteTab.Mine) }) { success = false }
                    videos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!state.yourOrbitReady) OrbitLoader()
                        else EmptyState("Nothing to send yet", "Post a video everyone can see, and it can go further.", "Create", { state.promoting = emptyList(); state.createOpen = true }, icon = Ph.TargetBold)
                    }
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.sm), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                        GoalCard(goal, objectiveOn, { goal = it; objectiveOn = true }) { objectiveOn = true }
                        CreativesCard(videos, selected, check, ::toggle, { sheet = PromoteSheet.Creatives }, { showInfo("check") }) {
                            if (selected.isNotEmpty() && check == CheckState.Idle) check = CheckState.Checking
                        }
                        DestCard(dest, PromoteForm.destinationUrl(dest, bioLink, url, handle)) {
                            draftDest = dest; draftUrl = url; sheet = PromoteSheet.Destination
                        }
                        CtaCard(cta) { sheet = PromoteSheet.Cta }
                        PromotionCard(
                            goal, packMode, packId, daily, days, custom, gender, ages, interests, location, subtotal,
                            onPackMode = { packMode = it }, onPack = { packId = it },
                            onDefault = { custom = false }, onOwn = { audienceBefore = custom; custom = true; sheet = PromoteSheet.Audience },
                            onDaily = { customDaily = it }, onDays = { customDays = it },
                            onEditBudget = { budgetDraft = String.format(java.util.Locale.US, "%.2f", daily); sheet = PromoteSheet.Budget },
                            onInfo = ::showInfo
                        )
                        PreviewCard(selected.isNotEmpty(), { showInfo("preview") }) { previewIndex = 0; sheet = PromoteSheet.Preview }
                        DeductionsCard(deduction) { showInfo("deductions") }
                        TermsCard(::showInfo)
                        Spacer(Modifier.height(OrbitSpace.sm))
                    }
                }
            }
            if (tab == PromoteTab.Create && !success && videos.isNotEmpty()) {
                PayBar(total, daily, days, subtotal, deduction, prices, { prices = !prices }, valid && !paying, paying) {
                    prices = false; sheet = PromoteSheet.Confirm
                }
            }
        }

        when (sheet) {
            PromoteSheet.Creatives -> PromoteSheetFrame("Which one goes further?", ::closeSheet) {
                Text("${selected.size} of ${videos.size} selected", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(bottom = OrbitSpace.sm))
                videos.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                        row.forEach { post ->
                            Column(Modifier.weight(1f)) {
                                CreativeThumb(post, post.key in selected, Modifier.fillMaxWidth()) { toggle(post.key) }
                                Text(LaunchWords.name(post), color = c.muted, style = OrbitText.meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = OrbitSpace.xxs))
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            PromoteSheet.Destination -> PromoteSheetFrame("Destination link", ::closeSheet, doneEnabled = draftDest != PromoteDest.Custom || PromoteForm.validUrl(draftUrl), onDone = {
                dest = draftDest; url = draftUrl.trim(); closeSheet()
            }) {
                PromoteDest.entries.forEach { option ->
                    SheetOption(option.label, draftDest == option) { draftDest = option }
                }
                if (draftDest == PromoteDest.Custom) {
                    Text("Website or store URL", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xs))
                    Field(draftUrl, { draftUrl = it.take(300) }, "https://example.com", KeyboardType.Uri)
                    if (draftUrl.isNotBlank() && !PromoteForm.validUrl(draftUrl)) Text("Enter a full link starting with https://", color = c.clay, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                } else {
                    val shown = PromoteForm.destinationUrl(draftDest, bioLink.ifBlank { "Add a link on your profile" }, url, handle)
                    Text(shown, color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xs))
                }
            }
            PromoteSheet.Cta -> PromoteSheetFrame("Call to action", ::closeSheet) {
                PromoteForm.ctas.forEach { option -> SheetOption(option, cta == option) { cta = option } }
            }
            PromoteSheet.Audience -> PromoteSheetFrame("Create your own audience", ::closeSheet, doneEnabled = ages.isNotEmpty(), onDone = { custom = true; sheet = null }) {
                ChipGroup("Gender", PromoteForm.genders, setOf(gender)) { gender = it }
                ChipGroup("Age", PromoteForm.ages, ages.toSet()) { ages = flip(ages, it) }
                if (ages.isEmpty()) Text("Choose at least one age range.", color = c.clay, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                ChipGroup("Interests", PromoteForm.interests, interests.toSet()) { interests = flip(interests, it) }
                ChipGroup("Location", PromoteForm.locations, setOf(location)) { location = it }
            }
            PromoteSheet.Budget -> PromoteSheetFrame("Daily budget", ::closeSheet, doneEnabled = PromoteForm.budgetDraftValid(budgetDraft), onDone = {
                customDaily = PromoteForm.parseBudget(budgetDraft); closeSheet()
            }) {
                Text("Amount per day (USD)", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(bottom = OrbitSpace.xs))
                Field(budgetDraft, { budgetDraft = it.take(8) }, "9.00", KeyboardType.Decimal)
                Text("Enter an amount from \$1.00 to \$100.00.", color = if (PromoteForm.budgetDraftValid(budgetDraft)) c.muted else c.clay, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
            }
            PromoteSheet.Preview -> PromoteSheetFrame("Preview", ::closeSheet) {
                val idx = previewIndex.coerceIn(0, (picked.size - 1).coerceAtLeast(0))
                val post = picked.getOrNull(idx)
                FeedPreview(post, handle.ifBlank { "you" }, cta) { Notice.show("This button opens ${dest.label.lowercase()}") }
                if (picked.size > 1) Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.Center) {
                    picked.forEachIndexed { i, _ ->
                        Box(Modifier.size(OrbitSpace.xl).noRippleClickable(role = Role.Button) { previewIndex = i }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(OrbitSpace.xs).clip(CircleShape).background(if (i == idx) c.ink else c.line))
                        }
                    }
                }
                Text("Opens ${dest.label.lowercase()}", color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = OrbitSpace.xs))
            }
            PromoteSheet.Confirm -> PromoteSheetFrame("Confirm payment", ::closeSheet, doneLabel = "Confirm and pay ${PromoteForm.usd(total)}", doneEnabled = valid && !paying, onDone = ::pay) {
                Column(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.md), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(PromoteForm.usd(total), color = c.ink, style = OrbitText.display.merge(OrbitType.tabular))
                    Text("Total to pay", color = c.muted, style = OrbitText.body)
                }
                PriceLine("Goal", goal.title)
                PriceLine("Videos", selected.size.toString())
                PriceLine("Budget", PromoteForm.usd(daily) + " / day")
                PriceLine("Duration", PromoteForm.daysWord(days))
                PriceLine("Subtotal", PromoteForm.usd(subtotal))
                PriceLine("Promote balance", "-" + PromoteForm.usd(deduction))
                Text("No payment will be taken. Your videos are sent for review.", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.sm))
            }
            PromoteSheet.Info -> {
                val (title, body) = DETAILS[infoKey] ?: DETAILS.getValue("about")
                PromoteSheetFrame(title, ::closeSheet) { Text(body, color = c.ink, style = OrbitText.body) }
            }
            null -> {}
        }
    }
}

private fun flip(list: List<String>, v: String) = if (v in list) list - v else list + v

@Composable
private fun PromoteHeader(onBack: () -> Unit, onInfo: () -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(horizontal = OrbitSpace.xs)) {
        OrbitIconButton(Ph.ArrowLeftBold, "Back", Modifier.align(Alignment.CenterStart), onClick = onBack)
        Text("Promote", color = c.ink, style = OrbitText.section, modifier = Modifier.align(Alignment.Center).semantics { heading() })
        OrbitIconButton(Ph.InfoBold, "About Promote", Modifier.align(Alignment.CenterEnd), onClick = onInfo)
    }
}

@Composable
private fun PromoteTabs(tab: PromoteTab, onTab: (PromoteTab) -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xs).height(OrbitFrame.tab)) {
        PromoteTab.entries.forEach { item ->
            val on = item == tab
            Box(
                Modifier.weight(1f).fillMaxWidth().height(OrbitFrame.tab).noRippleClickable(role = Role.Tab) { onTab(item) }.semantics { selected = on },
                contentAlignment = Alignment.Center
            ) {
                Text(item.name, color = if (on) c.ink else c.muted, style = if (on) OrbitText.name else OrbitText.body)
                if (on) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = OrbitSpace.md).fillMaxWidth().height(2.dp).background(c.ink))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

@Composable
private fun PromoteCard(title: String, action: String? = null, onAction: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(OrbitSpace.md)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.xl), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
            if (action != null) Row(
                Modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onAction ?: {}).padding(start = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(action, color = c.muted, style = OrbitText.body)
                Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
            }
        }
        content()
    }
}

@Composable
private fun GoalCard(goal: PromoteGoal, objectiveOn: Boolean, onGoal: (PromoteGoal) -> Unit, onObjective: () -> Unit) {
    val c = OrbitTheme.colors
    PromoteCard("Choose your goal") {
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
            PromoteGoal.entries.forEach { g ->
                val on = g == goal
                Box(
                    Modifier.weight(g.chip.length.toFloat()).heightIn(min = OrbitSpace.xl).clip(RoundedCornerShape(OrbitRadius.compact))
                        .background(if (on) c.ink else c.ink.copy(alpha = OrbitAlpha.wash))
                        .noRippleClickable(role = Role.Button) { onGoal(g) }
                        .padding(horizontal = OrbitSpace.xxs, vertical = OrbitSpace.xs)
                        .semantics { selected = on },
                    contentAlignment = Alignment.Center
                ) { Text(g.chip, color = if (on) c.bg else c.muted, style = OrbitText.meta, maxLines = 1, softWrap = false) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.RadioButton, onClick = onObjective),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
        ) {
            Icon(goalIcon(goal), null, Modifier.size(OrbitIcon.bar), tint = c.ink)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    Text(goal.title, color = c.ink, style = OrbitText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                    goal.tag?.let {
                        Text(it, color = c.onSignal, style = OrbitText.micro, modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.compact)).background(c.signal).padding(horizontal = OrbitSpace.xs, vertical = 1.dp))
                    }
                }
                Text(goal.desc, color = c.muted, style = OrbitText.label)
            }
            RadioMark(objectiveOn)
        }
    }
}

private fun goalIcon(goal: PromoteGoal): ImageVector = when (goal) {
    PromoteGoal.Account -> Ph.PlayFill
    PromoteGoal.Sales -> Ph.GlobeBold
    PromoteGoal.Live -> Ph.BroadcastBold
    PromoteGoal.Leads -> Ph.UserBold
}

@Composable
private fun RadioMark(on: Boolean) {
    val c = OrbitTheme.colors
    Box(Modifier.size(22.dp).border(if (on) 7.dp else 2.dp, if (on) c.ink else c.muted, CircleShape).background(c.raised, CircleShape))
}

@Composable
private fun CreativesCard(videos: List<FeedPost>, selected: List<String>, check: CheckState, onToggle: (String) -> Unit, onAll: () -> Unit, onInfo: () -> Unit, onCheck: () -> Unit) {
    val c = OrbitTheme.colors
    PromoteCard("Which one goes further?", PromoteForm.creativesWord(selected.size), onAll) {
        Row(Modifier.padding(top = OrbitSpace.sm).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            videos.forEach { post -> CreativeThumb(post, post.key in selected, Modifier.width(80.dp)) { onToggle(post.key) } }
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Icon(Ph.InfoBold, "About content check", Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onInfo).padding(OrbitSpace.sm), tint = c.ink)
            Text("Send selected creatives for content check before placing ads", color = c.muted, style = OrbitText.label, modifier = Modifier.weight(1f))
            val passed = check == CheckState.Passed
            Box(
                Modifier.heightIn(min = OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.pill))
                    .background(if (passed) c.signal else c.bg)
                    .noRippleClickable(enabled = selected.isNotEmpty() && check == CheckState.Idle, role = Role.Button, onClick = onCheck)
                    .padding(horizontal = OrbitSpace.sm),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    when (check) { CheckState.Checking -> "Checking…"; CheckState.Passed -> "Passed"; CheckState.Idle -> "Content check" },
                    color = if (selected.isEmpty()) c.muted else c.ink, style = OrbitText.label
                )
            }
        }
    }
}

@Composable
private fun CreativeThumb(post: FeedPost, selected: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid)
            .then(if (selected) Modifier.border(1.5.dp, c.ink, RoundedCornerShape(OrbitRadius.compact)) else Modifier)
            .noRippleClickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = LaunchWords.name(post) + ", ${post.viewCount} views" + if (selected) ", chosen" else "" }
    ) {
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(OrbitSpace.xxs).size(20.dp).clip(CircleShape)
                .background(if (selected) c.ink else OrbitVoid.copy(alpha = OrbitAlpha.control))
                .border(1.5.dp, OrbitBone, CircleShape),
            contentAlignment = Alignment.Center
        ) { if (selected) Icon(Ph.CheckBold, null, Modifier.size(12.dp), tint = OrbitBone) }
        Row(Modifier.align(Alignment.BottomEnd).padding(OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(Ph.PlayFill, null, Modifier.size(11.dp), tint = OrbitBone)
            Text(LaunchWords.number(post.viewCount), color = OrbitBone, style = OrbitText.meta.copy(shadow = overVideoShadow()))
        }
    }
}

@Composable
private fun DestCard(dest: PromoteDest, url: String, onEdit: () -> Unit) {
    val c = OrbitTheme.colors
    PromoteCard("Enter your destination link", "Edit", onEdit) {
        Row(Modifier.padding(top = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Icon(if (dest == PromoteDest.Profile) Ph.UserBold else Ph.LinkBold, null, Modifier.size(OrbitIcon.bar), tint = c.ink)
            Column(Modifier.weight(1f)) {
                Text(dest.label, color = c.ink, style = OrbitText.body)
                Text(url.ifBlank { "Add a link on your profile" }, color = c.muted, style = OrbitText.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CtaCard(cta: String, onEdit: () -> Unit) {
    PromoteCard("Choose call to action", "Edit", onEdit) {
        Text(cta, color = OrbitTheme.colors.ink, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.sm))
    }
}

@Composable
private fun PromotionCard(
    goal: PromoteGoal, packMode: Boolean, packId: Int, daily: Double, days: Int, custom: Boolean,
    gender: String, ages: List<String>, interests: List<String>, location: String, subtotal: Double,
    onPackMode: (Boolean) -> Unit, onPack: (Int) -> Unit, onDefault: () -> Unit, onOwn: () -> Unit,
    onDaily: (Double) -> Unit, onDays: (Int) -> Unit, onEditBudget: () -> Unit, onInfo: (String) -> Unit,
) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(OrbitSpace.md)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (packMode) "Promotion packs" else "Custom promotion", color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
            Row(Modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button) { onPackMode(!packMode) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
                Icon(Ph.ArrowsLeftRightBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
                Text(if (packMode) "Custom" else "Pack", color = c.muted, style = OrbitText.body)
            }
        }
        Text("Results shown are estimates", color = c.muted, style = OrbitText.label)
        if (packMode) Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            PromoteForm.packs.forEachIndexed { i, pack ->
                val on = i == packId
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(OrbitRadius.compact)).background(if (on) c.bg else c.raised)
                        .border(if (on) 2.dp else 1.dp, if (on) c.ink else c.line, RoundedCornerShape(OrbitRadius.compact))
                        .noRippleClickable(role = Role.Button) { onPack(i) }.padding(OrbitSpace.sm).semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(pack.name, color = c.ink, style = OrbitText.body)
                    Text(PromoteForm.usd(pack.total.toDouble()), color = c.ink, style = OrbitText.section.merge(OrbitType.tabular), modifier = Modifier.padding(vertical = OrbitSpace.xxs))
                    Text(PromoteForm.daysWord(pack.days), color = c.muted, style = OrbitText.meta)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.bg).padding(OrbitSpace.md)) {
            Text(PromoteForm.estimate(goal, subtotal, custom), color = c.ink, style = OrbitText.display.merge(OrbitType.tabular))
            Text(goal.estimateLabel, color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xxs))
        }
        SectionInfo("Define your audience") { onInfo("audience") }
        Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.RadioButton, onClick = onDefault), verticalAlignment = Alignment.CenterVertically) {
            Text("Default audience (Orbit chooses for you)", color = c.ink, style = OrbitText.body, modifier = Modifier.weight(1f))
            RadioMark(!custom)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onOwn), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Create your own", color = c.ink, style = OrbitText.body)
                if (custom) Text(PromoteForm.audienceText(true, gender, ages, interests, location), color = c.muted, style = OrbitText.label)
            }
            Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        SectionInfo("Set budget and duration") { onInfo("budget") }
        Text("Budget", color = c.ink, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PromoteForm.usd(daily) + " Per day", color = c.ink, style = OrbitText.label)
            if (!packMode) OrbitIconButton(Ph.PencilSimpleBold, "Enter daily budget", disc = 32.dp, glyph = 16.dp, onClick = onEditBudget)
        }
        if (!packMode) Slider(
            value = daily.toFloat(), onValueChange = { onDaily(PromoteForm.roundMoney(it.toDouble())) },
            valueRange = PromoteForm.BUDGET_MIN.toFloat()..PromoteForm.BUDGET_MAX.toFloat(),
            colors = SliderDefaults.colors(thumbColor = c.raised, activeTrackColor = c.ink, inactiveTrackColor = c.line)
        )
        val low = daily < 5
        Row(
            Modifier.fillMaxWidth().padding(top = OrbitSpace.xs).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.bg).padding(OrbitSpace.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
        ) {
            Icon(if (low) Ph.WarningBold else Ph.ThumbsUpBold, null, Modifier.size(OrbitIcon.button), tint = if (low) c.clay else c.muted)
            Text(if (low) "Budget is low. Try \$5.00 or more per day." else "Budget likely to reach desired results", color = if (low) c.clay else c.muted, style = OrbitText.label)
        }
        Text("Duration", color = c.ink, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xl))
        Text(PromoteForm.daysWord(days), color = c.ink, style = OrbitText.label)
        if (!packMode) Slider(
            value = days.toFloat(), onValueChange = { onDays(it.toInt().coerceIn(PromoteForm.DAYS_MIN, PromoteForm.DAYS_MAX)) },
            valueRange = PromoteForm.DAYS_MIN.toFloat()..PromoteForm.DAYS_MAX.toFloat(), steps = PromoteForm.DAYS_MAX - PromoteForm.DAYS_MIN - 1,
            colors = SliderDefaults.colors(thumbColor = c.raised, activeTrackColor = c.ink, inactiveTrackColor = c.line)
        )
    }
}

@Composable
private fun SectionInfo(title: String, onInfo: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.padding(top = OrbitSpace.xl), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
        Text(title, color = c.muted, style = OrbitText.body)
        Icon(Ph.InfoBold, "About $title", Modifier.size(OrbitIcon.small).noRippleClickable(role = Role.Button, onClick = onInfo), tint = c.muted)
    }
}

@Composable
private fun PreviewCard(enabled: Boolean, onInfo: () -> Unit, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input))
            .heightIn(min = OrbitSpace.touch).noRippleClickable(enabled = enabled, role = Role.Button, onClick = onOpen).padding(horizontal = OrbitSpace.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Preview", color = c.ink, style = OrbitText.section, modifier = Modifier.semantics { heading() })
        Icon(Ph.InfoBold, "About preview", Modifier.padding(start = OrbitSpace.xxs).size(OrbitIcon.small).noRippleClickable(role = Role.Button, onClick = onInfo), tint = c.muted)
        Spacer(Modifier.weight(1f))
        Icon(Ph.CaretRightBold, "Open feed preview", Modifier.size(OrbitIcon.small), tint = c.muted)
    }
}

@Composable
private fun DeductionsCard(deduction: Double, onInfo: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(OrbitSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
            Text("Price deductions", color = c.ink, style = OrbitText.section, modifier = Modifier.semantics { heading() })
            Icon(Ph.InfoBold, "About price deductions", Modifier.size(OrbitIcon.small).noRippleClickable(role = Role.Button, onClick = onInfo), tint = c.muted)
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Your Promote balance", color = c.muted, style = OrbitText.body)
            Text("-" + PromoteForm.usd(deduction), color = c.ink, style = OrbitText.body.merge(OrbitType.tabular))
        }
    }
}

@Composable
private fun TermsCard(onInfo: (String) -> Unit) {
    val c = OrbitTheme.colors
    PromoteCard("Terms") {
        Text("By continuing, you agree to the Orbit Promote Programme, payment terms and Advertising Policy.", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.sm))
        Row(Modifier.padding(top = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            TermLink("Programme") { onInfo("programme") }
            TermLink("Payment") { onInfo("payment") }
            TermLink("Advertising") { onInfo("advertising") }
        }
        Text("Orbit does not allow paid political ads. By continuing, you agree to the Orbit Politics and Elections Policy.", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.sm))
        TermLink("Politics and elections") { onInfo("politics") }
    }
}

@Composable
private fun TermLink(label: String, onClick: () -> Unit) {
    Text(label, color = OrbitTheme.colors.ink, style = OrbitText.label, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onClick).padding(vertical = OrbitSpace.xs))
}

@Composable
private fun PayBar(total: Double, daily: Double, days: Int, subtotal: Double, deduction: Double, prices: Boolean, onPrices: () -> Unit, enabled: Boolean, busy: Boolean, onPay: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().background(c.raised).padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        if (prices) {
            PriceLine(PromoteForm.usd(daily) + " × " + PromoteForm.daysWord(days), PromoteForm.usd(subtotal))
            PriceLine("Promote balance", "-" + PromoteForm.usd(deduction))
            PriceLine("Total to pay", PromoteForm.usd(total))
            Box(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs).height(1.dp).background(c.line))
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)) {
            Column(Modifier.weight(1f)) {
                Text(PromoteForm.usd(total), color = c.ink, style = OrbitText.section.merge(OrbitType.tabular))
                Row(Modifier.noRippleClickable(role = Role.Button, onClick = onPrices).heightIn(min = OrbitSpace.touch), verticalAlignment = Alignment.CenterVertically) {
                    Text("See price details", color = c.muted, style = OrbitText.label)
                    Icon(if (prices) Ph.CaretDownBold else Ph.CaretUpBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
                }
            }
            OrbitButton("Pay", Modifier.width(148.dp), ButtonRole.Signal, ButtonSize.Large, enabled = enabled, busy = busy, onClick = onPay)
        }
    }
}

@Composable
private fun PriceLine(label: String, value: String) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.muted, style = OrbitText.body)
        Text(value, color = c.ink, style = OrbitText.body.merge(OrbitType.tabular))
    }
}

@Composable
private fun PromoteSuccess(count: Int, goal: PromoteGoal, daily: Double, days: Int, total: Double, onMine: () -> Unit, onAgain: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxSize().padding(horizontal = OrbitSpace.xl, vertical = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(c.signal), contentAlignment = Alignment.Center) {
            Icon(Ph.CheckBold, null, Modifier.size(OrbitIcon.bar), tint = c.onSignal)
        }
        Text("Promotion submitted", color = c.ink, style = OrbitText.title, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xs).semantics { heading() })
        Text("$count ${if (count == 1) "video" else "videos"} · ${goal.title}\n${PromoteForm.budgetText(daily, days)} · Total ${PromoteForm.usd(total)}", color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center)
        Spacer(Modifier.height(OrbitSpace.xl))
        OrbitButton("View my promotions", Modifier.fillMaxWidth(), ButtonRole.Signal, ButtonSize.Large, onClick = onMine)
        Spacer(Modifier.height(OrbitSpace.xs))
        OrbitButton("Create another", Modifier.fillMaxWidth(), ButtonRole.Quiet, ButtonSize.Large, onClick = onAgain)
    }
}

@Composable
private fun PromoteDashboard(modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = Launches.mine
    val c = OrbitTheme.colors
    Column(modifier.verticalScroll(rememberScrollState()).padding(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        when {
            mine == null && Launches.failed -> OfflineState({ scope.launch { Launches.refresh(context) } })
            mine == null -> Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
            mine.isEmpty() -> EmptyState("Nothing to show yet", "Promote a video, and what it reaches shows up here.", icon = Ph.TargetBold)
            else -> {
                val dash = PromoteForm.dashboard(mine)
                PromoteCard("Performance") {
                    Column(Modifier.padding(top = OrbitSpace.sm)) {
                        PriceLine("Views", LaunchWords.number(dash.views))
                        PriceLine("Reach", LaunchWords.number(dash.reach))
                        PriceLine("Clicks", LaunchWords.number(dash.clicks))
                        PriceLine("Follows", LaunchWords.number(dash.follows))
                        PriceLine("Likes", LaunchWords.number(dash.likes))
                    }
                    Text("Last 7 days", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                }
                PromoteCard("Daily views") {
                    val top = dash.daily.maxOf { it.second }.coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth().height(140.dp).padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.Bottom) {
                        dash.daily.forEach { (name, n) ->
                            Column(Modifier.weight(1f).fillMaxSize(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().height((112 * n / top).dp.coerceAtLeast(4.dp)).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink))
                                Text(name.removePrefix("Day "), color = c.muted, style = OrbitText.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromoteMine(modifier: Modifier, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = Launches.mine
    val c = OrbitTheme.colors
    Column(modifier.verticalScroll(rememberScrollState()).padding(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        when {
            mine == null && Launches.failed -> OfflineState({ scope.launch { Launches.refresh(context) } })
            mine == null -> Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
            mine.isEmpty() -> EmptyState("No promotions yet", "Create one, and it shows up here while it is reviewed and after it goes out.", icon = Ph.TargetBold)
            else -> PromoteCard("Your promotions") {
                mine.forEach { l ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).noRippleClickable(role = Role.Button) { onOpen(l.id) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
                    ) {
                        Box(Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = OrbitAlpha.wash))) {
                            l.post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), l.post.coverMs) }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(LaunchWords.name(l.post), color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(l.goal.label, color = c.muted, style = OrbitText.label)
                            Text("${LaunchWords.number(l.people)} views · Free", color = c.muted, style = OrbitText.label)
                        }
                        val active = l.state == LaunchState.Run
                        Text(
                            PromoteForm.status(l), color = c.ink, style = OrbitText.meta,
                            modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (active) c.signal else c.ink.copy(alpha = OrbitAlpha.fill)).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PromoteSheetFrame(title: String, onClose: () -> Unit, doneLabel: String = "Done", doneEnabled: Boolean = true, onDone: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control)).noRippleClickable(onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 720.dp).clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(c.bg)
                .noRippleClickable(onClick = {})
        ) {
            Row(Modifier.fillMaxWidth().padding(start = OrbitSpace.xl, end = OrbitSpace.md, top = OrbitSpace.md, bottom = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
                OrbitIconButton(Ph.XBold, "Close", onClick = onClose)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.xs), content = content)
            Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl)) {
                OrbitButton(doneLabel, Modifier.fillMaxWidth(), ButtonRole.Signal, ButtonSize.Large, enabled = doneEnabled, onClick = onDone ?: onClose)
            }
        }
    }
}

@Composable
private fun SheetOption(label: String, on: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).noRippleClickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = c.ink, style = OrbitText.body)
        RadioMark(on)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

@Composable
private fun Field(value: String, onValue: (String) -> Unit, hint: String, type: KeyboardType) {
    val c = OrbitTheme.colors
    BasicTextField(
        value, onValue, Modifier.fillMaxWidth().height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.compact)).padding(horizontal = OrbitSpace.sm),
        textStyle = OrbitText.body.copy(color = c.ink), cursorBrush = SolidColor(c.ink), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = c.muted, style = OrbitText.body)
                inner()
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(title: String, options: List<String>, chosen: Set<String>, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    Text(title, color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xs))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        options.forEach { option ->
            val on = option in chosen
            Box(
                Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(if (on) c.ink else c.ink.copy(alpha = OrbitAlpha.wash))
                    .noRippleClickable(role = Role.Button) { onPick(option) }.padding(horizontal = OrbitSpace.sm, vertical = OrbitSpace.xs).semantics { selected = on },
                contentAlignment = Alignment.Center
            ) { Text(option, color = if (on) c.bg else c.ink, style = OrbitText.body) }
        }
    }
}

@Composable
private fun FeedPreview(post: FeedPost?, handle: String, cta: String, onCta: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xl).aspectRatio(9f / 15f).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid)) {
        post?.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Text("Discover", color = OrbitBone, style = OrbitText.name, modifier = Modifier.align(Alignment.TopCenter).padding(top = OrbitSpace.md))
        Icon(Ph.HeartFill, null, Modifier.align(Alignment.BottomEnd).padding(end = OrbitSpace.md, bottom = 116.dp).size(26.dp), tint = OrbitBone)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(OrbitSpace.md), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Text("@$handle", color = OrbitBone, style = OrbitText.name)
            Text(post?.let { LaunchWords.name(it) } ?: "Your video", color = OrbitBone, style = OrbitText.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Promoted by @$handle", color = OrbitBone, style = OrbitText.meta)
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitSignal).noRippleClickable(role = Role.Button, onClick = onCta).padding(horizontal = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(cta, color = OrbitVoid, style = OrbitText.name)
                Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = OrbitVoid)
            }
        }
    }
}
