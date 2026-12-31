package dev.haider.setbook

import java.time.LocalDate
import java.util.UUID

enum class RunTrack { EASY, MEDIUM, HARD, ULTRA_HARD }
enum class RunMode { OVERLAY, RUNNING_ONLY, COMBINED, LIGHT_OVERLAY }
enum class RunMovement { WALK, JOG, RUN }
enum class RunKind { EASY, MIXED, REST, OPTIONAL_RECOVERY, STRENGTH, COMPARISON, CUSTOM }
enum class RunStatus { UPCOMING, ACTIVE, PAUSED, PARTIAL, COMPLETED, SKIPPED }
enum class RunFeeling { EASY, RIGHT, HARD, PAIN }
enum class DistanceSource { GPS, MANUAL }

data class RunPhase(val movement: RunMovement, val seconds: Int, val round: Int = 0) {
    init { require(seconds > 0) }
}
data class RunRecipe(val warmupSeconds: Int = 300, val phases: List<RunPhase>, val cooldownSeconds: Int = 300) {
    init { require(warmupSeconds >= 0 && cooldownSeconds >= 0 && phases.isNotEmpty() && phases.all { it.seconds > 0 }) }
    val totalSeconds get() = warmupSeconds + phases.sumOf { it.seconds } + cooldownSeconds
    fun flattened(): List<RunPhase> = buildList {
        if (warmupSeconds > 0) add(RunPhase(RunMovement.WALK, warmupSeconds))
        addAll(phases)
        if (cooldownSeconds > 0) add(RunPhase(RunMovement.WALK, cooldownSeconds))
    }
}
data class ScheduledRun(
    val id: String,
    val dayNumber: Int,
    val repeatIndex: Int = 0,
    val date: LocalDate,
    val kind: RunKind,
    val recipe: RunRecipe? = null,
    val optional: Boolean = false,
    val status: RunStatus = RunStatus.UPCOMING,
    val note: String = ""
)
data class RunPreferences(
    val mode: RunMode = RunMode.OVERLAY,
    val startDate: LocalDate,
    val track: RunTrack = RunTrack.EASY,
    val daysAvailable: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7),
    val protectedRestDays: Set<Int> = emptySet(),
    val heavyLegDays: Set<Int> = emptySet(),
    val indoor: Boolean = true,
    val reminders: Boolean = false,
    val goal: String = "Consistency",
    val voice: Boolean = true,
    val vibration: Boolean = true,
    val cues: Boolean = true,
    val hideBodyMetrics: Boolean = false,
    val countdown: Boolean = false,
    val routineA: String = "",
    val routineB: String = "",
    val effortLimit: Int = 0
)
data class RunProgram(
    val id: String = UUID.randomUUID().toString(),
    val version: Int = 1,
    val preferences: RunPreferences,
    val schedule: List<ScheduledRun>,
    val paused: Boolean = false,
    val pauseDays: Int = 0,
    val baselineAttemptId: String? = null
)
data class PhaseResult(
    val order: Int,
    val round: Int,
    val planned: RunMovement,
    val performed: RunMovement?,
    val activeMillis: Long,
    val skipped: Boolean = false
)
data class RunAttempt(
    val id: String = UUID.randomUUID().toString(),
    val scheduledId: String? = null,
    val programId: String? = null,
    val dayNumber: Int? = null,
    val repeatIndex: Int = 0,
    val recipe: RunRecipe,
    val startedAt: Long,
    val localDate: LocalDate,
    val endedAt: Long = 0,
    val activeMillis: Long = 0,
    val pausedMillis: Long = 0,
    val status: RunStatus = RunStatus.ACTIVE,
    val phaseIndex: Int = 0,
    val phaseElapsedMillis: Long = 0,
    val phaseMovementOverride: RunMovement? = null,
    val phaseResults: List<PhaseResult> = emptyList(),
    val distanceMeters: Int? = null,
    val distanceSource: DistanceSource? = null,
    val inclinePercent: Double? = null,
    val feeling: RunFeeling? = null,
    val notes: String = "",
    val indoor: Boolean = true,
    val pausedAtElapsed: Long? = null,
    val lastCheckpointAt: Long = 0
)
data class RunData(val program: RunProgram? = null, val attempts: List<RunAttempt> = emptyList()) {
    val active get() = attempts.firstOrNull { it.status == RunStatus.ACTIVE || it.status == RunStatus.PAUSED }
}

object RunPlanGenerator {
    private val easyWalk = intArrayOf(90, 90, 90, 90)
    private val easyJog = intArrayOf(45, 60, 75, 90)
    private val mediumWalk = intArrayOf(60, 60, 60, 60)
    private val mediumJog = intArrayOf(120, 135, 150, 165)
    private val hardWalk = intArrayOf(60, 60, 60, 60)
    private val hardJog = intArrayOf(240, 255, 270, 285)
    private val ultraJog = intArrayOf(360, 390, 420, 450)
    private val mixedRun = arrayOf(intArrayOf(0,10,15,20), intArrayOf(20,25,30,35), intArrayOf(45,60,75,90), intArrayOf(90,105,120,135))
    private fun recipe(track: RunTrack, week: Int, mixed: Boolean): RunRecipe {
        val rounds = if (track == RunTrack.HARD || track == RunTrack.ULTRA_HARD) 5 else 6
        val wi = week.coerceIn(0, 3)
        val (walk, jog) = when (track) {
            RunTrack.EASY -> easyWalk[wi] to easyJog[wi]
            RunTrack.MEDIUM -> mediumWalk[wi] to mediumJog[wi]
            RunTrack.HARD -> hardWalk[wi] to hardJog[wi]
            RunTrack.ULTRA_HARD -> 60 to ultraJog[wi]
        }
        val fast = if (mixed) mixedRun[track.ordinal][wi] else 0
        val phases = buildList {
            repeat(rounds) { n ->
                add(RunPhase(RunMovement.WALK, walk, n + 1))
                if (fast > 0) {
                    add(RunPhase(RunMovement.JOG, jog - fast, n + 1))
                    add(RunPhase(RunMovement.RUN, fast, n + 1))
                } else add(RunPhase(RunMovement.JOG, jog, n + 1))
            }
        }
        return RunRecipe(phases = phases)
    }
    fun template(track: RunTrack, day: Int, mode: RunMode = RunMode.OVERLAY): ScheduledRun {
        require(day in 1..30)
        if (day == 29) return ScheduledRun("day-29", 29, date = LocalDate.MIN, kind = RunKind.REST)
        if (day == 30) return ScheduledRun("day-30", 30, date = LocalDate.MIN, kind = RunKind.COMPARISON, recipe = recipe(track, 0, false))
        val index = (day - 1) % 7
        val week = (day - 1) / 7
        if (index == 1 || index == 3) return ScheduledRun("day-$day", day, date = LocalDate.MIN,
            kind = if (mode == RunMode.RUNNING_ONLY || mode == RunMode.LIGHT_OVERLAY) RunKind.REST else RunKind.STRENGTH,
            note = if (mode == RunMode.COMBINED) "Strength day" else "Recovery from running")
        if (index == 4) return ScheduledRun("day-$day", day, date = LocalDate.MIN, kind = RunKind.REST)
        if (index == 6) return ScheduledRun("day-$day", day, date = LocalDate.MIN, kind = RunKind.OPTIONAL_RECOVERY,
            optional = true, note = "Optional easy 10–20 minute walk or rest")
        if (mode == RunMode.LIGHT_OVERLAY && index == 5) return ScheduledRun("day-$day", day, date = LocalDate.MIN,
            kind = RunKind.OPTIONAL_RECOVERY, optional = true, note = "Optional walk or rest in the lighter overlay")
        return ScheduledRun("day-$day", day, date = LocalDate.MIN,
            kind = if (index == 5) RunKind.MIXED else RunKind.EASY, recipe = recipe(track, week, index == 5))
    }
    fun schedule(p: RunPreferences, recentRunDates:Set<LocalDate> = emptySet()): List<ScheduledRun> {
        require(p.startDate >= LocalDate.MIN.plusDays(2) && p.startDate <= LocalDate.MAX.minusDays(60)) { "Start date is outside the supported calendar range" }
        val all = (1..30).map { day ->
            val template = template(p.track, day, p.mode)
            template.copy(date = p.startDate.plusDays((day - 1).toLong()),
                recipe = template.recipe?.withEffortLimit(p.effortLimit))
        }
        val overlay=if (p.mode != RunMode.LIGHT_OVERLAY) all else {
            val slots = (1..28).filter { day -> (day - 1) % 7 in setOf(0, 2, 5) }
            val selected = slots.filterIndexed { i, _ -> i % 3 != 2 }.toSet()
            all.map { item -> if (item.recipe != null && item.dayNumber !in selected && item.dayNumber!=30) item.copy(kind = RunKind.OPTIONAL_RECOVERY, recipe = null, optional = true, note = "Optional walk or rest in the lighter overlay") else item }
        }
        var previous=p.startDate.minusDays(2)
        val completed=recentRunDates.toMutableSet()
        return overlay.map { item ->
            if(item.recipe==null) item else {
                var candidate=item.date
                var found=false
                for(offset in 0..20) {
                    val blockedWeekday=candidate.dayOfWeek.value in p.protectedRestDays || candidate.dayOfWeek.value !in p.daysAvailable
                    val heavyConflict=item.kind==RunKind.MIXED && (-1L..1L).any { shift->candidate.plusDays(shift).dayOfWeek.value in p.heavyLegDays }
                    val spacing=candidate<=previous.plusDays(1) || completed.any { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it,candidate))<2 }
                    if(!blockedWeekday && !heavyConflict && !spacing) { found=true;break }
                    candidate=candidate.plusDays(1)
                }
                if(!found) item.copy(kind=RunKind.OPTIONAL_RECOVERY,recipe=null,optional=true,note="Schedule conflict: choose another date or keep this as rest")
                else { previous=candidate;completed+=candidate;item.copy(date=candidate,note=if(candidate==item.date) item.note else "Moved to an available day; plan Day ${item.dayNumber} is unchanged") }
            }
        }
    }
    fun enroll(p: RunPreferences, recentRunDates:Set<LocalDate> = emptySet()): RunProgram {
        val schedule = schedule(p,recentRunDates).map { run ->
            if (run.recipe == null) run else {
                val weekday = run.date.dayOfWeek.value
                when {
                    weekday in p.protectedRestDays -> run.copy(kind = RunKind.OPTIONAL_RECOVERY, recipe = null, optional = true, note = "Moved off a protected rest day; reschedule in Plan")
                    weekday in p.heavyLegDays && run.kind == RunKind.MIXED -> run.copy(kind = RunKind.OPTIONAL_RECOVERY, recipe = null, optional = true, note = "Mixed session avoided on a heavy leg day")
                    else -> run
                }
            }
        }
        return RunProgram(preferences = p, schedule = schedule)
    }
    fun pause(program:RunProgram,days:Int,today:LocalDate=LocalDate.now()):RunProgram {
        require(days in 1..30)
        return program.copy(paused=true,pauseDays=program.pauseDays+days,schedule=program.schedule.map {
            if(it.status==RunStatus.UPCOMING && it.date>=today) it.copy(date=it.date.plusDays(days.toLong())) else it
        })
    }
    fun resume(program:RunProgram)=program.copy(paused=false)
    fun skip(program:RunProgram,id:String):RunProgram {
        val i=program.schedule.indexOfFirst { it.id==id }
        require(i>=0 && program.schedule[i].status==RunStatus.UPCOMING)
        return program.copy(schedule=program.schedule.replace(i,program.schedule[i].copy(status=RunStatus.SKIPPED)))
    }
    fun reschedule(program:RunProgram,id:String,date:LocalDate,recentRunDates:Set<LocalDate> = emptySet(),today:LocalDate=LocalDate.now()):RunProgram {
        val i=program.schedule.indexOfFirst { it.id==id }
        require(i>=0)
        val item=program.schedule[i]
        require(item.status==RunStatus.UPCOMING && item.recipe!=null && date>=today)
        require(date.dayOfWeek.value in program.preferences.daysAvailable && date.dayOfWeek.value !in program.preferences.protectedRestDays)
        val heavy= item.kind==RunKind.MIXED && (-1L..1L).any { date.plusDays(it).dayOfWeek.value in program.preferences.heavyLegDays }
        require(!heavy)
        require(program.schedule.filter { it.id!=id && it.recipe!=null }.none { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it.date,date))<2 })
        require(recentRunDates.none { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it,date))<2 })
        return program.copy(schedule=program.schedule.replace(i,item.copy(date=date,note="Rescheduled; plan Day ${item.dayNumber} is unchanged")))
    }
    fun repeatWeek(program:RunProgram,week:Int):RunProgram {
        require(week in 1..4)
        val startDay=(week-1)*7+1
        val rows=program.schedule.filter { it.repeatIndex==0 && it.dayNumber in startDay..startDay+6 }.sortedBy { it.dayNumber }
        require(rows.isNotEmpty())
        val repeat=(program.schedule.maxOfOrNull { it.repeatIndex } ?: 0)+1
        val firstDate=(program.schedule.maxOfOrNull { it.date } ?: program.preferences.startDate).plusDays(2)
        val added=rows.map { item -> item.copy(id="repeat-$repeat-${item.dayNumber}",repeatIndex=repeat,
            date=firstDate.plusDays((item.dayNumber-startDay).toLong()),status=RunStatus.UPCOMING,
            note="Week repeat $repeat · original Day ${item.dayNumber}") }
        return program.copy(schedule=program.schedule+added)
    }
    fun changeFutureTrack(program:RunProgram,target:RunTrack,today:LocalDate=LocalDate.now()):RunProgram {
        val schedule=program.schedule.map { item ->
            if(item.dayNumber != 30 && item.status==RunStatus.UPCOMING && item.date>=today && item.recipe!=null) {
                val updated=template(target,item.dayNumber,program.preferences.mode)
                item.copy(kind=updated.kind,recipe=updated.recipe?.withEffortLimit(program.preferences.effortLimit),optional=updated.optional)
            } else item
        }
        val first = schedule.first { it.dayNumber == 1 && it.repeatIndex == 0 }
        val adjusted = schedule.map { row ->
            if (row.dayNumber == 30 && row.status == RunStatus.UPCOMING && row.recipe != null && first.recipe != null)
                row.copy(recipe = first.recipe) else row
        }
        return program.copy(preferences=program.preferences.copy(track=target),schedule=adjusted)
    }
    fun custom(warmup: Int, walk: Int, jog: Int, run: Int, rounds: Int, cooldown: Int): RunRecipe {
        require(warmup in 0..3600 && walk in 0..3600 && jog in 0..3600 && run in 0..3600 && rounds in 1..100 && cooldown in 0..3600)
        require(walk + jog + run > 0)
        val phases = buildList { repeat(rounds) { r -> if (walk > 0) add(RunPhase(RunMovement.WALK, walk, r + 1)); if (jog > 0) add(RunPhase(RunMovement.JOG, jog, r + 1)); if (run > 0) add(RunPhase(RunMovement.RUN, run, r + 1)) } }
        return RunRecipe(warmup, phases, cooldown)
    }
}

fun interface MonotonicClock { fun nowMillis(): Long }
data class EngineState(val phaseIndex: Int, val remainingMillis: Long, val activeMillis: Long, val paused: Boolean, val done: Boolean)
class IntervalEngine(
    val recipe: RunRecipe,
    private val clock: MonotonicClock,
    phaseIndex: Int = 0,
    phaseElapsedMillis: Long = 0,
    initiallyPaused: Boolean = false,
    activeMillis: Long = phaseElapsedMillis
) {
    private val phases = recipe.flattened().toMutableList()
    private var index = phaseIndex.coerceIn(0, phases.size)
    private var carried = phaseElapsedMillis.coerceAtLeast(0)
    private var started = if (initiallyPaused || index == phases.size) null else clock.nowMillis()
    private var paused = initiallyPaused
    private var activeTotal = (activeMillis - phaseElapsedMillis).coerceAtLeast(0)
    private var cueIndex = index
    fun state(): EngineState {
        val elapsed = carried + if (started == null) 0 else (clock.nowMillis() - started!!).coerceAtLeast(0)
        return EngineState(index, if (index >= phases.size) 0 else (phases[index].seconds * 1000L - elapsed).coerceAtLeast(0), activeTotal + elapsed, paused, index >= phases.size)
    }
    fun current() = phases.getOrNull(index)
    fun start() { if (paused && index < phases.size) { paused = false; started = clock.nowMillis() } }
    fun pause() { if (!paused && index < phases.size) { carried += (clock.nowMillis() - (started ?: clock.nowMillis())).coerceAtLeast(0); started = null; paused = true } }
    fun advance(): List<RunPhase> {
        if (paused || index >= phases.size) return emptyList()
        var elapsed = carried + (clock.nowMillis() - (started ?: clock.nowMillis())).coerceAtLeast(0)
        val reached = mutableListOf<RunPhase>()
        while (index < phases.size && elapsed >= phases[index].seconds * 1000L) {
            elapsed -= phases[index].seconds * 1000L
            activeTotal += phases[index].seconds * 1000L
            reached += phases[index]
            index++
            cueIndex = index
        }
        carried = elapsed
        started = if (index < phases.size) clock.nowMillis() else null
        return reached
    }
    fun switchToWalk(): RunPhase? {
        if (paused || index >= phases.size) return null
        advance()
        if (index >= phases.size || phases[index].movement == RunMovement.WALK) return current()
        val p = phases[index]
        val left = state().remainingMillis
        if (left <= 0) return current()
        val walk = p.copy(movement = RunMovement.WALK)
        phases[index] = walk
        return walk
    }
    fun skip(): RunPhase? {
        if (index >= phases.size) return null
        val elapsed=carried + if(started==null) 0 else (clock.nowMillis()-started!!).coerceAtLeast(0)
        activeTotal+=elapsed
        index++;carried=0;started=if(paused||index>=phases.size)null else clock.nowMillis();cueIndex=index
        return current()
    }
    fun checkpoint(): Pair<Int, Long> = index to (if (started == null) carried else carried + (clock.nowMillis() - started!!).coerceAtLeast(0))
}

fun secondsByMovement(results: List<PhaseResult>) = RunMovement.entries.associateWith { move -> results.filter { it.performed == move }.sumOf { it.activeMillis } }
fun durationFor(track: RunTrack) = (1..4).map { RunPlanGenerator.template(track, it * 7 - 1).recipe!!.totalSeconds }
