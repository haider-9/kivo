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

@Composable fun ColumnScope.Editor(vm:Coach,b:Book,day:LocalDate,close:()->Unit,fromWeek:Boolean) {
    val original=b.plan(day)
    val routineSaver=remember { androidx.compose.runtime.saveable.Saver<Routine,String>(
        save={it.json().toString()},restore={org.json.JSONObject(it).routine()}
    ) }
    var r by rememberSaveable(stateSaver=routineSaver) {
        mutableStateOf(if (original.moves.isEmpty() && original.title == "Rest day") Routine("Workout", rest=b.prefs.rest) else original)
    }
    var weekly by rememberSaveable { mutableStateOf(fromWeek && day !in b.dates) }
    var picking by rememberSaveable { mutableIntStateOf(-2) }
    var dialog by remember { mutableStateOf("") }
    var idx by remember { mutableIntStateOf(0) }
    if(picking>=-1) {
        BackHandler { picking=-2 }
        Catalogue(vm,b,{picking=-2}) { e->
            r=r.copy(moves=if(picking<0) r.moves+Target(e.name) else r.moves.replace(picking,r.moves[picking].copy(name=e.name)))
            picking=-2
        }
        return
    }
    val hide={dialog=""}
    when(dialog) {
        "guide" -> library.firstOrNull { it.name == r.moves[idx].name }?.let { Demo(it, hide) }
        "rest"->NumberDialog("Rest in seconds",r.rest.toString(),0.0,900.0,close=hide){r=r.copy(rest=it.toInt())}
        "sets","reps"->{
            val t=r.moves[idx]
            val sets=dialog=="sets"
            NumberDialog(if(sets)"Sets" else "Reps",(if(sets)t.sets else t.reps).toString(),1.0,if(sets)30.0 else 999.0,close=hide) {
                r=r.copy(moves=r.moves.replace(idx,if(sets)t.copy(sets=it.toInt()) else t.copy(reps=it.toInt())))
            }
        }
        "templates"->AlertDialog(onDismissRequest=hide,title={Title("Saved routines")},text={
            LazyColumn(Modifier.heightIn(max=370.dp)) {
                items(b.routines) { item->
                    Across {
                        Box(Modifier.weight(1f)) {ItemRow(item.title,"${item.moves.size} exercises"){r=item;hide()}}
                        Action(Icons.Rounded.DeleteOutline,"Remove template"){vm.change(b.copy(routines=b.routines-item))}
                    }
                }
            }
        },confirmButton={TextButton(hide){ Text("Close") }})
        "off"->Confirm("Make this a rest day?",if(weekly) "Update the repeating schedule for this weekday." else "Only ${day.label()} will change.","Save",hide) {
            vm.change(b.schedule(day,Routine(),weekly));close()
        }
    }
    Top(day.label(),close) { TextButton({dialog="templates"}) { Text("Routines") } }
    Page {
        Field(r.title,"Day or workout name"){r=r.copy(title=it.take(50))}
        Gap()
        Across { Title("Exercises");Soft("Add"){picking=-1} }
        Gap()
        if(r.moves.isEmpty()) Hint("Choose a saved routine or add an exercise.")
        r.moves.forEachIndexed { i,t->
            Panel {
                Across {
                    ExerciseThumbnail(t.name) { idx = i; dialog = "guide" }
                    Text(t.name,Modifier.weight(1f).clickable {picking=i},fontWeight=FontWeight.Bold,fontSize=17.sp)
                    Action(Icons.Rounded.SwapHoriz,"Replace"){picking=i}
                    Action(Icons.Rounded.Close,"Remove"){r=r.copy(moves=r.moves.without(i))}
                }
                fun move(to:Int) {
                    val changes=r.moves.toMutableList()
                    changes.add(to,changes.removeAt(i))
                    r=r.copy(moves=changes)
                }
                Across {
                    TextButton({idx=i;dialog="sets"}) {Text("${t.sets} sets")}
                    TextButton({idx=i;dialog="reps"}) {Text("${t.reps} reps")}
                    Spacer(Modifier.weight(1f))
                    Action(Icons.Rounded.KeyboardArrowUp,"Move up",i>0){move(i-1)}
                    Action(Icons.Rounded.KeyboardArrowDown,"Move down",i<r.moves.lastIndex){move(i+1)}
                }
            }
            Gap(8)
        }
        ItemRow("Rest after set",end=clock(r.rest.toLong())) {dialog="rest"}
        Across {
            Text("Repeat every ${day.label("EEEE")}",Modifier.weight(1f))
            Switch(weekly,{weekly=it})
        }
        Hint("Specific date edits take priority over your weekly plan.")
        Gap()
        TextButton({dialog="off"}) {Text("Make rest day")}
        TextButton({
            vm.change(b.copy(routines=b.routines.filterNot {it.title==r.title}+r));vm.message="Routine saved"
        },enabled=r.moves.isNotEmpty() && r.title.isNotBlank()) {Text("Save or update named routine")}
    }
    Footer {
        val rest = r.moves.isEmpty()
        Primary(if (rest) "Save rest day" else "Save workout", enabled = r.title.isNotBlank()) {
            val dayPlan = if (rest && (r.title == "Workout" || (original.moves.isNotEmpty() && r.title == original.title)))
                Routine(rest = r.rest) else r
            vm.change(b.schedule(day, dayPlan, weekly))
            close()
        }
    }
}

@Composable fun ColumnScope.Catalogue(vm:Coach,b:Book,close:()->Unit,pick:((Exercise)->Unit)?) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("Muscles") }
    var gear by rememberSaveable { mutableStateOf("Equipment") }
    var level by rememberSaveable { mutableStateOf("Level") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    val listState=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var mapOpen by rememberSaveable {mutableStateOf(false)}
    var filters by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Exercise?>(null) }
    var remote by remember { mutableStateOf(false) }
    if(remote) OnlineSearch(query.trim(),{remote=false}) { detail=it;remote=false }
    val all=remember(b.custom){b.custom+library}
    val found=remember(all,query,group,gear,level,favorites,b.stars) {
        all.filter { it.name.contains(query.trim(),true) && (group=="Muscles" || group==it.muscle) &&
            (gear=="Equipment" || gear==it.equipment) && (level=="Level" || level==it.level) && (!favorites || it.name in b.stars) }
    }
    detail?.let { e->Demo(e,{detail=null},if(pick!=null && e.level!="Online") ({pick(e)}) else null) }
    if(creating) {
        var name by remember {mutableStateOf("")}
        var muscle by remember {mutableStateOf("")}
        var equipment by remember {mutableStateOf("")}
        var cue by remember {mutableStateOf("")}
        AlertDialog(onDismissRequest={creating=false},title={Title("New exercise")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(name,"Name"){name=it.take(64)}
                Field(muscle,"Muscle group"){muscle=it.take(32)}
                Field(equipment,"Equipment"){equipment=it.take(32)}
                Field(cue,"Notes",multiline=true){cue=it.take(800)}
                if(all.any {it.name.equals(name.trim(),true)}) Hint("This name is already in your library.")
            }
        },confirmButton={TextButton({
            val e=Exercise(name.trim(),muscle.ifBlank {"Other"},equipment.ifBlank {"Other"},cue,"Custom")
            vm.change(b.copy(custom=b.custom+e));creating=false
            if(pick!=null) pick(e) else {query=e.name;group="Muscles";gear="Equipment";level="Level";favorites=false}
        },enabled=name.isNotBlank() && all.none {it.name.equals(name.trim(),true)}){Text("Save")}},
            dismissButton={TextButton({creating=false}){Text("Cancel")}})
    }
    Top(if(pick==null)"Exercises" else "Choose exercise",close) {
        Action(Icons.Rounded.Add,"New exercise"){creating=true}
    }
    Column(Modifier.padding(horizontal=18.dp)) {
        Field(query,"Search exercises"){query=it}
        Across {
            TextButton({filters=!filters}){Glyph(Icons.Rounded.Tune);Text(if(filters)" Hide filters" else " Filters")}
            TextButton({mapOpen=!mapOpen; if(mapOpen) {filters=false;scope.launch {listState.scrollToItem(0)}}}) {Text(if(mapOpen)"Hide map" else "Body map")}
            FilterChip(favorites,{favorites=!favorites},{Text("Favorites")},shape=CircleShape)
        }
        if(filters) {
            Choices(listOf("Muscles")+all.map {it.muscle}.distinct(),group){group=it}
            Choices(listOf("Equipment")+all.map {it.equipment}.distinct(),gear){gear=it}
            Choices(listOf("Level")+all.map {it.level}.distinct(),level){level=it}
        }
        Across {
            Hint("${found.size} exercises")
            if(query.trim().length>=2) TextButton({remote=true}) {Text("Search online")}
        }
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal=18.dp),state=listState) {
        if(mapOpen) item {
            MuscleMap(group) { group=it;gear="Equipment";level="Level";favorites=false;query="" }
            Gap(8)
            Primary("View ${found.size} exercises") {mapOpen=false}
        }
        if(group!="Muscles")item {TextButton({group="Muscles"}){Text("$group  ×  Clear muscle filter")}}
        items(found,key={it.name}) { e->
            Row(verticalAlignment=Alignment.CenterVertically) {
                ExerciseThumbnail(e.name) { detail = e }
                Box(Modifier.weight(1f)) { ItemRow(e.name,"${e.muscle} · ${e.equipment}"){detail=e} }
                val star=e.name in b.stars
                Action(if(star) Icons.Rounded.Star else Icons.Rounded.StarBorder,"Toggle favorite") {
                    vm.change(b.copy(stars=if(star)b.stars-e.name else b.stars+e.name))
                }
                if(pick!=null) Action(Icons.Rounded.Add,"Add ${e.name}") {pick(e)}
            }
            Line()
        }
    }
}

// Optional search is in-memory only. Do not import a provider’s catalogue into a backup.
@Composable private fun OnlineSearch(query:String,close:()->Unit,show:(Exercise)->Unit) {
    var items by remember(query) { mutableStateOf<List<Exercise>?>(null) }
    var failed by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query) {
        try { items=findExercises(query) }
        catch(e:Exception) {failed=true}
    }
    AlertDialog(onDismissRequest=close,title={Title("Online guides")},text={
        Column {
            Hint("Exercise Library · mohamedatef90")
            Gap()
            when {
                failed->Hint("Could not reach Exercise Library. You can still use the offline library.")
                items==null->CircularProgressIndicator()
                items!!.isEmpty()->Hint("Try a different exercise name.")
                else->LazyColumn(Modifier.heightIn(max=360.dp)) {
                    items(items.orEmpty()) { exercise->ItemRow(exercise.name,exercise.equipment) {show(exercise)} }
                }
            }
        }
    },confirmButton={TextButton(close){Text("Close")}})
}
