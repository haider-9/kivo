package dev.haider.setbook

import android.Manifest
import androidx.activity.compose.BackHandler
import android.content.pm.PackageManager
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

@Composable
fun ColumnScope.RunningHome(
    book: Book, today: LocalDate, setup: () -> Unit, schedule: () -> Unit,
    custom: () -> Unit, start: (ScheduledRun) -> Unit, resume: () -> Unit
) {
    val program = book.running.program
    val active = book.running.active
    val runs = program?.schedule.orEmpty().filter { it.recipe != null }.sortedBy { it.date }
    val due = runs.firstOrNull { it.date == today && it.status == RunStatus.UPCOMING }
    val next = runs.firstOrNull { it.date > today && it.status == RunStatus.UPCOMING }
    Page {
        Gap(10)
        Hint(today.label("EEEE, d MMMM"))
        Heading("Running")
        Gap(16)
        if (active != null) {
            Panel {
                Title(active.dayNumber?.let { "Day $it" } ?: "Custom intervals")
                Hint("${clock(active.activeMillis / 1000)} active · ${active.status.name.lowercase()}")
                Gap()
                Primary("Open session", Icons.Rounded.PlayArrow, onClick = resume)
            }
            Gap()
        }
        if (program == null) {
            Title("30-day run & walk")
            Hint("Choose your intensity and preview your walk, jog and run intervals.")
            Gap()
            Primary("Create running plan", Icons.AutoMirrored.Rounded.DirectionsRun, active == null, setup)
        } else {
            Title(program.preferences.track.label() + " · 30-day plan")
            Gap()
            when {
                program.paused -> Hint("Plan paused")
                active != null -> Unit
                due != null -> Panel {
                    Title("Day ${due.dayNumber} · ${clock(due.recipe!!.totalSeconds.toLong())}")
                    Hint(due.recipe.breakdown())
                    Gap()
                    Primary("Start run", Icons.Rounded.PlayArrow) { start(due) }
                }
                else -> {
                    val completed = runs.firstOrNull { it.date == today && it.status != RunStatus.UPCOMING }
                    Hint(completed?.let { "Day ${it.dayNumber} · ${it.status.name.lowercase()}" } ?: "Recovery day")
                    next?.let { Hint("Next run · ${it.date.label()} · ${clock(it.recipe!!.totalSeconds.toLong())}") }
                }
            }
            Gap()
            ItemRow("Running schedule", "View sessions and change your plan", "Open", schedule)
            if (active == null) TextButton(onClick = setup) { Text("Create a new running plan") }
        }
        Gap()
        Line()
        Gap()
        Soft("Custom intervals", enabled = active == null, onClick = custom)
        val recent = book.running.attempts.filter { it.endedAt > 0 }.maxByOrNull { it.startedAt }
        recent?.let {
            Gap(18)
            Title("Last run")
            Hint("${it.localDate.label()} · ${clock(it.activeMillis / 1000)} active · ${it.status.name.lowercase()}")
        }
    }
}

private fun RunTrack.label() = name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

private fun RunRecipe.breakdown(): String {
    val rounds = phases.groupBy { it.round }
    val steps = rounds.values.first().joinToString(" · ") { "${it.movement.name.lowercase()} ${it.seconds}s" }
    return "${rounds.size} rounds of $steps"
}

@Composable
fun ColumnScope.RunningSetup(vm: Coach, b: Book, close: () -> Unit, enrolled: () -> Unit,
                             openCustom: () -> Unit, initialDate: LocalDate) {
    var track by rememberSaveable { mutableStateOf(b.running.program?.preferences?.track ?: RunTrack.EASY) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf<TrainingProfile?>(null) }
    var limit by rememberSaveable { mutableIntStateOf(b.running.program?.preferences?.effortLimit ?: 0) }
    var light by rememberSaveable { mutableStateOf(false) }
    val form = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun back() { if (step == 0) close() else step-- }
    BackHandler { back() }
    Top("Running plan", ::back)
    if (step == 0) {
        Page {
            Heading("Choose intensity")
            Gap()
            val cues = listOf("New or returning · comfortable walking", "Can jog for 10 minutes",
                "Regular runner · 20–30 minutes", "Experienced · 40+ minutes and intervals")
            RunTrack.entries.forEach { level ->
                val times = durationFor(level)
                val first = RunPlanGenerator.template(level, 1).recipe!!
                PlanOption(level.label(), "${cues[level.ordinal]}\n${clock(times.first().toLong())}–${clock(times.last().toLong())} · ${first.breakdown()}",
                    level == track) { track = level }
            }
            Gap()
            Hint("When unsure, start with Easy. Ultra Hard is for experienced runners and does not guarantee faster weight loss.")
            TextButton(openCustom) { Text("Try a shorter walking session") }
        }
        Footer { Primary("Continue") { step = 1 } }
        return
    }
    if (step == 1) {
        form.SaveableStateProvider("run-profile") {
            Page {
                val profile = ProfileForm(b)
                Title("Comfortable effort")
                Hint("Choose how long to jog and run before walking again. Shorter efforts add walking time.")
                val options = mapOf("Full interval" to 0, "30 sec" to 30, "1 min" to 60, "2 min" to 120, "4 min" to 240)
                Choices(options.keys.toList(), options.entries.firstOrNull { it.value == limit }?.key.orEmpty()) {
                    limit = options.getValue(it)
                }
                Gap()
                Choices(listOf("3 runs a week", "2 runs a week"), if (light) "2 runs a week" else "3 runs a week") {
                    light = it.startsWith("2")
                }
                Gap()
                Primary("Generate intervals", enabled = profile != null) { draft = profile; step = 2 }
            }
        }
        return
    }
    var start by rememberSaveable { mutableStateOf(initialDate.toString()) }
    var goal by rememberSaveable { mutableStateOf("Consistency") }
    var indoor by rememberSaveable { mutableStateOf(true) }
    var voice by rememberSaveable { mutableStateOf(true) }
    var vibration by rememberSaveable { mutableStateOf(true) }
    var reminders by rememberSaveable { mutableStateOf(false) }
    var cue by rememberSaveable { mutableStateOf(true) }
    var countdown by rememberSaveable { mutableStateOf(false) }
    var available by rememberSaveable { mutableStateOf((1..7).toSet()) }
    var confirmReplace by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        reminders = it
        if (!it) vm.message = "Enable notifications to receive running reminders."
    }
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    val context=LocalContext.current
    var previewEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var voiceStatus by rememberSaveable { mutableStateOf("") }
    DisposableEffect(Unit) {
        onDispose { previewEngine?.stop();previewEngine?.shutdown() }
    }
    fun previewVoice() {
        val current=previewEngine
        if(current!=null) {
            val locale=java.util.Locale.getDefault()
            val voice=current.voices?.firstOrNull { it.locale.language==locale.language && !it.isNetworkConnectionRequired }
            if(voice==null) voiceStatus="No installed offline voice is available. Text and timer cues still work."
            else {current.voice=voice;current.speak("Walk for 90 seconds. Jog for 45 seconds.",TextToSpeech.QUEUE_FLUSH,null,"kivo-preview");voiceStatus="Previewing the installed offline voice."}
        } else {
            voiceStatus="Checking installed voices…"
            previewEngine=TextToSpeech(context) { status ->
                val engine=previewEngine
                if(status==TextToSpeech.SUCCESS && engine!=null) {
                    val locale=java.util.Locale.getDefault()
                    val offline=engine.voices?.firstOrNull { it.locale.language==locale.language && !it.isNetworkConnectionRequired }
                    if(offline==null) voiceStatus="No installed offline voice is available. Text and timer cues still work."
                    else {engine.voice=offline;engine.speak("Walk for 90 seconds. Jog for 45 seconds.",TextToSpeech.QUEUE_FLUSH,null,"kivo-preview");voiceStatus="Previewing the installed offline voice."}
                } else voiceStatus="Speech is unavailable. The visible timer and local tones remain available."
            }
        }
    }
    val p = RunPreferences(
        mode = if (light) RunMode.LIGHT_OVERLAY else RunMode.RUNNING_ONLY,
        startDate = LocalDate.parse(start), track = track, daysAvailable = available,
        indoor = indoor, reminders = reminders, goal = goal, voice = voice, vibration = vibration,
        cues = cue, countdown = countdown, effortLimit = limit
    )
    val recent = remember(b.running.attempts) {
        b.running.attempts.filter { it.endedAt > 0 }.map { it.localDate }.toSet()
    }
    val generated = remember(p, recent) { RunPlanGenerator.schedule(p, recent) }
    val sessions = generated.filter { it.recipe != null }
    val valid = sessions.size == (if (light) 9 else 13) && p.startDate >= initialDate
    fun enrollNow() {
        val program = RunProgram(preferences = p, schedule = generated)
        vm.change(b.copy(prefs = b.prefs.copy(profile = draft), running = b.running.copy(program = program)))
        enrolled()
    }
    if (pickDate) DatePick(p.startDate, { pickDate = false }) { start = it.toString() }
    if (confirmReplace) Confirm("Replace running schedule?", "Your logged runs stay in the journal.",
        "Replace", { confirmReplace = false }, ::enrollNow)
    Page {
        Heading(track.label())
        Hint("${sessions.size} sessions · ends ${generated.maxOf { it.date }.label()}")
        Gap()
        sessions.firstOrNull()?.recipe?.let { first ->
            Panel {
                Title("First session · ${clock(first.totalSeconds.toLong())}")
                Hint("5 min warm-up walk")
                Text(first.breakdown())
                Hint("5 min cooldown walk")
            }
        }
        Gap(12);Across { Column(Modifier.weight(1f)){Title("Start date");Hint(LocalDate.parse(start).label("EEEE, d MMM yyyy"))};Soft("Change",onClick={pickDate=true}) }
        Gap(8);Choices(listOf("Consistency","Endurance","Weight management"),goal){goal=it}
        Gap(8);Title("Availability");Hint("Choose the days that work for you. The preview shifts run sessions while keeping at least one non-running day between runs.")
        WeekdayChoices(available){available=it}
        if (!valid) Hint("Choose a start date from today onward and enough available days for this schedule.")
        Gap(8);Choices(listOf("Indoor / treadmill","Outdoor"),if(indoor) "Indoor / treadmill" else "Outdoor"){indoor=it.startsWith("Indoor")}
        Gap(8);Toggle("Local reminder", reminders) { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else reminders = enabled
        }
        Toggle("Offline spoken phase cues",voice){voice=it}
        Toggle("Vibration at phase changes",vibration){vibration=it}
        Toggle("Short audio cues",cue){cue=it}
        Toggle("Short start countdown",countdown){countdown=it}
        Soft("Preview offline voice",onClick={previewVoice()})
        if(voiceStatus.isNotBlank()) Hint(voiceStatus)
        Gap(8);Hint("Effort cues: walk relaxed, jog conversationally, and keep faster running controlled. No sprints are required. Walk instead at any time. Stop if you feel pain, and seek professional advice about health concerns before beginning.")
        Gap(12);Soft(if(showPreview) "Hide 30-day preview" else "Preview all 30 days",onClick={showPreview=!showPreview})
        if(showPreview) {
            Gap(8);generated.forEach { item ->
                val title = "Day ${item.dayNumber} · ${item.date.label()}"
                val detail = item.recipe?.breakdown() ?: item.note.ifBlank { "Rest" }
                ItemRow(title, detail, item.recipe?.let { clock(it.totalSeconds.toLong()) }.orEmpty())
            }
        }
    }
    Footer {
        Primary("Save running plan", Icons.AutoMirrored.Rounded.DirectionsRun, valid && b.running.active == null) {
            if (b.running.program == null) enrollNow() else confirmReplace = true
        }
    }
}

@Composable private fun WeekdayChoices(value:Set<Int>,change:(Set<Int>)->Unit) {
    val names=listOf("M","T","W","T","F","S","S")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        names.forEachIndexed { i,name ->
            val day=i+1
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text(name,fontWeight=FontWeight.Bold)
                Checkbox(checked=day in value,onCheckedChange={yes->change(if(yes)value+day else value-day)},modifier=Modifier.size(48.dp))
            }
        }
    }
}

@Composable fun ColumnScope.RunningSchedule(vm:Coach,b:Book,close:()->Unit,onStart:(ScheduledRun)->Unit,onResume:()->Unit) {
    var pauseDialog by remember { mutableStateOf(false) }
    var changeTrack by remember { mutableStateOf(false) }
    var finishDialog by remember { mutableStateOf(false) }
    var trackChoice by remember { mutableStateOf(b.running.program?.preferences?.track?.name ?: RunTrack.EASY.name) }
    var editId by remember { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var pauseLength by remember { mutableIntStateOf(7) }
    var repeatWeek by remember { mutableIntStateOf(1) }
    val program=b.running.program
    if(program==null) { LaunchedEffect(Unit){close()};return }
    if(editId.isNotBlank()) {
        val item=program.schedule.firstOrNull { it.id==editId }
        if(item!=null) DatePick(item.date,{editId=""}) { newDate ->
            val recent=b.running.attempts.filter { it.status in setOf(RunStatus.COMPLETED,RunStatus.PARTIAL) }.map { it.localDate }.toSet()
            val next=runCatching { RunPlanGenerator.reschedule(program,item.id,newDate,recent) }.getOrNull()
            if(next==null) error="Choose a future available date with a full non-running day around it." else {vm.change(b.copy(running=b.running.copy(program=next)));error=""}
            editId=""
        }
    }
    if(pauseDialog) Confirm("Pause the running plan?","Future unstarted sessions move by $pauseLength days. Completed attempts and the original 30 plan days stay as they are.","Preview and shift",{pauseDialog=false}) {
        val next=RunPlanGenerator.pause(program,pauseLength)
        vm.change(b.copy(running=b.running.copy(program=next)));pauseDialog=false
    }
    if(changeTrack) Confirm("Change future sessions?","Unstarted sessions only will use $trackChoice recipes. Completed and active attempts keep their snapshots.","Update future",{changeTrack=false}) {
        val target=RunTrack.valueOf(trackChoice)
        vm.change(b.copy(running=b.running.copy(program=RunPlanGenerator.changeFutureTrack(program,target))))
        changeTrack=false
    }
    if(finishDialog) Confirm("Finish this plan?","Your runs stay in the journal. You can start another plan at any time.","Finish plan",{finishDialog=false}) {
        vm.change(b.copy(running=b.running.copy(program=null)));finishDialog=false;close()
    }
    val runs=program.schedule.filter { it.recipe!=null && !it.optional }
    val requiredDue=runs.filter { it.date<=LocalDate.now() }
    val complete=requiredDue.count { it.status==RunStatus.COMPLETED }
    val partial=requiredDue.count { it.status==RunStatus.PARTIAL }
    val skipped=requiredDue.count { it.status==RunStatus.SKIPPED }
    val finishDate=program.schedule.maxOfOrNull { it.date } ?: program.preferences.startDate
    Page {
        Gap(10);Top("Running plan",close)
        Gap(8);Title("Day ${program.schedule.filter { it.dayNumber in 1..30 && it.date<=LocalDate.now() }.maxOfOrNull { it.dayNumber } ?: 0} of 30")
        Hint("${program.preferences.track.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase)} · ${program.preferences.goal} focus · ends ${finishDate.label("EEE, d MMM yyyy")} · ${complete} complete, $partial partial, $skipped skipped")
        if(error.isNotBlank()) {Gap(6);Hint(error)}
        Gap(8);Across {
            if(program.paused) Soft("Resume plan",onClick={vm.change(b.copy(running=b.running.copy(program=RunPlanGenerator.resume(program))))})
            else Soft("Pause plan",onClick={pauseDialog=true})
            Soft("Repeat week $repeatWeek",onClick={val next=runCatching { RunPlanGenerator.repeatWeek(program,repeatWeek) }.getOrNull();if(next!=null)vm.change(b.copy(running=b.running.copy(program=next)))})
        }
        Gap(6);Choices((1..4).map { "Week $it" },"Week $repeatWeek"){repeatWeek=it.removePrefix("Week ").toInt()}
        Choices(listOf("Pause 3 days","Pause 7 days","Pause 14 days"),"Pause $pauseLength days"){pauseLength=it.removePrefix("Pause ").removeSuffix(" days").toInt()}
        Gap(8);Choices(RunTrack.entries.map { it.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase) },trackChoice.let { RunTrack.valueOf(it).name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase) }) { label->
            trackChoice=RunTrack.entries.first { it.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase)==label }.name;changeTrack=true
        }
        Gap(6);Soft("Finish plan and return to regular training",onClick={finishDialog=true})
        Gap(8);Hint("Adherence counts only required run sessions due so far. Day number is program position; optional recovery, rest and future entries are excluded.")
        program.schedule.sortedWith(compareBy<ScheduledRun> { it.date }.thenBy { it.dayNumber }).forEach { item ->
            val actual=when {
                item.status==RunStatus.UPCOMING && item.date<LocalDate.now() && item.recipe!=null -> "Missed · still unmarked"
                item.status==RunStatus.UPCOMING -> "Upcoming"
                else -> item.status.name.lowercase().replaceFirstChar(Char::uppercase)
            }
            val duration=item.recipe?.totalSeconds?.let { clock(it.toLong()) } ?: ""
            val kind = if (item.kind == RunKind.STRENGTH) "recovery" else item.kind.name.lowercase().replace('_', ' ')
            val notes=listOf(kind,duration,item.note.takeUnless { item.kind == RunKind.STRENGTH }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
            ItemRow("Day ${item.dayNumber} · ${item.date.label("EEE, d MMM")}",notes,actual) {
                selectedId=if(selectedId==item.id) "" else item.id
            }
            if(selectedId==item.id) {
                Gap(4)
                Panel {
                    Title("Day ${item.dayNumber} · ${item.date.label("EEEE, d MMMM")}")
                    Hint("${kind.replaceFirstChar(Char::uppercase)} · $actual${if(duration.isNotBlank()) " · $duration" else ""}")
                    item.recipe?.let { recipe ->
                        Gap(6);Hint("Interval breakdown · times are exact")
                        if(recipe.warmupSeconds>0) ItemRow("Warm-up · walk",clock(recipe.warmupSeconds.toLong()))
                        recipe.phases.forEach { phase ->
                            ItemRow("${phase.round.takeIf { it>0 }?.let { "Round $it · " }.orEmpty()}${phase.movement.name.lowercase().replaceFirstChar(Char::uppercase)}",clock(phase.seconds.toLong()))
                        }
                        if(recipe.cooldownSeconds>0) ItemRow("Cooldown · walk",clock(recipe.cooldownSeconds.toLong()))
                        Gap(6)
                        val active=b.running.active
                        if(active!=null && active.programId==program.id && active.scheduledId==item.id) Soft("Resume this run",onClick=onResume)
                        else if(item.status==RunStatus.UPCOMING && active==null && !program.paused && item.date==LocalDate.now()) Soft("Start this run",onClick={onStart(item)})
                    }
                    if(item.status==RunStatus.UPCOMING && item.recipe!=null) {
                        Across {
                            Soft("Reschedule",onClick={editId=item.id})
                            Soft("Skip",onClick={
                                val next=runCatching { RunPlanGenerator.skip(program,item.id) }.getOrNull()
                                if(next!=null) {vm.change(b.copy(running=b.running.copy(program=next)));selectedId=""}
                            })
                        }
                    }
                }
            }
        }
        Gap(12);Panel {
            Title("Day 30 recap")
            val baseline=program.baselineAttemptId?.let { id->b.running.attempts.firstOrNull { it.id==id } }
            val compare=b.running.attempts.firstOrNull { it.programId==program.id && it.dayNumber==30 && it.repeatIndex==0 && it.status==RunStatus.COMPLETED }
            if(baseline==null || compare==null) Hint("The recap appears after a completed Day 30 session. If there is no comparable baseline, it will show totals only.")
            else {
                val first=secondsByMovement(baseline.phaseResults);val last=secondsByMovement(compare.phaseResults)
                Hint("Day 1 · ${clock(baseline.activeMillis/1000)} · ${baseline.feeling?.name?.lowercase() ?: "no effort rating"}")
                Hint("Day 30 · ${clock(compare.activeMillis/1000)} · ${compare.feeling?.name?.lowercase() ?: "no effort rating"}")
                RunMovement.entries.forEach { move->Hint("${move.name.lowercase().replaceFirstChar(Char::uppercase)} · ${clock((first[move] ?: 0)/1000)} → ${clock((last[move] ?: 0)/1000)}") }
                if(baseline.phaseResults.any { it.skipped || it.performed!=it.planned } || compare.phaseResults.any { it.skipped || it.performed!=it.planned })
                    Hint("A skipped interval or walk substitution makes this comparison less like-for-like.")
                if(baseline.distanceMeters!=null && compare.distanceMeters!=null) {
                    if(baseline.distanceSource==compare.distanceSource) Hint("Distance · ${number(baseline.distanceMeters/1000.0)} km → ${number(compare.distanceMeters/1000.0)} km · same source")
                    else Hint("Distance was measured differently, so it is not compared.")
                }
            }
            Hint("Weight management also depends on eating habits. Kivo does not predict weight loss or calories burned.")
        }
    }
}

@Composable fun ColumnScope.CustomIntervals(walkingPreset: Boolean, close: () -> Unit, start: (RunRecipe, Boolean) -> Unit) {
    var indoor by rememberSaveable { mutableStateOf(true) }
    var warm by rememberSaveable { mutableStateOf(if (walkingPreset) "120" else "300") }
    var walk by rememberSaveable { mutableStateOf(if (walkingPreset) "300" else "60") }
    var jog by rememberSaveable { mutableStateOf(if (walkingPreset) "0" else "120") }
    var run by rememberSaveable { mutableStateOf("0") }
    var rounds by rememberSaveable { mutableStateOf(if (walkingPreset) "1" else "6") }
    var cool by rememberSaveable { mutableStateOf(if (walkingPreset) "120" else "300") }
    val recipe=runCatching { RunPlanGenerator.custom(warm.toInt(),walk.toInt(),jog.toInt(),run.toInt(),rounds.toInt(),cool.toInt()) }.getOrNull()
    Page { Gap(10);Top("Custom intervals",close);Hint("Enter seconds. Zero omits a phase. Custom sessions use the same player and history but never advance the 30-day plan.")
        Choices(listOf("Indoor / treadmill", "Outdoor"), if (indoor) "Indoor / treadmill" else "Outdoor") {
            indoor = it.startsWith("Indoor")
        }
        Soft("Use a shorter walk-only preset",onClick={warm="120";walk="300";jog="0";run="0";rounds="1";cool="120"})
        listOf("Warm-up walk" to warm,"Walk" to walk,"Jog" to jog,"Run" to run,"Rounds" to rounds,"Cooldown walk" to cool).forEach { (label,value)->
            Field(value,label,kind=androidx.compose.ui.text.input.KeyboardType.Number){next->when(label){"Warm-up walk"->warm=next;"Walk"->walk=next;"Jog"->jog=next;"Run"->run=next;"Rounds"->rounds=next;else->cool=next}}
        }
        Gap(8);Hint(recipe?.let { "Total · ${clock(it.totalSeconds.toLong())}" } ?: "Add a valid positive walk, jog or run phase. Durations and rounds must be within range.")
    }
    Footer { Primary("Start custom session",Icons.Rounded.PlayArrow,recipe!=null){recipe?.let { start(it, indoor) }} }
}

@Composable fun ColumnScope.RunPlayer(vm:Coach,id:String,close:()->Unit,onSummary:(String)->Unit) {
    val context= LocalContext.current
    val app=context.applicationContext as KivoApp
    val attempt=app.runs.currentAttempt(id)
    val state by app.runs.state.collectAsStateWithLifecycle()
    val countdown by app.runs.countdown.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf(false) }
    var discardDialog by remember { mutableStateOf(false) }
    var gpsMessage by rememberSaveable(id) { mutableStateOf("") }
    val gpsPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if(result.values.any { it }) { app.runs.enableGps(context,id);gpsMessage="GPS distance is on. Raw locations are used only in memory." }
        else gpsMessage="Location was not allowed. The timer continues without distance."
    }
    LaunchedEffect(id) { app.runs.attach(context,id) }
    if(attempt==null || state.done) {
        LaunchedEffect(id,state.done) { if(attempt!=null) onSummary(id) else close() }
        return
    }
    if(discardDialog) Confirm("Discard this session?","The running attempt and its checkpoint will be removed. Strength sessions, photos and earlier runs stay as they are.","Discard",{discardDialog=false}) {
        app.runs.discard(id);discardDialog=false;close()
    }
    val phases=attempt.recipe.flattened()
    val current=phases.getOrNull(state.phaseIndex)
    val next=phases.getOrNull(state.phaseIndex+1)
    Page {
        Gap(10);Top("Running",close,actions={Action(Icons.Rounded.MoreHoriz,"Session options"){options=true}})
        if(countdown!=null) {Gap(16);Hint("Starting in ${countdown}…")}
        Gap(24)
        Text((attempt.phaseMovementOverride ?: current?.movement)?.name?.lowercase()?.replaceFirstChar(Char::uppercase) ?: "Finished",fontSize=32.sp,fontWeight=FontWeight.Bold)
        Gap(8);Text(clock((state.remainingMillis+999)/1000),fontSize=58.sp,fontWeight=FontWeight.Bold)
        Hint("${next?.movement?.name?.lowercase()?.replaceFirstChar(Char::uppercase) ?: "Cooldown complete"}${next?.let { " · ${it.seconds} sec" } ?: ""}")
        Gap(18);LinearProgressIndicator(progress={if(phases.isEmpty()) 1f else state.phaseIndex.toFloat()/phases.size},modifier=Modifier.fillMaxWidth())
        Gap(12);Across { Hint("Round ${current?.round?.takeIf { it>0 } ?: 1} of ${phases.filter { it.round>0 }.maxOfOrNull { it.round } ?: 1}");Hint("Active · ${clock(state.activeMillis/1000)}") }
        Gap(24)
        if(state.paused) Primary("Resume",Icons.Rounded.PlayArrow){app.runs.resume(context,attempt,app.runs.gpsOptedIn)}
        else Primary("Pause",Icons.Rounded.Pause){app.runs.pause(id)}
        Gap(8);Across {
            Soft("Walk instead",enabled=!state.paused && current?.movement!=RunMovement.WALK,onClick={app.runs.walkInstead(id)})
            Soft("Skip phase",onClick={app.runs.skip(id)})
        }
        Gap(8);Soft("Save & exit",onClick={app.runs.saveAndExit(id);close()})
        if(!attempt.indoor && attempt.distanceSource!=DistanceSource.GPS) {
            Gap(8);Soft(if(app.runs.liveGps) "GPS distance on" else "Add outdoor GPS distance",enabled=!app.runs.liveGps,onClick={
                val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
                val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
                val enabled=runCatching { context.getSystemService(android.location.LocationManager::class.java).isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) }.getOrDefault(false)
                if(!enabled) gpsMessage="Turn on device location and try again. The timer keeps running."
                else if(fine||coarse) app.runs.enableGps(context,id) else gpsPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
            })
            if(gpsMessage.isNotBlank()) Hint(gpsMessage)
        }
        Gap(8);Soft("Finish early",onClick={options=true})
        Gap(8);Soft("Discard session",onClick={discardDialog=true})
        Gap(16);Hint("Walk at a relaxed pace. Keep jogs conversational and faster segments controlled. Stop if you feel pain.")
    }
    if(options) Confirm("Finish this session?","Save the completed work as a partial run and keep its recorded intervals.","Finish and save",{options=false}) {
        app.runs.finishEarly(id);options=false;onSummary(id)
    }
}

@Composable fun ColumnScope.RunSummary(vm:Coach,id:String,close:()->Unit) {
    val app=LocalContext.current.applicationContext as KivoApp
    val attempt=app.coach.book?.running?.attempts?.firstOrNull { it.id==id }
    var feeling by rememberSaveable(id) { mutableStateOf(attempt?.feeling?.name ?: "") }
    var notes by rememberSaveable(id) { mutableStateOf(attempt?.notes.orEmpty()) }
    var distance by rememberSaveable(id) { mutableStateOf(attempt?.distanceMeters?.let { number(it/1000.0) }.orEmpty()) }
    var incline by rememberSaveable(id) { mutableStateOf(attempt?.inclinePercent?.let(::number).orEmpty()) }
    if(attempt==null) { LaunchedEffect(id){close()};return }
    val movements=secondsByMovement(attempt.phaseResults)
    var pain by remember { mutableStateOf(false) }
    var easierConfirm by remember { mutableStateOf(false) }
    Page {
        Gap(10);Top("Run summary",close);Gap(8)
        Title(when(attempt.status){RunStatus.COMPLETED->"Session complete";else->"Partial session"})
        Hint("${attempt.localDate.label("EEEE, d MMM yyyy")} · active ${clock(attempt.activeMillis/1000)} · paused ${clock(attempt.pausedMillis/1000)}")
        Gap(8);Panel {
            RunMovement.entries.forEach { move->ItemRow(move.name.lowercase().replaceFirstChar(Char::uppercase),clock((movements[move] ?: 0L)/1000)) }
            val plannedByRound=attempt.recipe.flattened().filter { it.round>0 }.groupBy { it.round }
            val completedRounds=plannedByRound.count { (round,phases)->
                val actual=attempt.phaseResults.filter { it.round==round && !it.skipped }
                phases.all { planned ->
                    val order=attempt.recipe.flattened().indexOf(planned)
                    val rows=attempt.phaseResults.filter { it.order==order }
                    rows.isNotEmpty() && rows.none { it.skipped } && rows.sumOf { it.activeMillis }>=planned.seconds*1000L
                } && actual.map { it.order }.distinct().size==phases.size
            }
            ItemRow("Rounds completed","$completedRounds of ${plannedByRound.size}")
            attempt.distanceMeters?.let { ItemRow("Distance", "${number(it/1000.0)} km · ${attempt.distanceSource?.name?.lowercase()}") }
            attempt.distanceMeters?.takeIf { it>0 }?.let { ItemRow("Average pace",clock((attempt.activeMillis/1000.0*1000/it).toLong())+" / km") }
        }
        Gap(8);Title("How did it feel?");Choices(listOf("Easy","About right","Too hard","Pain"),feeling){feeling=it;pain=it=="Pain"}
        if(pain) Hint("Stop running progression for now. Rest and seek professional advice if you have health concerns.")
        if(feeling=="Too hard" && !pain) {
            Gap(6);Hint("You can repeat this week or make future unstarted sessions easier.")
            Across {
                Soft("Repeat this week",onClick={
                    val book=app.coach.book
                    val program=book?.running?.program
                    val week=((attempt.dayNumber ?: 1)-1)/7+1
                    if(book!=null && program!=null) {
                        val next=runCatching { RunPlanGenerator.repeatWeek(program,week.coerceIn(1,4)) }.getOrNull()
                        if(next!=null) {vm.change(book.copy(running=book.running.copy(program=next)));close()}
                    }
                })
                Soft("Use Easy for future runs",onClick={easierConfirm=true})
            }
        }
        if(easierConfirm) Confirm("Change future sessions to Easy?","Completed and active attempts stay unchanged. Only future unstarted plan sessions are updated.","Use Easy",{easierConfirm=false}) {
            val book=app.coach.book
            val program=book?.running?.program
            if(book!=null && program!=null) vm.change(book.copy(running=book.running.copy(program=RunPlanGenerator.changeFutureTrack(program,RunTrack.EASY))))
            easierConfirm=false
            close()
        }
        Gap(8);Field(notes,"Optional notes",kind=androidx.compose.ui.text.input.KeyboardType.Text){notes=it.take(500)}
        if(attempt.indoor) {
            Gap(8);Field(distance,"Treadmill distance (km, optional)",kind=androidx.compose.ui.text.input.KeyboardType.Decimal){distance=it}
            Field(incline,"Average incline % (optional)",kind=androidx.compose.ui.text.input.KeyboardType.Decimal){incline=it}
        }
        Gap(8);Hint("Time is shown as training time. Walking is not automatically counted as moderate or vigorous activity.")
    }
    Footer { Primary("Save summary",Icons.Rounded.Check) {
        val meters=distance.toDoubleOrNull()?.takeIf { it>=0 }?.let {(it*1000).toInt()}
        val source=if(meters!=null && attempt.indoor) DistanceSource.MANUAL else attempt.distanceSource
        val selected=when(feeling){"Easy"->RunFeeling.EASY;"Too hard"->RunFeeling.HARD;"Pain"->RunFeeling.PAIN;else->RunFeeling.RIGHT}
        app.runs.outcome(id,selected,notes,meters ?: attempt.distanceMeters,source,incline.toDoubleOrNull())
        close()
    } }
}
