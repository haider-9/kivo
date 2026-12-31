package dev.haider.setbook
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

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

@Composable fun ColumnScope.Journal(vm:Coach,b:Book,today:LocalDate,check:(LocalDate)->Unit,details:(Workout)->Unit,compare:()->Unit,historyRoute:Boolean,consumed:()->Unit) {
    var mode by rememberSaveable {mutableStateOf("Photos")}
    LaunchedEffect(historyRoute) {if(historyRoute){mode="Training";consumed()}}
    var date by remember {mutableStateOf(false)}
    if(date) DatePick(today,{date=false}){if(it<=today)check(it) else vm.message="Choose today or an earlier date"}
    val all=remember(b.entries) {b.entries.values.sortedByDescending { it.day }}
    val photos=remember(all) {all.filter {e->e.pictures.any {it.isNotEmpty()}}}
    val p=prefs
    Column(Modifier.padding(horizontal=20.dp)) {
        Gap(10);Across {Heading("Journal");if(mode!="Food") Action(Icons.Rounded.CalendarMonth,"Check in on date"){date=true}}
        Gap(6);Choices(listOf("Photos","Body","Training","Food"),mode){mode=it};Gap(8)
    }
    if(mode=="Food") { Nutrition(vm,b,today); return }
    key(mode) {
        LazyColumn(Modifier.weight(1f).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp),
            contentPadding=PaddingValues(bottom=18.dp)) {
            if(mode=="Photos") {
                item {Across {Title("Progress photos");TextButton(compare,enabled=photos.size>=2){ Text("Compare") }}}
                if(photos.isEmpty()) item { Empty(Icons.Rounded.AddAPhoto,"Your first photo","Add a front, side or back photo. Your timeline and comparison tools will appear here.") }
                items(photos,key={it.day.toString()}) {e->
                    Column(Modifier.clickable {check(e.day)}) {
                        Text(e.day.label("d MMM yyyy"),fontWeight=FontWeight.Bold)
                        Gap(8)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            e.pictures.forEachIndexed {i,name->
                                if(name.isNotBlank())Photo(name,Modifier.weight(1f).height(184.dp).clip(RoundedCornerShape(20.dp)),description=angles[i])
                            }
                        }
                        Gap(8)
                    }
                }
            } else if(mode=="Body") {
                item {
                    var metric by rememberSaveable { mutableStateOf("Weight") }
                    Choices(listOf("Weight","Waist","Chest"),metric){metric=it}
                    val values=remember(metric,all) { all.asReversed().mapNotNull { e->
                        (when(metric){"Weight"->e.kg;"Waist"->e.waist;else->e.chest})?.let {e.day to it}
                    } }
                    Gap(8);Chart(values,metric=="Weight")
                }
                item { Title("Check-ins") }
                if(all.isEmpty())item {Hint("Record your measurements or leave a note to get started.")}
                items(all,key={it.day.toString()}) { e->
                    val sizes=listOfNotNull(e.waist?.let {"Waist ${number(it)} cm"},e.chest?.let {"Chest ${number(it)} cm"})
                    ItemRow(e.day.label("d MMM yyyy"),(sizes+e.note).filter(String::isNotBlank).joinToString(" · "),e.kg?.let {"${p.display(it)} ${p.unit}"} ?: "") {check(e.day)}
                    Line()
                }
            } else {
                item {Stats(b,today)}
                item {Title("Workout history")}
                items(b.history,key={it.started}) { w->
                    ItemRow(w.title,"${w.day.label("d MMM yy")} · ${w.count} sets · ${w.minutes()} min","${p.display(w.volume)} ${p.unit}") {details(w)}
                    Line()
                }
            }
        }
    }
    if(mode!="Training") Footer {
        Primary(if(today in b.entries)"Edit today’s check-in" else "Add check-in",Icons.Rounded.Add){check(today)}
    }
}
@Composable fun Empty(icon:ImageVector,title:String,hint:String) {
    Panel {Gap(12);Medallion(72) {Glyph(icon,size=32)};Gap(18);Title(title);Gap(6);Hint(hint);Gap(14)}
}
@Composable fun Chart(values:List<Pair<LocalDate,Double>>,weight:Boolean=true) {
    val p=prefs
    fun label(v:Double)=if(weight)"${p.display(v)} ${p.unit}" else "${number(v)} cm"
    Panel {
        if(values.isEmpty()) Hint("No measurements yet.") else {
            val latest=values.last()
            Heading(label(latest.second))
            Hint(latest.first.label("d MMM yyyy"))
            Gap()
            val ink=colors.primary
            val lo=values.minOf {it.second}
            val hi=values.maxOf {it.second}
            val start=values.first().first.toEpochDay()
            val range=(latest.first.toEpochDay()-start).coerceAtLeast(1L)
            Canvas(Modifier.fillMaxWidth().height(112.dp).padding(6.dp)) {
                repeat(4){i-> val y=size.height*i/3;drawLine(ink.copy(alpha=.15f),Offset(0f,y),Offset(size.width,y),1.dp.toPx())}
                var previous:Offset?=null
                for((day,n) in values) {
                    val x=size.width*(day.toEpochDay()-start)/range
                    val y=if(lo==hi)size.height/2 else size.height*((hi-n)/(hi-lo)).toFloat()
                    val dot=Offset(x,y)
                    previous?.let {drawLine(ink,it,dot,3.dp.toPx(),StrokeCap.Round)}
                    if(values.size<=40) drawCircle(ink,3.dp.toPx(),dot)
                    previous=dot
                }
                previous?.let {drawCircle(ink,5.dp.toPx(),it)}
            }
            Across {Hint(values.first().first.label("d MMM"));Hint(latest.first.label("d MMM"))}
            Gap(6)
            if(values.size>1)Hint("Range  ${label(lo)} – ${label(hi)}") else Hint("Log another day to see your trend.")
        }
    }
}
@Composable fun Stats(b:Book,today:LocalDate) {
    if(b.history.isEmpty()) {
        Empty(Icons.Rounded.BarChart,"Your training history","Finish a workout to see your weekly volume, consistency and best lifts.")
        return
    }
    val p=prefs
    val week=remember(b.history,today){b.history.filter {it.day>=today.monday() && it.day<=today}}
    val daily=remember(b.history){b.history.groupingBy { it.day }.eachCount()}
    Panel {
        Title("This week")
        Gap(10)
        Text("${week.size} sessions  ·  ${week.sumOf {it.count}} sets")
        Hint("${p.display(week.sumOf { it.volume })} ${p.unit} lifted  ·  ${week.sumOf {it.minutes()}} min")
        Gap(16);Hint("Last 12 weeks");Gap(6)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            repeat(12){x->
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    repeat(7){y->
                        val d=today.monday().minusWeeks(11L-x).plusDays(y.toLong())
                        val n=daily[d] ?: 0
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).semantics {contentDescription="${d.label()}, $n sessions"}.background(
                            when { d>today->Color.Transparent;n==0->colors.surfaceContainerHigh;n==1->colors.primary.copy(.65f);else->colors.primary },
                            RoundedCornerShape(5.dp)))
                    }
                }
            }
        }
        Gap()
        val groups=remember(week,b.custom) {
            val map=(library+b.custom).associateBy {it.name}
            week.flatMap { it.moves }.groupBy { map[it.name]?.muscle ?: "Other" }.mapValues { (_,list)->list.sumOf {m->m.lifts.count {it.done}} }.filterValues {it>0}
        }
        groups.forEach {(name,n)->Across {Text(name); Hint("$n sets")}}
    }
    val performances=remember(b.history) { b.history.asReversed().flatMap { w->w.moves.map {w.day to it} }
        .filter {it.second.lifts.any(Lift::done)}.groupBy {it.second.name} }
    if(performances.isEmpty())return
    var selected by remember(performances){mutableStateOf(performances.keys.first())}
    Gap(18);Title("Strength")
    var choose by remember {mutableStateOf(false)}
    ItemRow(selected,end="Change"){choose=true}
    if(choose)AlertDialog(onDismissRequest={choose=false},title={Title("Select lift")},text={
        LazyColumn(Modifier.heightIn(max=320.dp)){items(performances.keys.toList()) {name->ItemRow(name){selected=name;choose=false}}}
    },confirmButton={TextButton({choose=false}){Text("Close")}})
    val rows=performances.getValue(selected)
    val best=rows.groupBy {it.first}.map { (d,ms)-> d to ms.flatMap {it.second.lifts}.filter(Lift::done).maxOf {it.kg} }.sortedBy {it.first}
    Chart(best)
    val estimate=rows.flatMap {it.second.lifts}.filter {it.done && it.reps<=12 && it.kg>0}.maxOfOrNull {it.estimatedMax}
    Gap(8);Hint("Best weight  ·  ${p.display(best.maxOf {it.second})} ${p.unit}")
    if(estimate!=null)Hint("Estimated 1RM  ·  ${p.display(estimate)} ${p.unit}  (Epley, ≤12 reps)")
    Gap()
}
