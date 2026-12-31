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

private val meals = listOf("Breakfast","Lunch","Dinner","Snack")

@Composable fun ColumnScope.Nutrition(vm:Coach,b:Book,today:LocalDate) {
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(date)
    val foods = b.food[day].orEmpty()
    val total = foods.totals()
    var dialog by rememberSaveable { mutableStateOf("") }
    var edit by rememberSaveable { mutableIntStateOf(-1) }
    val close = {dialog=""}
    val p=b.prefs
    when(dialog) {
        "day" -> DatePick(day,close) { if(it<=today) date=it.toString() else vm.message="Choose today or earlier" }
        "entry" -> FoodEditor(foods.getOrNull(edit),close) { food ->
            val list=when {
                food==null -> foods.without(edit)
                edit<0 -> foods+food
                else -> foods.replace(edit,food)
            }
            vm.change(b.updateFood(day,list))
            close()
        }
        "goals" -> {
            var kcal by rememberSaveable {mutableStateOf(p.kcalGoal.takeIf {it>0}?.toString().orEmpty())}
            var protein by rememberSaveable {mutableStateOf(p.proteinGoal.takeIf {it>0}?.toString().orEmpty())}
            AlertDialog(onDismissRequest=close,title={Title("Daily targets")},text={
                Column {
                    Hint("Optional. Leave a target empty to track totals only.")
                    FoodField(kcal,"Energy (kcal)") {kcal=it}
                    FoodField(protein,"Protein (g)") {protein=it}
                }
            },confirmButton={TextButton({
                vm.prefs(p.copy(kcalGoal=kcal.toIntOrNull() ?: 0,proteinGoal=protein.toIntOrNull() ?: 0))
                close()
            }){Text("Save")}},dismissButton={TextButton(close){Text("Cancel")}})
        }
        "recent" -> {
            val recents=remember(b.food) { b.food.keys.sortedDescending().asSequence()
                .flatMap { b.food.getValue(it).asReversed() }.distinct().take(30).toList() }
            AlertDialog(onDismissRequest=close,title={Title("Log again")},text={
                LazyColumn(Modifier.heightIn(max=360.dp)){
                    items(recents){f->ItemRow(f.name,"${f.meal} · ${f.kcal} kcal") {
                        vm.change(b.updateFood(day,foods+f));close()
                    }}
                }
            },confirmButton={TextButton(close){Text("Close")}})
        }
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Across {
                Action(Icons.Rounded.ChevronLeft,"Previous day"){date=day.minusDays(1).toString()}
                TextButton({dialog="day"}){Text(if(day==today)"Today · ${day.label("d MMM")}" else day.label("d MMM yyyy"))}
                Action(Icons.Rounded.ChevronRight,"Next day",day<today){date=day.plusDays(1).toString()}
            }
            Panel {
                Across { Title("${total.kcal} kcal"); TextButton({dialog="goals"}){Text("Targets")} }
                if(p.kcalGoal>0) {
                    Meter(total.kcal,p.kcalGoal)
                    Hint("${total.kcal} of ${p.kcalGoal} kcal")
                }
                Gap()
                Across {
                    listOf("Protein" to total.protein,"Carbs" to total.carbs,"Fat" to total.fat).forEach { (label,g) ->
                        Column { Hint(label);Title("$g g") }
                    }
                }
                if (p.proteinGoal>0) {Gap();Meter(total.protein,p.proteinGoal);Hint("Protein target · ${p.proteinGoal} g")}
            }
            Gap(8)
            Across {Title("Meals");TextButton({dialog="recent"},enabled=b.food.isNotEmpty()){Text("Log again")}}
            if(foods.isEmpty()) Hint("Add a meal using the nutrition information for your portion.")
        }
        meals.forEach {meal->
            val group = foods.withIndex().filter {it.value.meal==meal}
            if(group.isNotEmpty()) {
                item {Across {Text(meal,color=colors.primary);Hint("${group.sumOf { it.value.kcal }} kcal")}}
                items(group) { (i,f) ->
                    ItemRow(f.name,"P ${f.protein} g · C ${f.carbs} g · F ${f.fat} g","${f.kcal} kcal") {edit=i;dialog="entry"}
                    Line()
                }
            }
        }
    }
    Footer { Primary("Add food",Icons.Rounded.Add){edit=-1;dialog="entry"} }
}

@Composable private fun Meter(n:Int,goal:Int) {
    LinearProgressIndicator(progress={ (n.toFloat()/goal).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth().padding(vertical=6.dp))
}
@Composable private fun FoodField(value:String,label:String,change:(String)->Unit) {
    Field(value,label,kind=KeyboardType.Number) { if(it.length<=5 && it.all {c->c in '0'..'9'}) change(it) }
}
@Composable private fun FoodEditor(old:Food?,close:()->Unit,save:(Food?)->Unit) {
    var meal by rememberSaveable {mutableStateOf(old?.meal ?: meals.first())}
    var name by rememberSaveable {mutableStateOf(old?.name.orEmpty())}
    var kcal by rememberSaveable {mutableStateOf(old?.kcal?.toString().orEmpty())}
    var protein by rememberSaveable {mutableStateOf(old?.protein?.toString().orEmpty())}
    var carbs by rememberSaveable {mutableStateOf(old?.carbs?.toString().orEmpty())}
    var fat by rememberSaveable {mutableStateOf(old?.fat?.toString().orEmpty())}
    AlertDialog(onDismissRequest=close,title={Title(if(old==null)"Add food" else "Edit food")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Choices(meals,meal){meal=it}
            Field(name,"Food and portion"){name=it.take(80)}
            FoodField(kcal,"Energy (kcal)"){kcal=it}
            FoodField(protein,"Protein (g)"){protein=it}
            FoodField(carbs,"Carbs (g)"){carbs=it}
            FoodField(fat,"Fat (g)"){fat=it}
            Hint("Use totals for the portion eaten. Blank macros count as zero.")
            if(old!=null) TextButton({save(null)}) {Text("Delete food",color=colors.error)}
        }
    },confirmButton={TextButton({
        save(Food(name.trim(),meal,kcal.toInt(),protein.toIntOrNull() ?: 0,carbs.toIntOrNull() ?: 0,fat.toIntOrNull() ?: 0))
    },enabled=name.isNotBlank() && kcal.isNotEmpty()){Text("Save")}},dismissButton={TextButton(close){Text("Cancel")}})
}
