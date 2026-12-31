package dev.haider.setbook

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

private fun obj(vararg pairs:Pair<String,Any?>)=JSONObject().apply { pairs.forEach { put(it.first,it.second) } }
private fun <T> JSONArray.read(f:(JSONObject)->T)=List(length()) { f(getJSONObject(it)) }
private fun JSONArray.strings()=List(length()) { getString(it) }
private fun <T> Collection<T>.arr(f:(T)->JSONObject)=JSONArray(map(f))
fun Routine.json()=obj("title" to title,"rest" to rest,"moves" to moves.arr {
    obj("name" to it.name,"sets" to it.sets,"reps" to it.reps)
})
fun JSONObject.routine()=Routine(getString("title"),getJSONArray("moves").read {
    Target(it.getString("name"),it.getInt("sets").also { n->require(n in 1..30) },it.getInt("reps").also { n->require(n in 1..999) })
},getInt("rest").also { require(it in 0..900) })
fun Workout.json()=obj("title" to title,"date" to day.toString(),"start" to started,"end" to end,
    "until" to until,"rest" to rest,"index" to index,"moves" to moves.arr { m->
        obj("name" to m.name,"rows" to m.lifts.arr { obj("kg" to it.kg,"reps" to it.reps,"done" to it.done) })
    })
fun JSONObject.workout()=Workout(getString("title"),LocalDate.parse(getString("date")),getLong("start"),
    getJSONArray("moves").read { m->Move(m.getString("name"),m.getJSONArray("rows").read {
        Lift(it.getDouble("kg"),it.getInt("reps"),it.getBoolean("done"))
    }.also { require(it.isNotEmpty()) }) },getInt("rest"),getInt("index"),getLong("until"),getLong("end")
).also { require(it.index in it.moves.indices) }
fun Entry.json()=obj("day" to day.toString(),"kg" to kg,"waist" to waist,"chest" to chest,"note" to note,"photos" to JSONArray(pictures))
val photoName=Regex("[a-f0-9-]{36}\\.jpg")
fun JSONObject.entry():Entry {
    fun value(id:String)=if(isNull(id)) null else getDouble(id)
    return Entry(LocalDate.parse(getString("day")),value("kg"),value("waist"),value("chest"),getString("note"),
        getJSONArray("photos").strings().also { list->require(list.size==3 && list.all { it.isEmpty() || photoName.matches(it) }) })
}
fun Book.meta()=obj(
    "version" to 1, "week" to week.arr { it.json() },"routines" to routines.arr { it.json() },
    "dates" to dates.entries.arr { obj("day" to it.key.toString(),"routine" to it.value.json()) },
    "custom" to custom.arr { obj("name" to it.name,"muscle" to it.muscle,"gear" to it.equipment,"cue" to it.cue,"level" to it.level,"secondary" to it.secondary) },
    "stars" to JSONArray(stars), "prefs" to with(prefs) { obj("light" to light,"lb" to pounds,"lock" to locked,
        "reminder" to reminder,"accent" to accent,"rest" to rest,
        "style" to style,"controls" to controls,"suggest" to suggest,"kcalGoal" to kcalGoal,"proteinGoal" to proteinGoal) }
)
fun JSONObject.book():Book {
    require(getInt("version")==1)
    return Book(getJSONArray("week").read { it.routine() }.also { require(it.size==7) },
        getJSONArray("dates").read { LocalDate.parse(it.getString("day")) to it.getJSONObject("routine").routine() }.toMap(),
        getJSONArray("routines").read { it.routine() },
        getJSONArray("custom").read { Exercise(it.getString("name"),it.getString("muscle"),it.getString("gear"),
            it.getString("cue"),it.getString("level"),it.optString("secondary")) },
        getJSONArray("stars").strings().toSet(),prefs=with(getJSONObject("prefs")) {
            Prefs(getBoolean("light"),getBoolean("lb"),getBoolean("lock"),getInt("reminder"),getInt("accent"),getInt("rest"),
                optString("style","Cookie"),optBoolean("controls",false),optBoolean("suggest",true),
                optInt("kcalGoal",0),optInt("proteinGoal",0))
        })
}
fun foodRecord(day: LocalDate, items: List<Food>) = obj("day" to day.toString(),
    "items" to items.arr { obj("name" to it.name, "meal" to it.meal, "kcal" to it.kcal,
        "p" to it.protein, "c" to it.carbs, "f" to it.fat) })
fun JSONObject.foodRecord() = LocalDate.parse(getString("day")) to getJSONArray("items").read {
    Food(it.getString("name"),it.getString("meal"),it.getInt("kcal"),it.getInt("p"),it.getInt("c"),it.getInt("f"))
}
fun Book.snapshot()=meta().put("history",history.arr { it.json() }).put("active",active?.json())
    .put("entries",entries.values.arr { it.json() }).put("food",food.entries.arr {foodRecord(it.key,it.value)})
fun JSONObject.snapshot()=book().copy(active=optJSONObject("active")?.workout(), history=getJSONArray("history").read { it.workout() },
    food=optJSONArray("food")?.read { it.foodRecord() }?.toMap().orEmpty(),
    entries=getJSONArray("entries").read { it.entry() }.associateBy { it.day })
