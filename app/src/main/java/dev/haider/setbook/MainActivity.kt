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
    override fun onStop() {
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
    var historyRoute by rememberSaveable {mutableStateOf(false)}
    LaunchedEffect(vm.route) {
        when(vm.route) {
            "history" -> { screen=""; tab=2; historyRoute=true }
            "lift" -> { screen=if(b.active!=null)"lift" else ""; tab=0 }
            "today" -> { screen=""; tab=0 }
            "run" -> { runId=vm.routeId;screen="run-player";tab=0 }
            "running-schedule" -> { screen="running-schedule";tab=1 }
        }
        vm.routeId=""
        vm.route=""
    }
    val day=LocalDate.parse(date)
    val close={screen=""}
    fun edit(d:LocalDate) { date=d.toString(); screen="editor" }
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
    BackHandler(screen!="" || tab!=0) { if(screen!="") close() else tab=0 }
    when(screen) {
        "editor"->Editor(vm,b,day,close)
        "lift"->b.active?.let { Active(vm,b,it,close,::details) } ?: LaunchedEffect(Unit) { close() }
        "check"->CheckIn(vm,b,day,close)
        "settings"->Settings(vm,b,close)
        "library"->Catalogue(vm,b,close,null)
        "summary"->b.history.firstOrNull { it.started==sessionId }?.let { Summary(vm,b,it,close) } ?: LaunchedEffect(Unit) { close() }
        "run-setup"->RunningSetup(vm,b,close,{screen=""},{screen="library"},{screen="custom-run"},LocalDate.parse(date))
        "running-schedule"->RunningSchedule(vm,b,close,{ item->
            val app=appContext.applicationContext as KivoApp
            runId=app.runs.start(appContext,item.recipe!!,item,b.running.program?.preferences?.indoor ?: true,false)
            screen="run-player"
        },{
            val attempt=b.running.active
            if(attempt!=null) {
                runId=attempt.id
                val app=appContext.applicationContext as KivoApp
                app.runs.resume(appContext,attempt,app.runs.gpsOptedIn)
                screen="run-player"
            }
        })
        "custom-run"->CustomIntervals(vm,close) { recipe->
            runId=(appContext.applicationContext as KivoApp).runs.start(appContext,recipe,null,true,false);screen="run-player"
        }
        "run-player"->if(runId.isNotBlank()) RunPlayer(vm,runId,close){ id->runId=id;screen="run-summary" } else LaunchedEffect(Unit) { close() }
        "run-summary"->RunSummary(vm,runId,close)
        "compare"->Compare(b,close)
        else->{
            when(tab) {
                0->Today(vm,b,today,::edit,::check,{screen="settings"},{screen="lift"},::details,{screen="run-setup"},{screen="running-schedule"},
                    { item-> val app=appContext.applicationContext as KivoApp;runId=app.runs.start(appContext,item.recipe!!,item,b.running.program?.preferences?.indoor ?: true,false);screen="run-player" },
                    { val attempt=b.running.active;if(attempt!=null){runId=attempt.id;val app=appContext.applicationContext as KivoApp;app.runs.resume(appContext,attempt,app.runs.gpsOptedIn);screen="run-player"} })
                1->Planner(vm,b,today.plusWeeks(offset.toLong()).monday(),{offset+=it},::edit,{screen="library"},
                    {screen=if(b.running.program==null) "run-setup" else "running-schedule"},{screen="custom-run"})
                2->Journal(vm,b,today,::check,::details,{attempt->runId=attempt.id;screen=if(attempt.status in setOf(RunStatus.ACTIVE,RunStatus.PAUSED)) "run-player" else "run-summary"},{screen="compare"},historyRoute){historyRoute=false}
            }
            NavigationBar(containerColor=colors.background,windowInsets=WindowInsets(0)) {
                listOf("Today" to Icons.Rounded.Home,"Plan" to Icons.Rounded.CalendarMonth,"Journal" to Icons.AutoMirrored.Rounded.MenuBook)
                    .forEachIndexed { i,(title,image)->
                        NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Glyph(image)},label={Text(title)},
                            colors=NavigationBarItemDefaults.colors(indicatorColor=colors.primaryContainer,selectedIconColor=colors.onPrimaryContainer))
                    }
            }
        }
    }
}
@Composable fun ColumnScope.Today(vm:Coach,b:Book,today:LocalDate,edit:(LocalDate)->Unit,check:(LocalDate)->Unit,
                                  settings:()->Unit,start:()->Unit,details:(Workout)->Unit,setupRunning:()->Unit,
                                  openRunningPlan:()->Unit,startRun:(ScheduledRun)->Unit,resumeRun:()->Unit) {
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
            Column { Hint(day.label("EEEE, d MMMM"));Heading(if(day==today) "Today" else day.label("EEEE")) }
            Action(Icons.Rounded.Settings,"Settings",onClick=settings)
        }
        Gap(16)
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
                    if(plan.moves.isNotEmpty()) Hint("${plan.moves.size} exercises  ·  ${plan.moves.sumOf { it.sets }} sets")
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
                    Line(); ItemRow(t.name,end="${t.sets} × ${t.reps}") {
                        guide=(library+b.custom).find {it.name==t.name}
                    }
                }
                if(day>=today) Across {
                    TextButton({swap=true}) { Text("Swap day") }
                    TextButton({skip=true}) { Text(if(day==today) "Skip today" else "Skip day") }
                }
            }
        }
        Gap();RunningStartRow(b.running.program,day,setupRunning,openRunningPlan,startRun,resumeRun,b.running.active)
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
                                   setupRunning:()->Unit,customRun:()->Unit) {
    var duplicate by remember { mutableStateOf(false) }
    if(duplicate) Confirm("Copy this week?","This replaces next week’s schedule. Logged sessions stay untouched.","Copy",{duplicate=false}) {
        vm.change(b.duplicate(monday));shift(1)
    }
    Page {
        Gap(14)
        Across { Heading("Plan"); Soft("Exercises",onClick=library) }
        Gap(8);Across { Soft("Running plan",onClick=setupRunning);Soft("Custom intervals",onClick=customRun) }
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
