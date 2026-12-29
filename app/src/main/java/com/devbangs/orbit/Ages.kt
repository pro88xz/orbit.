package com.devbangs.orbit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

internal const val MIN_AGE = 13
internal const val GROWN_UP = 18
/** Goes up when the terms or the community guidelines change in a way people have to agree to again. */
internal const val RULES_VERSION = 1

/** A day in a calendar. Not java.time, which Android 7 doesn't have. */
internal data class Birthday(val year: Int, val month: Int, val day: Int) {
    val iso: String get() = "%04d-%02d-%02d".format(java.util.Locale.ROOT, year, month, day)
    val words: String get() = "$day ${MONTHS[month - 1]} $year"

    /** Whole years on [today]. Someone born on 29 February has their birthday on 1 March in other years, as on the server. */
    fun ageOn(today: Birthday): Int = today.year - year - if (today.month < month || (today.month == month && today.day < day)) 1 else 0

    companion object {
        val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

        fun today(): Birthday = Calendar.getInstance().let { Birthday(it[Calendar.YEAR], it[Calendar.MONTH] + 1, it[Calendar.DAY_OF_MONTH]) }

        /** Null for a day that doesn't exist, hasn't come yet, or is longer ago than anyone lives. */
        fun of(year: Int, month: Int, day: Int, today: Birthday = today()): Birthday? {
            if (month !in 1..12 || day < 1) return null
            val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
            if (day > when (month) { 2 -> if (leap) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }) return null
            return Birthday(year, month, day).takeIf { it.ageOn(today) in 0..119 }
        }

        fun parse(iso: String?): Birthday? = iso?.take(10)?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) -> of(y, m, d) }
    }
}

internal data class MyAge(val born: Birthday?, val group: String, val wanted: Birthday? = null, val closesAt: String? = null)

/** What the server knows about this person's age. The server decides what is allowed. This only keeps the app from offering the rest. */
internal object Ages {
    private const val GROUP = "age_group"
    private const val WAITING = "age_waiting"
    private const val REFUSED = "age_refused_at"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    var mine by mutableStateOf<MyAge?>(null)
        private set
    /** Signed in, and the server says the question is still open. */
    var asking by mutableStateOf(false)
        private set
    /** Just turned out to be 13 to 17, and hasn't been told yet what that changes. */
    var tellTeen by mutableStateOf(false)

    val limited: Boolean get() = mine.let { it != null && it.group != "adult" }

    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    /** What was known last time, so the right things are there without a connection. */
    fun load(c: Context) {
        mine = prefs(c).getString(GROUP, null)?.let { MyAge(null, it) }
        asking = false
    }

    fun known(c: Context): Boolean = prefs(c).getString(GROUP, null) != null

    fun forget(c: Context) {
        mine = null; asking = false; tellTeen = false
        prefs(c).edit().remove(GROUP).remove(WAITING).apply()
    }

    suspend fun check(c: Context) {
        if (Auth.email(c) == null) return
        when (val got = TrustApi.myAge(c)) {
            null -> Unit
            is TrustApi.AgeAnswer.Told -> { keep(c, got.age); prefs(c).edit().remove(WAITING).apply() }
            TrustApi.AgeAnswer.Open -> {
                // Given before the account was made. Send it now, unless somebody else has signed in since.
                val said = waiting(c)
                if (said != null && tell(c, said) == null) return
                asking = true
            }
        }
    }

    private fun keep(c: Context, age: MyAge) {
        mine = age
        asking = false
        prefs(c).edit().putString(GROUP, age.group).apply()
    }

    /** Null when it was saved, otherwise what to tell the person. */
    suspend fun tell(c: Context, born: Birthday): String? {
        TrustApi.setBirthDate(c, born)?.let { return it }
        val got = TrustApi.myAge(c) as? TrustApi.AgeAnswer.Told ?: return "Couldn't reach Orbit. Try again."
        keep(c, got.age)
        prefs(c).edit().remove(WAITING).apply()
        if (got.age.group == "teen") tellTeen = true
        // A closed account's videos leave the public folder.
        if (got.age.group == "child") TrustApi.settleMedia(c)
        return null
    }

    /** Null when it is done or with a person, otherwise what to tell them. */
    suspend fun fix(c: Context, born: Birthday, why: String): String? {
        val before = mine?.group
        TrustApi.fixBirthDate(c, born, why)?.let { return it }
        (TrustApi.myAge(c) as? TrustApi.AgeAnswer.Told)?.let { keep(c, it.age) }
        if (mine?.group != before) TrustApi.settleMedia(c)
        return null
    }

    // Before there is an account

    /** Kept on the phone until the account it belongs to exists, and only for that email. */
    fun wait(c: Context, email: String, born: Birthday) = prefs(c).edit().putString(WAITING, "${email.trim().lowercase()}|${born.iso}").apply()

    private fun waiting(c: Context): Birthday? = waitingFor(prefs(c).getString(WAITING, null), Auth.email(c))

    fun waitingFor(kept: String?, email: String?): Birthday? =
        kept?.split("|")?.takeIf { it.size == 2 && email != null && it[0] == email.trim().lowercase() }?.let { Birthday.parse(it[1]) }

    /** Someone on this phone said they are under 13. Going back and choosing another year shouldn't work, for a day. */
    fun refuse(c: Context) = prefs(c).edit().putLong(REFUSED, System.currentTimeMillis()).apply()
    fun refused(c: Context, now: Long = System.currentTimeMillis()): Boolean = now - prefs(c).getLong(REFUSED, 0L) in 0 until DAY_MS
}

// Asking

/** Day, month and year, in words that can't be mixed up. Numbers only, so any phone can type them. */
@Composable
internal fun BirthdayFields(day: String, month: String, year: String, onDay: (String) -> Unit, onMonth: (String) -> Unit, onYear: (String) -> Unit, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        DateField(day, "Day", 2, Modifier.weight(1f)) { v -> onDay(v); if (v.length == 2 && day.length < 2) focus.moveFocus(FocusDirection.Next) }
        DateField(month, "Month", 2, Modifier.weight(1f)) { v -> onMonth(v); if (v.length == 2 && month.length < 2) focus.moveFocus(FocusDirection.Next) }
        DateField(year, "Year", 4, Modifier.weight(1.4f), onDone, onYear)
    }
}

@Composable
private fun DateField(value: String, label: String, max: Int, modifier: Modifier, onDone: (() -> Unit)? = null, onValue: (String) -> Unit) {
    val c = OrbitTheme.colors
    TextField(
        value, { v -> onValue(v.filter { it in '0'..'9' }.take(max)) }, modifier, label = { Text(label) }, singleLine = true,
        textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        colors = TextFieldDefaults.colors(
            focusedTextColor = c.ink, unfocusedTextColor = c.ink, cursorColor = c.ink, focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = c.ink, unfocusedIndicatorColor = c.line, focusedLabelColor = c.muted, unfocusedLabelColor = c.muted
        )
    )
}

internal fun birthdayFrom(day: String, month: String, year: String): Birthday? =
    if (year.length != 4) null else Birthday.of(year.toInt(), month.toIntOrNull() ?: 0, day.toIntOrNull() ?: 0)

/** One big sentence, what it means, and what to do. The same shape as choosing a username. */
@Composable
internal fun AgePage(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val c = OrbitTheme.colors
    if (onBack != null) BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = OrbitSpace.md)
    ) {
        if (onBack != null) Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onBack).padding(vertical = 12.dp).size(24.dp))
        else Spacer(Modifier.height(48.dp))
        Spacer(Modifier.height(OrbitSpace.xxl))
        Text(title, color = c.ink, fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp)
        Spacer(Modifier.height(OrbitSpace.lg))
        content()
    }
}

@Composable
private fun Words(text: String) = Text(text, color = OrbitTheme.colors.muted, fontSize = OrbitType.body, lineHeight = 22.sp)

/**
 * Asks once, shows what was understood, and only then goes on. It never says beforehand which answer opens what.
 * [onBorn] saves it and returns what went wrong, if anything. [onYoung] is for someone under 13 who has no account yet.
 */
@Composable
internal fun AgeSteps(onBorn: suspend (Birthday) -> String?, onYoung: (() -> Unit)?, onBack: (() -> Unit)?, leave: String, onLeave: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var day by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var sure by rememberSaveable { mutableStateOf(false) }
    var refused by remember { mutableStateOf(Ages.refused(context)) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val born = birthdayFrom(day, month, year)
    AgeStepsPage(
        day, month, year, { day = it; problem = null }, { month = it; problem = null }, { year = it; problem = null }, born.takeIf { sure }, refused, busy, problem,
        onNext = { if (born == null) problem = "That date doesn't look right. Check the day, month and year." else sure = true },
        onChange = { sure = false; problem = null },
        onSure = {
            val b = born ?: return@AgeStepsPage
            if (onYoung != null && b.ageOn(Birthday.today()) < MIN_AGE) {
                Ages.refuse(context)
                refused = true
                return@AgeStepsPage
            }
            busy = true
            scope.launch {
                problem = onBorn(b)
                busy = false
            }
        },
        onBack = onBack, leave = leave, onLeave = { if (refused && onYoung != null) onYoung() else onLeave() }
    )
}

@Composable
internal fun AgeStepsPage(
    day: String, month: String, year: String, onDay: (String) -> Unit, onMonth: (String) -> Unit, onYear: (String) -> Unit,
    sure: Birthday?, refused: Boolean, busy: Boolean, problem: String?, onNext: () -> Unit, onChange: () -> Unit, onSure: () -> Unit,
    onBack: (() -> Unit)?, leave: String, onLeave: () -> Unit
) {
    val c = OrbitTheme.colors
    when {
        refused -> AgePage("Not just\nyet.", null) {
            Words("Someone on this phone said they are under $MIN_AGE. Orbit accounts are for people aged $MIN_AGE and over.")
            Spacer(Modifier.height(OrbitSpace.sm))
            Words("You can still watch without an account.")
            Spacer(Modifier.height(OrbitSpace.xl))
            TrustButton(leave, Modifier.fillMaxWidth(), onClick = onLeave)
        }
        sure != null -> AgePage("You're ${sure.ageOn(Birthday.today())}.", onChange) {
            Text("Born ${sure.words}. Is that right?", color = c.ink, fontSize = OrbitType.section)
            problem?.let { Text(it, color = c.clay, fontSize = OrbitType.body, modifier = Modifier.padding(top = OrbitSpace.sm)) }
            Spacer(Modifier.height(OrbitSpace.xl))
            TrustButton(if (busy) "Please wait" else "Yes, that's right", Modifier.fillMaxWidth(), enabled = !busy, onClick = onSure)
            Spacer(Modifier.height(OrbitSpace.xs))
            TrustButton("Change it", Modifier.fillMaxWidth(), filled = false, enabled = !busy, onClick = onChange)
            Spacer(Modifier.height(OrbitSpace.lg))
            AgreeLine()
        }
        else -> AgePage("When were\nyou born?", onBack) {
            Words("Nobody else on Orbit can see this.")
            Spacer(Modifier.height(OrbitSpace.lg))
            BirthdayFields(day, month, year, onDay, onMonth, onYear, onNext)
            problem?.let { Text(it, color = c.clay, fontSize = OrbitType.body, modifier = Modifier.padding(top = OrbitSpace.sm)) }
            Spacer(Modifier.height(OrbitSpace.xl))
            TrustButton("Continue", Modifier.fillMaxWidth(), enabled = day.isNotEmpty() && month.isNotEmpty() && year.length == 4, onClick = onNext)
            if (onBack == null) {
                Spacer(Modifier.height(OrbitSpace.xs))
                TrustButton(leave, Modifier.fillMaxWidth(), filled = false, onClick = onLeave)
            }
        }
    }
}

/** Under 18, told once, and always there in Settings. */
internal val TEEN_LIMITS = listOf(
    "Only friends can message you. Friends are people you follow who follow you back.",
    "You can't host a live or join one on camera. You can still watch and comment.",
    "Nearby is off, and your videos never show a place.",
    "Promote is closed: you can't send a video further, and you aren't shown promoted ones."
)

@Composable
internal fun TeenPage(onDone: () -> Unit) {
    AgePage("Until you're\n$GROWN_UP.", null) {
        TEEN_LIMITS.forEach { LimitLine(it) }
        Words("Everything else works the same. These end by themselves on your birthday.")
        Spacer(Modifier.height(OrbitSpace.xl))
        TrustButton("Got it", Modifier.fillMaxWidth(), onClick = onDone)
    }
}

@Composable
internal fun LimitLine(text: String) {
    val c = OrbitTheme.colors
    Row(Modifier.padding(bottom = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm), verticalAlignment = Alignment.Top) {
        Icon(Ph.ShieldCheckBold, null, tint = c.ink, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Text(text, color = c.ink, fontSize = OrbitType.body, lineHeight = 21.sp)
    }
}

// An account that belongs to someone under 13

@Composable
internal fun ClosedAccountScreen(age: MyAge, onLogOut: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf("closed") }
    LaunchedEffect(Unit) { while (true) { delay(60_000); Ages.check(context) } }
    when (page) {
        "fix" -> FixBirthdayScreen({ page = "closed" }) { page = "closed" }
        "delete" -> DeleteAccountScreen(deviceHandle(context), onDeleted) { page = "closed" }
        else -> ClosedAccountPage(age, { page = "fix" }, { page = "delete" }, onLogOut)
    }
}

@Composable
internal fun ClosedAccountPage(age: MyAge, onFix: () -> Unit, onDelete: () -> Unit, onLogOut: () -> Unit) {
    AgePage("This account\nis closed.", null) {
        Words("Orbit accounts are for people aged $MIN_AGE and over. Nobody else can see your profile or your videos now.")
        Spacer(Modifier.height(OrbitSpace.sm))
        Words(
            when {
                age.wanted != null -> "You asked to correct your date of birth. A person is looking at it, and nothing is deleted while you wait."
                age.closesAt != null -> "It will be deleted for good on ${dayWords(age.closesAt)}."
                else -> "It will be deleted for good after 14 days."
            }
        )
        Spacer(Modifier.height(OrbitSpace.xl))
        if (age.wanted == null) {
            TrustButton("I entered the wrong date", Modifier.fillMaxWidth(), onClick = onFix)
            Spacer(Modifier.height(OrbitSpace.xs))
        }
        TrustButton("Log out", Modifier.fillMaxWidth(), filled = false, onClick = onLogOut)
        Spacer(Modifier.height(OrbitSpace.xs))
        TrustButton("Delete it now", Modifier.fillMaxWidth(), filled = false, danger = true, onClick = onDelete)
    }
}

internal fun dayWords(iso: String): String = java.text.SimpleDateFormat("d MMMM", java.util.Locale.ENGLISH).format(java.util.Date(LiveLogic.parseTimeMs(iso)))

@Composable
internal fun FixBirthdayScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var day by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var why by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    FixBirthdayPage(day, month, year, why, { day = it; problem = null }, { month = it; problem = null }, { year = it; problem = null }, { why = it; problem = null }, busy, problem, onBack) {
        val born = birthdayFrom(day, month, year)
        if (born == null) { problem = "That date doesn't look right. Check the day, month and year."; return@FixBirthdayPage }
        busy = true
        scope.launch {
            problem = Ages.fix(context, born, why)
            busy = false
            if (problem == null) {
                Notice.show(if (Ages.mine?.wanted != null) "Sent. A person will look at it." else "Date of birth changed")
                onDone()
            }
        }
    }
}

@Composable
internal fun FixBirthdayPage(
    day: String, month: String, year: String, why: String, onDay: (String) -> Unit, onMonth: (String) -> Unit, onYear: (String) -> Unit, onWhy: (String) -> Unit,
    busy: Boolean, problem: String?, onBack: () -> Unit, onSend: () -> Unit
) {
    val c = OrbitTheme.colors
    TrustPage("Correct your date of birth", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.md)) {
            Text("If the right date makes you older, a person at Orbit checks it first. They see your ages, not the dates.", color = c.muted, fontSize = OrbitType.body, lineHeight = 21.sp)
            BirthdayFields(day, month, year, onDay, onMonth, onYear) {}
            AnswerArea {
                Text("What went wrong?", color = c.ink, style = OrbitText.label)
                TrustField(why, "For example: I typed the wrong year", 500, lines = 3, onValue = onWhy)
                problem?.let { Text(it, color = c.clay, style = OrbitText.body) }
                TrustButton(if (busy) "Sending" else "Send", Modifier.fillMaxWidth(), enabled = !busy && year.length == 4, onClick = onSend)
            }
        }
    }
}
