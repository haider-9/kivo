package dev.haider.setbook

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class Exercise(val name:String, val muscle:String, val equipment:String, val cue:String,
                    val level:String="Beginner", val secondary:String="", val onlineGif: String? = null)
data class Target(val name:String, val sets:Int=3, val reps:Int=10)
data class Routine(val title:String="Rest day", val moves:List<Target> = emptyList(), val rest:Int=90)
data class Lift(val kg:Double=0.0, val reps:Int=10, val done:Boolean=false) {
    val volume get() = if(done) kg*reps else 0.0
    val estimatedMax get() = if(reps==1) kg else kg*(1+reps/30.0)
}
data class Move(val name:String, val lifts:List<Lift>)
data class Workout(val title:String, val day:LocalDate, val started:Long, val moves:List<Move>,
                   val rest:Int=90, val index:Int=0, val until:Long=0, val end:Long=0) {
    val count get() = moves.sumOf { m -> m.lifts.count { it.done } }
    val total get() = moves.sumOf { it.lifts.size }
    val volume get() = moves.sumOf { m -> m.lifts.sumOf { it.volume } }
    val current get() = moves[index]
    fun edit(rows:List<Lift>) = copy(moves=moves.replace(index,current.copy(lifts=rows)))
    fun mark(row:Int,now:Long):Workout {
        val lift=current.lifts[row]
        val changed=edit(current.lifts.replace(row,lift.copy(done=!lift.done)))
        return changed.copy(until=if(lift.done || changed.count==total || rest==0) 0 else now+rest*1000L)
    }
}
data class Entry(val day:LocalDate, val kg:Double?=null, val waist:Double?=null, val chest:Double?=null,
                 val note:String="", val pictures:List<String> = listOf("","",""))
data class Prefs(val light:Boolean=false, val pounds:Boolean=false, val locked:Boolean=false,
                 val reminder:Int=-1, val accent:Int=0, val rest:Int=90,
                 val style:String="Cookie", val controls:Boolean=false, val suggest:Boolean=true,
                 val kcalGoal:Int=0, val proteinGoal:Int=0, val hideBodyMetrics:Boolean=false,
                 val profile:TrainingProfile?=null, val gymPlan:GymPlan?=null) {
    val unit get()=if(pounds) "lb" else "kg"
    fun display(kg:Double)=number(kg*if(pounds) 2.20462262 else 1.0)
    fun toKg(value:Double)=value/if(pounds) 2.20462262 else 1.0
}
fun number(v:Double)=String.format(Locale.US,"%.2f",v).trimEnd('0').trimEnd('.')
fun clock(seconds:Long)=String.format(Locale.US,"%02d:%02d",seconds.coerceAtLeast(0)/60,seconds.coerceAtLeast(0)%60)
fun LocalDate.label(pattern:String="EEE, d MMM")=format(DateTimeFormatter.ofPattern(pattern,Locale.ENGLISH))
fun LocalDate.monday()=minusDays(dayOfWeek.value-1L)
fun <T> List<T>.replace(i:Int,v:T)=toMutableList().apply { this[i]=v }.toList()
fun <T> List<T>.without(i:Int)=filterIndexed { index,_ -> i!=index }
fun routine(title:String,vararg names:String)=Routine(title,names.map { Target(it) })
val starter=listOf(
    Routine("Push day",listOf(Target("Bench press",3,8),Target("Incline press"),Target("Lateral raise",3,12),Target("Triceps pushdown",3,12))),
    routine("Pull day","Lat pulldown","Seated row","Face pull","Hammer curl"),
    routine("Legs","Squat","Romanian deadlift","Leg press","Calf raise"),
    Routine(),
    routine("Upper body","Incline press","Dumbbell row","Shoulder press","Biceps curl"),
    routine("Lower body","Goblet squat","Hip thrust","Leg curl","Calf raise"),
    Routine()
)
data class Book(
    val week:List<Routine> = starter,
    val dates:Map<LocalDate,Routine> = emptyMap(),
    val routines:List<Routine> = starter.filter { it.moves.isNotEmpty() },
    val custom:List<Exercise> = emptyList(),
    val stars:Set<String> = emptySet(),
    val active:Workout?=null, val history:List<Workout> = emptyList(),
    val entries:Map<LocalDate,Entry> = emptyMap(), val prefs:Prefs=Prefs(),
    val food:Map<LocalDate,List<Food>> = emptyMap(), val running:RunData = RunData()
) {
    fun plan(d:LocalDate)=dates[d] ?: week[d.dayOfWeek.value-1]
    fun schedule(d:LocalDate,r:Routine,repeat:Boolean)=if(repeat)
        copy(week=week.replace(d.dayOfWeek.value-1,r),dates=dates-d) else copy(dates=dates+(d to r))
    fun swap(a:LocalDate,b:LocalDate)=copy(dates=dates+mapOf(a to plan(b),b to plan(a)))
    fun duplicate(monday:LocalDate)=copy(dates=dates+(0L..6L).associate { monday.plusDays(it+7) to plan(monday.plusDays(it)) })
    fun previous(name:String)=history.firstNotNullOfOrNull { w ->
        w.moves.firstOrNull { it.name==name && it.lifts.any(Lift::done) }?.lifts?.filter(Lift::done)
    }.orEmpty()
    fun prepare(t:Target):Move {
        val last=previous(t.name)
        return Move(t.name,List(t.sets) { i ->
            Lift((last.getOrNull(i) ?: last.lastOrNull())?.kg ?: 0.0,t.reps)
        })
    }
    fun begin(day:LocalDate,now:Long):Book {
        val r=plan(day)
        require(active==null && r.moves.isNotEmpty())
        return copy(active=Workout(r.title,day,now,r.moves.map(::prepare),r.rest))
    }
    fun finish(now:Long):Book {
        val w=requireNotNull(active)
        require(w.count>0)
        return copy(active=null,history=listOf(w.copy(end=maxOf(w.started,now),until=0))+history)
    }
    fun records(w:Workout):List<String> = w.moves.mapNotNull { m ->
        val best=m.lifts.filter(Lift::done).maxOfOrNull(Lift::kg) ?: return@mapNotNull null
        val prev=history.asSequence().filter { it.started<w.started }.flatMap { it.moves }.filter { it.name==m.name }
            .flatMap { it.lifts }.filter(Lift::done).maxOfOrNull(Lift::kg)
        if(prev!=null && best>prev) m.name else null
    }.distinct()
}
fun Workout.minutes()=(((end-started)/60000.0).roundToInt()).coerceAtLeast(1)
fun Book.photos()=entries.values.flatMap { it.pictures }.filter(String::isNotEmpty).toSet()
