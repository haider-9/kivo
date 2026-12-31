package dev.haider.setbook

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

private fun obj(vararg pairs:Pair<String,Any?>)=JSONObject().apply { pairs.forEach { put(it.first,it.second) } }
private fun <T> JSONArray.read(f:(JSONObject)->T)=List(length()) { f(getJSONObject(it)) }
private fun JSONArray.strings()=List(length()) { getString(it) }
private fun <T> Collection<T>.arr(f:(T)->JSONObject)=JSONArray(map(f))
private inline fun <reified E:Enum<E>> enumValue(value:String, fallback:E):E=runCatching { enumValueOf<E>(value) }.getOrDefault(fallback)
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
        "style" to style,"controls" to controls,"suggest" to suggest,"kcalGoal" to kcalGoal,"proteinGoal" to proteinGoal,
        "hideBodyMetrics" to hideBodyMetrics,
        "profile" to profile?.let { obj("age" to it.age, "kg" to it.kg, "height" to it.heightCm, "gender" to it.gender) },
        "gymPlan" to gymPlan?.let { obj("level" to it.level.name, "minutes" to it.minutes, "strength" to it.strength) }) },
    "runProgram" to running.program?.json()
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
                optInt("kcalGoal",0),optInt("proteinGoal",0),optBoolean("hideBodyMetrics",false),
                optJSONObject("profile")?.let {
                    TrainingProfile(it.getInt("age"), it.getDouble("kg"), it.getDouble("height"), it.getString("gender"))
                },
                optJSONObject("gymPlan")?.let {
                    GymPlan(enumValue(it.optString("level"), GymLevel.BEGINNER), it.getInt("minutes"), it.optBoolean("strength"))
                })
        }, running=RunData(program=optJSONObject("runProgram")?.runProgram()))
}
fun foodRecord(day: LocalDate, items: List<Food>) = obj("day" to day.toString(),
    "items" to items.arr { obj("name" to it.name, "meal" to it.meal, "kcal" to it.kcal,
        "p" to it.protein, "c" to it.carbs, "f" to it.fat) })
fun JSONObject.foodRecord() = LocalDate.parse(getString("day")) to getJSONArray("items").read {
    Food(it.getString("name"),it.getString("meal"),it.getInt("kcal"),it.getInt("p"),it.getInt("c"),it.getInt("f"))
}
fun Book.snapshot()=meta().put("history",history.arr { it.json() }).put("active",active?.json())
    .put("entries",entries.values.arr { it.json() }).put("food",food.entries.arr {foodRecord(it.key,it.value) })
    .put("runAttempts",running.attempts.arr { it.json() })
fun JSONObject.snapshot()=book().copy(active=optJSONObject("active")?.workout(), history=getJSONArray("history").read { it.workout() },
    food=optJSONArray("food")?.read { it.foodRecord() }?.toMap().orEmpty(),
    entries=getJSONArray("entries").read { it.entry() }.associateBy { it.day },
    running=RunData(program=optJSONObject("runProgram")?.runProgram() ?: book().running.program,
        attempts=optJSONArray("runAttempts")?.read { it.runAttempt() }.orEmpty()))

private fun RunPhase.json()=obj("movement" to movement.name,"seconds" to seconds,"round" to round)
private fun JSONObject.runPhase()=RunPhase(enumValue(getString("movement"),RunMovement.WALK),getInt("seconds"),optInt("round"))
private fun RunRecipe.json()=obj("warmup" to warmupSeconds,"cooldown" to cooldownSeconds,"phases" to phases.arr { it.json() })
private fun JSONObject.runRecipe()=RunRecipe(optInt("warmup",300),getJSONArray("phases").read { it.runPhase() },optInt("cooldown",300))
private fun ScheduledRun.json()=obj("id" to id,"day" to dayNumber,"repeat" to repeatIndex,"date" to date.toString(),"kind" to kind.name,
    "recipe" to recipe?.json(),"optional" to optional,"status" to status.name,"note" to note)
private fun JSONObject.scheduledRun()=ScheduledRun(getString("id"),getInt("day"),optInt("repeat"),LocalDate.parse(getString("date")),
    enumValue(getString("kind"),RunKind.REST),optJSONObject("recipe")?.runRecipe(),optBoolean("optional"),
    enumValue(optString("status"),RunStatus.UPCOMING),optString("note"))
private fun RunPreferences.json()=obj("mode" to mode.name,"start" to startDate.toString(),"track" to track.name,
    "availability" to JSONArray(daysAvailable.sorted()),"rest" to JSONArray(protectedRestDays.sorted()),"legs" to JSONArray(heavyLegDays.sorted()),
    "indoor" to indoor,"reminders" to reminders,"goal" to goal,"voice" to voice,"vibration" to vibration,"cues" to cues,"hideMetrics" to hideBodyMetrics,
    "countdown" to countdown,"routineA" to routineA,"routineB" to routineB,"effortLimit" to effortLimit)
private fun JSONArray.ints()=List(length()) { getInt(it) }.toSet()
private fun JSONObject.runPreferences()=RunPreferences(enumValue(optString("mode"),RunMode.OVERLAY),LocalDate.parse(getString("start")),
    enumValue(optString("track"),RunTrack.EASY),optJSONArray("availability")?.ints() ?: setOf(1,2,3,4,5,6,7),
    optJSONArray("rest")?.ints().orEmpty(),optJSONArray("legs")?.ints().orEmpty(),optBoolean("indoor",true),
    optBoolean("reminders"),optString("goal","Consistency"),optBoolean("voice",true),optBoolean("vibration",true),
    optBoolean("cues",true),optBoolean("hideMetrics"),optBoolean("countdown"),optString("routineA"),optString("routineB"),optInt("effortLimit"))
internal fun RunProgram.json()=obj("id" to id,"version" to version,"preferences" to preferences.json(),
    "schedule" to schedule.arr { it.json() },"paused" to paused,"pauseDays" to pauseDays,"baseline" to baselineAttemptId)
internal fun JSONObject.runProgram()=RunProgram(getString("id"),getInt("version"),getJSONObject("preferences").runPreferences(),
    getJSONArray("schedule").read { it.scheduledRun() },optBoolean("paused"),optInt("pauseDays"),optString("baseline").takeIf(String::isNotEmpty))
private fun PhaseResult.json()=obj("order" to order,"round" to round,"planned" to planned.name,"performed" to performed?.name,
    "active" to activeMillis,"skipped" to skipped)
private fun JSONObject.phaseResult()=PhaseResult(getInt("order"),getInt("round"),enumValue(getString("planned"),RunMovement.WALK),
    optString("performed").takeIf(String::isNotEmpty)?.let { enumValue(it,RunMovement.WALK) },getLong("active"),optBoolean("skipped"))
internal fun RunAttempt.json()=obj("id" to id,"scheduled" to scheduledId,"program" to programId,"day" to dayNumber,"repeat" to repeatIndex,
    "recipe" to recipe.json(),"started" to startedAt,"date" to localDate.toString(),"ended" to endedAt,"active" to activeMillis,
    "paused" to pausedMillis,"status" to status.name,"phase" to phaseIndex,"phaseElapsed" to phaseElapsedMillis,
    "override" to phaseMovementOverride?.name,
    "results" to phaseResults.arr { it.json() },"distance" to distanceMeters,"distanceSource" to distanceSource?.name,"incline" to inclinePercent,
    "feeling" to feeling?.name,"notes" to notes,"indoor" to indoor,"pausedAt" to pausedAtElapsed,"checkpoint" to lastCheckpointAt)
internal fun JSONObject.runAttempt()=RunAttempt(getString("id"),optString("scheduled").takeIf(String::isNotEmpty),
    optString("program").takeIf(String::isNotEmpty),if(isNull("day")) null else getInt("day"),optInt("repeat"),getJSONObject("recipe").runRecipe(),getLong("started"),
    LocalDate.parse(getString("date")),optLong("ended"),optLong("active"),optLong("paused"),
    enumValue(optString("status"),RunStatus.PARTIAL),optInt("phase"),optLong("phaseElapsed"),
    optString("override").takeIf(String::isNotEmpty)?.let { enumValue(it,RunMovement.WALK) },
    optJSONArray("results")?.read { it.phaseResult() }.orEmpty(),if(isNull("distance")) null else getInt("distance"),
    optString("distanceSource").takeIf(String::isNotEmpty)?.let { enumValue(it,DistanceSource.MANUAL) },
    if(isNull("incline")) null else optDouble("incline"),
    optString("feeling").takeIf(String::isNotEmpty)?.let { enumValue(it,RunFeeling.RIGHT) },optString("notes"),optBoolean("indoor",true),
    if(isNull("pausedAt")) null else optLong("pausedAt"),optLong("checkpoint"))
