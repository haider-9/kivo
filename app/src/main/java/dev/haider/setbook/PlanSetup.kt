package dev.haider.setbook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun PlanOption(title: String, detail: String, selected: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = choose).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Hint(detail)
        }
    }
}

@Composable
fun ColumnScope.ProfileForm(book: Book): TrainingProfile? {
    val prefs = book.prefs
    val existing = prefs.profile
    var age by rememberSaveable { mutableStateOf(existing?.age?.toString().orEmpty()) }
    var height by rememberSaveable { mutableStateOf(existing?.heightCm?.let(::number).orEmpty()) }
    var weight by rememberSaveable { mutableStateOf(existing?.kg?.let(prefs::display).orEmpty()) }
    var gender by rememberSaveable { mutableStateOf(existing?.gender.orEmpty()) }
    Title("Your details")
    Hint("Saved on this device for both plans. Your training choices set the workload.")
    Gap()
    Field(age, "Age in years", kind = KeyboardType.Number) { age = it.take(3) }
    Gap(8)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(weight, "Weight (${prefs.unit})", Modifier.weight(1f), KeyboardType.Decimal) { weight = it.take(8) }
        Field(height, "Height (cm)", Modifier.weight(1f), KeyboardType.Decimal) { height = it.take(6) }
    }
    Gap()
    Text("Gender")
    Choices(listOf("Male", "Female", "Nonbinary", "Prefer not to say"), gender) { gender = it }
    val years = age.toIntOrNull()
    val cm = height.replace(',', '.').toDoubleOrNull()
    val kg = if (existing != null && weight == prefs.display(existing.kg)) existing.kg
        else weight.replace(',', '.').toDoubleOrNull()?.let(prefs::toKg)
    val valid = years != null && years in 1..120 && cm != null && cm in 30.0..300.0 &&
        kg != null && kg in 1.0..1000.0
    if (!valid && age.isNotEmpty() && weight.isNotEmpty() && height.isNotEmpty())
        Hint("Check age (1–120), height (30–300 cm) and weight (${prefs.display(1.0)}–${prefs.display(1000.0)} ${prefs.unit}).")
    Gap()
    return if (valid && gender.isNotEmpty()) TrainingProfile(years, kg, cm, gender) else null
}

@Composable
fun ColumnScope.GymSetup(vm: Coach, book: Book, close: () -> Unit) {
    val saved = book.prefs.gymPlan
    var step by rememberSaveable { mutableIntStateOf(0) }
    var level by rememberSaveable { mutableStateOf(saved?.level ?: GymLevel.BEGINNER) }
    var minutes by rememberSaveable { mutableIntStateOf(saved?.minutes ?: 45) }
    var strength by rememberSaveable { mutableStateOf(saved?.strength ?: false) }
    var confirm by remember { mutableStateOf(false) }
    val plan = GymPlan(level, minutes, strength)
    val week = remember(plan) { plan.week() }
    fun back() { if (step > 0) step-- else close() }
    BackHandler { back() }
    Top("Build a gym week", ::back)
    val form = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var draft by rememberSaveable { mutableStateOf<TrainingProfile?>(null) }
    if (step == 0) {
        Page {
            Heading("Choose your level")
            Gap()
            GymLevel.entries.forEach { item ->
                PlanOption(item.title, "${item.sessions} days per week · ${item.sets} sets · ${clock(item.rest.toLong())} base rest",
                    level == item) { level = item }
            }
        }
        Footer { Primary("Continue") { step = 1 } }
        return
    }
    if (step == 1) {
        form.SaveableStateProvider("gym-profile") {
            Page {
                val profile = ProfileForm(book)
                Title("Training goal")
                Choices(listOf("Balanced", "Strength"), if (strength) "Strength" else "Balanced") { strength = it == "Strength" }
                Gap()
                Title("Time per workout")
                Choices(listOf("30 min", "45 min", "60 min", "75 min"), "$minutes min") { minutes = it.substringBefore(' ').toInt() }
                Gap()
                Hint("Strength uses fewer reps on the first lifts and adds 30 seconds of rest.")
                Gap()
                Primary("Generate my week", enabled = profile != null) {
                    if (profile != null) {
                        draft = profile
                        step = 2
                    }
                }
            }
        }
        return
    }
    if (confirm) Confirm("Use this gym week?",
        "This replaces the repeating Monday–Sunday routine. Individual date edits, saved routines, active sessions and logs stay in place.",
        "Use week", { confirm = false }) {
        vm.change(book.copy(week = week, prefs = book.prefs.copy(gymPlan = plan, profile = draft, rest = week.first().rest)))
        close()
    }
    Page {
        Heading(level.title)
        Hint("${level.sessions} training days · ${clock(week.first().rest.toLong())} rest between sets")
        Gap()
        week.forEachIndexed { i, day ->
            Title("${java.time.DayOfWeek.of(i + 1).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)} · ${day.title}")
            day.moves.forEach { ItemRow(it.name, end = "${it.sets} × ${it.reps}") }
            Gap()
        }
        if (book.dates.isNotEmpty()) Hint("Date-specific workouts will still take priority.")
    }
    Footer { Primary("Use this week", Icons.Rounded.Check) { confirm = true } }
}
