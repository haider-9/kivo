package dev.haider.setbook
import androidx.activity.compose.setContent
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun

class MainActivity:ComponentActivity() {
    private val coach get()=(application as KivoApp).coach
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        coach.route=intent.getStringExtra("open").orEmpty()
        coach.routeId=intent.getStringExtra(RunService.ID).orEmpty()
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        if(savedInstanceState==null) { coach.route=intent.getStringExtra("open").orEmpty();coach.routeId=intent.getStringExtra(RunService.ID).orEmpty() }
        renderJournal()
    }
    private fun renderJournal() = setContent {
        val book=coach.book
        val p=book?.prefs ?: Prefs()
        LaunchedEffect(p.light) {
            val style=if(p.light) SystemBarStyle.light(0,0) else SystemBarStyle.dark(0)
            enableEdgeToEdge(style,style)
        }
        CookieTheme(p) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                Column(Modifier.safeDrawingPadding().imePadding().widthIn(max=640.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    if(book==null) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                        if(coach.failure!=null) Text(coach.failure!!) else CircularProgressIndicator()
                    } else {
                        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                            val locked=p.locked && !coach.unlocked
                            val holder=rememberSaveableStateHolder()
                            // Drop sensitive dialogs, photos and accessibility nodes whenever locked.
                            if(!locked) holder.SaveableStateProvider("journal") {
                                Column(Modifier.widthIn(max=620.dp).fillMaxSize()) {
                                    coach.failure?.let { error -> TextButton({coach.change(book)}) { Text("$error  Retry") } }
                                    Kivo(coach,book)
                                }
                            }
                            if(coach.busy || locked) Surface(Modifier.fillMaxSize(),color=colors.background) {
                                Column(Modifier.padding(32.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                                    if(coach.busy) { CircularProgressIndicator(); Gap(); Text("Updating journal…") }
                                    else {
                                        Medallion(84) { Glyph(Icons.Rounded.Lock,size=30) }
                                        Gap(20); Heading("Kivo"); Gap(24)
                                        Primary("Unlock") { authenticate(this@MainActivity) { coach.unlocked=true } }
                                    }
                                }
                            }
                            if(locked || coach.busy) BackHandler { if(!coach.busy) moveTaskToBack(true) }
                        }
                    }
                }
            }
        }
        LaunchedEffect(coach.message) {
            coach.message?.let { android.widget.Toast.makeText(this@MainActivity,it,android.widget.Toast.LENGTH_LONG).show();coach.message=null }
        }
    }
    override fun onStart() {
        super.onStart()
        (application as KivoApp).updates.visible = true
    }
    override fun onStop() {
        (application as KivoApp).updates.visible = false
        if(!isChangingConfigurations && coach.book?.prefs?.locked==true) coach.unlocked=false
        super.onStop()
    }
}
@Composable fun ColumnScope.Kivo(vm:Coach,b:Book) {
    val appContext=LocalContext.current
    var screen by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var sessionId by rememberSaveable { mutableLongStateOf(0) }
    var runId by rememberSaveable { mutableStateOf("") }
    var walkingPreset by rememberSaveable { mutableStateOf(false) }
    var historyRoute by rememberSaveable {mutableStateOf(false)}
    var fromWeek by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm.route) {
        if (vm.route.isNotBlank()) fromWeek = false
        when(vm.route) {
            "history" -> { screen=""; tab=2; historyRoute=true }
            "lift" -> {
                val workout = b.active
                if (workout != null) {
                    workout.openMove()?.takeIf { it != workout.index }?.let { vm.save(workout.copy(index = it)) }
                }
                screen = if (workout != null) "lift" else ""
                tab = 0
            }
            "today" -> { screen=""; tab=0 }
            "run" -> { runId=vm.routeId;screen="run-player";tab=1 }
            "running-schedule" -> { screen="running-schedule";tab=1 }
        }
        vm.routeId=""
        vm.route=""
    }
    UpdatePrompt(vm, b, screen.isEmpty()) { screen = "settings" }
    val day=LocalDate.parse(date)
    val close = {
        screen = if (fromWeek && screen in setOf("editor", "gym-setup", "library")) "gym-week" else ""
        fromWeek = false
    }
    fun edit(d: LocalDate) {
        fromWeek = screen == "gym-week"
        date = d.toString()
        screen = "editor"
    }
    fun check(d:LocalDate) { date=d.toString(); screen="check" }
    fun details(w:Workout) { sessionId=w.started;screen="summary" }
    LifecycleResumeEffect(Unit) {
        today=LocalDate.now()
        onPauseOrDispose { }
    }
    LaunchedEffect(today) {
        val midnight=today.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        delay((midnight-System.currentTimeMillis()).coerceAtLeast(1000))
        today=LocalDate.now()
    }
    fun startRun(item: ScheduledRun) {
        val app = appContext.applicationContext as KivoApp
        val recipe = item.recipe ?: return
        runId = app.runs.start(appContext, recipe, item, b.running.program?.preferences?.indoor ?: true)
        screen = "run-player"
    }
    fun openActiveRun() {
        val active = b.running.active ?: return
        runId = active.id
        screen = "run-player"
    }
    BackHandler(screen!="" || tab!=0) { if(screen!="") close() else tab=0 }
    when(screen) {
        "editor"->Editor(vm,b,day,close,fromWeek)
        "lift"->b.active?.let { Active(vm,b,it,close,::details) } ?: LaunchedEffect(Unit) { close() }
        "check"->CheckIn(vm,b,day,close)
        "settings"->Settings(vm,b,close)
        "library"->Catalogue(vm,b,close,null)
        "summary"->b.history.firstOrNull { it.started==sessionId }?.let { Summary(vm,b,it,close) } ?: LaunchedEffect(Unit) { close() }
        "gym-setup" -> GymSetup(vm, b, close)
        "gym-week" -> Planner(vm, b, today.plusWeeks(offset.toLong()).monday(), { offset += it },
            ::edit, { fromWeek = true; screen = "library" }, { fromWeek = true; screen = "gym-setup" }, close)
        "run-setup" -> RunningSetup(vm, b, close, { screen = "running-schedule" }, { walkingPreset = true; screen = "custom-run" }, today)
        "running-schedule" -> RunningSchedule(vm, b, close, ::startRun, ::openActiveRun)
        "custom-run"->CustomIntervals(walkingPreset,close) { recipe, indoor ->
            runId=(appContext.applicationContext as KivoApp).runs.start(appContext,recipe,indoor=indoor);screen="run-player"
        }
        "run-player"->if(runId.isNotBlank()) RunPlayer(vm,runId,close){ id->runId=id;screen="run-summary" } else LaunchedEffect(Unit) { close() }
        "run-summary"->RunSummary(vm,runId,close)
        "compare"->Compare(b,close)
        else->{
            when(tab) {
                0 -> Today(vm, b, today, ::edit, ::check, { screen = "settings" }, { screen = "lift" },
                    ::details, { screen = "gym-week" }, { screen = "gym-setup" }, { screen = "library" })
                1 -> RunningHome(b, today, { screen = "run-setup" }, { screen = "running-schedule" },
                    { walkingPreset = false; screen = "custom-run" }, ::startRun, ::openActiveRun)
                2->Journal(vm,b,today,::check,::details,{attempt->runId=attempt.id;screen=if(attempt.status in setOf(RunStatus.ACTIVE,RunStatus.PAUSED)) "run-player" else "run-summary"},{screen="compare"},historyRoute){historyRoute=false}
            }
            NavigationBar(containerColor=colors.background,windowInsets=WindowInsets(0)) {
                listOf("Gym" to Icons.Rounded.FitnessCenter,"Running" to Icons.AutoMirrored.Rounded.DirectionsRun,"Journal" to Icons.AutoMirrored.Rounded.MenuBook)
                    .forEachIndexed { i,(title,image)->
                        NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Glyph(image)},label={Text(title)},
                            colors=NavigationBarItemDefaults.colors(indicatorColor=colors.primaryContainer,selectedIconColor=colors.onPrimaryContainer))
                    }
            }
        }
    }
}
@Composable fun ColumnScope.Today(vm:Coach,b:Book,today:LocalDate,edit:(LocalDate)->Unit,check:(LocalDate)->Unit,
                                  settings:()->Unit,start:()->Unit,details:(Workout)->Unit,week:()->Unit,
                                  buildWeek:()->Unit,libraryScreen:()->Unit) {
    var selected by rememberSaveable(today.toString()) { mutableIntStateOf(today.dayOfWeek.value-1) }
    val day=today.monday().plusDays(selected.toLong())
    val plan=b.plan(day)
    val completed=remember(b.history) { b.history.map { it.day }.toSet() }
    var guide by remember { mutableStateOf<Exercise?>(null) }
    guide?.let { Demo(it,{guide=null}) }
    var skip by remember { mutableStateOf(false) }
    var swap by remember { mutableStateOf(false) }
    if(skip) Confirm("Skip this session?","This date becomes a rest day. Your weekly routine stays the same.","Skip",{skip=false}) {
        vm.change(b.schedule(day,Routine(),false))
    }
    if(swap) DatePick(day,{swap=false}) { other->vm.change(b.swap(day,other));vm.message="Swapped with ${other.label()}" }
    Page {
        Gap(10)
        Across {
            Column { Hint(day.label("EEEE, d MMMM"));Heading("Gym") }
            Action(Icons.Rounded.Settings,"Settings",onClick=settings)
        }
        Across {
            Soft("Edit week", onClick = week)
            TextButton(onClick = libraryScreen) { Text("Exercises") }
        }
        if (b.prefs.gymPlan == null) {
            ItemRow("Build a gym plan", "Pick a level and generate seven days", "Set up", buildWeek)
        }
        Gap(10)
        Across {
            repeat(7) { i->
                val d=today.monday().plusDays(i.toLong())
                Column(Modifier.weight(1f).clip(CircleShape).clickable {selected=i}.padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Hint(d.label("EEEEE").take(1)); Gap(4)
                    Medallion(38,i==selected,9) { Text(d.dayOfMonth.toString(),fontWeight=FontWeight.Bold) }
                    Gap(4);Box(Modifier.size(5.dp).background(if(d in completed) colors.primary else Color.Transparent,CircleShape))
                }
            }
        }
        Gap()
        b.active?.let {
            Panel {
                Hint("In progress  ·  ${it.day.label()}")
                ItemRow(it.title,"${it.count} of ${it.total} sets","Resume",start)
            }; Gap()
        }
        Panel {
            Across {
                Column(Modifier.weight(1f)) {
                    Title(plan.title)
                    if(plan.moves.isNotEmpty()) Hint("${plan.moves.size} exercises · ${plan.moves.sumOf { it.sets }} sets · ${clock(plan.rest.toLong())} rest")
                }
                Action(Icons.Rounded.Edit,"Edit day") {edit(day)}
            }
            if(plan.moves.isEmpty()) {
                Gap();Hint("No lifts planned. Add a workout or take the day off.")
            } else {
                val groups=plan.moves.mapNotNull { t->(library+b.custom).find { it.name==t.name }?.muscle }.distinct()
                if(groups.isNotEmpty()) {Gap(5); Text(groups.joinToString("  ·  "),color=colors.primary,fontSize=14.sp)}
                Gap()
                plan.moves.forEach { t->
                    val exercise = (library + b.custom).firstOrNull { it.name == t.name }
                    Line()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExerciseThumbnail(t.name) { guide = exercise }
                        Box(Modifier.weight(1f)) {
                            ItemRow(t.name, end = "${t.sets} × ${t.reps}") { guide = exercise }
                        }
                    }
                }
                if(day>=today) Across {
                    TextButton({swap=true}) { Text("Swap day") }
                    TextButton({skip=true}) { Text(if(day==today) "Skip today" else "Skip day") }
                }
            }
        }
        Gap()
        b.history.filter { it.day==day }.forEach { w->ItemRow(w.title,"Completed  ·  ${w.count} sets","${w.minutes()} min") {details(w)} }
        if(day<=today) ItemRow(if(day in b.entries) "Edit check-in" else "Add check-in","Weight, photos & notes") {check(day)}
    }
    if(day==today && b.active==null && plan.moves.isNotEmpty()) Footer {
        Primary(if(today in completed) "Train again" else "Start workout",Icons.Rounded.PlayArrow) {
            vm.change(b.begin(today,System.currentTimeMillis()));start()
        }
    }
}
@Composable fun ColumnScope.Planner(vm:Coach,b:Book,monday:LocalDate,shift:(Int)->Unit,edit:(LocalDate)->Unit,library:()->Unit,
                                   buildWeek:()->Unit,close:()->Unit) {
    var duplicate by remember { mutableStateOf(false) }
    if(duplicate) Confirm("Copy this week?","This replaces next week’s schedule. Logged sessions stay untouched.","Copy",{duplicate=false}) {
        vm.change(b.duplicate(monday));shift(1)
    }
    Page {
        Gap(14)
        Top("Gym week", close) { TextButton(library) { Text("Exercises") } }
        Gap(8)
        ItemRow("Generate a week", b.prefs.gymPlan?.level?.title ?: "Choose your training level", "Set up", buildWeek)
        Hint("Tap a day to rename it, change exercises or edit its rest timer.")
        Gap()
        Across {
            Action(Icons.Rounded.ChevronLeft,"Previous week"){shift(-1)}
            Text("${monday.label("d MMM")} – ${monday.plusDays(6).label("d MMM yyyy")}",fontWeight=FontWeight.Bold)
            Action(Icons.Rounded.ChevronRight,"Next week"){shift(1)}
        }
        Gap()
        Panel {
            repeat(7) { i->
                val d=monday.plusDays(i.toLong())
                val r=b.plan(d)
                if(i!=0) Line()
                Row(Modifier.fillMaxWidth().clickable { edit(d) }.padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                    Medallion(46,d==LocalDate.now()) { Text(d.dayOfMonth.toString(),fontWeight=FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title,fontWeight=FontWeight.Bold)
                        Hint(d.label("EEE")+if(r.moves.isEmpty()) "" else "  ·  ${r.moves.size} exercises")
                    }
                    Glyph(Icons.Rounded.ChevronRight)
                }
            }
        }
        Gap(); Primary("Copy to next week",Icons.Rounded.ContentCopy) {duplicate=true}
    }
}
