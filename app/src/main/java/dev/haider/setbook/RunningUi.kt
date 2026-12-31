package dev.haider.setbook

import android.Manifest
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

@Composable fun ColumnScope.RunningSetup(vm:Coach,b:Book,close:()->Unit,enrolled:()->Unit,openLibrary:()->Unit,openCustom:()->Unit,initialDate:LocalDate=LocalDate.now()) {
    var track by rememberSaveable { mutableStateOf(RunTrack.EASY.name) }
    var mode by rememberSaveable { mutableStateOf(RunMode.OVERLAY.name) }
    var start by rememberSaveable { mutableStateOf(initialDate.toString()) }
    var goal by rememberSaveable { mutableStateOf("Consistency") }
    var indoor by rememberSaveable { mutableStateOf(true) }
    var voice by rememberSaveable { mutableStateOf(true) }
    var vibration by rememberSaveable { mutableStateOf(true) }
    var reminders by rememberSaveable { mutableStateOf(false) }
    var cue by rememberSaveable { mutableStateOf(true) }
    var countdown by rememberSaveable { mutableStateOf(false) }
    var routineA by rememberSaveable { mutableStateOf(b.routines.firstOrNull()?.title.orEmpty()) }
    var routineB by rememberSaveable { mutableStateOf(b.routines.getOrNull(1)?.title.orEmpty()) }
    var rest by rememberSaveable { mutableStateOf(b.week.withIndex().filter { it.value.moves.isEmpty() }.map { it.index+1 }.toSet()) }
    var legs by rememberSaveable { mutableStateOf(b.week.withIndex().filter { (_,routine)->routine.moves.any { target->
        val exercise=(library+b.custom).firstOrNull { it.name==target.name }
        exercise?.muscle?.contains("leg",true)==true || target.name.contains("squat",true) || target.name.contains("deadlift",true) || target.name.contains("lunge",true)
    } }.map { it.index+1 }.toSet()) }
    var available by rememberSaveable { mutableStateOf(setOf(1,2,3,4,5,6,7)) }
    var confirmCombined by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    val context=LocalContext.current
    var previewEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var voiceStatus by rememberSaveable { mutableStateOf("") }
    DisposableEffect(previewEngine) {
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
    fun selectedPreferences()=RunPreferences(RunMode.valueOf(mode),LocalDate.parse(start),RunTrack.valueOf(track),available,rest,legs,
        indoor,reminders,goal,voice,vibration,cue,false,countdown,routineA,routineB)
    fun enrollNow() {
        val p=selectedPreferences()
        val recent=b.running.attempts.filter { it.status in setOf(RunStatus.COMPLETED,RunStatus.PARTIAL) }.map { it.localDate }.toSet()
        val program=RunPlanGenerator.enroll(p,recent)
        var dates=b.dates
        if(p.mode==RunMode.COMBINED) program.schedule.filter { it.kind==RunKind.STRENGTH }.forEach { item ->
            val routineName=if((item.dayNumber-1)%7==1) p.routineA else p.routineB
            val routine=b.routines.firstOrNull { it.title==routineName }
            if(routine!=null && b.plan(item.date).moves.isEmpty()) dates=dates+(item.date to routine)
        }
        vm.change(b.copy(dates=dates,running=b.running.copy(program=program)))
        enrolled()
    }
    if(pickDate) DatePick(LocalDate.parse(start),{pickDate=false}) { start=it.toString() }
    if(confirmCombined) Confirm("Schedule two strength routines?","Kivo will use two routines you already saved, on the program’s strength days. It will not change existing logged workouts. Review the schedule before enrolling.","Continue",{confirmCombined=false}) {
        confirmCombined=false;confirmReplace=true
    }
    if(confirmReplace) Confirm("Schedule strength routines?","Only dates currently marked as rest will be filled with the selected routines. Existing planned lifts remain unchanged; conflicts stay as they are.","Apply and enroll",{confirmReplace=false}) {
        enrollNow()
        confirmReplace=false
    }
    val selectedTrack=RunTrack.valueOf(track)
    val selectedMode=RunMode.valueOf(mode)
    val p=selectedPreferences()
    val recent=remember(b.running.attempts) { b.running.attempts.filter { it.status in setOf(RunStatus.COMPLETED,RunStatus.PARTIAL) }.map { it.localDate }.toSet() }
    val generated=remember(p,recent) { RunPlanGenerator.schedule(p,recent) }
    val example=RunPlanGenerator.template(selectedTrack,1).recipe!!
    Page {
        Gap(10);Top("Running plan",close)
        Gap(8);Title("30-day run & walk");Hint("An editable interval plan with walk breaks, recovery days and optional comparison. These are product templates, not a medical assessment.")
        Gap(12);Title("Keep my gym routine")
        val modes=buildList { add("Keep gym routine");add("Running only");add("Run + strength");if(b.week.count { it.moves.isNotEmpty() }>=6) add("Light overlay") }
        Choices(modes,when(selectedMode){RunMode.RUNNING_ONLY->"Running only";RunMode.COMBINED->"Run + strength";RunMode.LIGHT_OVERLAY->"Light overlay";else->"Keep gym routine"}) {
            mode=when(it){"Running only"->RunMode.RUNNING_ONLY.name;"Run + strength"->RunMode.COMBINED.name;"Light overlay"->RunMode.LIGHT_OVERLAY.name;else->RunMode.OVERLAY.name}
        }
        if(selectedMode==RunMode.COMBINED) {
            Gap(8)
            if(b.routines.size<2) { Hint("Create two saved routines in Plan → Exercises first.");Soft("Open exercise planner",onClick=openLibrary) }
            else {
                Hint("Choose two saved routines. Only unplanned rest dates are eligible to receive them.")
                RoutinePicker("Strength day A",b.routines,routineA){routineA=it}
                RoutinePicker("Strength day B",b.routines,routineB){routineB=it}
                if(routineA==routineB) Hint("Choose two different saved routines.")
            }
        }
        Gap(12);Across { Column(Modifier.weight(1f)){Title("Start date");Hint(LocalDate.parse(start).label("EEEE, d MMM yyyy"))};Soft("Change",onClick={pickDate=true}) }
        Gap(12);Title("Choose a starting track")
        listOf(RunTrack.EASY to "comfortable walking for about 20 min",RunTrack.MEDIUM to "can jog comfortably for about 10 min",
            RunTrack.HARD to "regular runner, 20–30 min comfortable run",RunTrack.ULTRA_HARD to "experienced runner, 40+ min and intervals").forEach { (level,desc) ->
            val short=RunPlanGenerator.template(level,1).recipe!!.totalSeconds
            val long=RunPlanGenerator.template(level,22).recipe!!.totalSeconds
            Row(Modifier.fillMaxWidth().clickable { track=level.name }.padding(vertical=8.dp),verticalAlignment=Alignment.Top) {
                RadioButton(selected=track==level.name,onClick={track=level.name},modifier=Modifier.size(48.dp))
                Column(Modifier.padding(top=7.dp)) { Text(level.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase),fontWeight=FontWeight.Bold);Hint("$desc · ${clock(short.toLong())}–${clock(long.toLong())} per interval session") }
            }
        }
        Hint("When unsure, choose Easy. Ultra Hard is for experienced runners and does not guarantee faster weight loss.")
        Gap(8);Panel {Title("First session · ${clock(example.totalSeconds.toLong())}");Hint("5 min warm-up walk · ${example.phases.size/2} walk/jog rounds · 5 min cooldown")}
        Gap(8);Choices(listOf("Consistency","Endurance","Weight management"),goal){goal=it}
        Gap(8);Title("Availability");Hint("Choose the days that work for you. The preview shifts run sessions while keeping at least one non-running day between runs.")
        WeekdayChoices(available){available=it}
        Gap(8);Title("Protect these days");WeekdayChoices(rest){rest=it}
        Gap(8);Title("Heavy leg days");WeekdayChoices(legs){legs=it}
        Gap(8);Choices(listOf("Indoor / treadmill","Outdoor"),if(indoor) "Indoor / treadmill" else "Outdoor"){indoor=it.startsWith("Indoor")}
        Gap(8);Toggle("Local reminder",reminders){reminders=it}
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
                val gym=b.plan(item.date)
                val runText=when(item.kind){RunKind.REST->"Rest";RunKind.STRENGTH->"Strength recovery";RunKind.OPTIONAL_RECOVERY->item.note.ifBlank { "Optional recovery" };else->"${item.kind.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase)} · ${item.recipe?.totalSeconds?.let {clock(it.toLong())} ?: ""}"}
                ItemRow("Day ${item.dayNumber} · ${item.date.label("EEE, d MMM")}","$runText  ·  ${if(gym.moves.isEmpty())"No lifts" else gym.title}",item.status.name.lowercase().replaceFirstChar(Char::uppercase))
            }
        }
        Gap(10);Soft("Try an adjustable shorter walking session",onClick=openCustom)
    }
    Footer {
        Primary(if(b.running.program==null) "Enroll in 30-day plan" else "Replace running plan",Icons.AutoMirrored.Rounded.DirectionsRun) {
            if(selectedMode==RunMode.COMBINED && (b.routines.size<2 || routineA==routineB)) voiceStatus="Choose two different saved routines first."
            else if(selectedMode==RunMode.COMBINED) confirmCombined=true else {
                enrollNow()
            }
        }
    }
}

@Composable private fun RoutinePicker(label:String,routines:List<Routine>,selected:String,onPick:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Soft("$label · $selected",onClick={open=true})
        DropdownMenu(open,onDismissRequest={open=false}) { routines.forEach { r->DropdownMenuItem(text={Text(r.title)},onClick={onPick(r.title);open=false}) } }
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
    if(finishDialog) Confirm("Finish this plan?","Your running history and gym schedule stay saved. Kivo returns to its normal daily training plan.","Finish plan",{finishDialog=false}) {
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
            val notes=listOf(item.kind.name.lowercase().replace('_',' '),duration,item.note).filter(String::isNotBlank).joinToString(" · ")
            ItemRow("Day ${item.dayNumber} · ${item.date.label("EEE, d MMM")}",notes,actual) {
                selectedId=if(selectedId==item.id) "" else item.id
            }
            if(selectedId==item.id) {
                Gap(4)
                Panel {
                    Title("Day ${item.dayNumber} · ${item.date.label("EEEE, d MMMM")}")
                    Hint("${item.kind.name.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase)} · $actual${if(duration.isNotBlank()) " · $duration" else ""}")
                    val gym=b.plan(item.date)
                    Hint(if(gym.moves.isEmpty()) "Gym plan · no lifts scheduled" else "Gym plan · ${gym.title} · ${gym.moves.size} exercises")
                    item.recipe?.let { recipe ->
                        Gap(6);Hint("Interval breakdown · times are exact")
                        if(recipe.warmupSeconds>0) ItemRow("Warm-up · walk",clock(recipe.warmupSeconds.toLong()))
                        recipe.phases.forEach { phase ->
                            ItemRow("${phase.round.takeIf { it>0 }?.let { "Round $it · " }.orEmpty()}${phase.movement.name.lowercase().replaceFirstChar(Char::uppercase)}",clock(phase.seconds.toLong()))
                        }
                        if(recipe.cooldownSeconds>0) ItemRow("Cooldown · walk",clock(recipe.cooldownSeconds.toLong()))
                        Gap(6)
                        val active=b.running.active
                        if(active!=null && active.scheduledId==item.id) Soft("Resume this run",onClick=onResume)
                        else if(item.status==RunStatus.UPCOMING && !program.paused) Soft("Start this run",onClick={onStart(item)})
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
            val compare=b.running.attempts.firstOrNull { it.dayNumber==30 && it.repeatIndex==0 && it.status==RunStatus.COMPLETED }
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

@Composable fun ColumnScope.CustomIntervals(vm:Coach,close:()->Unit,start:(RunRecipe)->Unit) {
    var warm by rememberSaveable { mutableStateOf("300") };var walk by rememberSaveable { mutableStateOf("60") }
    var jog by rememberSaveable { mutableStateOf("120") };var run by rememberSaveable { mutableStateOf("0") }
    var rounds by rememberSaveable { mutableStateOf("6") };var cool by rememberSaveable { mutableStateOf("300") }
    val recipe=runCatching { RunPlanGenerator.custom(warm.toInt(),walk.toInt(),jog.toInt(),run.toInt(),rounds.toInt(),cool.toInt()) }.getOrNull()
    Page { Gap(10);Top("Custom intervals",close);Hint("Enter seconds. Zero omits a phase. Custom sessions use the same player and history but never advance the 30-day plan.")
        Soft("Use a shorter walk-only preset",onClick={warm="120";walk="300";jog="0";run="0";rounds="1";cool="120"})
        listOf("Warm-up walk" to warm,"Walk" to walk,"Jog" to jog,"Run" to run,"Rounds" to rounds,"Cooldown walk" to cool).forEach { (label,value)->
            Field(value,label,kind=androidx.compose.ui.text.input.KeyboardType.Number){next->when(label){"Warm-up walk"->warm=next;"Walk"->walk=next;"Jog"->jog=next;"Run"->run=next;"Rounds"->rounds=next;else->cool=next}}
        }
        Gap(8);Hint(recipe?.let { "Total · ${clock(it.totalSeconds.toLong())}" } ?: "Add a valid positive walk, jog or run phase. Durations and rounds must be within range.")
    }
    Footer { Primary("Start custom session",Icons.Rounded.PlayArrow,recipe!=null){recipe?.let(start)} }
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
        if(attempt.distanceSource!=DistanceSource.GPS) {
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

@Composable fun ColumnScope.RunningStartRow(program:RunProgram?,date:LocalDate,onSetup:()->Unit,onSchedule:()->Unit,onStart:(ScheduledRun)->Unit,onResume:()->Unit,activeAttempt:RunAttempt?) {
    if(program==null) { ItemRow("Running","Add a 30-day run & walk plan","Add"){onSetup()};return }
    val run=program.schedule.firstOrNull { it.date==date }
    val current=program.schedule.firstOrNull { it.status in setOf(RunStatus.ACTIVE,RunStatus.PAUSED) }
    val next=program.schedule.filter { it.recipe!=null && it.date>date && it.status==RunStatus.UPCOMING }.minByOrNull { it.date }
    val label=when {
        activeAttempt!=null -> "${activeAttempt.dayNumber?.let {"Day $it · "}.orEmpty()}Session in progress · ${activeAttempt.status.name.lowercase()}"
        program.paused -> "Plan paused · review future sessions"
        current!=null -> "Day ${current.dayNumber} · ${current.kind.name.lowercase().replace('_',' ')}"
        run==null -> "No run scheduled"
        run.kind==RunKind.REST -> "Recovery day${next?.let { " · next Day ${it.dayNumber} ${it.date.label("d MMM")}" }.orEmpty()}"
        run.kind==RunKind.OPTIONAL_RECOVERY -> "Optional walk or rest"
        else -> "Day ${run.dayNumber} · ${run.kind.name.lowercase()} · ${run.recipe?.totalSeconds?.let { clock(it.toLong()) } ?: ""}"
    }
    ItemRow("Running",label,when {current!=null->"Resume";run?.recipe!=null->"Start";else->"Plan"}) {
        if(activeAttempt!=null) onResume()
        else if(program.paused) onSchedule()
        else if(run?.recipe!=null) onStart(run) else onSetup()
    }
}
