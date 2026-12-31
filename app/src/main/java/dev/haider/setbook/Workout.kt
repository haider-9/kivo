package dev.haider.setbook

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

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

@Composable fun ColumnScope.Active(vm:Coach,b:Book,w:Workout,close:()->Unit,summary:(Workout)->Unit) {
    val m=w.current
    val next=m.lifts.indexOfFirst { !it.done }
    val last=remember(m.name,b.history) { b.previous(m.name) }
    val haptic=LocalHapticFeedback.current
    var dialog by rememberSaveable {mutableStateOf("")}
    var row by rememberSaveable {mutableIntStateOf(0)}
    val hide={dialog=""}
    fun mark(i:Int) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.save(w.mark(i,System.currentTimeMillis())) }
    if(dialog=="add" || dialog=="swap") {
        BackHandler { hide() }
        Catalogue(vm,b,hide) { e->
            val move=b.prepare(Target(e.name))
            val swap=dialog=="swap"
            vm.save(w.copy(moves=if(swap)w.moves.replace(w.index,move) else w.moves+move,index=if(swap)w.index else w.moves.size))
            hide()
        }
        return
    }
    when(dialog) {
        "weight","reps"->{
            val l=m.lifts[row]
            val weight=dialog=="weight"
            val p=b.prefs
            NumberDialog(if(weight)"Weight (${p.unit})" else "Repetitions",if(weight)p.display(l.kg) else l.reps.toString(),
                if(weight)0.0 else 1.0,if(weight)3000.0 else 999.0,weight,hide) { v->
                val fixed=if(weight) l.copy(kg=p.toKg(v)) else l.copy(reps=v.toInt())
                vm.save(w.edit(m.lifts.mapIndexed { i,old->if(i==row || (i>row && !old.done && old==l)) fixed else old }))
            }
        }
        "demo"->Demo((library+b.custom).firstOrNull {it.name==m.name} ?: Exercise(m.name,"","",""),hide)
        "finish"->Confirm("Finish workout?","Save ${w.count} of ${w.total} sets. Unchecked sets won’t count toward your totals.","Finish",hide) {
            val saved=b.finish(System.currentTimeMillis());vm.change(saved);summary(saved.history.first())
        }
        "discard"->Confirm("Discard workout?","All sets in this session will be removed.","Discard",hide) {vm.change(b.copy(active=null));close()}
        "options"->AlertDialog(onDismissRequest=hide,title={Title("Workout")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                w.moves.forEachIndexed { i,mv->ItemRow(mv.name,end="${mv.lifts.count {it.done}} / ${mv.lifts.size}") {
                    vm.save(w.copy(index=i));hide()
                }}
                Line()
                TextButton({dialog="add"}){Text("Add exercise")}
                TextButton({dialog="swap"},enabled=m.lifts.none {it.done}){Text("Replace exercise")}
                TextButton({dialog="finish"},enabled=w.count>0){Text("Finish workout")}
                TextButton({dialog="discard"}){Text("Discard workout",color=colors.error)}
            }
        },confirmButton={TextButton(hide){Text("Close")}})
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Action(Icons.Rounded.KeyboardArrowDown,"Minimize",onClick=close)
        Text(w.title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=18.sp)
        Elapsed(w.started)
        Action(Icons.Rounded.MoreHoriz,"Workout options"){dialog="options"}
    }
    key(w.index) {
        Page {
            Gap()
            Heading(m.name)
            Across {
                Hint("Exercise ${w.index+1} of ${w.moves.size}")
                TextButton({dialog="demo"}) { Glyph(Icons.Rounded.PlayCircleOutline);Text("  Guide") }
            }
            val advice=remember(m,b.history,b.prefs) {b.suggestion(m)}
            if (advice != null) {
                Panel {
                    val target = if (advice.moreWeight) "${b.prefs.display(advice.kg)} ${b.prefs.unit}" else "${advice.reps} reps"
                    Title("Try $target?")
                    Hint("You hit the target on two training days. Apply only if both felt comfortable.")
                    TextButton({
                        vm.save(w.edit(m.lifts.map { it.copy(kg=advice.kg,reps=advice.reps) }))
                    }) { Text("Use for this exercise") }
                }
            }
            Rest(w.until,{vm.save(w.copy(until=it))})
            Gap()
            val p=prefs
            Column(Modifier.fillMaxWidth().background(colors.surfaceContainer,groupShape).padding(6.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                    listOf("Set","Previous",p.unit,"Reps","").forEachIndexed { i,label->
                        Text(label,Modifier.weight(if(i==1)1.65f else 1f),textAlign=TextAlign.Center,fontSize=13.sp,color=colors.onSurfaceVariant)
                    }
                }
                m.lifts.forEachIndexed { i,l->
                    val previous=last.getOrNull(i)
                    Row(Modifier.fillMaxWidth().background(if(next==i) colors.primaryContainer else Color.Transparent,controlShape),
                        verticalAlignment=Alignment.CenterVertically) {
                        Text((i+1).toString(),Modifier.weight(1f),textAlign=TextAlign.Center,fontWeight=FontWeight.Bold)
                        Text(previous?.let {"${p.display(it.kg)} × ${it.reps}"} ?: "—",Modifier.weight(1.65f),fontSize=13.sp,textAlign=TextAlign.Center)
                        listOf(p.display(l.kg),l.reps.toString()).forEachIndexed { col,value->
                            Box(Modifier.weight(1f).heightIn(min=50.dp).clickable {row=i;dialog=if(col==0)"weight" else "reps"},
                                contentAlignment=Alignment.Center) { Text(value,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center) }
                        }
                        Box(Modifier.weight(1f).height(50.dp).clickable {mark(i)},contentAlignment=Alignment.Center) {
                            if(l.done) Medallion(30,true,9) {Glyph(Icons.Rounded.Check,"Undo set",19)}
                            else Glyph(Icons.Rounded.RadioButtonUnchecked,"Complete set")
                        }
                    }
                }
            }
            Across {
                TextButton({vm.save(w.edit(m.lifts+m.lifts.last().copy(done=false)))},enabled=m.lifts.size<30){ Text("+ Add set") }
                TextButton({vm.save(w.edit(m.lifts.dropLast(1)))},enabled=m.lifts.size>1 && !m.lifts.last().done){ Text("Remove last") }
            }
            Across {
                Action(Icons.Rounded.ChevronLeft,"Previous exercise",w.index>0){vm.save(w.copy(index=w.index-1))}
                TextButton({dialog="options"}) { Text("All exercises") }
                Action(Icons.Rounded.ChevronRight,"Next exercise",w.index<w.moves.lastIndex){vm.save(w.copy(index=w.index+1))}
            }
        }
    }
    Footer {
        val nextExercise=(1..w.moves.size).map { (it+w.index)%w.moves.size }.firstOrNull { w.moves[it].lifts.any {l->!l.done} }
        when {
            next>=0 -> Primary("Log set ${next+1}"){mark(next)}
            nextExercise!=null -> Primary("Next exercise"){vm.save(w.copy(index=nextExercise))}
            else -> Primary("Finish workout",Icons.Rounded.Check){dialog="finish"}
        }
    }
}
@Composable private fun Elapsed(started:Long) {
    var now by remember {mutableLongStateOf(System.currentTimeMillis())}
    val scope=rememberCoroutineScope()
    LifecycleResumeEffect(started) {
        val job=scope.launch { while(isActive) {now=System.currentTimeMillis();delay(1000)} }
        onPauseOrDispose {job.cancel()}
    }
    Hint(clock((now-started)/1000))
}
@Composable fun Rest(until:Long,change:(Long)->Unit) {
    var remaining by remember(until) {mutableLongStateOf((until-System.currentTimeMillis()+999)/1000)}
    val feedback=LocalHapticFeedback.current
    val scope=rememberCoroutineScope()
    LifecycleResumeEffect(until) {
        val job=scope.launch {
            while(isActive && remaining>0) {
                val diff=until-System.currentTimeMillis()
                remaining=(diff+999)/1000
                if(remaining<=0) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                else delay((diff-1)%1000+1)
            }
        }
        onPauseOrDispose {job.cancel()}
    }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        if(remaining>0) {
            Countdown(remaining)
            Gap()
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Soft("+15 sec"){change(until+15000)}
                Soft("Skip"){change(0)}
            }
        } else {
            Gap(6)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Medallion(62) { Glyph(Icons.Rounded.FitnessCenter,size=30) }
                Text(if(until>0)"Rest complete" else "Tap weight or reps to edit",fontWeight=FontWeight.Medium)
            }
            Gap()
        }
    }
}
@Composable fun ColumnScope.Summary(vm:Coach,b:Book,w:Workout,close:()->Unit) {
    var confirm by remember {mutableStateOf(false)}
    if(confirm) Confirm("Delete session?","This also removes it from your training stats.","Delete",{confirm=false}) {
        vm.change(b.copy(history=b.history-w));close()
    }
    Top(w.day.label(),close) {Action(Icons.Rounded.DeleteOutline,"Delete session"){confirm=true}}
    Page {
        Gap(); Medallion(74) {Glyph(Icons.Rounded.Check,size=38)};Gap()
        Heading(w.title);Gap()
        val p=prefs
        Hint("${w.minutes()} min  ·  ${w.count} sets  ·  ${p.display(w.volume)} ${p.unit} lifted")
        Gap()
        val records=remember(w,b.history){b.records(w)}
        if(records.isNotEmpty()) {Text("New best weight · "+records.joinToString(),color=colors.primary);Gap()}
        w.moves.forEach { m->
            if(m.lifts.any {it.done}) {
                ItemRow(m.name,m.lifts.filter {it.done}.joinToString("   ·   ") { "${p.display(it.kg)} ${p.unit} × ${it.reps}" })
                Line()
            }
        }
    }
    Footer {Primary("Done"){close()}}
}

private fun read(url:URL,max:Int):ByteArray {
    require(url.protocol=="https" && (url.host=="exercisedb.dev" || url.host.endsWith(".exercisedb.dev")))
    val c=url.openConnection() as java.net.HttpURLConnection
    c.connectTimeout=6500;c.readTimeout=9000;c.useCaches=false;c.instanceFollowRedirects=false
    try {
        require(c.responseCode==200)
        return c.inputStream.use { input->
            val bytes=java.io.ByteArrayOutputStream()
            val chunk=ByteArray(8192)
            while(true) {
                val n=input.read(chunk)
                if(n<0) break
                require(n+bytes.size()<=max);bytes.write(chunk,0,n)
            }
            bytes.toByteArray()
        }
    } finally {c.disconnect()}
}
internal suspend fun findExercises(name:String)=withContext(Dispatchers.IO) {
    val q=URLEncoder.encode(name.trim(),"UTF-8")
    val results=JSONObject(String(read(URL("https://oss.exercisedb.dev/api/v1/exercises/search?q=$q&limit=16"),600000))).getJSONArray("data")
    List(results.length()){results.getJSONObject(it)}
}
internal fun JSONObject.onlineExercise():Exercise {
    fun list(key:String):String {
        val values=optJSONArray(key) ?: return ""
        return List(values.length()){values.optString(it)}.joinToString(if(key=="instructions") "\n\n" else ", ")
    }
    return Exercise(getString("name"),list("targetMuscles"),list("equipments"),list("instructions"),"Online",list("secondaryMuscles"))
}
private suspend fun fetchDemo(name:String):Pair<String,android.graphics.drawable.Drawable> = withContext(Dispatchers.IO) {
    val hits=findExercises(name)
    val match=hits.firstOrNull {it.getString("name").equals(name,true)}
        ?: hits.first { it.getString("name").contains(name,true) }
    val source=ImageDecoder.createSource(java.nio.ByteBuffer.wrap(read(URL(match.getString("gifUrl")),6*1024*1024)))
    match.getString("name") to ImageDecoder.decodeDrawable(source) { decoder,info,_ ->
        require(info.size.width in 1..800 && info.size.height in 1..800)
        decoder.setTargetSampleSize(max(1,info.size.width/360))
    }
}
@Composable fun Demo(e:Exercise,close:()->Unit,add:(()->Unit)?=null) {
    var loading by remember {mutableStateOf(false)}
    var demo by remember {mutableStateOf<Pair<String,android.graphics.drawable.Drawable>?>(null)}
    var error by remember {mutableStateOf(false)}
    LaunchedEffect(loading) {
        if(loading) {
            try { demo=fetchDemo(e.name) } catch(ex:Exception) {error=true}
            finally {loading=false}
        }
    }
    AlertDialog(onDismissRequest=close,title={Title(e.name)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Hint("${e.muscle} · ${e.equipment} · ${e.level}")
            if(e.secondary.isNotEmpty()) Hint("Also works ${e.secondary}")
            Gap();Text(e.cue)
            if(e.level!="Custom") {
                Gap()
                val result=demo
                if(result!=null) {
                    Hint("Closest demo · ${result.first}")
                    AndroidView(factory={ c->ImageView(c).apply {setImageDrawable(result.second)} },modifier=Modifier.fillMaxWidth().height(190.dp))
                    LifecycleResumeEffect(result) {
                        val d=result.second as? AnimatedImageDrawable
                        d?.start()
                        onPauseOrDispose {d?.stop()}
                    }
                } else {
                    Soft(if(loading)"Loading…" else "Find demo online",!loading){loading=true;error=false}
                    if(error) Hint("No demo available. Check your connection or try later.")
                }
                Hint("ExerciseDB by AscendAPI · Sends exercise name only")
            }
        }
    },confirmButton={TextButton(close){Text("Close")}},dismissButton={if(add!=null)TextButton(add){Text("Add exercise")}})
}
